package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.entity.Role;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.OrderRepository;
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
    @Mock private UserRepository userRepository;
    @Mock private BrokerAccountService brokerAccountService;
    @Mock private RedisTemplate<String, String> redisTemplate;
    @Mock private ValueOperations<String, String> redisValueOperations;
    @Mock private RiskService riskService;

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
        lenient().when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TEST", "ACTIVE"));
        lenient().when(redisTemplate.opsForValue()).thenReturn(redisValueOperations);
        lenient().when(redisValueOperations.setIfAbsent(
                anyString(), anyString(), any(Duration.class))).thenReturn(true);
        lenient().when(redisValueOperations.get(anyString())).thenReturn(null);
        tradeExecutionService = new TradeExecutionService(
                List.of(broker), brokerAccountService, brokerService, orderRepository, userRepository,
                redisTemplate, riskService);
    }

    @Test
    void userWithoutBackendAccountBindingCannotCallBroker() {
        when(userRepository.findByUsername(OTHER_USERNAME)).thenReturn(Optional.of(otherUser()));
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
    void getOrderStatusRoutesThroughTheUsersLinkedBrokerAccount() {
        BrokerOrder expected = BrokerOrder.builder()
                .externalOrderId("external-order-1")
                .status("PENDING")
                .build();
        Order localOrder = order("external-order-1", OrderStatus.UNKNOWN);
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));

        assertAccessDenied(() -> tradeExecutionService.getLivePositions(
                OWNER_USERNAME, "unbound-account", null));

        verify(broker, never()).getPortfolio(anyString());
    }

    @Test
    void livePositionsPropagateBrokerFailuresWithoutReturningStoredData() {
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
    void closeAllStopsAfterAnUnknownBrokerOutcomeAndReportsRemainingOrdersUnsubmitted() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL").quantity(java.math.BigDecimal.TEN).build(),
                BrokerPosition.builder().symbol("TSLA").quantity(new java.math.BigDecimal("-2")).build(),
                BrokerPosition.builder().symbol("MSFT").quantity(java.math.BigDecimal.ONE).build()));
        when(broker.previewOrder(eq(ACCOUNT_NO), any()))
                .thenReturn(new BrokerOrderPreview(true, "ok", null, null, List.of(), null));
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
    void closeAllPreviewRefusesToProceedWhileAnotherOrderIsActive() {
        useTastytradeAccount();
        when(broker.getPortfolio(ACCOUNT_NO)).thenReturn(portfolio(
                BrokerPosition.builder().symbol("AAPL")
                        .quantity(java.math.BigDecimal.TEN).build()));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(),
                ACCOUNT_NO,
                "TASTYTRADE",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of(order("external-order-1", OrderStatus.PENDING)));

        assertThatThrownBy(() -> tradeExecutionService.previewCloseAllPositions(
                OWNER_USERNAME, ACCOUNT_DB_ID, "a1b2c3d4e5f6478899aabbccddeeff00"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_RESULT_UNCONFIRMED);

        verify(broker, never()).previewOrder(anyString(), any());
        verify(broker, never()).placeOrder(anyString(), any());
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        assertThat(orders.get(0).getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        assertThat(orders.get(0).getExternalOrderId()).isEqualTo("external-order-1");
        verify(broker).getOrders(ACCOUNT_NO);
        verify(orderRepository, never()).findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                any(), any(), any(), any());
    }

    @Test
    void liveOrdersPropagateBrokerFailuresInsteadOfReturningLocalData() {
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        BrokerApiException failure = new BrokerApiException("TEST", 503, "broker unavailable");
        when(broker.getOrders(ACCOUNT_NO)).thenThrow(failure);

        assertThatThrownBy(() -> tradeExecutionService.getLiveOrders(OWNER_USERNAME))
                .isSameAs(failure);

        verify(orderRepository, never()).findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                any(), any(), any(), any());
    }

    @Test
    void linkedAccountBrokerCodeSelectsItsOwnBrokerClient() {
        BrokerClient linkedBroker = mock(BrokerClient.class);
        when(linkedBroker.getBrokerName()).thenReturn("LINKED");
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
                orderRepository, userRepository,
                redisTemplate, riskService);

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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));

        assertAccessDenied(() -> tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, SECOND_ACCOUNT_DB_ID, "external-order-1"));

        verify(broker, never()).getOrderStatus(any(), any());
    }

    @Test
    void balanceSnapshotUsesOnlyTheUsersBoundTastytradeAccount() {
        BrokerClient tastytrade = mock(BrokerClient.class);
        when(tastytrade.getBrokerName()).thenReturn("TASTYTRADE");
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE"));
        var date = LocalDate.of(2026, 1, 2);
        var expected = List.of(new BrokerBalanceSnapshot(
                ACCOUNT_NO, "TASTYTRADE", date, "EOD", "USD",
                null, java.math.BigDecimal.TEN, null, null, null, null));
        when(tastytrade.getBalanceSnapshots(ACCOUNT_NO, date, BalanceSnapshotTimeOfDay.EOD))
                .thenReturn(expected);
        tradeExecutionService = new TradeExecutionService(
                List.of(tastytrade), brokerAccountService, brokerService, orderRepository, userRepository,
                redisTemplate, riskService);

        var actual = tradeExecutionService.getBalanceSnapshots(
                OWNER_USERNAME, null, date, BalanceSnapshotTimeOfDay.EOD);

        assertThat(actual).isSameAs(expected);
        verify(tastytrade).getBalanceSnapshots(ACCOUNT_NO, date, BalanceSnapshotTimeOfDay.EOD);
    }

    @Test
    void balanceSnapshotRejectsAnAccountOutsideTheUsersBinding() {
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));

        assertAccessDenied(() -> tradeExecutionService.getBalanceSnapshots(
                OWNER_USERNAME,
                SECOND_ACCOUNT_DB_ID,
                LocalDate.of(2026, 1, 2),
                BalanceSnapshotTimeOfDay.EOD));

        verify(broker, never()).getBalanceSnapshots(any(), any(), any());
    }

    @Test
    void suspendedAccountCannotBeUsedForTrading() {
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        PlaceOrderResult result = PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("external-order-1")
                .build();
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        verify(brokerService).evictAccountCache("TEST", ACCOUNT_NO);
    }

    @Test
    void automaticPositionEffectClosesLongPositionWhenQuantityFits() {
        OrderRequest request = automaticOrderRequest(OrderSide.SELL, 50, "auto-close-long");
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(), ACCOUNT_NO, "TEST",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of());
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of());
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(), ACCOUNT_NO, "TEST",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of());
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of());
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(), ACCOUNT_NO, "TEST",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of());
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of());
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(), ACCOUNT_NO, "TEST",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of());
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of());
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(), ACCOUNT_NO, "TEST",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of());
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of());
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(true);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, orderRequest(null)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_RISK_BLOCKED);

        verify(broker, never()).placeOrder(any(), any());
    }

    @Test
    void blockedAccountCannotReplaceAnOrder() {
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException(
                        "risk store unavailable"));

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, orderRequest(null)))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);

        verify(broker, never()).placeOrder(any(), any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void replacingOrderWithSameBrokerIdUpdatesTheExistingLocalOrder() {
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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

        PlaceOrderResult result = tradeExecutionService.replaceOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1", orderRequest(null));

        assertThat(result).isSameAs(accepted);
        assertThat(existing.getStatus()).isEqualTo(OrderStatus.UNKNOWN);
        assertThat(existing.getSymbol()).isEqualTo("AAPL");
        assertThat(existing.getSide()).isEqualTo(OrderSide.BUY);
        assertThat(existing.getPositionEffect()).isEqualTo(PositionEffect.OPEN);
        assertThat(existing.getQuantity()).isEqualByComparingTo("1");
        verify(orderRepository, times(2)).save(existing);
        verify(brokerService).evictAccountCache("TEST", ACCOUNT_NO);
    }

    @Test
    void replaceOrderRejectsChangesToContractSideOrQuantityBeforeSending() {
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
    void replaceOrderRejectsAnOrderMissingFromTheUsersLocalSnapshot() {
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), "TASTYTRADE", "ACTIVE"));
        tradeExecutionService = new TradeExecutionService(
                List.of(tastytrade), brokerAccountService, brokerService, orderRepository, userRepository,
                redisTemplate, riskService);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, orderRequest(null)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(tastytrade, never()).placeOrder(any(), any());
    }

    @Test
    void unsupportedOrderActionIsRejectedBeforeCallingBroker() {
        OrderRequest request = orderRequest(null);
        request.setSide(OrderSide.SELL);
        request.setPositionEffect(PositionEffect.CLOSE);
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                owner.getId(), ACCOUNT_NO, "TEST",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN)))
                .thenReturn(List.of());
        when(broker.getOrders(ACCOUNT_NO)).thenReturn(List.of());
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
    void unsuccessfulBrokerResultDoesNotPersistAnOrder() {
        OrderRequest request = orderRequest(null);
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        stubBrokerScenario(request, BrokerCallScenario.UNSUCCESSFUL_RESULT);

        PlaceOrderResult result = tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).isEqualTo("mock unsuccessful result");
        verify(orderRepository, never()).save(any());
    }

    @Test
    void definitiveBrokerRejectionIsPersistedForTheOrderList() {
        OrderRequest request = orderRequest("client-order-rejected");
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);
        when(broker.placeOrder(ACCOUNT_NO, request)).thenReturn(PlaceOrderResult.builder()
                .success(false)
                .message("mock order rejected")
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
    }

    @Test
    void downstreamUnavailablePropagatesWithoutPersistingAnOrder() {
        OrderRequest request = orderRequest(null);
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(riskService.isAccountBlocked(ACCOUNT_NO)).thenReturn(false);

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.BROKER_UNAVAILABLE);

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
        return account;
    }

    private void useTastytradeAccount() {
        useBrokerAccount("TASTYTRADE");
    }

    private void useBrokerAccount(String brokerCode) {
        when(broker.getBrokerName()).thenReturn(brokerCode);
        when(brokerAccountService.getCurrentAccountForUser(owner.getId()))
                .thenReturn(account(ACCOUNT_DB_ID, ACCOUNT_NO, owner.getId(), brokerCode, "ACTIVE"));
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        tradeExecutionService = new TradeExecutionService(
                List.of(broker), brokerAccountService, brokerService, orderRepository, userRepository,
                redisTemplate, riskService);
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
