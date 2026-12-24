package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.BrokerAccountBalanceSnapshot;
import com.tradex.flashtrade.entity.BrokerSyncStatus;
import com.tradex.flashtrade.entity.BrokerSyncState;
import com.tradex.flashtrade.entity.BrokerSyncType;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpSubscription;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class BrokerAccountBalanceSyncService {

    private static final Logger log = LoggerFactory.getLogger(BrokerAccountBalanceSyncService.class);
    private static final String BALANCE_QUEUE = "/queue/account-summary";
    private static final long REFRESH_COOLDOWN_MILLIS = 10_000;
    private static final long STALE_AFTER_SECONDS = 30;

    private final BrokerSyncProperties syncProperties;
    private final BrokerAccountService brokerAccountService;
    private final BrokerService brokerService;
    private final BrokerAccountBalanceSnapshotService snapshotService;
    private final BrokerAccountMarketStatusSyncService marketStatusSyncService;
    private final PortfolioSnapshotPersistenceService syncStateService;
    private final UserRepository userRepository;
    private final SimpUserRegistry userRegistry;
    private final SimpMessagingTemplate messagingTemplate;
    private final Executor executor;
    private final Set<Long> activeRefreshes = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<Long, Long> lastRefreshRequests = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Object> accountLocks = new ConcurrentHashMap<>();

    public BrokerAccountBalanceSyncService(
            BrokerSyncProperties syncProperties,
            BrokerAccountService brokerAccountService,
            BrokerService brokerService,
            BrokerAccountBalanceSnapshotService snapshotService,
            BrokerAccountMarketStatusSyncService marketStatusSyncService,
            PortfolioSnapshotPersistenceService syncStateService,
            UserRepository userRepository,
            SimpUserRegistry userRegistry,
            SimpMessagingTemplate messagingTemplate,
            @Qualifier("brokerTaskExecutor") Executor executor) {
        this.syncProperties = syncProperties;
        this.brokerAccountService = brokerAccountService;
        this.brokerService = brokerService;
        this.snapshotService = snapshotService;
        this.marketStatusSyncService = marketStatusSyncService;
        this.syncStateService = syncStateService;
        this.userRepository = userRepository;
        this.userRegistry = userRegistry;
        this.messagingTemplate = messagingTemplate;
        this.executor = executor;
    }

    public BrokerAccountSummary getCurrentSummary(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        Optional<BrokerAccountBalanceSnapshot> snapshot = snapshotService.find(brokerAccountId);
        Optional<BrokerSyncState> syncState =
                syncStateService.getSyncState(brokerAccountId, BrokerSyncType.BALANCES);
        String normalizedEnvironment = normalizeEnvironment(apiEnvironment);
        boolean environmentMatches = snapshot
                .filter(value -> value.getCashBalance() != null
                        && value.getBuyingPower() != null)
                .map(BrokerAccountBalanceSnapshot::getSourceEnvironment)
                .map(source -> normalizeEnvironment(source).equals(normalizedEnvironment))
                .orElse(false);
        if (!environmentMatches) {
            snapshot = Optional.of(syncInitialSnapshot(
                    userId, brokerAccountId, accountNo, brokerName, apiEnvironment));
            environmentMatches = true;
            syncState = syncStateService.getSyncState(
                    brokerAccountId, BrokerSyncType.BALANCES);
        }
        boolean stale = snapshot.isEmpty()
                || !environmentMatches
                || snapshot.map(BrokerAccountBalanceSnapshot::getSnapshotAt)
                        .map(timestamp -> timestamp.isBefore(
                                LocalDateTime.now().minusSeconds(STALE_AFTER_SECONDS)))
                        .orElse(true)
                || syncState.map(state -> state.getStatus() == BrokerSyncStatus.FAILED).orElse(false);

        if (stale) {
            requestRefresh(userId, brokerAccountId, accountNo, brokerName, apiEnvironment);
            syncState = syncStateService.getSyncState(brokerAccountId, BrokerSyncType.BALANCES);
        }

        BrokerAccountBalanceSnapshot usableSnapshot = environmentMatches
                ? snapshot.orElse(null) : null;
        String syncStatus = syncState.map(state -> state.getStatus().name())
                .orElse("NOT_SYNCED");
        return new BrokerAccountSummary(
                accountNo,
                brokerName,
                usableSnapshot == null ? null : usableSnapshot.getCashBalance(),
                usableSnapshot == null ? null : usableSnapshot.getBuyingPower(),
                usableSnapshot == null ? null : usableSnapshot.getNetLiquidatingValue(),
                usableSnapshot == null ? null : usableSnapshot.getSnapshotAt(),
                syncStatus,
                stale,
                usableSnapshot == null ? null : usableSnapshot.getSourceEnvironment());
    }

    public OrderValidityWindow getCurrentMarketWindow(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        return marketStatusSyncService.getCurrentWindow(
                userId, brokerAccountId, accountNo, brokerName, apiEnvironment);
    }

    public void requestRefresh(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        if (!syncProperties.isEnabled() || userId == null || brokerAccountId == null
                || accountNo == null || brokerName == null
                || !"TASTYTRADE".equalsIgnoreCase(brokerName)) {
            return;
        }

        long now = System.currentTimeMillis();
        AtomicBoolean accepted = new AtomicBoolean();
        lastRefreshRequests.compute(brokerAccountId, (key, previous) -> {
            if (previous == null || now - previous >= REFRESH_COOLDOWN_MILLIS) {
                accepted.set(true);
                return now;
            }
            return previous;
        });
        if (!accepted.get() || !activeRefreshes.add(brokerAccountId)) {
            return;
        }

        syncStateService.markRunning(brokerAccountId, BrokerSyncType.BALANCES);
        try {
            executor.execute(() -> refresh(
                    userId, brokerAccountId, accountNo, brokerName, apiEnvironment));
        } catch (RejectedExecutionException exception) {
            activeRefreshes.remove(brokerAccountId);
            syncStateService.markFailed(brokerAccountId, BrokerSyncType.BALANCES, exception);
            log.error("Balance sync task was rejected broker={} errorType={}",
                    brokerName, exception.getClass().getSimpleName());
            notifyUser(userId);
        }
    }

    @Scheduled(fixedDelayString = "${app.broker-sync.account-balance-poll-interval-ms:30000}")
    public void refreshActiveSubscribers() {
        if (!syncProperties.isEnabled()) {
            return;
        }
        Set<Long> subscribedUserIds = userRegistry.getUsers().stream()
                .filter(this::hasBalanceSubscription)
                .map(SimpUser::getName)
                .map(userRepository::findByUserId)
                .flatMap(Optional::stream)
                .map(User::getId)
                .collect(java.util.stream.Collectors.toSet());
        if (subscribedUserIds.isEmpty()) {
            return;
        }

        List<BrokerAccountDto> accounts;
        try {
            accounts = brokerAccountService.getActiveBoundTastytradeAccountsForSync();
        } catch (RuntimeException exception) {
            log.error("Could not load active accounts for balance polling errorType={}",
                    exception.getClass().getSimpleName());
            return;
        }
        for (BrokerAccountDto account : accounts) {
            if (!subscribedUserIds.contains(account.getCurrentBindingUserId())) {
                continue;
            }
            try {
                marketStatusSyncService.requestRefresh(
                        account.getCurrentBindingUserId(),
                        account.getId(),
                        account.getAccountNo(),
                        account.getBrokerCode(),
                        account.getApiEnvironment());
            } catch (RuntimeException exception) {
                log.warn("Could not schedule market status refresh broker={} errorType={}",
                        account.getBrokerCode(), exception.getClass().getSimpleName());
            }
            try {
                requestRefresh(
                        account.getCurrentBindingUserId(),
                        account.getId(),
                        account.getAccountNo(),
                        account.getBrokerCode(),
                        account.getApiEnvironment());
            } catch (RuntimeException exception) {
                log.warn("Could not schedule account balance refresh broker={} errorType={}",
                        account.getBrokerCode(), exception.getClass().getSimpleName());
            }
        }
    }

    private void refresh(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        try {
            Object lock = accountLocks.computeIfAbsent(brokerAccountId, ignored -> new Object());
            synchronized (lock) {
                Optional<BrokerAccountBalanceSnapshot> existing = snapshotService
                        .find(brokerAccountId)
                        .filter(value -> value.getCashBalance() != null
                                && value.getBuyingPower() != null)
                        .filter(value -> normalizeEnvironment(apiEnvironment)
                                .equals(normalizeEnvironment(value.getSourceEnvironment())))
                        .filter(value -> !value.getSnapshotAt().isBefore(
                                LocalDateTime.now().minusSeconds(STALE_AFTER_SECONDS)));
                if (existing.isEmpty()) {
                    synchronize(userId, brokerAccountId, accountNo, brokerName, apiEnvironment);
                    syncStateService.markSuccess(brokerAccountId, BrokerSyncType.BALANCES);
                }
            }
        } catch (RuntimeException exception) {
            syncStateService.markFailed(brokerAccountId, BrokerSyncType.BALANCES, exception);
            int brokerStatus = exception instanceof BrokerApiException brokerException
                    ? brokerException.getStatusCode() : 0;
            log.warn("Account balance sync failed broker={} errorType={} broker_status={}",
                    brokerName, exception.getClass().getSimpleName(), brokerStatus);
        } finally {
            activeRefreshes.remove(brokerAccountId);
            notifyUser(userId);
        }
    }

    private BrokerAccountBalanceSnapshot syncInitialSnapshot(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        Object lock = accountLocks.computeIfAbsent(brokerAccountId, ignored -> new Object());
        synchronized (lock) {
            Optional<BrokerAccountBalanceSnapshot> existing = snapshotService
                    .find(brokerAccountId)
                    .filter(value -> value.getCashBalance() != null
                            && value.getBuyingPower() != null)
                    .filter(value -> normalizeEnvironment(apiEnvironment)
                            .equals(normalizeEnvironment(value.getSourceEnvironment())));
            if (existing.isPresent()) {
                return existing.get();
            }
            syncStateService.markRunning(brokerAccountId, BrokerSyncType.BALANCES);
            try {
                BrokerAccountBalanceSnapshot snapshot = synchronize(
                        userId, brokerAccountId, accountNo, brokerName, apiEnvironment);
                syncStateService.markSuccess(brokerAccountId, BrokerSyncType.BALANCES);
                notifyUser(userId);
                return snapshot;
            } catch (RuntimeException exception) {
                syncStateService.markFailed(brokerAccountId, BrokerSyncType.BALANCES, exception);
                int brokerStatus = exception instanceof BrokerApiException brokerException
                        ? brokerException.getStatusCode() : 0;
                log.warn("Initial account balance sync failed broker={} errorType={} broker_status={}",
                        brokerName, exception.getClass().getSimpleName(), brokerStatus);
                throw exception;
            }
        }
    }

    private BrokerAccountBalanceSnapshot synchronize(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        BrokerAccountDto currentAccount = brokerAccountService
                .findActiveBoundTastytradeAccountForSync(userId, accountNo)
                .orElseThrow(() -> new IllegalStateException(
                        "Account binding changed before balance refresh"));
        if (!Objects.equals(currentAccount.getId(), brokerAccountId)
                || !Objects.equals(currentAccount.getCurrentBindingUserId(), userId)
                || !accountNo.equals(currentAccount.getAccountNo())
                || !brokerName.equalsIgnoreCase(currentAccount.getBrokerCode())
                || !normalizeEnvironment(apiEnvironment)
                        .equals(normalizeEnvironment(currentAccount.getApiEnvironment()))) {
            throw new IllegalStateException(
                    "Account scope changed before balance refresh");
        }

        BrokerAccountSummary summary = brokerService.getAccountSummary(brokerName, accountNo);
        if (summary == null
                || !accountNo.equals(summary.getAccountId())
                || !brokerName.equalsIgnoreCase(summary.getBrokerName())
                || summary.getCashBalance() == null
                || summary.getBuyingPower() == null) {
            log.warn("Account balance response invalid broker={} missing_account_id={} "
                            + "missing_broker_name={} missing_cash_balance={} missing_buying_power={}",
                    brokerName,
                    summary == null || summary.getAccountId() == null,
                    summary == null || summary.getBrokerName() == null,
                    summary == null || summary.getCashBalance() == null,
                    summary == null || summary.getBuyingPower() == null);
            throw new BrokerApiException(
                    brokerName, 502, "Broker returned an invalid account balance response");
        }
        return snapshotService.save(brokerAccountId, apiEnvironment, summary);
    }

    private boolean hasBalanceSubscription(SimpUser user) {
        return user.getSessions().stream()
                .flatMap(session -> session.getSubscriptions().stream())
                .map(SimpSubscription::getDestination)
                .anyMatch(("/user" + BALANCE_QUEUE)::equals);
    }

    private void notifyUser(Long userId) {
        userRepository.findById(userId).ifPresentOrElse(user -> {
            try {
                messagingTemplate.convertAndSendToUser(
                        user.getUserId(), BALANCE_QUEUE,
                        Map.of("type", "ACCOUNT_SUMMARY_UPDATED"));
            } catch (RuntimeException exception) {
                log.warn("Could not notify user about balance update errorType={}",
                        exception.getClass().getSimpleName());
            }
        }, () -> log.warn("Skipping balance update notification because user is missing"));
    }

    private String normalizeEnvironment(String environment) {
        return environment == null ? "" : environment.trim().toUpperCase(Locale.ROOT);
    }
}
