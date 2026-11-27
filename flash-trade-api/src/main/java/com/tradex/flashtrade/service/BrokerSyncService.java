package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.config.BrokerSyncProperties.AccountMapping;
import com.tradex.flashtrade.entity.*;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import com.tradex.flashtrade.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 券商数据同步服务
 * <p>
 * 职责：同步成交记录，并更新本系统下单记录的券商状态；不持久化券商持仓和其他来源的订单副本。
 * <p>
 * 配置示例（application-dev.yml）：
 * <pre>{@code
 * app:
 *   broker-sync:
 *     enabled: true
 *     interval-ms: 300000
 *     accounts:
 *       - userId: 1
 *         brokerName: SCHWAB
 *         accountId: dev-account-schwab-001
 * }</pre>
 */
@Service
public class BrokerSyncService {

    private static final Logger log = LoggerFactory.getLogger(BrokerSyncService.class);

    private final BrokerSyncProperties    properties;
    private final BrokerService           brokerService;
    private final UserRepository          userRepository;
    private final OrderRepository         orderRepository;
    private final TradeRepository         tradeRepository;
    private final Executor                executor;

    public BrokerSyncService(BrokerSyncProperties properties,
                             BrokerService brokerService,
                             UserRepository userRepository,
                             OrderRepository orderRepository,
                             TradeRepository tradeRepository,
                             @Qualifier("brokerTaskExecutor") Executor executor) {
        this.properties         = properties;
        this.brokerService      = brokerService;
        this.userRepository     = userRepository;
        this.orderRepository    = orderRepository;
        this.tradeRepository    = tradeRepository;
        this.executor           = executor;
    }

    /**
     * 定时同步所有已配置的券商账户。
     * 同步间隔由 {@code app.broker-sync.interval-ms} 控制（默认 5 分钟）。
     */
    @Scheduled(fixedDelayString = "${app.broker-sync.interval-ms:300000}")
    public void syncAll() {
        if (!properties.isEnabled()) {
            log.debug("BrokerSync is disabled, skipping.");
            return;
        }
        List<AccountMapping> accounts = properties.getAccounts();
        if (accounts.isEmpty()) {
            log.debug("No broker accounts configured for sync.");
            return;
        }
        log.info("Starting broker sync for {} account(s).", accounts.size());
        List<CompletableFuture<Void>> futures = accounts.stream()
                .map(mapping -> CompletableFuture.runAsync(() -> {
                    try {
                        syncAccount(mapping);
                    } catch (Exception e) {
                        log.error("Failed to sync broker={} accountId={}: {}",
                                mapping.getBrokerName(), mapping.getAccountId(), e.getMessage(), e);
                    }
                }, executor))
                .toList();
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        log.info("Broker sync completed.");
    }

    @Transactional
    public void syncAccount(AccountMapping mapping) {
        User user = userRepository.findById(mapping.getUserId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Sync config error: userId=" + mapping.getUserId() + " not found"));

        log.debug("Syncing broker={} accountId={} userId={}",
                mapping.getBrokerName(), mapping.getAccountId(), mapping.getUserId());

        syncOrders(user, mapping);
        syncTrades(user, mapping);
    }

    // -------------------------------------------------------------------------
    //  委托同步
    // -------------------------------------------------------------------------

    private void syncOrders(User user, AccountMapping mapping) {
        List<BrokerOrder> brokerOrders;
        try {
            brokerOrders = brokerService.getOrders(mapping.getBrokerName(), mapping.getAccountId());
        } catch (Exception e) {
            log.warn("Cannot fetch orders from broker={}: {}", mapping.getBrokerName(), e.getMessage());
            return;
        }

        int updatedOrderCount = 0;
        for (BrokerOrder bo : brokerOrders) {
            if (bo == null || bo.getExternalOrderId() == null || bo.getExternalOrderId().isBlank()) {
                continue;
            }
            OrderStatus status = parseOrderStatus(bo.getStatus());
            if (status == null) {
                log.warn("Skipping broker order with unsupported status broker={}",
                        mapping.getBrokerName());
                continue;
            }
            Order order = orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                    user.getId(), mapping.getAccountId(), mapping.getBrokerName(), bo.getExternalOrderId())
                    .orElse(null);
            if (order == null || order.getBrokerAccountId() == null) {
                continue;
            }
            order.setStatus(status);
            if (bo.getFilledAt() != null) {
                order.setFilledAt(bo.getFilledAt());
            }
            orderRepository.save(order);
            updatedOrderCount++;
        }
        log.debug("Updated {} system order status(es) for broker={}",
                updatedOrderCount, mapping.getBrokerName());
    }

    private OrderStatus parseOrderStatus(String status) {
        if (status == null || status.isBlank()) return null;
        try {
            return OrderStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    // -------------------------------------------------------------------------
    //  成交同步
    // -------------------------------------------------------------------------

    private void syncTrades(User user, AccountMapping mapping) {
        boolean incrementalSync;
        try {
            incrementalSync = brokerService.supportsIncrementalTradeSync(mapping.getBrokerName());
        } catch (Exception e) {
            log.warn("Cannot resolve trade sync strategy for broker={}: {}",
                    mapping.getBrokerName(), e.getMessage());
            return;
        }
        LocalDate startDate = incrementalSync
                ? tradeRepository.findFirstByUserIdAndAccountIdAndBrokerNameOrderByTradedAtDesc(
                        user.getId(), mapping.getAccountId(), mapping.getBrokerName())
                    .map(Trade::getTradedAt)
                    .map(tradedAt -> tradedAt.toLocalDate().minusDays(2))
                    .orElse(null)
                : null;
        List<BrokerTrade> brokerTrades;
        try {
            brokerTrades = incrementalSync
                    ? brokerService.getTradesSince(mapping.getBrokerName(), mapping.getAccountId(), startDate)
                    : brokerService.getTrades(mapping.getBrokerName(), mapping.getAccountId());
        } catch (Exception e) {
            log.warn("Cannot fetch trades from broker={}: {}", mapping.getBrokerName(), e.getMessage());
            return;
        }

        for (BrokerTrade bt : brokerTrades) {
            Trade trade = (bt.getExternalTradeId() != null)
                    ? tradeRepository.findByExternalTradeIdAndBrokerName(
                            bt.getExternalTradeId(), mapping.getBrokerName())
                        .orElse(new Trade())
                    : new Trade();

            trade.setUser(user);
            trade.setAccountId(mapping.getAccountId());
            trade.setSymbol(bt.getSymbol());
            trade.setSide(OrderSide.valueOf(bt.getSide()));
            trade.setQuantity(bt.getQuantity());
            trade.setPrice(bt.getPrice());
            trade.setCommission(bt.getCommission() != null ? bt.getCommission() : BigDecimal.ZERO);
            trade.setBrokerName(mapping.getBrokerName());
            trade.setExternalTradeId(bt.getExternalTradeId());
            trade.setTradedAt(bt.getTradedAt() != null ? bt.getTradedAt() : LocalDateTime.now());

            // 若存在对应委托则关联
            if (bt.getExternalOrderId() != null) {
                orderRepository.findByExternalOrderIdAndBrokerName(
                        bt.getExternalOrderId(), mapping.getBrokerName())
                        .ifPresent(trade::setOrder);
            }

            tradeRepository.save(trade);
        }
        log.debug("Synced {} trade(s) for broker={}", brokerTrades.size(), mapping.getBrokerName());
    }
}
