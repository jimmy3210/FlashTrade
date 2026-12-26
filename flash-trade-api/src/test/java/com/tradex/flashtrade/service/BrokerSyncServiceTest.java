package com.tradex.flashtrade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.config.BrokerSyncProperties.AccountMapping;
import com.tradex.flashtrade.entity.BrokerSyncType;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import com.tradex.flashtrade.repository.UserRepository;

class BrokerSyncServiceTest {

    private static final class MutableClock extends Clock {
        private Instant instant;
        private final ZoneId zone;

        private MutableClock(Instant instant) {
            this(instant, ZoneOffset.UTC);
        }

        private MutableClock(Instant instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        private void setInstant(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    @Test
    void snapshotsUserRateAndFeeOnNewBrokerTradeWithoutReplacingBrokerCommission() {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(101L);
        account.setCurrentBindingUserId(12L);
        account.setAccountNo("broker-account");
        account.setBrokerCode("SCHWAB");
        account.setStatus("ACTIVE");
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        when(brokerAccountService.findCurrentAccountForUser(12L)).thenReturn(Optional.of(account));

        User user = new User();
        user.setId(12L);
        user.setPlatformFeePer10000SharesUnits(250000L);
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));

        BrokerTrade brokerTrade = BrokerTrade.builder()
                .externalTradeId("trade-1")
                .symbol("AAPL")
                .side("BUY")
                .quantity(new java.math.BigDecimal("10000"))
                .price(new java.math.BigDecimal("100"))
                .commission(new java.math.BigDecimal("1.25"))
                .tradedAt(LocalDateTime.of(2026, 12, 22, 10, 0))
                .build();
        BrokerService brokerService = mock(BrokerService.class);
        when(brokerService.supportsIncrementalTradeSync("SCHWAB")).thenReturn(true);
        when(brokerService.getOrders("SCHWAB", "broker-account")).thenReturn(List.of());
        when(brokerService.getTradesSince("SCHWAB", "broker-account", null))
                .thenReturn(List.of(brokerTrade));

        TradeRepository tradeRepository = mock(TradeRepository.class);
        BrokerSyncService syncService = new BrokerSyncService(
                new BrokerSyncProperties(),
                brokerService,
                brokerAccountService,
                mock(PortfolioSnapshotPersistenceService.class),
                mock(BrokerAccountBalanceSyncService.class),
                userRepository,
                mock(OrderRepository.class),
                tradeRepository,
                mock(PositionLifecycleService.class),
                mock(SimpMessagingTemplate.class),
                mock(PositionPushService.class),
                Runnable::run);
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(12L);
        mapping.setBrokerName("SCHWAB");
        mapping.setAccountId("broker-account");

        syncService.syncAccount(mapping);

        org.mockito.ArgumentCaptor<Trade> savedTrade = org.mockito.ArgumentCaptor.forClass(Trade.class);
        verify(tradeRepository).save(savedTrade.capture());
        assertThat(savedTrade.getValue().getPlatformFeeRatePerShare())
                .isEqualByComparingTo("0.0025");
        assertThat(savedTrade.getValue().getPlatformFeeRatePer10000SharesUnits()).isEqualTo(250000L);
        assertThat(savedTrade.getValue().getPlatformFee()).isEqualByComparingTo("25");
        assertThat(savedTrade.getValue().getCommission()).isEqualByComparingTo("1.25");
    }

