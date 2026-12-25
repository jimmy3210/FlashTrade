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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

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
    private static final ZoneId TASTYTRADE_ZONE = ZoneId.of("America/New_York");
    private static final LocalTime PREVIOUS_DAY_ORDER_LOOKBACK_END = LocalTime.of(0, 10);
    private static final Duration STALE_ORDER_RETRY_INTERVAL = Duration.ofMinutes(1);

    private static final class PositionRefreshState {
        private boolean inProgress;
        private boolean requestedAgain;
    }

    private final BrokerSyncProperties    properties;
    private final BrokerService           brokerService;
    private final BrokerAccountService    brokerAccountService;
    private final PortfolioSnapshotPersistenceService snapshotPersistenceService;
    private final BrokerAccountBalanceSyncService balanceSyncService;
    private final UserRepository          userRepository;
    private final OrderRepository         orderRepository;
    private final TradeRepository         tradeRepository;
    private final PositionLifecycleService positionLifecycleService;
    private final PlatformFeePolicy platformFeePolicy;
    private final Executor                executor;
    private final SimpMessagingTemplate   messagingTemplate;
    private final PositionPushService     positionPushService;
    private final Clock                  clock;
    private final Set<String>             activeSyncs = ConcurrentHashMap.newKeySet();
    private final Set<String>             syncRequestedWhileActive = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Long> lastSyncRequests = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> lastOrderSyncRequests =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Instant> lastStaleOrderPolls =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> positionSyncLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, PositionRefreshState> positionRefreshStates =
            new ConcurrentHashMap<>();
    private final AtomicInteger positionAccountCursor = new AtomicInteger();

    @Autowired
    public BrokerSyncService(BrokerSyncProperties properties,
                             BrokerService brokerService,
                             BrokerAccountService brokerAccountService,
                             PortfolioSnapshotPersistenceService snapshotPersistenceService,
                             BrokerAccountBalanceSyncService balanceSyncService,
                             UserRepository userRepository,
                             OrderRepository orderRepository,
                             TradeRepository tradeRepository,
                             PositionLifecycleService positionLifecycleService,
                             PlatformFeePolicy platformFeePolicy,
                             SimpMessagingTemplate messagingTemplate,
                             @Lazy PositionPushService positionPushService,
                             @Qualifier("brokerTaskExecutor") Executor executor) {
        this(properties, brokerService, brokerAccountService, snapshotPersistenceService,
                balanceSyncService, userRepository, orderRepository, tradeRepository,
                positionLifecycleService, platformFeePolicy, messagingTemplate, positionPushService,
                executor, Clock.systemUTC());
    }

    BrokerSyncService(BrokerSyncProperties properties,
                      BrokerService brokerService,
                      BrokerAccountService brokerAccountService,
                      PortfolioSnapshotPersistenceService snapshotPersistenceService,
                      BrokerAccountBalanceSyncService balanceSyncService,
                      UserRepository userRepository,
                      OrderRepository orderRepository,
                      TradeRepository tradeRepository,
                      PositionLifecycleService positionLifecycleService,
                      PlatformFeePolicy platformFeePolicy,
                      SimpMessagingTemplate messagingTemplate,
                      PositionPushService positionPushService,
                      Executor executor,
                      Clock clock) {
        this.properties         = properties;
        this.brokerService      = brokerService;
        this.brokerAccountService = brokerAccountService;
        this.snapshotPersistenceService = snapshotPersistenceService;
        this.balanceSyncService = balanceSyncService;
        this.userRepository     = userRepository;
        this.orderRepository    = orderRepository;
        this.tradeRepository    = tradeRepository;
        this.positionLifecycleService = positionLifecycleService;
        this.platformFeePolicy = platformFeePolicy;
        this.messagingTemplate  = messagingTemplate;
        this.positionPushService = positionPushService;
        this.executor           = executor;
        this.clock              = clock;
    }

    BrokerSyncService(BrokerSyncProperties properties,
                      BrokerService brokerService,
                      BrokerAccountService brokerAccountService,
                      PortfolioSnapshotPersistenceService snapshotPersistenceService,
                      BrokerAccountBalanceSyncService balanceSyncService,
                      UserRepository userRepository,
                      OrderRepository orderRepository,
                      TradeRepository tradeRepository,
                      PositionLifecycleService positionLifecycleService,
                      SimpMessagingTemplate messagingTemplate,
                      PositionPushService positionPushService,
                      Executor executor,
                      Clock clock) {
        this(properties, brokerService, brokerAccountService, snapshotPersistenceService,
                balanceSyncService, userRepository, orderRepository, tradeRepository,
                positionLifecycleService, new PlatformFeePolicy(new BigDecimal("0.004")),
                messagingTemplate, positionPushService, executor, clock);
    }

    BrokerSyncService(BrokerSyncProperties properties,
                      BrokerService brokerService,
                      BrokerAccountService brokerAccountService,
                      PortfolioSnapshotPersistenceService snapshotPersistenceService,
                      BrokerAccountBalanceSyncService balanceSyncService,
                      UserRepository userRepository,
                      OrderRepository orderRepository,
                      TradeRepository tradeRepository,
                      PositionLifecycleService positionLifecycleService,
                      SimpMessagingTemplate messagingTemplate,
                      PositionPushService positionPushService,
                      Executor executor) {
        this(properties, brokerService, brokerAccountService, snapshotPersistenceService,
                balanceSyncService, userRepository, orderRepository, tradeRepository,
                positionLifecycleService, new PlatformFeePolicy(new BigDecimal("0.004")),
                messagingTemplate, positionPushService, executor, Clock.systemUTC());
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

    @Scheduled(fixedDelayString = "${app.broker-sync.order-poll-interval-ms:3000}")
    public void syncPendingTastytradeOrders() {
        if (!properties.isEnabled()) {
            return;
        }

        List<BrokerAccountDto> accounts;
        try {
            accounts = brokerAccountService.getActiveBoundTastytradeAccountsForSync();
        } catch (Exception exception) {
            log.error("Could not load active Tastytrade accounts for order polling ({})",
                    exception.getClass().getSimpleName());
            return;
        }

        for (BrokerAccountDto account : accounts) {
            try {
                AccountMapping mapping = toAccountMapping(account);
                if (hasOrdersAwaitingBrokerUpdate(mapping)) {
                    syncPendingTastytradeOrders(mapping);
                }
            } catch (Exception exception) {
                log.warn("Tastytrade order polling failed ({})",
                        exception.getClass().getSimpleName());
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.broker-sync.position-poll-interval-ms:3000}")
    public void syncTastytradePositions() {
        if (!properties.isEnabled()) {
            return;
        }
        List<AccountMapping> accounts;
        try {
            accounts = brokerAccountService.getActiveBoundTastytradeAccountsForSync().stream()
                    .map(this::toAccountMapping)
                    .toList();
        } catch (RuntimeException exception) {
            log.warn("Could not load active accounts for position polling ({})",
                    exception.getClass().getSimpleName());
            return;
        }
        if (accounts.isEmpty()) {
            return;
        }
        int index = Math.floorMod(positionAccountCursor.getAndIncrement(), accounts.size());
        requestTastytradePositionRefresh(accounts.get(index), false, false);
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

            if ("TASTYTRADE".equalsIgnoreCase(resolvedMapping.getBrokerName())) {
                balanceSyncService.requestRefresh(
                        user.getId(),
                        resolvedMapping.getBrokerAccountId(),
                        resolvedMapping.getAccountId(),
                        resolvedMapping.getBrokerName(),
                        resolvedMapping.getApiEnvironment());
            }
            syncOrders(user, resolvedMapping);
            syncTrades(user, resolvedMapping);
        } finally {
            finishSync(syncKey, resolvedMapping);
        }
    }

    private void syncPendingTastytradeOrders(AccountMapping mapping) {
        User user = userRepository.findById(mapping.getUserId()).orElse(null);
        if (user == null) {
            log.warn("Skipping order polling because bound user is missing");
            return;
        }

        AccountMapping resolvedMapping;
        try {
            resolvedMapping = resolveMapping(user, mapping);
        } catch (IllegalArgumentException exception) {
            log.warn("Skipping Tastytrade order polling because account binding changed");
            return;
        }

        String syncKey = "account:" + resolvedMapping.getBrokerAccountId();
        if (!activeSyncs.add(syncKey)) {
            return;
        }
        try {
            if (syncTastytradeOrders(user, resolvedMapping)) {
                requestTastytradePositionRefresh(resolvedMapping);
            }
        } finally {
            finishSync(syncKey, resolvedMapping);
        }
    }

    private void finishSync(String syncKey, AccountMapping mapping) {
        activeSyncs.remove(syncKey);
        if (syncRequestedWhileActive.remove(syncKey)) {
            lastSyncRequests.remove(syncKey);
            requestCurrentTastytradeAccountSync(mapping.getUserId(), mapping.getAccountId());
        }
    }

    private boolean hasOrdersAwaitingBrokerUpdate(AccountMapping mapping) {
        return orderRepository
                .findFirstByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        mapping.getUserId(),
                        mapping.getAccountId(),
                        mapping.getBrokerName(),
                        List.of(
                                OrderStatus.PENDING,
                                OrderStatus.PARTIALLY_FILLED,
                                OrderStatus.UNKNOWN))
                .isPresent();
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
        boolean forceForNewOrder = hasUnsyncedOrder(mapping, syncKey);
        long now = System.currentTimeMillis();
        AtomicBoolean scheduled = new AtomicBoolean();
        lastSyncRequests.compute(syncKey, (key, previous) -> {
            if (forceForNewOrder || previous == null
                    || now - previous >= ON_DEMAND_SYNC_COOLDOWN_MILLIS) {
                scheduled.set(true);
                return now;
            }
            return previous;
        });
        if (!scheduled.get()) {
            return;
        }
        if (activeSyncs.contains(syncKey)) {
            if (forceForNewOrder) {
                syncRequestedWhileActive.add(syncKey);
            }
            return;
        }
        snapshotPersistenceService.markRunning(account.getId(), BrokerSyncType.ORDERS);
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
            throw exception;
        }
    }

    public void requestTastytradePositionRefresh(AccountMapping mapping) {
        requestTastytradePositionRefresh(mapping, true, true);
    }

    private void requestTastytradePositionRefresh(
            AccountMapping mapping, boolean refreshBalance, boolean queueIfBusy) {
        if (!properties.isEnabled()) {
            return;
        }
        if (mapping == null || mapping.getUserId() == null
                || mapping.getAccountId() == null || mapping.getAccountId().isBlank()
                || !"TASTYTRADE".equalsIgnoreCase(mapping.getBrokerName())) {
            throw new IllegalArgumentException("Tastytrade position refresh mapping is incomplete");
        }

        String syncKey = positionSyncKey(mapping);
        PositionRefreshState state = positionRefreshStates.computeIfAbsent(
                syncKey, ignored -> new PositionRefreshState());
        synchronized (state) {
            if (state.inProgress) {
                state.requestedAgain |= queueIfBusy;
                return;
            }
            state.inProgress = true;
        }
        scheduleTastytradePositionRefresh(mapping, state, refreshBalance);
    }

    private void scheduleTastytradePositionRefresh(
            AccountMapping mapping, PositionRefreshState state, boolean refreshBalance) {
        try {
            executor.execute(() -> {
                try {
                    User user = userRepository.findById(mapping.getUserId())
                            .orElseThrow(() -> new IllegalArgumentException(
                                    "Sync config user is no longer available"));
                    AccountMapping resolvedMapping = resolveMapping(user, mapping);
                    if (refreshBalance) {
                        try {
                            balanceSyncService.requestRefresh(
                                    user.getId(),
                                    resolvedMapping.getBrokerAccountId(),
                                    resolvedMapping.getAccountId(),
                                    resolvedMapping.getBrokerName(),
                                    resolvedMapping.getApiEnvironment());
                        } catch (RuntimeException exception) {
                            log.warn("Tastytrade balance refresh scheduling failed ({})",
                                    exception.getClass().getSimpleName());
                        }
                    }
                    syncPositions(user, resolvedMapping).whenComplete(
                            (ignored, exception) -> finishPositionRefresh(
                                    mapping, state, exception));
                    return;
                } catch (Exception exception) {
                    if (mapping.getBrokerAccountId() != null) {
                        snapshotPersistenceService.markFailed(
                                mapping.getBrokerAccountId(), BrokerSyncType.POSITIONS, exception);
                    }
                    log.warn("Tastytrade position refresh failed ({})",
                            exception.getClass().getSimpleName());
                }
                finishPositionRefresh(mapping, state, null);
            });
        } catch (RuntimeException exception) {
            synchronized (state) {
                state.inProgress = false;
                state.requestedAgain = false;
            }
            throw exception;
        }
    }

    private void finishPositionRefresh(
            AccountMapping mapping, PositionRefreshState state, Throwable failure) {
        if (failure != null) {
            log.warn("Asynchronous Tastytrade position persistence failed ({})",
                    failure.getClass().getSimpleName());
        }
        boolean refreshAgain;
        synchronized (state) {
            refreshAgain = state.requestedAgain;
            state.requestedAgain = false;
            if (!refreshAgain) {
                state.inProgress = false;
            }
        }
        if (refreshAgain) {
            try {
                scheduleTastytradePositionRefresh(mapping, state, true);
            } catch (RuntimeException exception) {
                log.warn("Could not schedule coalesced Tastytrade position refresh ({})",
                        exception.getClass().getSimpleName());
            }
        }
    }

    private boolean hasUnsyncedOrder(AccountMapping mapping, String syncKey) {
        Order latestOrder = orderRepository
                .findFirstByUserIdAndAccountIdAndBrokerNameOrderByCreatedAtDesc(
                        mapping.getUserId(), mapping.getAccountId(), mapping.getBrokerName())
                .orElse(null);
        if (latestOrder == null) {
            return false;
        }
        LocalDateTime lastSuccessfulAt = snapshotPersistenceService
                .getLastSuccessfulAt(mapping.getBrokerAccountId(), BrokerSyncType.ORDERS)
                .orElse(null);
        LocalDateTime createdAt = latestOrder.getCreatedAt();
        if (lastSuccessfulAt != null && createdAt != null
                && !createdAt.isAfter(lastSuccessfulAt)) {
            return false;
        }

        String requestToken = latestOrder.getId() == null
                ? String.valueOf(createdAt) : latestOrder.getId().toString();
        AtomicBoolean isNewOrder = new AtomicBoolean();
        lastOrderSyncRequests.compute(syncKey, (key, previous) -> {
            if (!requestToken.equals(previous)) {
                isNewOrder.set(true);
                return requestToken;
            }
            return previous;
        });
        return isNewOrder.get();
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
            if (bo.getFilledQuantity() != null) {
                order.setFilledQuantity(bo.getFilledQuantity());
            }
            if (bo.getAverageFillPrice() != null) {
                order.setAveragePrice(bo.getAverageFillPrice());
            }
            if (bo.getFilledAt() != null) {
                order.setFilledAt(bo.getFilledAt());
            }
            orderRepository.save(order);
            updatedOrderCount++;
        }
        log.debug("Updated {} system order status(es) for broker={}",
                updatedOrderCount, mapping.getBrokerName());
    }

    private boolean syncTastytradeOrders(User user, AccountMapping mapping) {
        try {
            Instant now = clock.instant();
            LocalDate today = now.atZone(TASTYTRADE_ZONE).toLocalDate();
            List<Order> openOrders = orderRepository
                    .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                            user.getId(),
                            mapping.getAccountId(),
                            mapping.getBrokerName(),
                            List.of(
                                    OrderStatus.PENDING,
                                    OrderStatus.PARTIALLY_FILLED,
                                    OrderStatus.UNKNOWN));
            LocalDate earliestOlderOrderDate = openOrders.stream()
                    .map(Order::getCreatedAt)
                    .filter(createdAt -> createdAt != null)
                    .map(LocalDateTime::toLocalDate)
                    .filter(createdDate -> createdDate.isBefore(today))
                    .min(LocalDate::compareTo)
                    .orElse(null);
            boolean hasCurrentDayOpenOrders = openOrders.stream()
                    .map(Order::getCreatedAt)
                    .filter(createdAt -> createdAt != null)
                    .map(LocalDateTime::toLocalDate)
                    .anyMatch(createdDate -> !createdDate.isBefore(today));
            boolean withinGraceWindow = isWithinPreviousDayOrderGraceWindow(now);
            boolean retryingOlderOrders = earliestOlderOrderDate != null
                    && (withinGraceWindow
                            || shouldPollOlderOrders(mapping, now));
            if (earliestOlderOrderDate != null
                    && !retryingOlderOrders
                    && !hasCurrentDayOpenOrders) {
                return false;
            }
            LocalDate startDate = retryingOlderOrders
                    ? earliestOlderOrderDate
                    : today;

            snapshotPersistenceService.markRunning(
                    mapping.getBrokerAccountId(), BrokerSyncType.ORDERS);
            List<BrokerOrder> brokerOrders = brokerService.getOrdersSince(
                    mapping.getBrokerName(), mapping.getAccountId(), startDate);
            if (brokerOrders == null) {
                throw new IllegalStateException("Tastytrade orders response was null");
            }
            boolean containsFill = brokerOrders.stream()
                    .filter(order -> order != null)
                    .anyMatch(order -> "FILLED".equalsIgnoreCase(order.getStatus())
                            || "PARTIALLY_FILLED".equalsIgnoreCase(order.getStatus())
                            || (order.getFilledQuantity() != null
                                    && order.getFilledQuantity().signum() > 0));
            boolean snapshotChanged = snapshotPersistenceService.saveTastytradeOrders(
                    user, mapping.getAccountId(), mapping.getBrokerAccountId(), brokerOrders);
            if (snapshotChanged) {
                notifyOrdersUpdated(user);
            }
            return snapshotChanged && containsFill;
        } catch (Exception exception) {
            snapshotPersistenceService.markFailed(
                    mapping.getBrokerAccountId(), BrokerSyncType.ORDERS, exception);
            log.warn("Tastytrade order sync failed ({})",
                    exception.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean isWithinPreviousDayOrderGraceWindow(Instant instant) {
        return instant.atZone(TASTYTRADE_ZONE)
                .toLocalTime()
                .isBefore(PREVIOUS_DAY_ORDER_LOOKBACK_END);
    }

    private boolean shouldPollOlderOrders(AccountMapping mapping, Instant now) {
        String accountKey = mapping.getBrokerAccountId() == null
                ? mapping.getBrokerName() + ":" + mapping.getAccountId()
                : "account:" + mapping.getBrokerAccountId();
        Instant lastPoll = lastStaleOrderPolls.get(accountKey);
        if (lastPoll != null && lastPoll.plus(STALE_ORDER_RETRY_INTERVAL).isAfter(now)) {
            return false;
        }
        lastStaleOrderPolls.put(accountKey, now);
        return true;
    }

    private void notifyOrdersUpdated(User user) {
        try {
            messagingTemplate.convertAndSendToUser(
                    user.getUserId(), "/queue/orders", Map.of("type", "ORDERS_UPDATED"));
        } catch (RuntimeException exception) {
            log.warn("Could not notify user about synchronized orders userId={} errorType={}",
                    user.getId(), exception.getClass().getSimpleName());
        }
    }

    private CompletableFuture<Void> syncPositions(User user, AccountMapping mapping) {
        synchronized (positionSyncLock(mapping)) {
            snapshotPersistenceService.markRunning(
                    mapping.getBrokerAccountId(), BrokerSyncType.POSITIONS);
            try {
                var portfolio = brokerService.getPortfolioFresh(
                        mapping.getBrokerName(), mapping.getAccountId());
                return CompletableFuture.runAsync(
                        () -> snapshotPersistenceService.saveTastytradePositions(
                                user, mapping.getAccountId(),
                                mapping.getBrokerAccountId(), portfolio),
                        executor).thenRun(() -> {
                            try {
                                positionPushService.pushFreshPositions(
                                        user.getId(), mapping.getAccountId(), portfolio);
                            } catch (RuntimeException exception) {
                                log.warn(
                                        "Fresh Tastytrade position push failed userId={} errorType={}",
                                        user.getId(), exception.getClass().getSimpleName());
                            }
                        }).whenComplete((ignored, exception) -> {
                            if (exception != null) {
                                snapshotPersistenceService.markFailed(
                                        mapping.getBrokerAccountId(),
                                        BrokerSyncType.POSITIONS,
                                        exception instanceof Exception cause
                                                ? cause : new RuntimeException(exception));
                                log.warn(
                                        "Tastytrade position snapshot persistence failed userId={} errorType={}",
                                        user.getId(), exception.getClass().getSimpleName());
                            }
                        });
            } catch (Exception exception) {
                snapshotPersistenceService.markFailed(
                        mapping.getBrokerAccountId(), BrokerSyncType.POSITIONS, exception);
                log.warn("Tastytrade position sync failed ({})",
                        exception.getClass().getSimpleName());
                return CompletableFuture.failedFuture(exception);
            }
        }
    }

    private String positionSyncKey(AccountMapping mapping) {
        return mapping.getBrokerAccountId() == null
                ? mapping.getBrokerName() + ":" + mapping.getAccountId()
                : "account:" + mapping.getBrokerAccountId();
    }

    private Object positionSyncLock(AccountMapping mapping) {
        return positionSyncLocks.computeIfAbsent(positionSyncKey(mapping), key -> new Object());
    }

    private AccountMapping resolveMapping(User user, AccountMapping mapping) {
        if (mapping == null || mapping.getBrokerName() == null
                || mapping.getAccountId() == null || mapping.getUserId() == null
                || !user.getId().equals(mapping.getUserId())) {
            throw new IllegalArgumentException("Broker sync mapping is incomplete");
        }

        BrokerAccountDto account = "TASTYTRADE".equalsIgnoreCase(mapping.getBrokerName())
                ? brokerAccountService
                        .findActiveBoundTastytradeAccountForSync(user.getId(), mapping.getAccountId())
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Tastytrade sync mapping is not the user's active bound account"))
                : brokerAccountService.findCurrentAccountForUser(user.getId())
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Broker sync mapping has no current bound account"));

        if (!user.getId().equals(account.getCurrentBindingUserId())
                || !"ACTIVE".equalsIgnoreCase(account.getStatus())
                || account.getBrokerCode() == null
                || !mapping.getBrokerName().equalsIgnoreCase(account.getBrokerCode())
                || !mapping.getAccountId().equals(account.getAccountNo())
                || (mapping.getBrokerAccountId() != null
                        && !mapping.getBrokerAccountId().equals(account.getId()))) {
            throw new IllegalArgumentException(
                    "Broker sync mapping is not the user's active bound account");
        }
        return toAccountMapping(account);
    }

    private AccountMapping toAccountMapping(BrokerAccountDto account) {
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(account.getCurrentBindingUserId());
        mapping.setBrokerName(account.getBrokerCode().trim().toUpperCase(Locale.ROOT));
        mapping.setAccountId(account.getAccountNo());
        mapping.setBrokerAccountId(account.getId());
        mapping.setApiEnvironment(account.getApiEnvironment());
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
        positionLifecycleService.initializeTradeCursor(
                mapping.getBrokerAccountId(),
                user.getId(),
                mapping.getAccountId(),
                mapping.getBrokerName());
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
            if (bt.getTradedAt() == null) {
                log.error("Broker trade sync rejected: execution timestamp missing broker={}",
                        mapping.getBrokerName());
                throw new IllegalStateException(
                        "Broker trade execution timestamp is required for lifecycle history");
            }
            Trade trade = bt.getExternalTradeId() == null
                    ? null
                    : tradeRepository.findByBrokerAccountIdAndExternalTradeIdAndBrokerName(
                            mapping.getBrokerAccountId(),
                            bt.getExternalTradeId(),
                            mapping.getBrokerName())
                        .or(() -> tradeRepository
                                .findByUserIdAndAccountIdAndBrokerNameAndExternalTradeId(
                                        user.getId(),
                                        mapping.getAccountId(),
                                        mapping.getBrokerName(),
                                        bt.getExternalTradeId()))
                        .orElse(null);
            boolean newTrade = trade == null;
            if (newTrade) {
                trade = new Trade();
            }

            trade.setUser(user);
            trade.setBrokerAccountId(mapping.getBrokerAccountId());
            trade.setAccountId(mapping.getAccountId());
            trade.setSymbol(bt.getSymbol());
            trade.setSide(OrderSide.valueOf(bt.getSide()));
            trade.setQuantity(bt.getQuantity());
            trade.setPrice(bt.getPrice());
            trade.setCommission(bt.getCommission() != null ? bt.getCommission() : BigDecimal.ZERO);
            if (newTrade) {
                BigDecimal rate = platformFeePolicy.resolveRate(user);
                trade.setPlatformFeeRatePer10000SharesUnits(
                        platformFeePolicy.toStorageUnitsPerShare(rate));
                trade.setPlatformFee(platformFeePolicy.calculateFee(bt.getQuantity(), rate));
            }
            trade.setBrokerName(mapping.getBrokerName());
            trade.setExternalTradeId(bt.getExternalTradeId());
            trade.setTradedAt(bt.getTradedAt());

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
        positionLifecycleService.processNewTrades(
                user, mapping.getBrokerAccountId(), mapping.getAccountId(), mapping.getBrokerName());
        log.debug("Synced {} trade(s) for broker={}", brokerTrades.size(), mapping.getBrokerName());
    }
}
