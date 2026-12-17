package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.broker.tastytrade.TastytradeMarketStreamService;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SubscriptionManagerTest {

    @Mock private MarketSchedulerService marketScheduler;
    @Mock private StockService stockService;
    @Mock private UserLookupService userLookupService;
    @Mock private BrokerAccountService brokerAccountService;
    @Mock private ObjectProvider<TastytradeMarketStreamService> tastytradeMarketStreamProvider;
    @Mock private TastytradeMarketStreamService tastytradeMarketStream;

    private SubscriptionManager subscriptionManager;

    @BeforeEach
    void setUp() {
        subscriptionManager = new SubscriptionManager(
                marketScheduler, stockService, userLookupService, brokerAccountService);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void routesSameSymbolSubscriptionsThroughEachUsersBoundAccount() {
        BrokerAccountDto firstAccount = account(41L, 7L, "TASTYTRADE", "sandbox-001");
        BrokerAccountDto secondAccount = account(52L, 8L, "SCHWAB", "mock-002");
        when(userLookupService.getUserIdByUsername("trader-one")).thenReturn(7L);
        when(userLookupService.getUserIdByUsername("trader-two")).thenReturn(8L);
        when(brokerAccountService.getCurrentAccountForUser(7L)).thenReturn(firstAccount);
        when(brokerAccountService.getCurrentAccountForUser(8L)).thenReturn(secondAccount);

        subscriptionManager.subscribe("session-one", "trader-one", "AAPL");
        subscriptionManager.subscribe("session-two", "trader-two", "AAPL");

        verify(marketScheduler).assignSymbol(7L, "trader-one", firstAccount, "AAPL");
        verify(marketScheduler).assignSymbol(8L, "trader-two", secondAccount, "AAPL");
        verify(marketScheduler).setHighPriority(7L, 41L, "AAPL");
        verify(marketScheduler).setHighPriority(8L, 52L, "AAPL");
    }

    @Test
    void rejectsAccountBindingThatDoesNotBelongToAuthenticatedUser() {
        BrokerAccountDto anotherUsersAccount = account(41L, 8L, "TASTYTRADE", "sandbox-001");
        when(userLookupService.getUserIdByUsername("trader-one")).thenReturn(7L);
        when(brokerAccountService.getCurrentAccountForUser(7L)).thenReturn(anotherUsersAccount);

        assertThatThrownBy(() ->
                subscriptionManager.subscribe("session-one", "trader-one", "AAPL"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCESS_DENIED);

        verifyNoInteractions(marketScheduler);
    }

    @Test
    void restoresAuthenticatedTraderContextWhileHandlingSubscriptionEvent() {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                "trader-one", null, List.of(new SimpleGrantedAuthority("ROLE_TRADER")));
        BrokerAccountDto account = account(41L, 7L, "TASTYTRADE", "sandbox-001");
        when(userLookupService.getUserIdByUsername("trader-one")).thenReturn(7L);
        when(brokerAccountService.getCurrentAccountForUser(7L)).thenAnswer(invocation -> {
            assertThat(SecurityContextHolder.getContext().getAuthentication())
                    .isSameAs(authentication);
            return account;
        });

        subscriptionManager.handleSubscribe(subscriptionEvent(authentication));

        verify(marketScheduler).assignSymbol(7L, "trader-one", account, "AAPL");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void rejectsSubscriptionEventWithoutTraderAuthentication() {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                "admin-one", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));

        assertThatThrownBy(() -> subscriptionManager.handleSubscribe(
                subscriptionEvent(authentication)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCESS_DENIED);

        verifyNoInteractions(userLookupService, brokerAccountService, marketScheduler);
    }

    @Test
    void forwardsActiveTastytradeSymbolsToDxLinkSubscription() {
        BrokerAccountDto account = account(41L, 7L, "TASTYTRADE", "sandbox-001");
        when(userLookupService.getUserIdByUsername("trader-one")).thenReturn(7L);
        when(brokerAccountService.getCurrentAccountForUser(7L)).thenReturn(account);
        when(marketScheduler.getSubscribedSymbolsForBroker("TASTYTRADE"))
                .thenReturn(Set.of("AAPL"));
        when(tastytradeMarketStreamProvider.getIfAvailable()).thenReturn(tastytradeMarketStream);
        subscriptionManager = new SubscriptionManager(
                marketScheduler, stockService, userLookupService, brokerAccountService,
                tastytradeMarketStreamProvider);

        subscriptionManager.subscribe("session-one", "trader-one", "AAPL");

        verify(tastytradeMarketStream).updateSubscriptions(Set.of("AAPL"));
    }

    private BrokerAccountDto account(Long id, Long bindingUserId, String brokerCode, String accountNo) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(id);
        account.setCurrentBindingUserId(bindingUserId);
        account.setBrokerCode(brokerCode);
        account.setAccountNo(accountNo);
        account.setStatus("ACTIVE");
        return account;
    }

    private SessionSubscribeEvent subscriptionEvent(Authentication authentication) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setSessionId("session-one");
        accessor.setDestination("/user/queue/market/AAPL");
        accessor.setUser(authentication);
        Message<byte[]> message = MessageBuilder.createMessage(
                new byte[0], accessor.getMessageHeaders());
        return new SessionSubscribeEvent(this, message);
    }
}
