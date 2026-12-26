package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerResponseDetails;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderSource;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.OrderSubmissionAttempt;
import com.tradex.flashtrade.entity.OrderSubmissionAttemptOutcome;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.entity.Role;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerResponseException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.OrderSubmissionAttemptRepository;
import com.tradex.flashtrade.repository.UserRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TradeExecutionServiceTest {

    private static final Long ACCOUNT_DB_ID = 101L;
    private static final Long SECOND_ACCOUNT_DB_ID = 102L;
    private static final String ACCOUNT_NO = "account-1";
    private static final String SECOND_ACCOUNT_NO = "account-2";
    private static final String OWNER_USERNAME = "trader-1";
    private static final String OTHER_USERNAME = "trader-2";

    @Mock private BrokerClient broker;
    @Mock private BrokerService brokerService;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderSubmissionAttemptRepository orderSubmissionAttemptRepository;
    @Mock private UserRepository userRepository;
    @Mock private BrokerAccountService brokerAccountService;
    @Mock private RedisTemplate<String, String> redisTemplate;
    @Mock private ValueOperations<String, String> redisValueOperations;
    @Mock private RiskService riskService;
    @Mock private MarketDataService marketDataService;
    @Mock private BrokerAccountBalanceSyncService balanceSyncService;

    private TradeExecutionService tradeExecutionService;
    private User owner;

    @BeforeEach
    void setUp() {
        owner = new User();
        owner.setId(1L);
        owner.setUsername(OWNER_USERNAME);
        owner.setRole(Role.ROLE_TRADER);
        owner.setEnabled(true);

        when(broker.getBrokerName()).thenReturn("TEST");
        lenient().when(broker.supportsOrderAction(any(), any())).thenReturn(true);
        lenient().when(broker.getOrders(anyString())).thenReturn(List.of());
        lenient().when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TEST", "ACTIVE"));
        lenient().when(redisTemplate.opsForValue()).thenReturn(redisValueOperations);
        lenient().when(redisValueOperations.setIfAbsent(
                anyString(), anyString(), any(Duration.class))).thenReturn(true);
        lenient().when(redisValueOperations.get(anyString())).thenReturn(null);
        tradeExecutionService = new TradeExecutionService(
                List.of(broker), brokerAccountService, brokerService, orderRepository,
                orderSubmissionAttemptRepository, userRepository,
                redisTemplate, marketDataService, riskService, balanceSyncService);
    }

    @Test
    void userWithoutBackendAccountBindingCannotCallBroker() {
        when(userRepository.findByUserId(OTHER_USERNAME)).thenReturn(Optional.of(otherUser()));
        when(brokerAccountService.getCurrentAccountForUser(2L))
                .thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        assertThatThrownBy(() -> tradeExecutionService.getOrderStatus(
                OTHER_USERNAME, ACCOUNT_DB_ID, "external-order-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        verify(broker, never()).getOrderStatus(any(), any());
    }

    @Test
    void orderValidityWindowUsesTheUsersAuthorizedBoundAccount() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(broker.getOrderValidityWindow(ACCOUNT_NO)).thenReturn(OrderValidityWindow.REGULAR);

        assertThat(tradeExecutionService.getOrderValidityWindow(
                OWNER_USERNAME, ACCOUNT_DB_ID))
                .isEqualTo(OrderValidityWindow.REGULAR);

        verify(broker).getOrderValidityWindow(ACCOUNT_NO);
    }

    @Test
    void tastytradeDisplayMarketWindowComesFromThePersistedSnapshotService() {
        BrokerClient tastytrade = mock(BrokerClient.class);
        when(tastytrade.getBrokerName()).thenReturn("TASTYTRADE");
        tradeExecutionService = new TradeExecutionService(
                List.of(tastytrade), brokerAccountService, brokerService, orderRepository,
                orderSubmissionAttemptRepository, userRepository,
                redisTemplate, marketDataService, riskService, balanceSyncService);
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(
                        ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE"));
        when(balanceSyncService.getCurrentMarketWindow(
                owner.getId(), ACCOUNT_DB_ID, ACCOUNT_NO, "TASTYTRADE", "MOCK"))
                .thenReturn(OrderValidityWindow.REGULAR);

        assertThat(tradeExecutionService.getOrderValidityWindow(
                OWNER_USERNAME, ACCOUNT_DB_ID))
                .isEqualTo(OrderValidityWindow.REGULAR);

        verify(balanceSyncService).getCurrentMarketWindow(
                owner.getId(), ACCOUNT_DB_ID, ACCOUNT_NO, "TASTYTRADE", "MOCK");
        verify(broker, never()).getOrderValidityWindow(anyString());
    }

    @Test
    void userWithoutBackendAccountBindingCannotReadOrderValidityWindow() {
        when(userRepository.findByUserId(OTHER_USERNAME)).thenReturn(Optional.of(otherUser()));
        when(brokerAccountService.getCurrentAccountForUser(2L))
                .thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        assertThatThrownBy(() -> tradeExecutionService.getOrderValidityWindow(
                OTHER_USERNAME, ACCOUNT_DB_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        verify(broker, never()).getOrderValidityWindow(anyString());
    }

    @Test
    void getOrderStatusRoutesThroughTheUsersLinkedBrokerAccount() {
        BrokerOrder expected = BrokerOrder.builder()
                .externalOrderId("external-order-1")
                .status("PENDING")
                .build();
        Order localOrder = order("external-order-1", OrderStatus.UNKNOWN);
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(localOrder));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1")).thenReturn(expected);

        BrokerOrder actual = tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1");

        assertThat(actual).isSameAs(expected);
        assertThat(localOrder.getStatus()).isEqualTo(OrderStatus.PENDING);
        verify(orderRepository).save(any(Order.class));
    }

    @Test
    void statusRefreshDoesNotOverwriteAnOrderWhileMutationLockIsHeld() {
        BrokerOrder current = brokerOrder("external-order-1", "PENDING");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(order("external-order-1", OrderStatus.UNKNOWN)));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1")).thenReturn(current);
        when(redisValueOperations.get(anyString())).thenReturn("mutation-token");

        assertThat(tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1")).isSameAs(current);

        verify(orderRepository, never()).save(any());
    }

    @Test
    void livePositionsAreReadFromTheBackOfficeBoundBrokerAccount() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        BrokerPosition longPosition = BrokerPosition.builder()
                .symbol("AAPL")
                .quantity(java.math.BigDecimal.TEN)
                .averageCost(new java.math.BigDecimal("100"))
                .unrealizedPnl(new java.math.BigDecimal("50"))
                .build();
        BrokerPosition shortPosition = BrokerPosition.builder()
                .symbol("TSLA")
                .quantity(new java.math.BigDecimal("-2"))
                .averageCost(new java.math.BigDecimal("200"))
                .unrealizedPnl(new java.math.BigDecimal("20"))
                .build();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(BrokerPortfolio.builder()
                .positions(List.of(shortPosition, longPosition))
                .build());

        var positions = tradeExecutionService.getLivePositions(
                OWNER_USERNAME, String.valueOf(ACCOUNT_DB_ID), null);

        assertThat(positions).extracting("symbol").containsExactly("AAPL", "TSLA");
        assertThat(positions.get(1).getQuantity()).isEqualByComparingTo(new java.math.BigDecimal("-2"));
        verify(broker).getPortfolio(ACCOUNT_NO);
    }

    @Test
    void livePositionsRejectAnAccountOutsideTheBackOfficeBindingBeforeBrokerCall() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));

        assertAccessDenied(() -> tradeExecutionService.getLivePositions(
                OWNER_USERNAME, "unbound-account", null));

        verify(broker, never()).getPortfolio(anyString());
    }

    @Test
    void livePositionsPropagateBrokerFailuresWithoutReturningStoredData() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        BrokerApiException failure = new BrokerApiException("TEST", 503, "broker unavailable");
        when(broker.getPortfolio(ACCOUNT_NO)).thenThrow(failure);

        assertThatThrownBy(() -> tradeExecutionService.getLivePositions(
                OWNER_USERNAME, null, null))
                .isSameAs(failure);

        verify(broker).getPortfolio(ACCOUNT_NO);
    }

    @Test
    void closeAllPreviewBuildsMarketCloseOrdersForLongAndShortPositions() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("TSLA").quantity(new java.math.BigDecimal("-2")).build(),
                BrokerPosition.builder().symbol("AAPL").quantity(new java.math.BigDecimal("10")).build()));
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(true, "ok", null, null, List.of(), null));

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");

        assertThat(preview.orders()).extracting("symbol").containsExactly("AAPL", "TSLA");
        assertThat(preview.orders()).extracting("side").containsExactly(OrderSide.SELL, OrderSide.BUY);
        assertThat(preview.orders()).extracting("quantity").containsExactly(10, 2);
        assertThat(preview.orders()).allSatisfy(order -> {
            assertThat(order.positionEffect()).isEqualTo(PositionEffect.CLOSE);
            assertThat(order.orderType()).isEqualTo(OrderRequest.OrderType.MARKET);
            assertThat(order.timeInForce()).isEqualTo("DAY");
        });
        assertThat(preview.snapshotFingerprint()).hasSize(64);
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllPreviewUsesAnyBrokerAdapterThatSupportsCloseActions() {
        useBrokerAccount("SCHWAB");
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                "SCHWAB",
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build()));
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(true, "ok", null, null, List.of(), null));

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");

        assertThat(preview.orders()).extracting("symbol").containsExactly("AAPL");
        assertThat(preview.orders()).extracting("side").containsExactly(OrderSide.SELL);
        verify(broker).previewOrder(eq(ACCOUNT_NO), any());
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllExecutionRejectsAChangedPositionSnapshotBeforeSubmitting() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(
                portfolio(BrokerPosition.builder()
                        .symbol("AAPL").quantity(java.math.BigDecimal.TEN).build()),
                portfolio(BrokerPosition.builder()
                        .symbol("AAPL").quantity(new java.math.BigDecimal("9")).build()));
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(true, "ok", null, null, List.of(), null));
        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");

        assertThatThrownBy(() -> tradeExecutionService.executeCloseAllPositions(
                OWNER_USERNAME,
                ACCOUNT_DB_ID,
                preview.clientOperationId(),
                preview.snapshotFingerprint()))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_RESULT_UNCONFIRMED);

        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllExecutionRejectsAChangedAccountBinding() {
        useTastytradeAccount();
        BrokerPortfolio firstAccountPortfolio = portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build());
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(firstAccountPortfolio);
        when(broker.getPortfolio(SECOND_ACCOUNT_NO)).thenReturn(BrokerPortfolio.builder()
                .accountId(SECOND_ACCOUNT_NO)
                .brokerName("TASTYTRADE")
                .positions(List.of(BrokerPosition.builder()
                        .symbol("AAPL").quantity(java.math.BigDecimal.TEN).build()))
                .build());
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(true, "ok", null, null, List.of(), null));
        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(
                        SECOND_ACCOUNT_DB_ID, SECOND_ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE"));

        assertThatThrownBy(() -> tradeExecutionService.executeCloseAllPositions(
                OWNER_USERNAME,
                SECOND_ACCOUNT_DB_ID,
                preview.clientOperationId(),
                preview.snapshotFingerprint()))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_RESULT_UNCONFIRMED);

        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllIgnoresUnknownOrdersForDifferentSymbolsAndStopsAfterUnknownOutcome() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL").quantity(java.math.BigDecimal.TEN).build(),
                BrokerPosition.builder().symbol("TSLA").quantity(new java.math.BigDecimal("-2")).build(),
                BrokerPosition.builder().symbol("MSFT").quantity(java.math.BigDecimal.ONE).build()));
        Order unrelatedUnknownOrder = order("old-unknown-order", OrderStatus.UNKNOWN);
        unrelatedUnknownOrder.setSymbol("NVDA");
        List<Order> existingUnknownOrders = List.of(unrelatedUnknownOrder);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                eq(owner.getId()),
                eq(ACCOUNT_NO),
                eq("TASTYTRADE"),
                anyList()))
                .thenAnswer(invocation -> {
                    List<OrderStatus> requestedStatuses = invocation.getArgument(3);
                    return existingUnknownOrders.stream()
                            .filter(existingOrder -> requestedStatuses.contains(existingOrder.getStatus()))
                            .toList();
                });
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(true, "ok", null, null, List.of(), null));
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(PlaceOrderResult.builder()
                        .success(true).externalOrderId("external-order-1").build())
                .thenThrow(new BrokerApiException("TASTYTRADE", 504, "outcome unknown"));

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");
        var result = tradeExecutionService.executeCloseAllPositions(
                OWNER_USERNAME,
                ACCOUNT_DB_ID,
                preview.clientOperationId(),
                preview.snapshotFingerprint());

        assertThat(result.allAccepted()).isFalse();
        assertThat(result.results()).extracting("status")
                .containsExactly("ACCEPTED", "UNKNOWN", "NOT_SUBMITTED");
        assertThat(result.results().get(0).externalOrderId()).isEqualTo("external-order-1");
        verify(broker, times(2)).placeOrder(eq(ACCOUNT_NO), any());
        verify(orderRepository, times(2))
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        owner.getId(),
                        ACCOUNT_NO,
                        "TASTYTRADE",
                        List.of(
                                OrderStatus.PENDING,
                                OrderStatus.PARTIALLY_FILLED,
                                OrderStatus.UNKNOWN));
    }

    @Test
    void closeAllStopsIfAccountBindingChangesDuringSubmission() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL").quantity(java.math.BigDecimal.TEN).build(),
                BrokerPosition.builder().symbol("TSLA").quantity(java.math.BigDecimal.ONE).build()));
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(true, "ok", null, null, List.of(), null));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenAnswer(invocation -> {
            when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                    .thenReturn(account(
                            SECOND_ACCOUNT_DB_ID,
                            SECOND_ACCOUNT_NO,
                            owner.getId(),
                            "TASTYTRADE",
                            "ACTIVE"));
            return PlaceOrderResult.builder()
                    .success(true).externalOrderId("external-order-1").build();
        });

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");
        var result = tradeExecutionService.executeCloseAllPositions(
                OWNER_USERNAME,
                ACCOUNT_DB_ID,
                preview.clientOperationId(),
                preview.snapshotFingerprint());

        assertThat(result.allAccepted()).isFalse();
        assertThat(result.results()).extracting("status")
                .containsExactly("ACCEPTED", "REJECTED");
        verify(broker, times(1)).placeOrder(eq(ACCOUNT_NO), any());
    }

    @Test
    void closeAllRejectsFractionalPositionQuantities() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(new java.math.BigDecimal("1.5")).build()));

        assertThatThrownBy(() -> tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllPreviewIgnoresAnUnconfirmedOrderForAnUnrelatedSymbol() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build()));
        Order unrelatedUnknownOrder = order("unrelated-unknown-order", OrderStatus.UNKNOWN);
        unrelatedUnknownOrder.setSymbol("MSFT");
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(true, "ok", null, null, List.of(), null));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(),
                ACCOUNT_NO,
                "TASTYTRADE",
                List.of(
                        OrderStatus.PENDING,
                        OrderStatus.PARTIALLY_FILLED,
                        OrderStatus.UNKNOWN)))
                .thenReturn(List.of(unrelatedUnknownOrder));

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");

        assertThat(preview.orders()).extracting("symbol").containsExactly("AAPL");
        verify(orderRepository).findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(),
                ACCOUNT_NO,
                "TASTYTRADE",
                List.of(
                        OrderStatus.PENDING,
                        OrderStatus.PARTIALLY_FILLED,
                        OrderStatus.UNKNOWN));
        verify(broker).previewOrder(eq(ACCOUNT_NO), any());
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllPreviewReturnsEmptyPlanWhenThereAreNoPositionsAndOnlyUnconfirmedOrders() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio());

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");

        assertThat(preview.orders()).isEmpty();
        verify(broker, never()).previewOrder(anyString(), any());
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllPreviewListsCancellableOrdersForTheSameSymbol() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build()));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(),
                ACCOUNT_NO,
                "TASTYTRADE",
                List.of(
                        OrderStatus.PENDING,
                        OrderStatus.PARTIALLY_FILLED,
                        OrderStatus.UNKNOWN)))
                .thenReturn(List.of(order("external-order-1", OrderStatus.PENDING)));

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");

        assertThat(preview.orders()).isEmpty();
        assertThat(preview.conflicts()).hasSize(1);
        assertThat(preview.conflicts().getFirst().symbol()).isEqualTo("AAPL");
        assertThat(preview.conflicts().getFirst().cancellable()).isTrue();
        verify(broker, never()).previewOrder(anyString(), any());
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllCancelsSameSymbolOrderOnlyAfterExplicitConfirmedPreviewAndVerifiesTerminalState() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build()));
        Order activeOrder = order("external-order-1", OrderStatus.PENDING);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(),
                ACCOUNT_NO,
                "TASTYTRADE",
                List.of(
                        OrderStatus.PENDING,
                        OrderStatus.PARTIALLY_FILLED,
                        OrderStatus.UNKNOWN)))
                .thenReturn(List.of(activeOrder));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1"))
                .thenReturn(brokerOrder("external-order-1", "PENDING"),
                        brokerOrder("external-order-1", "CANCELLED"));

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");
        var cancellation = tradeExecutionService.cancelCloseAllConflicts(
                OWNER_USERNAME,
                ACCOUNT_DB_ID,
                preview.clientOperationId(),
                preview.snapshotFingerprint(),
                preview.conflictFingerprint());

        assertThat(preview.conflicts()).hasSize(1);
        assertThat(cancellation.allTerminal()).isTrue();
        assertThat(cancellation.results()).extracting("status").containsExactly("CANCELLED");
        verify(broker).cancelOrder(ACCOUNT_NO, "external-order-1");
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllDoesNotRetryWhenCancellationOutcomeIsUnconfirmed() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build()));
        Order activeOrder = order("external-order-1", OrderStatus.PENDING);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(),
                ACCOUNT_NO,
                "TASTYTRADE",
                List.of(
                        OrderStatus.PENDING,
                        OrderStatus.PARTIALLY_FILLED,
                        OrderStatus.UNKNOWN)))
                .thenReturn(List.of(activeOrder));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1"))
                .thenReturn(brokerOrder("external-order-1", "PENDING"),
                        brokerOrder("external-order-1", "PENDING"));

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");
        var cancellation = tradeExecutionService.cancelCloseAllConflicts(
                OWNER_USERNAME,
                ACCOUNT_DB_ID,
                preview.clientOperationId(),
                preview.snapshotFingerprint(),
                preview.conflictFingerprint());

        assertThat(cancellation.allTerminal()).isFalse();
        assertThat(cancellation.results()).extracting("status").containsExactly("UNKNOWN");
        assertThat(activeOrder.getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        verify(broker, times(1)).cancelOrder(ACCOUNT_NO, "external-order-1");
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllDoesNotCancelBrokerOrderWithoutScopedLocalRecord() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build()));
        when(broker.getOrders(ACCOUNT_NO))
                .thenReturn(List.of(brokerOrder("broker-native-order", "PENDING")));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(),
                ACCOUNT_NO,
                "TASTYTRADE",
                List.of(
                        OrderStatus.PENDING,
                        OrderStatus.PARTIALLY_FILLED,
                        OrderStatus.UNKNOWN)))
                .thenReturn(List.of());

        var preview = tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00");
        var cancellation = tradeExecutionService.cancelCloseAllConflicts(
                OWNER_USERNAME,
                ACCOUNT_DB_ID,
                preview.clientOperationId(),
                preview.snapshotFingerprint(),
                preview.conflictFingerprint());

        assertThat(preview.conflicts()).hasSize(1);
        assertThat(preview.conflicts().getFirst().cancellable()).isFalse();
        assertThat(cancellation.allTerminal()).isFalse();
        assertThat(cancellation.results()).extracting("status").containsExactly("NOT_SUBMITTED");
        verify(broker, never()).cancelOrder(anyString(), anyString());
    }

    @Test
    void closeAllPreviewRejectsPortfolioForAnotherAccount() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(BrokerPortfolio.builder()
                .accountId(SECOND_ACCOUNT_NO)
                .brokerName("TASTYTRADE")
                .positions(List.of(BrokerPosition.builder()
                        .symbol("AAPL").quantity(java.math.BigDecimal.TEN).build()))
                .build());

        assertThatThrownBy(() -> tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00"))
                .isInstanceOf(BrokerApiException.class);

        verify(broker, never()).previewOrder(anyString(), any());
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void closeAllPreviewRequiresBrokerPreviewToAcceptEveryOrder() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build()));
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(false, "rejected", null, null, List.of(), "rejected"));

        assertThatThrownBy(() -> tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void liveOrdersMapUnknownBrokerStatusesWithoutFallingBackToStoredOrders() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        BrokerOrder brokerOrder = BrokerOrder.builder()
                .externalOrderId("external-order-1")
                .symbol("AAPL")
                .side("BUY")
                .quantity(java.math.BigDecimal.ONE)
                .status("broker_new_status")
                .build();
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of(brokerOrder));

        var orders = tradeExecutionService.getLiveOrders(OWNER_USERNAME);

        assertThat(orders).hasSize(1);
        assertThat(orders.get(0).getId()).isNull();
        assertThat(orders.get(0).getOrderSource()).isEqualTo(OrderSource.BROKER);
        assertThat(orders.get(0).getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        assertThat(orders.get(0).getExternalOrderId()).isEqualTo("external-order-1");
        verify(broker).getOrders(ACCOUNT_NO);
        verify(orderRepository, never()).findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                any(), any(), any(), any());
    }

    @Test
    void liveOrdersExposeTheScopedLocalIdForPersistedOrders() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        BrokerOrder brokerOrder = BrokerOrder.builder()
                .externalOrderId("external-order-1")
                .symbol("AAPL")
                .side("BUY")
                .quantity(java.math.BigDecimal.ONE)
                .orderType("LIMIT")
                .price(new java.math.BigDecimal("10.00"))
                .status("PENDING")
                .build();
        Order localOrder = order("external-order-1", OrderStatus.PENDING);
        localOrder.setId(73L);
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of(brokerOrder));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderIdIn(
                owner.getId(), ACCOUNT_NO, "TEST", List.of("external-order-1")))
                .thenReturn(List.of(localOrder));

        var orders = tradeExecutionService.getLiveOrders(OWNER_USERNAME);

        assertThat(orders).singleElement()
                .satisfies(response -> {
                    assertThat(response.getId()).isEqualTo(73L);
                    assertThat(response.getOrderSource()).isEqualTo(OrderSource.FLASH_TRADE);
                });
    }

    @Test
    void liveMarketOrderUsesAverageFillPriceInsteadOfZeroOrderPrice() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        BrokerOrder brokerOrder = BrokerOrder.builder()
                .externalOrderId("external-market-order")
                .symbol("AAPL")
                .side("BUY")
                .quantity(java.math.BigDecimal.ONE)
                .filledQuantity(java.math.BigDecimal.ONE)
                .orderType("MARKET")
                .price(java.math.BigDecimal.ZERO)
                .averageFillPrice(new java.math.BigDecimal("10.25"))
                .status("FILLED")
                .build();
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of(brokerOrder));

        var orders = tradeExecutionService.getLiveOrders(OWNER_USERNAME);

        assertThat(orders).singleElement()
                .satisfies(response -> assertThat(response.getPrice())
                        .isEqualByComparingTo("10.25"));
    }

    @Test
    void liveOrdersPropagateBrokerFailuresInsteadOfReturningLocalData() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        BrokerApiException failure = new BrokerApiException("TEST", 503, "broker unavailable");
        when(broker.getOrders(ACCOUNT_NO)).thenThrow(failure);

        assertThatThrownBy(() -> tradeExecutionService.getLiveOrders(OWNER_USERNAME))
                .isSameAs(failure);

        verify(orderRepository, never())
                .findByUserIdAndAccountIdAndBrokerNameAndExternalOrderIdIn(
                        any(), any(), any(), any());
    }

    @Test
    void linkedAccountBrokerCodeSelectsItsOwnBrokerClient() {
        BrokerClient linkedBroker = mock(BrokerClient.class);
        when(linkedBroker.getBrokerName()).thenReturn("LINKED");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "LINKED", "ACTIVE"));
        BrokerOrder expected = BrokerOrder.builder()
                .externalOrderId("external-order-1")
                .status("PENDING")
                .build();
        when(linkedBroker.getOrderStatus(ACCOUNT_NO, "external-order-1")).thenReturn(expected);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "LINKED", "external-order-1"))
                .thenReturn(Optional.of(order("external-order-1", OrderStatus.UNKNOWN)));
        tradeExecutionService = new TradeExecutionService(
                List.of(broker, linkedBroker), brokerAccountService, brokerService,
                orderRepository, orderSubmissionAttemptRepository, userRepository,
                redisTemplate, null, riskService, balanceSyncService);

        BrokerOrder actual = tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1");

        assertThat(actual).isSameAs(expected);
        verify(linkedBroker).getOrderStatus(ACCOUNT_NO, "external-order-1");
        verify(broker, never()).getOrderStatus(any(), any());
    }

    @Test
    void operationsWithoutAccountIdUseTheBackOfficeBoundCurrentAccount() {
        BrokerOrder expected = BrokerOrder.builder()
                .externalOrderId("external-order-1")
                .status("PENDING")
                .build();
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(order("external-order-1", OrderStatus.UNKNOWN)));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1")).thenReturn(expected);

        BrokerOrder actual = tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, null, "external-order-1");

        assertThat(actual).isSameAs(expected);
        verify(brokerAccountService).getCurrentAccountForUser(owner.getId());
    }

    @Test
    void explicitlyRequestedAccountMustMatchTheBackOfficeBinding() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));

        assertAccessDenied(() -> tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, SECOND_ACCOUNT_DB_ID, "external-order-1"));

        verify(broker, never()).getOrderStatus(any(), any());
    }

    @Test
    void balanceSnapshotUsesOnlyTheUsersBoundTastytradeAccount() {
        BrokerClient tastytrade = mock(BrokerClient.class);
        when(tastytrade.getBrokerName()).thenReturn("TASTYTRADE");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE"));
        var date = LocalDate.of(2026, 1, 2);
        var expected = List.of(new BrokerBalanceSnapshot(
                ACCOUNT_NO, "TASTYTRADE", date, "EOD", "USD",
                null, java.math.BigDecimal.TEN, null, null, null, null));
        when(tastytrade.getBalanceSnapshots(ACCOUNT_NO, date, BalanceSnapshotTimeOfDay.EOD))
                .thenReturn(expected);
        tradeExecutionService = new TradeExecutionService(
                List.of(tastytrade), brokerAccountService, brokerService, orderRepository,
                orderSubmissionAttemptRepository, userRepository,
                redisTemplate, null, riskService, balanceSyncService);

        var actual = tradeExecutionService.getBalanceSnapshots(
                OWNER_USERNAME, null, date, BalanceSnapshotTimeOfDay.EOD);

        assertThat(actual).isSameAs(expected);
        verify(tastytrade).getBalanceSnapshots(ACCOUNT_NO, date, BalanceSnapshotTimeOfDay.EOD);
    }

    @Test
    void accountSummaryReadsTheSnapshotForTheAuthorizedTastytradeAccount() {
        BrokerClient tastytrade = mock(BrokerClient.class);
        when(tastytrade.getBrokerName()).thenReturn("TASTYTRADE");
        BrokerAccountDto boundAccount =
                account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE");
        boundAccount.setApiEnvironment("SANDBOX");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(boundAccount);
        BrokerAccountSummary expected = new BrokerAccountSummary(
                ACCOUNT_NO, "TASTYTRADE", java.math.BigDecimal.TEN,
                java.math.BigDecimal.ONE, java.math.BigDecimal.TEN);
        when(balanceSyncService.getCurrentSummary(
                owner.getId(), ACCOUNT_DB_ID, ACCOUNT_NO, "TASTYTRADE", "SANDBOX"))
                .thenReturn(expected);
        tradeExecutionService = new TradeExecutionService(
                List.of(tastytrade), brokerAccountService, brokerService, orderRepository,
                orderSubmissionAttemptRepository, userRepository,
                redisTemplate, null, riskService, balanceSyncService);

        assertThat(tradeExecutionService.getAccountSummary(OWNER_USERNAME, ACCOUNT_DB_ID))
                .isSameAs(expected);

        verify(balanceSyncService).getCurrentSummary(
                owner.getId(), ACCOUNT_DB_ID, ACCOUNT_NO, "TASTYTRADE", "SANDBOX");
        verify(tastytrade, never()).getAccountSummary(ACCOUNT_NO);
    }

    @Test
    void accountSummaryRejectsAnAccountOutsideTheUsersBinding() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));

        assertAccessDenied(() -> tradeExecutionService.getAccountSummary(
                OWNER_USERNAME, SECOND_ACCOUNT_DB_ID));

        verifyNoInteractions(balanceSyncService);
        verify(broker, never()).getAccountSummary(anyString());
    }

    @Test
    void balanceSnapshotRejectsAnAccountOutsideTheUsersBinding() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));

        assertAccessDenied(() -> tradeExecutionService.getBalanceSnapshots(
                OWNER_USERNAME,
                SECOND_ACCOUNT_DB_ID,
                LocalDate.of(2026, 1, 2),
                BalanceSnapshotTimeOfDay.EOD));

        verify(broker, never()).getBalanceSnapshots(any(), any(), any());
    }

    @Test
    void suspendedAccountCannotBeUsedForTrading() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TEST", "SUSPENDED"));

        assertThatThrownBy(() -> tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);

        verify(broker, never()).getOrderStatus(any(), any());
    }

    @Test
    void cancelOrderAllowsAccountOwner() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(order("external-order-1", OrderStatus.PENDING)));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1"))
                .thenReturn(brokerOrder("external-order-1", "PENDING"));

        tradeExecutionService.cancelOrder(OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1");

        verify(broker).cancelOrder(ACCOUNT_NO, "external-order-1");
        verify(brokerService).evictAccountCache("TEST", ACCOUNT_NO);
        verify(orderRepository, atLeastOnce()).save(argThat(order ->
                order.getStatus() == OrderStatus.UNKNOWN));
    }

    @Test
    void cancelOrderRejectsAnOrderMissingFromTheUsersLocalSnapshot() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> tradeExecutionService.cancelOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        verify(broker, never()).getOrderStatus(any(), any());
        verify(broker, never()).cancelOrder(any(), any());
    }

    @Test
    void cancelOrderRejectsAnAlreadyFilledBrokerOrder() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        Order localOrder = order("external-order-1", OrderStatus.PENDING);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(localOrder));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1"))
                .thenReturn(brokerOrder("external-order-1", "FILLED"));

        assertThatThrownBy(() -> tradeExecutionService.cancelOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);

        assertThat(localOrder.getStatus()).isEqualTo(OrderStatus.FILLED);
        verify(broker, never()).cancelOrder(any(), any());
    }

    @Test
    void cancelOrderFailsClosedWhenMutationLockCannotBeAcquired() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(redisValueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(false);

        assertThatThrownBy(() -> tradeExecutionService.cancelOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_RESULT_UNCONFIRMED);

        verify(orderRepository, never()).findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                any(), any(), any(), any());
        verify(broker, never()).cancelOrder(any(), any());
    }

    @Test
    void placeOrderAllowsAccountOwner() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);
        request.setClientOrderId(null);
        java.time.LocalDateTime filledAt = java.time.LocalDateTime.now();
        PlaceOrderResult result = PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("external-order-1")
                .orderStatus(OrderStatus.FILLED)
                .filledQuantity(java.math.BigDecimal.ONE)
                .averageFillPrice(new java.math.BigDecimal("123.45"))
                .filledAt(filledAt)
                .build();
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenReturn(result);

        PlaceOrderResult actual = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(actual).isSameAs(result);
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getAccountId()).isEqualTo(ACCOUNT_NO);
        assertThat(savedOrder.getValue().getBrokerAccountId()).isEqualTo(ACCOUNT_DB_ID);
        assertThat(savedOrder.getValue().getPositionEffect()).isEqualTo(PositionEffect.OPEN);
        assertThat(savedOrder.getValue().getStatus()).isEqualTo(OrderStatus.FILLED);
        assertThat(savedOrder.getValue().getFilledQuantity()).isEqualByComparingTo("1");
        assertThat(savedOrder.getValue().getAveragePrice()).isEqualByComparingTo("123.45");
        assertThat(savedOrder.getValue().getFilledAt()).isEqualTo(filledAt);
        verify(brokerService).evictAccountCache("TEST", ACCOUNT_NO);
    }

    @Test
    void persistsProviderServerErrorDetailsAsAnUnknownSubmissionAttempt() {
        OrderRequest request = orderRequest("submission-500");
        BrokerResponseDetails details = new BrokerResponseDetails(
                500,
                "internal_server_error",
                "provider error summary",
                List.of("code=server_error, message=temporary failure"),
                List.of(),
                "provider-request-500",
                "provider-support-500");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenThrow(new BrokerResponseException(
                ErrorCode.BROKER_UNAVAILABLE,
                "TEST",
                500,
                "broker unavailable",
                details));

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isOutcomeUnknown()).isTrue();
        ArgumentCaptor<OrderSubmissionAttempt> attempt =
                ArgumentCaptor.forClass(OrderSubmissionAttempt.class);
        verify(orderSubmissionAttemptRepository, times(2)).saveAndFlush(attempt.capture());
        OrderSubmissionAttempt savedAttempt = attempt.getValue();
        assertThat(savedAttempt.getOutcome()).isEqualTo(OrderSubmissionAttemptOutcome.UNKNOWN);
        assertThat(savedAttempt.getHttpStatus()).isEqualTo(500);
        assertThat(savedAttempt.getProviderCode()).isEqualTo("internal_server_error");
        assertThat(savedAttempt.getProviderRequestId()).isEqualTo("provider-request-500");
        assertThat(savedAttempt.getProviderSupportIdentifier()).isEqualTo("provider-support-500");
        assertThat(savedAttempt.getProviderErrors()).contains("temporary failure");

        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getStatus()).isEqualTo(OrderStatus.UNKNOWN);
    }

    @Test
    void persistsStructuredDetailsFromSuccessfulBrokerResponse() {
        OrderRequest request = orderRequest("submission-success");
        BrokerResponseDetails details = new BrokerResponseDetails(
                201, "unavailable", null, List.of(), List.of(),
                "provider-request-success", "unavailable");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenReturn(PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("broker-order-1")
                .orderStatus(OrderStatus.PENDING)
                .responseDetails(details)
                .build());

        tradeExecutionService.placeOrder(OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<OrderSubmissionAttempt> attempt =
                ArgumentCaptor.forClass(OrderSubmissionAttempt.class);
        verify(orderSubmissionAttemptRepository, times(2)).saveAndFlush(attempt.capture());
        assertThat(attempt.getValue().getOutcome()).isEqualTo(OrderSubmissionAttemptOutcome.ACCEPTED);
        assertThat(attempt.getValue().getHttpStatus()).isEqualTo(201);
        assertThat(attempt.getValue().getProviderRequestId()).isEqualTo("provider-request-success");
        assertThat(attempt.getValue().getExternalOrderId()).isEqualTo("broker-order-1");
    }

    @Test
    void persistsPreflightRejectionDetailsAsNotSubmitted() {
        OrderRequest request = orderRequest("submission-preflight-rejected");
        BrokerResponseDetails details = new BrokerResponseDetails(
                422, "preflight_check_failure", "preflight failed",
                List.of("code=invalid_price, message=invalid limit price"), List.of(),
                "provider-request-422", "unavailable");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenReturn(PlaceOrderResult.builder()
                .success(false)
                .orderStatus(OrderStatus.REJECTED)
                .orderNotSubmitted(true)
                .message("订单预检失败，订单未提交")
                .responseDetails(details)
                .build());

        tradeExecutionService.placeOrder(OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<OrderSubmissionAttempt> attempt =
                ArgumentCaptor.forClass(OrderSubmissionAttempt.class);
        verify(orderSubmissionAttemptRepository, times(2)).saveAndFlush(attempt.capture());
        assertThat(attempt.getValue().getOutcome()).isEqualTo(OrderSubmissionAttemptOutcome.NOT_SUBMITTED);
        assertThat(attempt.getValue().getHttpStatus()).isEqualTo(422);
        assertThat(attempt.getValue().getProviderErrors()).contains("invalid_price");
    }

    @Test
    void automaticTimeInForceIsResolvedBeforePersistingAndSending() {
        OrderRequest request = orderRequest(null);
        request.setTimeInForce("AUTO");
        when(broker.resolveAutomaticTimeInForce(ACCOUNT_NO, request)).thenReturn("DAY");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenReturn(PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("external-order-auto-tif")
                .build());

        tradeExecutionService.placeOrder(OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(request.getTimeInForce()).isEqualTo("DAY");
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getTimeInForce()).isEqualTo("DAY");
        verify(broker).resolveAutomaticTimeInForce(ACCOUNT_NO, request);
        verify(broker).placeOrder(ACCOUNT_NO, request);
    }

    @Test
    void persistsDefinitiveRejectedOrderWithoutClientOrderId() {
        OrderRequest request = orderRequest(null);
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenReturn(PlaceOrderResult.builder()
                .success(false)
                .externalOrderId("rejected-order-1")
                .orderStatus(OrderStatus.REJECTED)
                .message("mock rejection")
                .build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isSuccess()).isFalse();
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(savedOrder.getValue().getExternalOrderId()).isEqualTo("rejected-order-1");
    }

    @Test
    void newOrderCanBeSubmittedWhileAnotherOrderForTheSameSymbolIsActive() {
        OrderRequest request = automaticOrderRequest(OrderSide.BUY, 10, "new-aib-operation");
        request.setSymbol("AIB");
        Order activeLocalOrder = new Order();
        activeLocalOrder.setSymbol("AIB");
        activeLocalOrder.setStatus(OrderStatus.PENDING);
        BrokerOrder activeBrokerOrder = BrokerOrder.builder()
                .externalOrderId("existing-aib-order")
                .symbol("AIB")
                .status("PENDING")
                .build();
        lenient().when(orderRepository
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        owner.getId(), ACCOUNT_NO, "TEST",
                        List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of(activeLocalOrder));
        lenient().when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of(activeBrokerOrder));
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio("TEST"));
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true).externalOrderId("new-aib-order").build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isSuccess()).isTrue();
        verify(broker).placeOrder(eq(ACCOUNT_NO), argThat(submitted ->
                "AIB".equals(submitted.getSymbol())
                        && "new-aib-operation".equals(submitted.getClientOrderId())));
    }

    @Test
    void automaticPositionEffectClosesLongPositionWhenQuantityFits() {
        OrderRequest request = automaticOrderRequest(OrderSide.SELL, 50, "auto-close-long");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                "TEST", BrokerPosition.builder().symbol("AAPL").quantity(new java.math.BigDecimal("100")).build()));
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true).externalOrderId("close-order-1").build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<OrderRequest> sentRequest = ArgumentCaptor.forClass(OrderRequest.class);
        verify(broker).placeOrder(eq(ACCOUNT_NO), sentRequest.capture());
        assertThat(sentRequest.getValue().getPositionEffect()).isEqualTo(PositionEffect.CLOSE);
        assertThat(sentRequest.getValue().getQuantity()).isEqualTo(50);
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void automaticPositionEffectSplitsAcrossLongPositionInCloseThenOpenOrder() {
        OrderRequest request = automaticOrderRequest(OrderSide.SELL, 150, "auto-split-long");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                "TEST", BrokerPosition.builder().symbol("AAPL").quantity(new java.math.BigDecimal("100")).build()));
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(
                PlaceOrderResult.builder().success(true).externalOrderId("close-order-1").build(),
                PlaceOrderResult.builder().success(true).externalOrderId("open-order-1").build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<OrderRequest> sentRequests = ArgumentCaptor.forClass(OrderRequest.class);
        verify(broker, times(2)).placeOrder(eq(ACCOUNT_NO), sentRequests.capture());
        assertThat(sentRequests.getAllValues())
                .extracting(OrderRequest::getPositionEffect)
                .containsExactly(PositionEffect.CLOSE, PositionEffect.OPEN);
        assertThat(sentRequests.getAllValues())
                .extracting(OrderRequest::getQuantity)
                .containsExactly(100, 50);
        assertThat(sentRequests.getAllValues().get(0).getClientOrderId())
                .isEqualTo("auto-split-long:CLOSE");
        assertThat(sentRequests.getAllValues().get(1).getClientOrderId())
                .isEqualTo("auto-split-long:OPEN");
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getExternalOrderId()).isEqualTo("open-order-1");
    }

    @Test
    void automaticPositionEffectSplitsAcrossShortPositionInCloseThenOpenOrder() {
        OrderRequest request = automaticOrderRequest(OrderSide.BUY, 100, "auto-split-short");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                "TEST", BrokerPosition.builder().symbol("AAPL").quantity(new java.math.BigDecimal("-80")).build()));
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(
                PlaceOrderResult.builder().success(true).externalOrderId("cover-order-1").build(),
                PlaceOrderResult.builder().success(true).externalOrderId("long-order-1").build());

        tradeExecutionService.placeOrder(OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<OrderRequest> sentRequests = ArgumentCaptor.forClass(OrderRequest.class);
        verify(broker, times(2)).placeOrder(eq(ACCOUNT_NO), sentRequests.capture());
        assertThat(sentRequests.getAllValues())
                .extracting(OrderRequest::getPositionEffect)
                .containsExactly(PositionEffect.CLOSE, PositionEffect.OPEN);
        assertThat(sentRequests.getAllValues())
                .extracting(OrderRequest::getQuantity)
                .containsExactly(80, 20);
        assertThat(sentRequests.getAllValues())
                .extracting(OrderRequest::getSide)
                .containsExactly(OrderSide.BUY, OrderSide.BUY);
    }

    @Test
    void failedAutomaticCloseDoesNotSubmitTheOpeningRemainder() {
        OrderRequest request = automaticOrderRequest(OrderSide.SELL, 150, "auto-split-rejected");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                "TEST", BrokerPosition.builder().symbol("AAPL").quantity(new java.math.BigDecimal("100")).build()));
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(false).message("close rejected").build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).isEqualTo("close rejected");
        verify(broker, times(1)).placeOrder(eq(ACCOUNT_NO), any());
    }

    @Test
    void automaticSplitReportsAcceptedCloseWhenOpeningResultIsUnknown() {
        OrderRequest request = automaticOrderRequest(OrderSide.SELL, 150, "auto-split-open-timeout");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                "TEST", BrokerPosition.builder().symbol("AAPL").quantity(new java.math.BigDecimal("100")).build()));
        when(broker.placeOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(PlaceOrderResult.builder()
                        .success(true).externalOrderId("close-order-timeout").build())
                .thenThrow(new BrokerApiException("TEST", 504, "opening result unknown"));

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.isOutcomeUnknown()).isTrue();
        assertThat(result.getExternalOrderId()).isEqualTo("close-order-timeout");
        assertThat(result.getMessage()).contains("平仓部分已受理", "结果未确认");
        verify(broker, times(2)).placeOrder(eq(ACCOUNT_NO), any());
    }

    @Test
    void automaticSplitRetryVerifiesAcceptedCloseBeforeSubmittingOnlyTheOpeningRemainder() {
        OrderRequest request = automaticOrderRequest(OrderSide.SELL, 150, "auto-split-retry");
        Order closeOrder = order("close-order-retry", OrderStatus.PENDING);
        closeOrder.setClientOrderId("auto-split-retry:CLOSE");
        closeOrder.setSide(OrderSide.SELL);
        closeOrder.setPositionEffect(PositionEffect.CLOSE);
        closeOrder.setQuantity(new java.math.BigDecimal("100"));
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "auto-split-retry"))
                .thenReturn(Optional.empty());
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "auto-split-retry:CLOSE"))
                .thenReturn(Optional.of(closeOrder));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "auto-split-retry:OPEN"))
                .thenReturn(Optional.empty());
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(), ACCOUNT_NO, "TEST",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of(closeOrder));
        BrokerOrder brokerClose = BrokerOrder.builder()
                .externalOrderId("close-order-retry")
                .symbol("AAPL")
                .side("SELL")
                .positionEffect(PositionEffect.CLOSE)
                .quantity(new java.math.BigDecimal("100"))
                .orderType("MARKET")
                .timeInForce("DAY")
                .status("PENDING")
                .build();
        when(broker.getOrderStatus(ACCOUNT_NO, "close-order-retry")).thenReturn(brokerClose);
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of(brokerClose));
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true).externalOrderId("open-order-retry").build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<OrderRequest> sentRequest = ArgumentCaptor.forClass(OrderRequest.class);
        verify(broker).placeOrder(eq(ACCOUNT_NO), sentRequest.capture());
        assertThat(sentRequest.getValue().getPositionEffect()).isEqualTo(PositionEffect.OPEN);
        assertThat(sentRequest.getValue().getQuantity()).isEqualTo(50);
        assertThat(sentRequest.getValue().getClientOrderId()).isEqualTo("auto-split-retry:OPEN");
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void blockedAccountCannotSubmitNewOrder() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(true);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, orderRequest("client-order-risk-blocked")))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_RISK_BLOCKED);

        verify(broker, never()).placeOrder(any(), any());
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getStatus()).isEqualTo(OrderStatus.REJECTED);
    }

    @Test
    void blockedAccountCannotReplaceAnOrder() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(true);

        assertThatThrownBy(() -> tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", orderRequest(null)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_RISK_BLOCKED);

        verify(broker, never()).replaceOrder(any(), any(), any());
    }

    @Test
    void blockedAccountCannotSubmitComplexOrder() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(true);

        assertThatThrownBy(() -> tradeExecutionService.placeComplexOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID,
                new com.tradex.flashtrade.broker.dto.ComplexOrderRequest()))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_RISK_BLOCKED);

        verify(broker, never()).placeComplexOrder(any(), any());
    }

    @Test
    void riskStoreFailurePreventsOrderSubmission() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException(
                        "risk store unavailable"));

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, orderRequest(null)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_NOT_SENT);

        verify(broker, never()).placeOrder(any(), any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void idempotencyStoreFailureRecordsRejectedOrderWithoutCallingBroker() {
        OrderRequest request = orderRequest("client-order-idempotency-unavailable");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(redisValueOperations.setIfAbsent(
                anyString(), eq("SUBMITTING"), any(Duration.class)))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException(
                        "idempotency store unavailable"));

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_NOT_SENT);

        verify(broker, never()).placeOrder(any(), any());
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getClientOrderId())
                .isEqualTo("client-order-idempotency-unavailable");
        assertThat(savedOrder.getValue().getStatus()).isEqualTo(OrderStatus.REJECTED);
    }

    @Test
    void automaticPositionPreflightFailureRecordsRejectedOrder() {
        OrderRequest request = orderRequest("client-order-auto-preflight");
        request.setPositionEffect(null);
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO))
                .thenThrow(new BrokerApiException("TEST", 502, "portfolio unavailable"));

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_NOT_SENT);

        verify(broker, never()).placeOrder(any(), any());
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getClientOrderId())
                .isEqualTo("client-order-auto-preflight");
        assertThat(savedOrder.getValue().getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(savedOrder.getValue().getFilledQuantity())
                .isEqualTo(java.math.BigDecimal.ZERO);
    }

    @Test
    void replacingOrderWithSameBrokerIdUpdatesTheExistingLocalOrder() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        Order existing = order("external-order-1", OrderStatus.PENDING);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(existing));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1"))
                .thenReturn(brokerOrder("external-order-1", "PENDING"));
        PlaceOrderResult accepted = PlaceOrderResult.builder()
                .success(true).externalOrderId("external-order-1").build();
        when(broker.replaceOrder(eq(ACCOUNT_NO), eq("external-order-1"), any()))
                .thenReturn(accepted);
        OrderRequest request = orderRequest(null);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setLimitPrice(new java.math.BigDecimal("440"));

        PlaceOrderResult result = tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", request);

        assertThat(result).isSameAs(accepted);
        assertThat(existing.getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        assertThat(existing.getSymbol()).isEqualTo("AAPL");
        assertThat(existing.getSide()).isEqualTo(OrderSide.BUY);
        assertThat(existing.getPositionEffect()).isEqualTo(PositionEffect.OPEN);
        assertThat(existing.getQuantity()).isEqualByComparingTo("1");
        assertThat(existing.getPrice()).isEqualByComparingTo("440");
        assertThat(existing.getLimitPrice()).isEqualByComparingTo("440");
        verify(orderRepository, times(2)).save(existing);
        verify(brokerService).evictAccountCache("TEST", ACCOUNT_NO);
    }

    @Test
    void replacingPartiallyFilledOrderPreservesItsFillState() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        Order existing = order("external-order-1", OrderStatus.PARTIALLY_FILLED);
        existing.setQuantity(new java.math.BigDecimal("10"));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(existing));
        java.time.LocalDateTime filledAt = java.time.LocalDateTime.now();
        BrokerOrder current = BrokerOrder.builder()
                .externalOrderId("external-order-1")
                .symbol("AAPL")
                .side("BUY")
                .positionEffect(PositionEffect.OPEN)
                .quantity(new java.math.BigDecimal("10"))
                .filledQuantity(new java.math.BigDecimal("4"))
                .orderType("LIMIT")
                .status("PARTIALLY_FILLED")
                .filledAt(filledAt)
                .build();
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1")).thenReturn(current);
        PlaceOrderResult accepted = PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("external-order-1")
                .orderStatus(OrderStatus.PARTIALLY_FILLED)
                .filledQuantity(new java.math.BigDecimal("4"))
                .filledAt(filledAt)
                .build();
        when(broker.replaceOrder(eq(ACCOUNT_NO), eq("external-order-1"), any()))
                .thenReturn(accepted);
        OrderRequest request = orderRequest(null);
        request.setQuantity(8);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setLimitPrice(new java.math.BigDecimal("100"));

        tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", request);

        assertThat(existing.getStatus()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(existing.getQuantity()).isEqualByComparingTo("8");
        assertThat(existing.getFilledQuantity()).isEqualByComparingTo("4");
        assertThat(existing.getFilledAt()).isEqualTo(filledAt);
    }

    @Test
    void replaceOrderRejectsChangesToContractBeforeSending() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        Order existing = order("external-order-1", OrderStatus.PENDING);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(existing));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1"))
                .thenReturn(brokerOrder("external-order-1", "PENDING"));
        OrderRequest changedContract = orderRequest(null);
        changedContract.setSymbol("TSLA");

        assertThatThrownBy(() -> tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", changedContract))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(broker, never()).replaceOrder(any(), any(), any());
        assertThat(existing.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void replaceOrderRejectsQuantityAtOrBelowAlreadyFilledAmount() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        Order existing = order("external-order-1", OrderStatus.PARTIALLY_FILLED);
        existing.setQuantity(new java.math.BigDecimal("10"));
        BrokerOrder current = BrokerOrder.builder()
                .externalOrderId("external-order-1")
                .symbol("AAPL")
                .side("BUY")
                .positionEffect(PositionEffect.OPEN)
                .quantity(new java.math.BigDecimal("10"))
                .filledQuantity(new java.math.BigDecimal("4"))
                .orderType("LIMIT")
                .status("PARTIALLY_FILLED")
                .build();
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(existing));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1")).thenReturn(current);
        OrderRequest request = orderRequest(null);
        request.setQuantity(4);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setLimitPrice(new java.math.BigDecimal("100"));

        assertThatThrownBy(() -> tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(broker, never()).replaceOrder(any(), any(), any());
        assertThat(existing.getStatus()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(existing.getQuantity()).isEqualByComparingTo("10");
    }

    @Test
    void replaceOrderRejectsAnOrderMissingFromTheUsersLocalSnapshot() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", orderRequest(null)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        verify(broker, never()).getOrderStatus(any(), any());
        verify(broker, never()).replaceOrder(any(), any(), any());
    }

    @Test
    void replacingOrderWithNewBrokerIdKeepsBothOrdersUnknownUntilReconciled() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        Order existing = order("external-order-1", OrderStatus.PENDING);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(existing));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1"))
                .thenReturn(brokerOrder("external-order-1", "PENDING"));
        PlaceOrderResult accepted = PlaceOrderResult.builder()
                .success(true).externalOrderId("external-order-2").build();
        when(broker.replaceOrder(eq(ACCOUNT_NO), eq("external-order-1"), any()))
                .thenReturn(accepted);
        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);

        tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", orderRequest(null));

        verify(orderRepository, times(2)).save(savedOrders.capture());
        assertThat(existing.getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        Order replacement = savedOrders.getAllValues().get(1);
        assertThat(replacement.getExternalOrderId()).isEqualTo("external-order-2");
        assertThat(replacement.getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        assertThat(replacement.getQuantity()).isEqualByComparingTo("1");
        verify(brokerService).evictAccountCache("TEST", ACCOUNT_NO);
    }

    @Test
    void failedReplaceLeavesThePersistedOrderUnknownForReconciliation() {
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        Order existing = order("external-order-1", OrderStatus.PENDING);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", "external-order-1"))
                .thenReturn(Optional.of(existing));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1"))
                .thenReturn(brokerOrder("external-order-1", "PENDING"));
        BrokerApiException failure = new BrokerApiException("TEST", 504, "outcome unknown");
        when(broker.replaceOrder(eq(ACCOUNT_NO), eq("external-order-1"), any()))
                .thenThrow(failure);

        assertThatThrownBy(() -> tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", orderRequest(null)))
                .isSameAs(failure);

        assertThat(existing.getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        verify(orderRepository).save(existing);
        verify(brokerService, never()).evictAccountCache(anyString(), anyString());
    }

    @Test
    void tastytradeOrderRequiresAnIdempotencyKey() {
        BrokerClient tastytrade = mock(BrokerClient.class);
        when(tastytrade.getBrokerName()).thenReturn("TASTYTRADE");
        when(tastytrade.supportsOrderAction(any(), any())).thenReturn(true);
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE"));
        tradeExecutionService = new TradeExecutionService(
                List.of(tastytrade), brokerAccountService, brokerService, orderRepository,
                orderSubmissionAttemptRepository, userRepository,
                redisTemplate, null, riskService, balanceSyncService);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, orderRequest(null)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(tastytrade, never()).placeOrder(any(), any());
    }

    @Test
    void sandboxTastytradeOrderIsRejectedWhenSnapshotRefreshCannotProvideAQuote() {
        useBrokerAccount("TASTYTRADE");
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        BrokerAccountDto sandboxAccount =
                account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE");
        sandboxAccount.setApiEnvironment("SANDBOX");
        when(brokerAccountService.getCurrentAccountForUser(owner.getId())).thenReturn(sandboxAccount);
        when(brokerAccountService.getTastytradeModeForAccount(ACCOUNT_NO))
                .thenReturn(BrokerMode.SANDBOX);
        when(marketDataService.get(owner.getId(), ACCOUNT_DB_ID, "AAPL"))
                .thenReturn(Optional.empty());
        OrderRequest request = orderRequest("sandbox-order-1");
        request.setPositionEffect(PositionEffect.OPEN);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_NOT_SENT);

        verify(broker).getBatchMarketData(ACCOUNT_NO, List.of("AAPL"));
        verify(broker, never()).placeOrder(anyString(), any());
    }

    @Test
    void sandboxTastytradeOrderRefreshesMissingDxLinkQuoteFromSandboxSnapshot() {
        useBrokerAccount("TASTYTRADE");
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        BrokerAccountDto sandboxAccount =
                account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE");
        sandboxAccount.setApiEnvironment("SANDBOX");
        when(brokerAccountService.getCurrentAccountForUser(owner.getId())).thenReturn(sandboxAccount);
        when(brokerAccountService.getTastytradeModeForAccount(ACCOUNT_NO))
                .thenReturn(BrokerMode.SANDBOX);
        when(marketDataService.get(owner.getId(), ACCOUNT_DB_ID, "AAPL"))
                .thenReturn(Optional.empty());

        MarketData quote = MarketData.builder()
                .symbol("AAPL")
                .bidPrice(new java.math.BigDecimal("100.00"))
                .askPrice(new java.math.BigDecimal("100.02"))
                .timestamp(System.currentTimeMillis())
                .source("TASTYTRADE_REST")
                .environment(BrokerMode.SANDBOX.name())
                .build();
        when(broker.getBatchMarketData(ACCOUNT_NO, List.of("AAPL")))
                .thenReturn(Map.of("AAPL", quote));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("sandbox-order-accepted")
                .build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, orderRequest("sandbox-order-refresh"));

        assertThat(result.isSuccess()).isTrue();
        verify(broker).getBatchMarketData(ACCOUNT_NO, List.of("AAPL"));
        verify(marketDataService).put(owner.getId(), ACCOUNT_DB_ID, quote);
        verify(broker).placeOrder(eq(ACCOUNT_NO), any());
    }

    @Test
    void automaticOrderIsAllowedWhileSameSymbolOrderOutcomeIsUnknown() {
        useBrokerAccount("TASTYTRADE");
        Order unresolvedOrder = new Order();
        unresolvedOrder.setSymbol("AAPL");
        lenient().when(orderRepository
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        owner.getId(), ACCOUNT_NO, "TASTYTRADE", List.of(OrderStatus.UNKNOWN)))
                .thenReturn(List.of(unresolvedOrder));
        OrderRequest request = orderRequest("sandbox-order-retry");
        request.setPositionEffect(null);
        request.setTimeInForce("DAY");
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio("TASTYTRADE"));
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("new-auto-order")
                .build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isSuccess()).isTrue();
        verify(broker).placeOrder(eq(ACCOUNT_NO), any());
        verify(orderRepository, never())
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        owner.getId(), ACCOUNT_NO, "TASTYTRADE", List.of(OrderStatus.UNKNOWN));
    }

    @Test
    void explicitOrderIsAllowedWhileSameSymbolOrderOutcomeIsUnknown() {
        useBrokerAccount("TASTYTRADE");
        Order unresolvedOrder = new Order();
        unresolvedOrder.setSymbol("AAPL");
        lenient().when(orderRepository
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        owner.getId(), ACCOUNT_NO, "TASTYTRADE", List.of(OrderStatus.UNKNOWN)))
                .thenReturn(List.of(unresolvedOrder));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("new-explicit-order")
                .build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, orderRequest("sandbox-explicit-retry"));

        assertThat(result.isSuccess()).isTrue();
        verify(broker).placeOrder(eq(ACCOUNT_NO), any());
        verify(orderRepository, never())
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        owner.getId(), ACCOUNT_NO, "TASTYTRADE", List.of(OrderStatus.UNKNOWN));
    }

    @Test
    void unsupportedOrderActionIsRejectedBeforeCallingBroker() {
        OrderRequest request = orderRequest(null);
        request.setSide(OrderSide.SELL);
        request.setPositionEffect(PositionEffect.CLOSE);
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(broker.supportsOrderAction(OrderSide.SELL, PositionEffect.CLOSE)).thenReturn(false);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(broker, never()).placeOrder(any(), any());
    }

    @Test
    void automaticPositionEffectRejectsInvalidOrderBeforeCallingBroker() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(broker, never()).placeOrder(any(), any());
    }

    @Test
    void automaticPositionEffectOpensWhenPositionIsFlat() {
        OrderRequest request = automaticOrderRequest(OrderSide.BUY, 10, "auto-open-flat");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio("TEST"));
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true).externalOrderId("open-order-flat").build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<OrderRequest> sentRequest = ArgumentCaptor.forClass(OrderRequest.class);
        verify(broker).placeOrder(eq(ACCOUNT_NO), sentRequest.capture());
        assertThat(sentRequest.getValue().getPositionEffect()).isEqualTo(PositionEffect.OPEN);
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void unsuccessfulBrokerResultPersistsARejectedOrder() {
        OrderRequest request = orderRequest(null);
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        stubBrokerScenario(request, BrokerCallScenario.UNSUCCESSFUL_RESULT);

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).isEqualTo("mock unsuccessful result");
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getStatus()).isEqualTo(OrderStatus.REJECTED);
    }

    @Test
    void definitiveBrokerRejectionIsPersistedForTheOrderList() {
        OrderRequest request = orderRequest("client-order-rejected");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenReturn(PlaceOrderResult.builder()
                .success(false)
                .message("券商拒绝订单，订单未提交")
                .build());

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrders.capture());
        Order failedOrder = savedOrders.getAllValues().getLast();
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.isOutcomeUnknown()).isFalse();
        assertThat(failedOrder.getClientOrderId()).isEqualTo("client-order-rejected");
        assertThat(failedOrder.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(failedOrder.getFailureReason())
                .isEqualTo("BROKER_REJECTED");
    }

    @Test
    void definitiveBrokerHttpRejectionIsPersistedAndReturnedAsOrderFailure() {
        OrderRequest request = orderRequest("client-order-http-rejected");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request))
                .thenThrow(new BrokerApiException("TEST", 422, "request rejected"));

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrders.capture());
        Order failedOrder = savedOrders.getAllValues().getLast();
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.isOutcomeUnknown()).isFalse();
        assertThat(result.getMessage()).contains("订单未提交");
        assertThat(failedOrder.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(failedOrder.getFailureReason())
                .isEqualTo("BROKER_REJECTED")
                .doesNotContain("订单未提交");
    }

    @Test
    void tastytradeMarketClosedRejectionIsPreservedForTheOrderList() {
        OrderRequest request = orderRequest("client-order-market-closed");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request))
                .thenThrow(new BrokerApiException(
                        "TASTYTRADE", 422, "美股开盘期间才能提交开仓市价单"));

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrders.capture());
        Order rejectedOrder = savedOrders.getAllValues().getLast();
        assertThat(result.isSuccess()).isFalse();
        assertThat(rejectedOrder.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(rejectedOrder.getFailureReason())
                .isEqualTo("MARKET_CLOSED_OPENING_MARKET_ORDER");
    }

    @Test
    void opposingOrderRejectionIsPreservedForTheOrderList() {
        OrderRequest request = orderRequest("client-order-opposing-side");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request))
                .thenThrow(new BrokerApiException(
                        "TASTYTRADE",
                        422,
                        "同一标的存在方向相反的未完成订单，请先处理后再提交"));

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrders.capture());
        Order rejectedOrder = savedOrders.getAllValues().getLast();
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage())
                .isEqualTo("同一标的存在方向相反的未完成订单，请先处理后再提交");
        assertThat(rejectedOrder.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(rejectedOrder.getFailureReason())
                .isEqualTo("OPPOSITE_SIDE_ORDER_ACTIVE");
    }

    @Test
    void connectionFailureBeforeBrokerReceivesOrderIsPersistedAsRejected() {
        OrderRequest request = orderRequest("client-order-connect-failed");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request))
                .thenThrow(new BrokerApiException(
                        "TEST",
                        503,
                        "connection unavailable",
                        new java.net.ConnectException("Connection refused")));

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrders.capture());
        Order failedOrder = savedOrders.getAllValues().getLast();
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.isOutcomeUnknown()).isFalse();
        assertThat(result.getMessage()).contains("订单未发送");
        assertThat(failedOrder.getStatus()).isEqualTo(OrderStatus.REJECTED);
    }

    @Test
    void brokerInternalServerErrorKeepsTheOrderUnknown() {
        OrderRequest request = orderRequest("client-order-500");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request))
                .thenThrow(new BrokerApiException("TEST", 500, "internal server error"));

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrders.capture());
        Order unknownOrder = savedOrders.getAllValues().getLast();
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.isOutcomeUnknown()).isTrue();
        assertThat(unknownOrder.getStatus()).isEqualTo(OrderStatus.UNKNOWN);
    }

    @Test
    void downstreamUnavailablePropagatesWithoutPersistingAnOrder() {
        OrderRequest request = orderRequest(null);
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        stubBrokerScenario(request, BrokerCallScenario.DEPENDENCY_UNAVAILABLE);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BrokerApiException.class)
                .hasMessage("mock downstream unavailable");
        verify(orderRepository, never()).save(any());
    }

    @Test
    void unknownBrokerOutcomeKeepsIdempotencyFenceAndIsNotResubmitted() {
        OrderRequest request = orderRequest("client-order-timeout");
        AtomicReference<Order> persistedIntent = new AtomicReference<>();
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), argThat(value -> !"SUBMITTING".equals(value)),
                eq(Duration.ofMinutes(2)))).thenReturn(true);
        when(values.setIfAbsent(anyString(), eq("SUBMITTING"), eq(Duration.ofHours(24))))
                .thenReturn(true, false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", request.getClientOrderId()))
                .thenAnswer(invocation -> Optional.ofNullable(persistedIntent.get()));
        when(orderRepository.save(any())).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            persistedIntent.set(order);
            return order;
        });
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        stubBrokerScenario(request, BrokerCallScenario.OUTCOME_UNKNOWN);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BrokerApiException.class)
                .hasMessage("mock outcome unknown");

        PlaceOrderResult retry = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(retry.isSuccess()).isFalse();
        assertThat(retry.getMessage()).contains("尚未确认");
        assertThat(persistedIntent.get().getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        assertThat(persistedIntent.get().getClientOrderId()).isEqualTo(request.getClientOrderId());
        verify(broker, times(1)).placeOrder(ACCOUNT_NO, request);
        verify(orderRepository).save(any());
        InOrder submissionOrder = inOrder(orderRepository, broker);
        submissionOrder.verify(orderRepository).save(any());
        submissionOrder.verify(broker).placeOrder(ACCOUNT_NO, request);
    }

    @Test
    void repeatedClientOrderIdReturnsPersistedOrderWithoutCallingBrokerAgain() {
        String clientOrderId = "client-order-1";
        OrderRequest request = orderRequest(clientOrderId);
        Order persistedOrder = new Order();
        persistedOrder.setExternalOrderId("external-order-1");
        persistedOrder.setSymbol("AAPL");
        persistedOrder.setSide(OrderSide.BUY);
        persistedOrder.setPositionEffect(PositionEffect.OPEN);
        persistedOrder.setQuantity(java.math.BigDecimal.ONE);
        persistedOrder.setOrderType("MARKET");
        persistedOrder.setTimeInForce("DAY");

        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), argThat(value -> !"SUBMITTING".equals(value)),
                eq(Duration.ofMinutes(2)))).thenReturn(true);
        when(values.setIfAbsent(anyString(), eq("SUBMITTING"), eq(Duration.ofHours(24))))
                .thenReturn(true);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", clientOrderId))
                .thenReturn(Optional.empty(), Optional.of(persistedOrder));
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenReturn(PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("external-order-1")
                .build());

        PlaceOrderResult firstResult = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);
        PlaceOrderResult retryResult = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(firstResult.isSuccess()).isTrue();
        assertThat(retryResult.isSuccess()).isTrue();
        assertThat(retryResult.getExternalOrderId()).isEqualTo("external-order-1");
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrder.capture());
        assertThat(savedOrder.getValue().getClientOrderId()).isEqualTo(clientOrderId);
        assertThat(savedOrder.getValue().getStatus()).isEqualTo(OrderStatus.PENDING);
        verify(broker, times(1)).placeOrder(ACCOUNT_NO, request);
    }

    @Test
    void reusedClientOrderIdWithDifferentOpenCloseIntentIsRejected() {
        String clientOrderId = "client-order-action-conflict";
        OrderRequest request = orderRequest(clientOrderId);
        request.setPositionEffect(PositionEffect.CLOSE);
        Order persistedOrder = new Order();
        persistedOrder.setExternalOrderId("external-order-1");
        persistedOrder.setSymbol("AAPL");
        persistedOrder.setSide(OrderSide.BUY);
        persistedOrder.setPositionEffect(PositionEffect.OPEN);
        persistedOrder.setQuantity(java.math.BigDecimal.ONE);
        persistedOrder.setOrderType("MARKET");
        persistedOrder.setTimeInForce("DAY");
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", clientOrderId))
                .thenReturn(Optional.of(persistedOrder));

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(broker, never()).placeOrder(any(), any());
    }

    @Test
    void duplicateWhileSubmissionIsUnconfirmedDoesNotCallBrokerAgain() {
        String clientOrderId = "client-order-pending";
        OrderRequest request = orderRequest(clientOrderId);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), argThat(value -> !"SUBMITTING".equals(value)),
                eq(Duration.ofMinutes(2)))).thenReturn(true);
        when(values.setIfAbsent(anyString(), eq("SUBMITTING"), eq(Duration.ofHours(24))))
                .thenReturn(false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", clientOrderId))
                .thenReturn(Optional.empty(), Optional.empty());
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).contains("结果尚未确认");
        verify(broker, never()).placeOrder(any(), any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void sameClientOrderIdOnDifferentAccountsUsesIndependentIdempotencyKeys() {
        doReturn(
                account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TEST", "ACTIVE"),
                account(SECOND_ACCOUNT_DB_ID, SECOND_ACCOUNT_NO, owner.getId(), "TEST", "ACTIVE"))
                .when(brokerAccountService).getCurrentAccountForUser(owner.getId());
        String clientOrderId = "client-order-shared";
        OrderRequest firstRequest = orderRequest(clientOrderId);
        OrderRequest secondRequest = orderRequest(clientOrderId);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), argThat(value -> !"SUBMITTING".equals(value)),
                eq(Duration.ofMinutes(2)))).thenReturn(true);
        when(values.setIfAbsent(anyString(), eq("SUBMITTING"), eq(Duration.ofHours(24))))
                .thenReturn(true, true);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", clientOrderId)).thenReturn(Optional.empty());
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), SECOND_ACCOUNT_NO, "TEST", clientOrderId)).thenReturn(Optional.empty());
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(riskService.isAccountBlocked(SECOND_ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(eq(ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true).externalOrderId("external-order-1").build());
        when(broker.placeOrder(eq(SECOND_ACCOUNT_NO), any())).thenReturn(PlaceOrderResult.builder()
                .success(true).externalOrderId("external-order-2").build());

        tradeExecutionService.placeOrder(OWNER_USERNAME, ACCOUNT_DB_ID, firstRequest);
        tradeExecutionService.placeOrder(OWNER_USERNAME, SECOND_ACCOUNT_DB_ID, secondRequest);

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(values, times(2)).setIfAbsent(keys.capture(), eq("SUBMITTING"), eq(Duration.ofHours(24)));
        assertThat(keys.getAllValues()).doesNotHaveDuplicates();
        verify(broker).placeOrder(ACCOUNT_NO, firstRequest);
        verify(broker).placeOrder(SECOND_ACCOUNT_NO, secondRequest);
    }

    @Test
    void cannotPlaceOrderWhenIdempotencyReservationResultIsUnknown() {
        OrderRequest request = orderRequest("client-order-unknown");
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), argThat(value -> !"SUBMITTING".equals(value)),
                eq(Duration.ofMinutes(2)))).thenReturn(true);
        when(values.setIfAbsent(anyString(), eq("SUBMITTING"), eq(Duration.ofHours(24))))
                .thenReturn(null);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                owner.getId(), ACCOUNT_NO, "TEST", request.getClientOrderId()))
                .thenReturn(Optional.empty());
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_RESULT_UNCONFIRMED);

        verify(broker, never()).placeOrder(any(), any());
    }

    private BrokerAccountDto account(
            Long id, String accountNo, Long userId, String brokerCode, String status) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(id);
        account.setAccountNo(accountNo);
        account.setCurrentBindingUserId(userId);
        account.setBrokerCode(brokerCode);
        account.setStatus(status);
        if ("TASTYTRADE".equals(brokerCode)) {
            account.setApiEnvironment("MOCK");
        }
        return account;
    }

    private void useTastytradeAccount() {
        useBrokerAccount("TASTYTRADE");
    }

    private void useBrokerAccount(String brokerCode) {
        when(broker.getBrokerName()).thenReturn(brokerCode);
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), brokerCode, "ACTIVE"));
        when(userRepository.findByUserId(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        if ("TASTYTRADE".equals(brokerCode)) {
            lenient().when(brokerAccountService.getTastytradeModeForAccount(anyString()))
                    .thenReturn(BrokerMode.MOCK);
            lenient().when(marketDataService.get(anyLong(), anyLong(), anyString()))
                    .thenReturn(Optional.empty());
            lenient().when(broker.getBatchMarketData(anyString(), anyList()))
                    .thenAnswer(invocation -> {
                        List<String> symbols = invocation.getArgument(1);
                        Map<String, MarketData> quotes = new java.util.HashMap<>();
                        for (String symbol : symbols) {
                            java.math.BigDecimal price = new java.math.BigDecimal("100.00");
                            quotes.put(symbol, MarketData.builder()
                                    .symbol(symbol)
                                    .lastPrice(price)
                                    .bidPrice(price.subtract(new java.math.BigDecimal("0.01")))
                                    .askPrice(price.add(new java.math.BigDecimal("0.01")))
                                    .timestamp(System.currentTimeMillis())
                                    .source("MOCK")
                                    .environment(BrokerMode.MOCK.name())
                                    .build());
                        }
                        return quotes;
                    });
        }
        tradeExecutionService = new TradeExecutionService(
                List.of(broker), brokerAccountService, brokerService, orderRepository,
                orderSubmissionAttemptRepository, userRepository,
                redisTemplate, marketDataService, riskService, balanceSyncService);
    }

    private BrokerPortfolio portfolio(BrokerPosition... positions) {
        return portfolio("TASTYTRADE", positions);
    }

    private BrokerPortfolio portfolio(String brokerName, BrokerPosition... positions) {
        return BrokerPortfolio.builder()
                .accountId(ACCOUNT_NO)
                .brokerName(brokerName)
                .positions(List.of(positions))
                .build();
    }

    private Order order(String externalOrderId, OrderStatus status) {
        Order order = new Order();
        order.setExternalOrderId(externalOrderId);
        order.setSymbol("AAPL");
        order.setSide(OrderSide.BUY);
        order.setPositionEffect(PositionEffect.OPEN);
        order.setQuantity(java.math.BigDecimal.ONE);
        order.setOrderType("MARKET");
        order.setStatus(status);
        return order;
    }

    private BrokerOrder brokerOrder(String externalOrderId, String status) {
        return BrokerOrder.builder()
                .externalOrderId(externalOrderId)
                .symbol("AAPL")
                .side("BUY")
                .positionEffect(PositionEffect.OPEN)
                .quantity(java.math.BigDecimal.ONE)
                .orderType("MARKET")
                .status(status)
                .build();
    }

    private User otherUser() {
        User user = new User();
        user.setId(2L);
        user.setUsername(OTHER_USERNAME);
        user.setRole(Role.ROLE_TRADER);
        user.setEnabled(true);
        return user;
    }

    private OrderRequest orderRequest(String clientOrderId) {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);
        request.setClientOrderId(clientOrderId);
        return request;
    }

    private OrderRequest automaticOrderRequest(OrderSide side, int quantity, String clientOrderId) {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(side);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(quantity);
        request.setClientOrderId(clientOrderId);
        return request;
    }

    private void stubBrokerScenario(OrderRequest request, BrokerCallScenario scenario) {
        switch (scenario) {
            case UNSUCCESSFUL_RESULT -> when(broker.placeOrder(ACCOUNT_NO, request))
                    .thenReturn(PlaceOrderResult.builder()
                            .success(false)
                            .message("mock unsuccessful result")
                            .build());
            case DEPENDENCY_UNAVAILABLE -> when(broker.placeOrder(ACCOUNT_NO, request))
                    .thenThrow(new BrokerApiException("TEST", 503, "mock downstream unavailable"));
            case OUTCOME_UNKNOWN -> when(broker.placeOrder(ACCOUNT_NO, request))
                    .thenThrow(new BrokerApiException("TEST", 504, "mock outcome unknown"));
        }
    }

    private enum BrokerCallScenario {
        UNSUCCESSFUL_RESULT,
        DEPENDENCY_UNAVAILABLE,
        OUTCOME_UNKNOWN
    }

    private void assertAccessDenied(ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCESS_DENIED);
    }
}