    @Test
    void aNewLocalOrderBypassesTheOnDemandSyncCooldownOnlyOnce() {
        BrokerSyncProperties properties = new BrokerSyncProperties();
        properties.setEnabled(true);
        BrokerService brokerService = mock(BrokerService.class);
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        BrokerAccountDto brokerAccount = new BrokerAccountDto();
        brokerAccount.setId(101L);
        brokerAccount.setCurrentBindingUserId(12L);
        brokerAccount.setAccountNo("sandbox-account");
        brokerAccount.setBrokerCode("TASTYTRADE");
        brokerAccount.setStatus("ACTIVE");
        when(brokerAccountService.findActiveBoundTastytradeAccountForSync(
                12L, "sandbox-account")).thenReturn(Optional.of(brokerAccount));

        OrderRepository orderRepository = mock(OrderRepository.class);
        Order newOrder = new Order();
        newOrder.setId(55L);
        newOrder.setCreatedAt(LocalDateTime.now());
        when(orderRepository.findFirstByUserIdAndAccountIdAndBrokerNameOrderByCreatedAtDesc(
                12L, "sandbox-account", "TASTYTRADE"))
                .thenReturn(Optional.empty(), Optional.of(newOrder), Optional.of(newOrder));

        PortfolioSnapshotPersistenceService persistenceService =
                mock(PortfolioSnapshotPersistenceService.class);
        when(persistenceService.getLastSuccessfulAt(101L, BrokerSyncType.ORDERS))
                .thenReturn(Optional.of(LocalDateTime.now().minusMinutes(1)));
        AtomicInteger scheduledSyncs = new AtomicInteger();
        BrokerSyncService syncService = new BrokerSyncService(
                properties,
                brokerService,
                brokerAccountService,
                persistenceService,
                mock(BrokerAccountBalanceSyncService.class),
                mock(UserRepository.class),
                orderRepository,
                mock(TradeRepository.class),
                mock(PositionLifecycleService.class),
                mock(SimpMessagingTemplate.class),
                mock(PositionPushService.class),
                task -> scheduledSyncs.incrementAndGet());

        syncService.requestCurrentTastytradeAccountSync(12L, "sandbox-account");
        syncService.requestCurrentTastytradeAccountSync(12L, "sandbox-account");
        syncService.requestCurrentTastytradeAccountSync(12L, "sandbox-account");

        assertThat(scheduledSyncs.get()).isEqualTo(2);
        verify(persistenceService, times(2))
                .markRunning(101L, BrokerSyncType.ORDERS);
        verify(persistenceService, never())
                .markRunning(101L, BrokerSyncType.POSITIONS);
    }

    @Test
    void accountStreamPositionRefreshPushesTheFreshSnapshotAndPersistsIt() {
        BrokerSyncProperties properties = new BrokerSyncProperties();
        properties.setEnabled(true);
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        BrokerAccountDto brokerAccount = new BrokerAccountDto();
        brokerAccount.setId(101L);
        brokerAccount.setCurrentBindingUserId(12L);
        brokerAccount.setAccountNo("sandbox-account");
        brokerAccount.setBrokerCode("TASTYTRADE");
        brokerAccount.setApiEnvironment("SANDBOX");
        brokerAccount.setStatus("ACTIVE");
        when(brokerAccountService.findActiveBoundTastytradeAccountForSync(
                12L, "sandbox-account")).thenReturn(Optional.of(brokerAccount));

        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(12L);
        mapping.setBrokerName("TASTYTRADE");
        mapping.setAccountId("sandbox-account");
        mapping.setBrokerAccountId(101L);

        User user = new User();
        user.setId(12L);
        user.setUserId("trader-12");
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));

        BrokerService brokerService = mock(BrokerService.class);
        var portfolio = com.tradex.flashtrade.broker.dto.BrokerPortfolio.builder()
                .accountId("sandbox-account")
                .brokerName("TASTYTRADE")
                .positions(List.of())
                .build();
        when(brokerService.getPortfolioFresh("TASTYTRADE", "sandbox-account"))
                .thenReturn(portfolio);
        PortfolioSnapshotPersistenceService persistenceService =
                mock(PortfolioSnapshotPersistenceService.class);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        PositionPushService positionPushService = mock(PositionPushService.class);

        BrokerSyncService syncService = new BrokerSyncService(
                properties,
                brokerService,
                brokerAccountService,
                persistenceService,
                mock(BrokerAccountBalanceSyncService.class),
                userRepository,
                mock(OrderRepository.class),
                mock(TradeRepository.class),
                mock(PositionLifecycleService.class),
                messagingTemplate,
                positionPushService,
                Runnable::run);

