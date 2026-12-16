package com.tradex.flashtrade.security;

import com.tradex.flashtrade.service.TokenBlacklistService;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class StompAuthenticationInterceptor implements ChannelInterceptor {

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final List<String> USER_DESTINATIONS = List.of(
            "/user/queue/positions",
            "/user/queue/orders",
            "/user/queue/account-summary");
    private static final String USER_MARKET_DESTINATION_PREFIX = "/user/queue/market/";

    private final JwtTokenProvider jwtTokenProvider;
    private final TokenBlacklistService tokenBlacklistService;
    private final UserDetailsServiceImpl userDetailsService;
    private final ActiveWebSocketSessionRegistry sessionRegistry;

    public StompAuthenticationInterceptor(
            JwtTokenProvider jwtTokenProvider,
            TokenBlacklistService tokenBlacklistService,
            UserDetailsServiceImpl userDetailsService,
            ActiveWebSocketSessionRegistry sessionRegistry) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.tokenBlacklistService = tokenBlacklistService;
        this.userDetailsService = userDetailsService;
        this.sessionRegistry = sessionRegistry;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(
                message, StompHeaderAccessor.class);
        if (accessor == null) {
            throw new MessageDeliveryException(message, "Invalid STOMP message");
        }
        StompCommand command = accessor.getCommand();

        if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
            authenticate(accessor);
            return message;
        }

        if (command == StompCommand.SUBSCRIBE) {
            requireAuthenticated(accessor);
            authorizeSubscription(accessor.getDestination());
            return message;
        }

        if (command == StompCommand.UNSUBSCRIBE || command == StompCommand.DISCONNECT) {
            requireAuthenticated(accessor);
            return message;
        }

        throw new MessageDeliveryException(message, "Unsupported STOMP command");
    }

    private void authenticate(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader(AUTHORIZATION_HEADER);
        if (header == null || !header.startsWith("Bearer ") || header.length() <= 7) {
            throw new MessageDeliveryException("STOMP authentication is required");
        }

        String token = header.substring(7);
        if (!jwtTokenProvider.validateToken(token)
                || !JwtTokenProvider.TRADER_AUDIENCE.equals(jwtTokenProvider.getAudience(token))
                || !"access".equals(jwtTokenProvider.getTokenType(token))
                || tokenBlacklistService.isBlacklisted(token)) {
            throw new MessageDeliveryException("STOMP authentication failed");
        }

        UserDetails userDetails = userDetailsService.loadUserByUsername(
                jwtTokenProvider.getUsernameFromToken(token));
        if (userDetails instanceof JwtUserDetails jwtUserDetails
                && jwtTokenProvider.getAuthVersion(token) != jwtUserDetails.getAuthVersion()) {
            throw new MessageDeliveryException("STOMP authentication failed");
        }
        if (!userDetails.isEnabled()
                || !userDetails.isAccountNonExpired()
                || !userDetails.isAccountNonLocked()
                || !userDetails.isCredentialsNonExpired()
                || !AuthorityUtils.authorityListToSet(userDetails.getAuthorities())
                        .contains("ROLE_TRADER")) {
            throw new MessageDeliveryException("STOMP authentication failed");
        }

        Authentication authentication = new UsernamePasswordAuthenticationToken(
                userDetails, null, userDetails.getAuthorities());
        accessor.setUser(authentication);
        sessionRegistry.registerUsername(accessor.getSessionId(), userDetails.getUsername());
        UserDetails latestUserDetails = userDetailsService.loadUserByUsername(userDetails.getUsername());
        if (latestUserDetails instanceof JwtUserDetails latestJwtUserDetails
                && jwtTokenProvider.getAuthVersion(token) != latestJwtUserDetails.getAuthVersion()) {
            sessionRegistry.disconnectSession(accessor.getSessionId());
            throw new MessageDeliveryException("STOMP authentication failed");
        }
    }

    private void requireAuthenticated(StompHeaderAccessor accessor) {
        if (!(accessor.getUser() instanceof Authentication authentication)
                || !authentication.isAuthenticated()) {
            throw new MessageDeliveryException("STOMP authentication is required");
        }
    }

    private void authorizeSubscription(String destination) {
        if (destination == null) {
            throw new MessageDeliveryException("STOMP subscription destination is required");
        }
        boolean marketSubscription = destination.startsWith(USER_MARKET_DESTINATION_PREFIX)
                && destination.substring(USER_MARKET_DESTINATION_PREFIX.length())
                        .matches("[A-Za-z0-9._-]+");
        if (!marketSubscription && !USER_DESTINATIONS.contains(destination)) {
            throw new MessageDeliveryException("STOMP subscription destination is not allowed");
        }
    }
}
