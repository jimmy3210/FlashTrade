package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.config.BrokerSyncProperties.AccountMapping;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.*;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import com.tradex.flashtrade.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 券商数据同步服务
 * <p>
 * 职责：同步券商成交；将 Tastytrade 订单和持仓保存为客户端读取快照。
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
    private static final long ON_DEMAND_SYNC_COOLDOWN_MILLIS = 30_000;

    private final BrokerSyncProperties    properties;
    private final BrokerService           brokerService;
    private final BrokerAccountService    brokerAccountService;
    private final PortfolioSnapshotPersistenceService snapshotPersistenceService;
    private final UserRepository          userRepository;
    private final OrderRepository         orderRepository;
    private final TradeRepository         tradeRepository;
    private final Executor                executor;
    private final Set<String>             activeSyncs = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Long> lastSyncRequests = new ConcurrentHashMap<>();

    public BrokerSyncService(BrokerSyncProperties properties,
                             BrokerService brokerService,
                             BrokerAccountService brokerAccountService,
                             PortfolioSnapshotPersistenceService snapshotPersistenceService,
                             UserRepository userRepository,
                             OrderRepository orderRepository,
                             TradeRepository tradeRepository,
                             @Qualifier("brokerTaskExecutor") Executor executor) {
        this.properties         = properties;
        this.brokerService      = brokerService;
        this.brokerAccountService = brokerAccountService;
        this.snapshotPersistenceService = snapshotPersistenceService;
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
        List<AccountMapping> accounts = new ArrayList<>();
        properties.getAccounts().stream()
                .filter(mapping -> mapping != null
                        && !"TASTYTRADE".equalsIgnoreCase(mapping.getBrokerName()))
                .forEach(accounts::add);
        try {
            brokerAccountService.getActiveBoundTastytradeAccountsForSync().stream()
                    .map(this::toAccountMapping)
                    .forEach(accounts::add);
        } catch (Exception exception) {
            log.error("Could not load active Tastytrade account mappings ({})",
                    exception.getClass().getSimpleName());
        }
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
                        log.error("Failed to sync broker={} errorType={}",
                                mapping.getBrokerName(), e.getClass().getSimpleName());
                    }
                }, executor))
                .toList();
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        log.info("Broker sync completed.");
    }

    public void syncAccount(AccountMapping mapping) {
        if (mapping == null || mapping.getUserId() == null) {
            throw new IllegalArgumentException("Broker sync mapping must include a user ID");
        }
        User user = userRepository.findById(mapping.getUserId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Sync config error: userId=" + mapping.getUserId() + " not found"));
        AccountMapping resolvedMapping = resolveMapping(user, mapping);
        String syncKey = resolvedMapping.getBrokerAccountId() == null
                ? resolvedMapping.getBrokerName() + ":" + resolvedMapping.getAccountId()
                : "account:" + resolvedMapping.getBrokerAccountId();
        if (!activeSyncs.add(syncKey)) {
            log.debug("Skipping overlapping broker sync ({})", syncKey);
            return;
        }

        try {
            log.debug("Syncing broker={}", resolvedMapping.getBrokerName());

            syncOrders(user, resolvedMapping);
            if ("TASTYTRADE".equalsIgnoreCase(resolvedMapping.getBrokerName())) {
                syncPositions(user, resolvedMapping);
            }
            syncTrades(user, resolvedMapping);
        } finally {
            activeSyncs.remove(syncKey);
        }
    }

    public void requestCurrentTastytradeAccountSync(Long userId, String accountId) {
        if (!properties.isEnabled()) {
            return;
        }
        BrokerAccountDto account = brokerAccountService
                .findActiveBoundTastytradeAccountForSync(userId, accountId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No active Tastytrade account is bound to the user"));
        AccountMapping mapping = toAccountMapping(account);
        String syncKey = "account:" + account.getId();
        long now = System.currentTimeMillis();
        AtomicBoolean scheduled = new AtomicBoolean();
        lastSyncRequests.compute(syncKey, (key, previous) -> {
            if (previous == null || now - previous >= ON_DEMAND_SYNC_COOLDOWN_MILLIS) {
                scheduled.set(true);
                return now;
            }
            return previous;
        });
        if (!scheduled.get() || activeSyncs.contains(syncKey)) {
            return;
        }
        snapshotPersistenceService.markRunning(account.getId(), BrokerSyncType.ORDERS);
        snapshotPersistenceService.markRunning(account.getId(), BrokerSyncType.POSITIONS);
        try {
            executor.execute(() -> {
                try {
                    syncAccount(mapping);
                } catch (Exception exception) {
                    log.warn("On-demand Tastytrade sync failed ({})",
                            exception.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException exception) {
            snapshotPersistenceService.markFailed(
                    account.getId(), BrokerSyncType.ORDERS, exception);
            snapshotPersistenceService.markFailed(
                    account.getId(), BrokerSyncType.POSITIONS, exception);
            throw exception;
        }
    }

    // -------------------------------------------------------------------------
    //  委托同步
    // -------------------------------------------------------------------------

    private void syncOrders(User user, AccountMapping mapping) {
        if ("TASTYTRADE".equalsIgnoreCase(mapping.getBrokerName())) {
            syncTastytradeOrders(user, mapping);
            return;
        }

        List<BrokerOrder> brokerOrders;
        try {
            brokerOrders = brokerService.getOrders(mapping.getBrokerName(), mapping.getAccountId());
        } catch (Exception e) {
            log.warn("Cannot fetch orders from broker={} errorType={}",
                    mapping.getBrokerName(), e.getClass().getSimpleName());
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

    private void syncTastytradeOrders(User user, AccountMapping mapping) {
        snapshotPersistenceService.markRunning(
                mapping.getBrokerAccountId(), BrokerSyncType.ORDERS);
        try {
            LocalDate startDate = snapshotPersistenceService
                    .getLastSuccessfulAt(mapping.getBrokerAccountId(), BrokerSyncType.ORDERS)
                    .map(LocalDateTime::toLocalDate)
                    .map(lastSyncedDate -> lastSyncedDate.minusDays(2))
                    .orElse(null);
            List<BrokerOrder> brokerOrders = startDate == null
                    ? brokerService.getOrders(mapping.getBrokerName(), mapping.getAccountId())
                    : brokerService.getOrdersSince(
                            mapping.getBrokerName(), mapping.getAccountId(), startDate);
            if (brokerOrders == null) {
                throw new IllegalStateException("Tastytrade orders response was null");
            }
            List<Order> openOrders = orderRepository
                    .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                            user.getId(),
                            mapping.getAccountId(),
                            mapping.getBrokerName(),
                            List.of(
                                    OrderStatus.PENDING,
                                    OrderStatus.PARTIALLY_FILLED,
                                    OrderStatus.UNKNOWN));
            Set<String> returnedOrderIds = brokerOrders.stream()
                            .filter(order -> order != null && order.getExternalOrderId() != null)
                            .map(BrokerOrder::getExternalOrderId)
                            .collect(java.util.stream.Collectors.toSet());
            List<BrokerOrder> completeOrders = new ArrayList<>(brokerOrders);
            for (Order openOrder : openOrders) {
                String externalOrderId = openOrder.getExternalOrderId();
                if (externalOrderId != null && !externalOrderId.isBlank()
                        && !returnedOrderIds.contains(externalOrderId)) {
                    completeOrders.add(brokerService.getOrderStatus(
                            mapping.getBrokerName(), mapping.getAccountId(), externalOrderId));
                }
            }
            snapshotPersistenceService.saveTastytradeOrders(
                    user, mapping.getAccountId(), mapping.getBrokerAccountId(), completeOrders);
        } catch (Exception exception) {
            snapshotPersistenceService.markFailed(
                    mapping.getBrokerAccountId(), BrokerSyncType.ORDERS, exception);
            log.warn("Tastytrade order sync failed ({})",
                    exception.getClass().getSimpleName());
        }
    }

    private void syncPositions(User user, AccountMapping mapping) {
        snapshotPersistenceService.markRunning(
                mapping.getBrokerAccountId(), BrokerSyncType.POSITIONS);
        try {
            var portfolio = brokerService.getPortfolio(
                    mapping.getBrokerName(), mapping.getAccountId());
            snapshotPersistenceService.saveTastytradePositions(
                    user, mapping.getAccountId(), mapping.getBrokerAccountId(), portfolio);
        } catch (Exception exception) {
            snapshotPersistenceService.markFailed(
                    mapping.getBrokerAccountId(), BrokerSyncType.POSITIONS, exception);
            log.warn("Tastytrade position sync failed ({})",
                    exception.getClass().getSimpleName());
        }
    }

    private AccountMapping resolveMapping(User user, AccountMapping mapping) {
        if (!"TASTYTRADE".equalsIgnoreCase(mapping.getBrokerName())) {
            return mapping;
        }
        BrokerAccountDto account = brokerAccountService
                .findActiveBoundTastytradeAccountForSync(user.getId(), mapping.getAccountId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Tastytrade sync mapping is not the user's active bound account"));
        if (mapping.getBrokerAccountId() != null
                && !mapping.getBrokerAccountId().equals(account.getId())) {
            throw new IllegalArgumentException("Tastytrade sync mapping account ID is stale");
        }
        mapping.setBrokerAccountId(account.getId());
        return mapping;
    }

    private AccountMapping toAccountMapping(BrokerAccountDto account) {
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(account.getCurrentBindingUserId());
        mapping.setBrokerName("TASTYTRADE");
        mapping.setAccountId(account.getAccountNo());
        mapping.setBrokerAccountId(account.getId());
        return mapping;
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
            log.warn("Cannot resolve trade sync strategy for broker={} errorType={}",
                    mapping.getBrokerName(), e.getClass().getSimpleName());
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
            log.warn("Cannot fetch trades from broker={} errorType={}",
                    mapping.getBrokerName(), e.getClass().getSimpleName());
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
                orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                        user.getId(),
                        mapping.getAccountId(),
                        mapping.getBrokerName(),
                        bt.getExternalOrderId())
                        .ifPresent(trade::setOrder);
            }

            tradeRepository.save(trade);
        }
        log.debug("Synced {} trade(s) for broker={}", brokerTrades.size(), mapping.getBrokerName());
    }
}