        syncService.requestTastytradePositionRefresh(mapping);

        verify(brokerService).getPortfolioFresh("TASTYTRADE", "sandbox-account");
        verify(brokerService, never()).getPortfolio("TASTYTRADE", "sandbox-account");
        verify(brokerService, never()).getOrders(anyString(), anyString());
        verify(persistenceService).saveTastytradePositions(
                user, "sandbox-account", 101L, portfolio);
        verify(positionPushService).pushFreshPositions(12L, "sandbox-account", portfolio);
        var calls = inOrder(persistenceService, positionPushService);
        calls.verify(persistenceService).saveTastytradePositions(
                user, "sandbox-account", 101L, portfolio);
        calls.verify(positionPushService)
                .pushFreshPositions(12L, "sandbox-account", portfolio);
        verify(messagingTemplate, never())
                .convertAndSendToUser(anyString(), eq("/queue/positions"), any());
    }

    @Test
    void scheduledPositionPollingPushesFreshDataAndPersistsTheSnapshot() {
        BrokerSyncProperties properties = new BrokerSyncProperties();
        properties.setEnabled(true);
        BrokerService brokerService = mock(BrokerService.class);
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        BrokerAccountDto brokerAccount = new BrokerAccountDto();
        brokerAccount.setId(101L);
        brokerAccount.setCurrentBindingUserId(12L);
        brokerAccount.setAccountNo("mock-account");
        brokerAccount.setBrokerCode("TASTYTRADE");
        brokerAccount.setApiEnvironment("MOCK");
        brokerAccount.setStatus("ACTIVE");
        when(brokerAccountService.findActiveBoundTastytradeAccountForSync(
                12L, "mock-account")).thenReturn(Optional.of(brokerAccount));
        when(brokerAccountService.getActiveBoundTastytradeAccountsForSync())
                .thenReturn(List.of(brokerAccount));
        User user = new User();
        user.setId(12L);
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        var portfolio = com.tradex.flashtrade.broker.dto.BrokerPortfolio.builder()
                .accountId("mock-account")
                .brokerName("TASTYTRADE")
                .positions(List.of())
                .build();
        when(brokerService.getPortfolioFresh("TASTYTRADE", "mock-account"))
                .thenReturn(portfolio);
        PortfolioSnapshotPersistenceService persistenceService =
                mock(PortfolioSnapshotPersistenceService.class);
        PositionPushService positionPushService = mock(PositionPushService.class);
        List<Runnable> queuedTasks = new ArrayList<>();

        BrokerSyncService syncService = new BrokerSyncService(
                properties,
                brokerService,
                brokerAccountService,
                persistenceService,
                mock(BrokerAccountBalanceSyncService.class),
                userRepository,
                mock(OrderRepository.class),
                mock(TradeRepository.class),
                mock(PositionLifecycleService.class),
                mock(SimpMessagingTemplate.class),
                positionPushService,
                queuedTasks::add);

        syncService.syncTastytradePositions();

        assertThat(queuedTasks).hasSize(1);
        queuedTasks.remove(0).run();
        verify(brokerService).getPortfolioFresh("TASTYTRADE", "mock-account");
        verify(brokerService, never()).getPortfolio("TASTYTRADE", "mock-account");
        verify(persistenceService, never()).saveTastytradePositions(
                any(), anyString(), any(), any());
        assertThat(queuedTasks).hasSize(1);
        queuedTasks.remove(0).run();
        verify(persistenceService).saveTastytradePositions(
                user, "mock-account", 101L, portfolio);
        var calls = inOrder(persistenceService, positionPushService);
        calls.verify(persistenceService).saveTastytradePositions(
                user, "mock-account", 101L, portfolio);
        calls.verify(positionPushService)
                .pushFreshPositions(12L, "mock-account", portfolio);
    }

    @Test
    void fullAccountSyncDoesNotDuplicateTheScheduledPositionRefresh() {
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(12L);
        mapping.setBrokerName("TASTYTRADE");
        mapping.setAccountId("sandbox-account");
        mapping.setBrokerAccountId(101L);

        BrokerService brokerService = mock(BrokerService.class);
        when(brokerService.supportsIncrementalTradeSync("TASTYTRADE")).thenReturn(true);
        when(brokerService.getOrders("TASTYTRADE", "sandbox-account"))
                .thenReturn(List.of(
                        BrokerOrder.builder()
                                .externalOrderId("order-1")
                                .side("BUY")
                                .status("EXPIRED")
                                .build(),
                        BrokerOrder.builder()
                                .externalOrderId("external-only-order")
                                .side("SELL")
                                .status("FILLED")
                                .build()));
        User user = new User();
        user.setId(12L);
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        OrderRepository orderRepository = mock(OrderRepository.class);
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        BrokerAccountDto brokerAccount = new BrokerAccountDto();
        brokerAccount.setId(101L);
        brokerAccount.setCurrentBindingUserId(12L);
        brokerAccount.setAccountNo("sandbox-account");
        brokerAccount.setBrokerCode("tastytrade");
        brokerAccount.setApiEnvironment("SANDBOX");
        brokerAccount.setStatus("ACTIVE");
        when(brokerAccountService.findActiveBoundTastytradeAccountForSync(12L, "sandbox-account"))
                .thenReturn(Optional.of(brokerAccount));
        PortfolioSnapshotPersistenceService persistenceService =
                mock(PortfolioSnapshotPersistenceService.class);
        TradeRepository tradeRepository = mock(TradeRepository.class);
        Trade latestTrade = new Trade();
        latestTrade.setTradedAt(LocalDateTime.of(2026, 1, 10, 14, 30));
        when(tradeRepository.findFirstByUserIdAndAccountIdAndBrokerNameOrderByTradedAtDesc(
                12L, "sandbox-account", "TASTYTRADE"))
                .thenReturn(Optional.of(latestTrade));
        when(brokerService.getTradesSince(
                "TASTYTRADE", "sandbox-account", LocalDate.of(2026, 1, 8))).thenReturn(List.of());
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        BrokerAccountBalanceSyncService balanceSyncService =
                mock(BrokerAccountBalanceSyncService.class);
        BrokerSyncService syncService = new BrokerSyncService(
                new BrokerSyncProperties(),
                brokerService,
                brokerAccountService,
                persistenceService,
                balanceSyncService,
                userRepository,
                orderRepository,
                tradeRepository,
                mock(PositionLifecycleService.class),
                messagingTemplate,
                mock(PositionPushService.class),
                Runnable::run);

        syncService.syncAccount(mapping);

        verify(persistenceService).saveTastytradeOrders(
                eq(user), eq("sandbox-account"), eq(101L), anyList());
        verify(brokerService, never()).getPortfolioFresh(anyString(), anyString());
        verify(persistenceService, never()).saveTastytradePositions(
                any(), anyString(), any(), any());
        verify(brokerService).getTradesSince(
                "TASTYTRADE", "sandbox-account", LocalDate.of(2026, 1, 8));
        verify(balanceSyncService).requestRefresh(
                12L, 101L, "sandbox-account", "TASTYTRADE", "SANDBOX");
        verify(tradeRepository, never()).save(org.mockito.ArgumentMatchers.any(Trade.class));
        verify(messagingTemplate, never())
                .convertAndSendToUser(anyString(), anyString(), any());
    }

    @Test
    void pollsPreviousDayPendingOrdersDuringEasternGraceWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-15T05:05:00Z"));
        LocalDateTime createdAt = LocalDateTime.of(2026, 12, 14, 23, 59, 59);
        LocalDate expectedStartDate = LocalDate.of(2026, 12, 14);
        Order unresolvedOrder = new Order();
        unresolvedOrder.setCreatedAt(createdAt);
        unresolvedOrder.setExternalOrderId("broker-order-1");
        unresolvedOrder.setStatus(com.tradex.flashtrade.entity.OrderStatus.PENDING);
        unresolvedOrder.setClientOrderId("client-order-1");

        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(101L);
        account.setCurrentBindingUserId(12L);
        account.setAccountNo("sandbox-account");
        account.setBrokerCode("TASTYTRADE");
        account.setStatus("ACTIVE");
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        when(brokerAccountService.getActiveBoundTastytradeAccountsForSync())
                .thenReturn(List.of(account));
        when(brokerAccountService.findActiveBoundTastytradeAccountForSync(
                12L, "sandbox-account")).thenReturn(Optional.of(account));

        User user = new User();
        user.setId(12L);
        user.setUserId("trader01");
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));

        OrderRepository orderRepository = mock(OrderRepository.class);
        when(orderRepository
                .findFirstByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        eq(12L), eq("sandbox-account"), eq("TASTYTRADE"), anyList()))
                .thenReturn(Optional.of(unresolvedOrder));
        when(orderRepository
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        eq(12L), eq("sandbox-account"), eq("TASTYTRADE"), anyList()))
                .thenReturn(List.of(unresolvedOrder));
        BrokerService brokerService = mock(BrokerService.class);
        BrokerOrder brokerOrder = BrokerOrder.builder()
                .externalOrderId("broker-order-1")
                .clientOrderId("client-order-1")
                .status("EXPIRED")
                .build();
        when(brokerService.getOrdersSince(
                "TASTYTRADE", "sandbox-account", expectedStartDate))
                .thenReturn(List.of(brokerOrder));

        PortfolioSnapshotPersistenceService persistenceService =
                mock(PortfolioSnapshotPersistenceService.class);
        when(persistenceService.saveTastytradeOrders(
                any(User.class),
                eq("sandbox-account"),
                eq(101L),
                anyList())).thenReturn(true);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        BrokerSyncProperties properties = new BrokerSyncProperties();
        properties.setEnabled(true);

        BrokerSyncService syncService = new BrokerSyncService(
                properties,
                brokerService,
                brokerAccountService,
                persistenceService,
                mock(BrokerAccountBalanceSyncService.class),
                userRepository,
                orderRepository,
                mock(TradeRepository.class),
                mock(PositionLifecycleService.class),
                messagingTemplate,
                mock(PositionPushService.class),
                Runnable::run,
                clock);

        syncService.syncPendingTastytradeOrders();
        clock.setInstant(Instant.parse("2026-12-15T05:09:59.999Z"));
        syncService.syncPendingTastytradeOrders();
        clock.setInstant(Instant.parse("2026-12-15T05:10:00Z"));
        syncService.syncPendingTastytradeOrders();
        clock.setInstant(Instant.parse("2026-12-15T05:10:05Z"));
        syncService.syncPendingTastytradeOrders();

        verify(brokerService, times(3)).getOrdersSince(
                "TASTYTRADE", "sandbox-account", expectedStartDate);
        verify(persistenceService, times(3)).saveTastytradeOrders(
                eq(user),
                eq("sandbox-account"),
                eq(101L),
                org.mockito.ArgumentMatchers.argThat(orders ->
                        orders.size() == 1
                                && "broker-order-1".equals(orders.get(0).getExternalOrderId())
                                && "EXPIRED".equals(orders.get(0).getStatus())));
        verify(messagingTemplate, times(3)).convertAndSendToUser(
                "trader01", "/queue/orders", Map.of("type", "ORDERS_UPDATED"));
        verify(brokerService, never()).getOrderStatus(anyString(), anyString(), anyString());
        verify(brokerService, never()).getPortfolioFresh(anyString(), anyString());
    }

    @Test
    void orderPollingRefreshesPositionsAfterDiscoveringAnIntradayFill() {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(101L);
        account.setCurrentBindingUserId(12L);
        account.setAccountNo("sandbox-account");
        account.setBrokerCode("TASTYTRADE");
        account.setApiEnvironment("SANDBOX");
        account.setStatus("ACTIVE");
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        when(brokerAccountService.getActiveBoundTastytradeAccountsForSync())
                .thenReturn(List.of(account));
        when(brokerAccountService.findActiveBoundTastytradeAccountForSync(
                12L, "sandbox-account")).thenReturn(Optional.of(account));

        User user = new User();
        user.setId(12L);
        user.setUserId("trader01");
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));

        Instant now = Instant.parse("2026-12-15T14:00:00Z");
        LocalDateTime lastOrderSync = LocalDateTime.of(2026, 12, 15, 8, 59);
        Order pendingOrder = new Order();
        pendingOrder.setCreatedAt(lastOrderSync);
        pendingOrder.setStatus(com.tradex.flashtrade.entity.OrderStatus.PENDING);
        pendingOrder.setExternalOrderId("broker-order-1");
        OrderRepository orderRepository = mock(OrderRepository.class);
        when(orderRepository
                .findFirstByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        eq(12L), eq("sandbox-account"), eq("TASTYTRADE"), anyList()))
                .thenReturn(Optional.of(pendingOrder));

        LocalDate expectedStartDate = LocalDate.of(2026, 12, 15);
        BrokerOrder filledOrder = BrokerOrder.builder()
                .externalOrderId("broker-order-1")
                .symbol("AAPL")
                .side("BUY")
                .quantity(new java.math.BigDecimal("13"))
                .filledQuantity(new java.math.BigDecimal("13"))
                .status("FILLED")
                .build();
        BrokerService brokerService = mock(BrokerService.class);
        when(brokerService.getOrdersSince(
                "TASTYTRADE", "sandbox-account", expectedStartDate))
                .thenReturn(List.of(filledOrder));
        var portfolio = com.tradex.flashtrade.broker.dto.BrokerPortfolio.builder()
                .accountId("sandbox-account")
                .brokerName("TASTYTRADE")
                .positions(List.of(com.tradex.flashtrade.broker.dto.BrokerPosition.builder()
                        .symbol("AAPL")
                        .quantity(new java.math.BigDecimal("13"))
                        .build()))
                .build();
        when(brokerService.getPortfolioFresh("TASTYTRADE", "sandbox-account"))
                .thenReturn(portfolio);

        PortfolioSnapshotPersistenceService persistenceService =
                mock(PortfolioSnapshotPersistenceService.class);
        when(persistenceService.saveTastytradeOrders(
                any(User.class), eq("sandbox-account"), eq(101L), anyList()))
                .thenReturn(true);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        PositionPushService positionPushService = mock(PositionPushService.class);
        BrokerSyncProperties properties = new BrokerSyncProperties();
        properties.setEnabled(true);
        BrokerSyncService syncService = new BrokerSyncService(
                properties,
                brokerService,
                brokerAccountService,
                persistenceService,
                mock(BrokerAccountBalanceSyncService.class),
                userRepository,
                orderRepository,
                mock(TradeRepository.class),
                mock(PositionLifecycleService.class),
                messagingTemplate,
                positionPushService,
                Runnable::run,
                Clock.fixed(now, ZoneOffset.UTC));

        syncService.syncPendingTastytradeOrders();

        var calls = inOrder(brokerService, positionPushService, persistenceService);
        calls.verify(brokerService).getPortfolioFresh("TASTYTRADE", "sandbox-account");
        calls.verify(persistenceService).saveTastytradePositions(
                user, "sandbox-account", 101L, portfolio);
        calls.verify(positionPushService)
                .pushFreshPositions(12L, "sandbox-account", portfolio);
    }

    @Test
    void syncForOtherBrokersStillOnlyUpdatesExistingSystemOrders() {
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(12L);
        mapping.setBrokerName("SCHWAB");
        mapping.setAccountId("schwab-account");

        BrokerService brokerService = mock(BrokerService.class);
        when(brokerService.getOrders("SCHWAB", "schwab-account"))
                .thenReturn(List.of(BrokerOrder.builder()
                        .externalOrderId("external-only-order")
                        .side("BUY")
                        .status("FILLED")
                        .build()));
        when(brokerService.supportsIncrementalTradeSync("SCHWAB")).thenReturn(false);
        when(brokerService.getTrades("SCHWAB", "schwab-account")).thenReturn(List.of(
                com.tradex.flashtrade.broker.dto.BrokerTrade.builder()
                        .externalTradeId("trade-1")
                        .symbol("AAPL")
                        .side("BUY")
                        .quantity(new java.math.BigDecimal("1"))
                        .price(new java.math.BigDecimal("100"))
                        .tradedAt(LocalDateTime.parse("2026-12-01T10:00:00"))
                        .build()));

        User user = new User();
        user.setId(12L);
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        OrderRepository orderRepository = mock(OrderRepository.class);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                12L, "schwab-account", "SCHWAB", "external-only-order"))
                .thenReturn(Optional.empty());
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        BrokerAccountDto boundAccount = new BrokerAccountDto();
        boundAccount.setId(99L);
        boundAccount.setCurrentBindingUserId(12L);
        boundAccount.setAccountNo("schwab-account");
        boundAccount.setBrokerCode("SCHWAB");
        boundAccount.setStatus("ACTIVE");
        when(brokerAccountService.findCurrentAccountForUser(12L))
                .thenReturn(Optional.of(boundAccount));
        PortfolioSnapshotPersistenceService persistenceService =
                mock(PortfolioSnapshotPersistenceService.class);
        TradeRepository tradeRepository = mock(TradeRepository.class);

        BrokerSyncService syncService = new BrokerSyncService(
                new BrokerSyncProperties(),
                brokerService,
                brokerAccountService,
                persistenceService,
                mock(BrokerAccountBalanceSyncService.class),
                userRepository,
                orderRepository,
                tradeRepository,
                mock(PositionLifecycleService.class),
                mock(SimpMessagingTemplate.class),
                mock(PositionPushService.class),
                Runnable::run);

        syncService.syncAccount(mapping);

        verify(orderRepository, never()).save(any(Order.class));
        verify(persistenceService, never()).saveTastytradeOrders(
                any(), anyString(), any(), anyList());
        verify(tradeRepository)
                .findByUserIdAndAccountIdAndBrokerNameAndExternalTradeId(
                        12L, "schwab-account", "SCHWAB", "trade-1");

        when(brokerService.getTrades("SCHWAB", "schwab-account"))
                .thenReturn(List.of(com.tradex.flashtrade.broker.dto.BrokerTrade.builder()
                        .externalTradeId("trade-without-time")
                        .symbol("AAPL")
                        .side("BUY")
                        .quantity(new java.math.BigDecimal("1"))
                        .price(new java.math.BigDecimal("100"))
                        .build()));
        assertThatThrownBy(() -> syncService.syncAccount(mapping))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("execution timestamp is required");
    }

    @Test
    void syncRejectsConfiguredAccountThatIsNotTheUsersCurrentBinding() {
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(12L);
        mapping.setBrokerName("SCHWAB");
        mapping.setAccountId("unbound-account");

        User user = new User();
        user.setId(12L);
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));

        BrokerAccountDto boundAccount = new BrokerAccountDto();
        boundAccount.setId(99L);
        boundAccount.setCurrentBindingUserId(12L);
        boundAccount.setAccountNo("bound-account");
        boundAccount.setBrokerCode("SCHWAB");
        boundAccount.setStatus("ACTIVE");
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        when(brokerAccountService.findCurrentAccountForUser(12L))
                .thenReturn(Optional.of(boundAccount));
        BrokerService brokerService = mock(BrokerService.class);

        BrokerSyncService syncService = new BrokerSyncService(
                new BrokerSyncProperties(),
                brokerService,
                brokerAccountService,
                mock(PortfolioSnapshotPersistenceService.class),
                mock(BrokerAccountBalanceSyncService.class),
                userRepository,
                mock(OrderRepository.class),
                mock(TradeRepository.class),
                mock(PositionLifecycleService.class),
                mock(SimpMessagingTemplate.class),
                mock(PositionPushService.class),
                Runnable::run);

        assertThatThrownBy(() -> syncService.syncAccount(mapping))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(brokerService);
    }
}
