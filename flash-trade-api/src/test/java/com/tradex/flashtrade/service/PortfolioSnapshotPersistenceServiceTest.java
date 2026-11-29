package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.entity.*;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.repository.BrokerSyncStateRepository;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.PositionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PortfolioSnapshotPersistenceServiceTest {

    @Test
    void importsBrokerOrdersIdempotentlyWithoutChangingFlashTradeOrderSource() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        BrokerSyncStateRepository syncStateRepository = mock(BrokerSyncStateRepository.class);
        PositionRepository positionRepository = mock(PositionRepository.class);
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
                orderRepository, positionRepository, syncStateRepository);
        service.saveTastytradeOrders(user, "account-1", 101L, List.of(
                brokerOrder("flash-order"),
                brokerOrder("native-order")));

        ArgumentCaptor<Order> savedOrders = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, times(2)).save(savedOrders.capture());
        assertThat(existingOrder.getOrderSource()).isEqualTo(OrderSource.FLASH_TRADE);
        assertThat(savedOrders.getAllValues())
                .extracting(Order::getOrderSource)
                .containsExactly(OrderSource.FLASH_TRADE, OrderSource.BROKER);
        verify(syncStateRepository).save(argThat(state ->
                state.getStatus() == BrokerSyncStatus.SUCCESS
                        && state.getLastSuccessAt() != null));
    }

    @Test
    void successfulEmptyPositionSnapshotClearsExistingPositions() {
        PositionRepository positionRepository = mock(PositionRepository.class);
        BrokerSyncStateRepository syncStateRepository = mock(BrokerSyncStateRepository.class);
        when(syncStateRepository.findByBrokerAccountIdAndDataType(101L, BrokerSyncType.POSITIONS))
                .thenReturn(Optional.empty());

        PortfolioSnapshotPersistenceService service = new PortfolioSnapshotPersistenceService(
                mock(OrderRepository.class), positionRepository, syncStateRepository);
        service.saveTastytradePositions(
                user(), "account-1", 101L, BrokerPortfolio.builder().positions(List.of()).build());

        verify(positionRepository).deleteByUserIdAndAccountIdAndBrokerName(
                12L, "account-1", "TASTYTRADE");
        verify(syncStateRepository).save(argThat(state ->
                state.getStatus() == BrokerSyncStatus.SUCCESS));
    }

    @Test
    void incompletePositionSnapshotDoesNotDeleteExistingPositions() {
        PositionRepository positionRepository = mock(PositionRepository.class);
        PortfolioSnapshotPersistenceService service = new PortfolioSnapshotPersistenceService(
                mock(OrderRepository.class),
                positionRepository,
                mock(BrokerSyncStateRepository.class));

        assertThatThrownBy(() -> service.saveTastytradePositions(
                user(), "account-1", 101L, BrokerPortfolio.builder().positions(null).build()))
                .isInstanceOf(BrokerApiException.class);

        verify(positionRepository, never()).deleteByUserIdAndAccountIdAndBrokerName(
                any(), any(), any());
        verify(positionRepository, never()).deleteByUserIdAndAccountIdAndBrokerNameAndSymbolNotIn(
                any(), any(), any(), any());
    }

    private BrokerOrder brokerOrder(String externalOrderId) {
        return BrokerOrder.builder()
                .externalOrderId(externalOrderId)
                .symbol("AAPL")
                .side("BUY")
                .quantity(BigDecimal.ONE)
                .status("FILLED")
                .build();
    }

    private User user() {
        User user = new User();
        user.setId(12L);
        return user;
    }
}
