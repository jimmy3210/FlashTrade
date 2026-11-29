package com.tradex.flashtrade.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.config.BrokerSyncProperties.AccountMapping;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import com.tradex.flashtrade.repository.UserRepository;

class BrokerSyncServiceTest {

    @Test
    void syncImportsTastytradeOrdersAndPersistsThePositionSnapshot() {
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
        when(brokerService.getPortfolio("TASTYTRADE", "sandbox-account"))
                .thenReturn(com.tradex.flashtrade.broker.dto.BrokerPortfolio.builder()
                        .accountId("sandbox-account")
                        .brokerName("TASTYTRADE")
                        .positions(List.of())
                        .build());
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
        brokerAccount.setBrokerCode("TASTYTRADE");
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
        BrokerSyncService syncService = new BrokerSyncService(
                new BrokerSyncProperties(),
                brokerService,
                brokerAccountService,
                persistenceService,
                userRepository,
                orderRepository,
                tradeRepository,
                Runnable::run);

        syncService.syncAccount(mapping);

        verify(persistenceService).saveTastytradeOrders(
                eq(user), eq("sandbox-account"), eq(101L), anyList());
        verify(persistenceService).saveTastytradePositions(
                eq(user), eq("sandbox-account"), eq(101L), any());
        verify(brokerService).getTradesSince(
                "TASTYTRADE", "sandbox-account", LocalDate.of(2026, 1, 8));
        verify(tradeRepository, never()).save(org.mockito.ArgumentMatchers.any(Trade.class));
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
        when(brokerService.getTrades("SCHWAB", "schwab-account")).thenReturn(List.of());

        User user = new User();
        user.setId(12L);
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        OrderRepository orderRepository = mock(OrderRepository.class);
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                12L, "schwab-account", "SCHWAB", "external-only-order"))
                .thenReturn(Optional.empty());
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);
        PortfolioSnapshotPersistenceService persistenceService =
                mock(PortfolioSnapshotPersistenceService.class);

        BrokerSyncService syncService = new BrokerSyncService(
                new BrokerSyncProperties(),
                brokerService,
                brokerAccountService,
                persistenceService,
                userRepository,
                orderRepository,
                mock(TradeRepository.class),
                Runnable::run);

        syncService.syncAccount(mapping);

        verify(orderRepository, never()).save(any(Order.class));
        verify(persistenceService, never()).saveTastytradeOrders(
                any(), anyString(), any(), anyList());
        verify(brokerAccountService, never()).findActiveBoundTastytradeAccountForSync(
                any(), anyString());
    }
}
