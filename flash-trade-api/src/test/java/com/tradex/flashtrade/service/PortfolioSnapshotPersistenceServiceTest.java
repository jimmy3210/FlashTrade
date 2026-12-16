package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.entity.*;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.repository.BrokerSyncStateRepository;
import com.tradex.flashtrade.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PortfolioSnapshotPersistenceServiceTest {

    @Test
    void importsBrokerOrdersIdempotentlyWithoutChangingFlashTradeOrderSource() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        BrokerSyncStateRepository syncStateRepository = mock(BrokerSyncStateRepository.class);
        PositionLifecycleService positionLifecycleService = mock(PositionLifecycleService.class);
        User user = new User();
        user.setId(12L);

        Order existingOrder = new Order();
        existingOrder.setBrokerAccountId(101L);
        existingOrder.setOrderSource(OrderSource.FLASH_TRADE);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                12L, "account-1", "TASTYTRADE", "flash-order"))
                .thenReturn(Optional.of(existingOrder));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                12L, "account-1", "TASTYTRADE", "native-order"))
                .thenReturn(Optional.empty());
        when(syncStateRepository.findByBrokerAccountIdAndDataType(101L, BrokerSyncType.ORDERS))
                .thenReturn(Optional.empty());

        PortfolioSnapshotPersistenceService service = new PortfolioSnapshotPersistenceService(
                orderRepository, syncStateRepository, positionLifecycleService);
        assertThat(service.saveTastytradeOrders(user, "account-1", 101L, List.of(
                brokerOrder("flash-order"),
                brokerOrder("native-order")))).isTrue();

        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrders.capture());
        assertThat(existingOrder.getOrderSource()).isEqualTo(OrderSource.FLASH_TRADE);
        assertThat(savedOrders.getAllValues())
                .extracting(Order::getOrderSource)
                .containsExactly(OrderSource.FLASH_TRADE, OrderSource.BROKER);
        assertThat(savedOrders.getAllValues())
                .extracting(Order::getFilledQuantity)
                .containsExactly(new BigDecimal("4"), new BigDecimal("4"));
        assertThat(savedOrders.getAllValues())
                .extracting(Order::getAveragePrice)
                .containsExactly(new BigDecimal("101.25"), new BigDecimal("101.25"));
        verify(syncStateRepository).save(argThat(state ->
                state.getStatus() == BrokerSyncStatus.SUCCESS
                        && state.getLastSuccessAt() != null));
    }

    @Test
    void doesNotWriteWhenOrderSnapshotHasNotChanged() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        BrokerSyncStateRepository syncStateRepository = mock(BrokerSyncStateRepository.class);
        PositionLifecycleService positionLifecycleService = mock(PositionLifecycleService.class);
        Order existingOrder = new Order();
        existingOrder.setId(7L);
        existingOrder.setBrokerAccountId(101L);
        existingOrder.setExternalOrderId("existing-order");
        existingOrder.setSymbol("AAPL");
        existingOrder.setSide(OrderSide.BUY);
        existingOrder.setQuantity(BigDecimal.TEN);
        existingOrder.setFilledQuantity(new BigDecimal("4"));
        existingOrder.setAveragePrice(new BigDecimal("101.25"));
        existingOrder.setOrderType("UNKNOWN");
        existingOrder.setTimeInForce(null);
        existingOrder.setStatus(OrderStatus.PARTIALLY_FILLED);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                12L, "account-1", "TASTYTRADE", "existing-order"))
                .thenReturn(Optional.of(existingOrder));
        when(syncStateRepository.findByBrokerAccountIdAndDataType(101L, BrokerSyncType.ORDERS))
                .thenReturn(Optional.empty());

        PortfolioSnapshotPersistenceService service = new PortfolioSnapshotPersistenceService(
                orderRepository, syncStateRepository, positionLifecycleService);

        boolean changed = service.saveTastytradeOrders(
                user(), "account-1", 101L, List.of(BrokerOrder.builder()
                        .externalOrderId("existing-order")
                        .symbol("AAPL")
                        .side("BUY")
                        .quantity(BigDecimal.TEN)
                        .filledQuantity(new BigDecimal("4"))
                        .averageFillPrice(new BigDecimal("101.25"))
                        .status("PARTIALLY_FILLED")
                        .build()));

        assertThat(changed).isFalse();
        verify(orderRepository, never()).save(any(Order.class));
        verify(syncStateRepository).save(argThat(state ->
                state.getStatus() == BrokerSyncStatus.SUCCESS));
    }

    @Test
    void reconcilesImportedOrderWithUnknownLocalIntentByClientOrderId() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        BrokerSyncStateRepository syncStateRepository = mock(BrokerSyncStateRepository.class);
        Order unknownOrder = new Order();
        unknownOrder.setBrokerAccountId(101L);
        unknownOrder.setOrderSource(OrderSource.FLASH_TRADE);
        unknownOrder.setClientOrderId("client-order-1");
        unknownOrder.setStatus(OrderStatus.UNKNOWN);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                        12L, "account-1", "TASTYTRADE", "broker-order-1"))
                        .thenReturn(Optional.empty());
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                        12L, "account-1", "TASTYTRADE", "client-order-1"))
                        .thenReturn(Optional.of(unknownOrder));
        when(syncStateRepository.findByBrokerAccountIdAndDataType(101L, BrokerSyncType.ORDERS))
                        .thenReturn(Optional.empty());

        PortfolioSnapshotPersistenceService service = new PortfolioSnapshotPersistenceService(
                        orderRepository,
                        syncStateRepository,
                        mock(PositionLifecycleService.class));
        BrokerOrder brokerOrder = BrokerOrder.builder()
                        .externalOrderId("broker-order-1")
                        .clientOrderId("client-order-1")
                        .symbol("AAPL")
                        .side("SELL")
                        .quantity(BigDecimal.valueOf(100))
                        .filledQuantity(BigDecimal.valueOf(6))
                        .averageFillPrice(new BigDecimal("494.82"))
                        .status("PARTIALLY_FILLED")
                        .build();

        assertThat(service.saveTastytradeOrders(
                user(), "account-1", 101L, List.of(brokerOrder))).isTrue();

        verify(orderRepository, times(1)).save(unknownOrder);
        assertThat(unknownOrder.getExternalOrderId()).isEqualTo("broker-order-1");
        assertThat(unknownOrder.getStatus()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(unknownOrder.getFilledQuantity()).isEqualByComparingTo("6");
        assertThat(unknownOrder.getAveragePrice()).isEqualByComparingTo("494.82");
        assertThat(unknownOrder.getOrderSource()).isEqualTo(OrderSource.FLASH_TRADE);
    }

    @Test
    void successfulEmptyPositionSnapshotClearsExistingPositions() {
        PositionLifecycleService positionLifecycleService = mock(PositionLifecycleService.class);
        BrokerSyncStateRepository syncStateRepository = mock(BrokerSyncStateRepository.class);
        when(syncStateRepository.findByBrokerAccountIdAndDataType(101L, BrokerSyncType.POSITIONS))
                .thenReturn(Optional.empty());

        PortfolioSnapshotPersistenceService service = new PortfolioSnapshotPersistenceService(
                mock(OrderRepository.class), syncStateRepository, positionLifecycleService);
        service.saveTastytradePositions(
                user(), "account-1", 101L, BrokerPortfolio.builder().positions(List.of()).build());

        verify(positionLifecycleService).reconcileSnapshot(
                any(User.class), eq("account-1"), eq(101L), eq("TASTYTRADE"), eq(List.of()));
        verify(syncStateRepository).save(argThat(state ->
                state.getStatus() == BrokerSyncStatus.SUCCESS));
    }

    @Test
    void persistsNegativeQuantitiesFromShortPositionSnapshots() {
        PositionLifecycleService positionLifecycleService = mock(PositionLifecycleService.class);
        BrokerSyncStateRepository syncStateRepository = mock(BrokerSyncStateRepository.class);
        when(syncStateRepository.findByBrokerAccountIdAndDataType(101L, BrokerSyncType.POSITIONS))
                .thenReturn(Optional.empty());

        PortfolioSnapshotPersistenceService service = new PortfolioSnapshotPersistenceService(
                mock(OrderRepository.class), syncStateRepository, positionLifecycleService);
        service.saveTastytradePositions(
                user(),
                "account-1",
                101L,
                BrokerPortfolio.builder()
                        .positions(List.of(com.tradex.flashtrade.broker.dto.BrokerPosition.builder()
                                .symbol("SPY")
                                .quantity(new BigDecimal("-4"))
                                .averageCost(new BigDecimal("585.25"))
                                .build()))
                        .build());

        verify(positionLifecycleService).reconcileSnapshot(
                any(User.class),
                eq("account-1"),
                eq(101L),
                eq("TASTYTRADE"),
                argThat(positions -> positions.size() == 1
                        && "SPY".equals(positions.getFirst().getSymbol())
                        && positions.getFirst().getQuantity().compareTo(new BigDecimal("-4")) == 0));
    }

    @Test
    void incompletePositionSnapshotDoesNotDeleteExistingPositions() {
        PositionLifecycleService positionLifecycleService = mock(PositionLifecycleService.class);
        PortfolioSnapshotPersistenceService service = new PortfolioSnapshotPersistenceService(
                mock(OrderRepository.class),
                mock(BrokerSyncStateRepository.class),
                positionLifecycleService);

        assertThatThrownBy(() -> service.saveTastytradePositions(
                user(), "account-1", 101L, BrokerPortfolio.builder().positions(null).build()))
                .isInstanceOf(BrokerApiException.class);

        verify(positionLifecycleService, never()).reconcileSnapshot(
                any(), any(), any(), any(), any());
    }

    private BrokerOrder brokerOrder(String externalOrderId) {
        return BrokerOrder.builder()
                .externalOrderId(externalOrderId)
                .symbol("AAPL")
                .side("BUY")
                .quantity(BigDecimal.TEN)
                .filledQuantity(new BigDecimal("4"))
                .averageFillPrice(new BigDecimal("101.25"))
                .status("PARTIALLY_FILLED")
                .build();
    }

    private User user() {
        User user = new User();
        user.setId(12L);
        return user;
    }
}
