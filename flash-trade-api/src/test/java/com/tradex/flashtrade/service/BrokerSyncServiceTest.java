package com.tradex.flashtrade.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.config.BrokerSyncProperties.AccountMapping;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import com.tradex.flashtrade.repository.UserRepository;

class BrokerSyncServiceTest {

    @Test
    void syncUpdatesOnlySystemOwnedOrdersAndDoesNotImportBrokerOrderHistory() {
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(12L);
        mapping.setBrokerName("TASTYTRADE");
        mapping.setAccountId("sandbox-account");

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
        Order systemOrder = new Order();
        systemOrder.setBrokerAccountId(101L);
        systemOrder.setStatus(OrderStatus.PENDING);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                12L, "sandbox-account", "TASTYTRADE", "order-1"))
                .thenReturn(Optional.of(systemOrder));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                12L, "sandbox-account", "TASTYTRADE", "external-only-order"))
                .thenReturn(Optional.empty());
        TradeRepository tradeRepository = mock(TradeRepository.class);
        Trade latestTrade = new Trade();
        latestTrade.setTradedAt(LocalDateTime.of(2026, 1, 10, 14, 30));
        when(tradeRepository.findFirstByUserIdAndAccountIdAndBrokerNameOrderByTradedAtDesc(
                12L, "sandbox-account", "TASTYTRADE"))
                .thenReturn(Optional.of(latestTrade));
        when(brokerService.getTradesSince(
                "TASTYTRADE", "sandbox-account", LocalDate.of(2026, 1, 8))).thenReturn(List.of());
        BrokerSyncService syncService = new BrokerSyncService(
                new BrokerSyncProperties(),
                brokerService,
                userRepository,
                orderRepository,
                tradeRepository,
                Runnable::run);

        syncService.syncAccount(mapping);

        verify(brokerService).getTradesSince(
                "TASTYTRADE", "sandbox-account", LocalDate.of(2026, 1, 8));
        ArgumentCaptor<Order> savedOrder = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(savedOrder.capture());
        org.assertj.core.api.Assertions.assertThat(savedOrder.getValue().getStatus())
                .isEqualTo(OrderStatus.EXPIRED);
        verify(orderRepository, never()).findByExternalOrderIdAndBrokerName(
                "external-only-order", "TASTYTRADE");
        verify(tradeRepository, never()).save(org.mockito.ArgumentMatchers.any(Trade.class));
    }
}
