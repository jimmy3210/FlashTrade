package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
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
    @Mock private OrderRepository orderRepository;
    @Mock private UserRepository userRepository;
    @Mock private BrokerAccountService brokerAccountService;
    @Mock private RedisTemplate<String, String> redisTemplate;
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
        tradeExecutionService = new TradeExecutionService(
                List.of(broker), brokerAccountService, orderRepository, userRepository,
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
        BrokerOrder expected = new BrokerOrder();
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
        when(broker.getOrderStatus(ACCOUNT_NO, "external-order-1")).thenReturn(expected);

        BrokerOrder actual = tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1");

        assertThat(actual).isSameAs(expected);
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
        BrokerOrder expected = new BrokerOrder();
        when(linkedBroker.getOrderStatus(ACCOUNT_NO, "external-order-1")).thenReturn(expected);
        tradeExecutionService = new TradeExecutionService(
                List.of(broker, linkedBroker), brokerAccountService, orderRepository, userRepository,
                redisTemplate, riskService);

        BrokerOrder actual = tradeExecutionService.getOrderStatus(
                OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1");

        assertThat(actual).isSameAs(expected);
        verify(linkedBroker).getOrderStatus(ACCOUNT_NO, "external-order-1");
        verify(broker, never()).getOrderStatus(any(), any());
    }

    @Test
    void operationsWithoutAccountIdUseTheBackOfficeBoundCurrentAccount() {
        BrokerOrder expected = new BrokerOrder();
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));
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
                List.of(tastytrade), brokerAccountService, orderRepository, userRepository,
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
                .thenReturn(Optional.empty());

        tradeExecutionService.cancelOrder(OWNER_USERNAME, ACCOUNT_DB_ID, "external-order-1");

        verify(broker).cancelOrder(ACCOUNT_NO, "external-order-1");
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
                List.of(tastytrade), brokerAccountService, orderRepository, userRepository,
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
    void missingPositionEffectIsRejectedBeforeCallingBroker() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        when(userRepository.findByUsername(OWNER_USERNAME)).thenReturn(Optional.of(owner));

        assertThatThrownBy(() -> tradeExecutionService.placeOrder(
                OWNER_USERNAME, ACCOUNT_DB_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);

        verify(broker, never()).placeOrder(any(), any());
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
        account.setUserId(userId);
        account.setBrokerCode(brokerCode);
        account.setStatus(status);
        return account;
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
