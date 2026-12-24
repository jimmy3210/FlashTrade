package com.tradex.flashtrade.security;

import com.tradex.flashtrade.service.TokenBlacklistService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StompAuthenticationInterceptorTest {

    private static final String TOKEN = "access-token";

    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private TokenBlacklistService tokenBlacklistService;
    @Mock private UserDetailsServiceImpl userDetailsService;
    @Mock private ActiveWebSocketSessionRegistry sessionRegistry;

    private StompAuthenticationInterceptor interceptor;
    private UserDetails trader;

    @BeforeEach
    void setUp() {
        interceptor = new StompAuthenticationInterceptor(
                jwtTokenProvider, tokenBlacklistService, userDetailsService, sessionRegistry);
        trader = User.withUsername("trader01")
                .password("unused")
                .roles("TRADER")
                .build();
    }

    @Test
    void connectRequiresAValidTraderAccessToken() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.CONNECT, null, null), null))
                .isInstanceOf(MessageDeliveryException.class);

        when(jwtTokenProvider.validateToken(TOKEN)).thenReturn(true);
        when(jwtTokenProvider.getAudience(TOKEN)).thenReturn(JwtTokenProvider.ADMIN_AUDIENCE);

        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.CONNECT, "Bearer " + TOKEN, null), null))
                .isInstanceOf(MessageDeliveryException.class);
        verifyNoInteractions(userDetailsService);
    }

    @Test
    void revokedAccessTokenCannotConnect() {
        when(jwtTokenProvider.validateToken(TOKEN)).thenReturn(true);
        when(jwtTokenProvider.getAudience(TOKEN)).thenReturn(JwtTokenProvider.TRADER_AUDIENCE);
        when(jwtTokenProvider.getTokenType(TOKEN)).thenReturn("access");
        when(tokenBlacklistService.isBlacklisted(TOKEN)).thenReturn(true);

        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.CONNECT, "Bearer " + TOKEN, null), null))
                .isInstanceOf(MessageDeliveryException.class);
        verifyNoInteractions(userDetailsService);
    }

    @Test
    void accessTokenFromPreviousPasswordVersionCannotConnect() {
        stubValidTraderToken();
        when(jwtTokenProvider.getUsernameFromToken(TOKEN)).thenReturn("trader01");
        when(jwtTokenProvider.getAuthVersion(TOKEN)).thenReturn(0);
        JwtUserDetails updatedTrader = JwtUserDetails.builder()
                .username("trader01")
                .identityType("TRADER")
                .authVersion(1)
                .enabled(true)
                .accountNonExpired(true)
                .accountNonLocked(true)
                .credentialsNonExpired(true)
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_TRADER")))
                .build();
        when(userDetailsService.loadUserByUsername("trader01")).thenReturn(updatedTrader);

        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.CONNECT, "Bearer " + TOKEN, null), null))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void disabledTraderCannotConnect() {
        stubValidTraderToken();
        when(jwtTokenProvider.getUsernameFromToken(TOKEN)).thenReturn("trader01");
        UserDetails disabledTrader = User.withUsername("trader01")
                .password("unused")
                .roles("TRADER")
                .disabled(true)
                .build();
        when(userDetailsService.loadUserByUsername("trader01")).thenReturn(disabledTrader);

        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.CONNECT, "Bearer " + TOKEN, null), null))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void traderAudienceDoesNotAuthorizeNonTraderRole() {
        stubValidTraderToken();
        when(jwtTokenProvider.getUsernameFromToken(TOKEN)).thenReturn("admin01");
        UserDetails administrator = User.withUsername("admin01")
                .password("unused")
                .roles("ADMIN")
                .build();
        when(userDetailsService.loadUserByUsername("admin01")).thenReturn(administrator);

        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.CONNECT, "Bearer " + TOKEN, null), null))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void authenticatedTraderCanSubscribeOnlyToMarketAndOwnUserQueues() {
        stubValidTraderToken();
        when(jwtTokenProvider.getUsernameFromToken(TOKEN)).thenReturn("trader01");
        when(userDetailsService.loadUserByUsername("trader01")).thenReturn(trader);

        Message<?> connect = interceptor.preSend(
                message(StompCommand.CONNECT, "Bearer " + TOKEN, null), null);
        var authentication = MessageHeaderAccessor.getAccessor(
                connect, StompHeaderAccessor.class).getUser();
        assertThat(authentication).isNotNull();

        Message<?> positionsSubscription = interceptor.preSend(
                message(StompCommand.SUBSCRIBE, null, "/user/queue/positions", authentication), null);
        assertThat(positionsSubscription).isNotNull();

        Message<?> ordersSubscription = interceptor.preSend(
                message(StompCommand.SUBSCRIBE, null, "/user/queue/orders", authentication), null);
        assertThat(ordersSubscription).isNotNull();

        Message<?> balanceSubscription = interceptor.preSend(
                message(StompCommand.SUBSCRIBE, null, "/user/queue/account-summary", authentication), null);
        assertThat(balanceSubscription).isNotNull();

        Message<?> marketSubscription = interceptor.preSend(
                message(StompCommand.SUBSCRIBE, null, "/user/queue/market/AAPL", authentication), null);
        assertThat(marketSubscription).isNotNull();

        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.SUBSCRIBE, null, "/topic/market/AAPL", authentication), null))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.SUBSCRIBE, null, "/topic/positions", authentication), null))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.SUBSCRIBE, null, "/user/queue/portfolio", authentication), null))
                .isInstanceOf(MessageDeliveryException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                message(StompCommand.SUBSCRIBE, null, "/user/queue/portfolio/other", authentication), null))
                .isInstanceOf(MessageDeliveryException.class);
    }

    private void stubValidTraderToken() {
        when(jwtTokenProvider.validateToken(TOKEN)).thenReturn(true);
        when(jwtTokenProvider.getAudience(TOKEN)).thenReturn(JwtTokenProvider.TRADER_AUDIENCE);
        when(jwtTokenProvider.getTokenType(TOKEN)).thenReturn("access");
        when(tokenBlacklistService.isBlacklisted(TOKEN)).thenReturn(false);
    }

    private Message<byte[]> message(
            StompCommand command, String authorization, String destination) {
        return message(command, authorization, destination, null);
    }

    private Message<byte[]> message(
            StompCommand command, String authorization, String destination, java.security.Principal user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        if (authorization != null) {
            accessor.addNativeHeader("Authorization", authorization);
        }
        accessor.setDestination(destination);
        accessor.setUser(user);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
