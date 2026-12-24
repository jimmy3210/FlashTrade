package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.BrokerAccountMarketStatusSnapshot;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

@Service
public class BrokerAccountMarketStatusSyncService {

    private static final Logger log =
            LoggerFactory.getLogger(BrokerAccountMarketStatusSyncService.class);
    private static final String MARKET_STATUS_QUEUE = "/queue/account-summary";
    private static final long SNAPSHOT_MAX_AGE_SECONDS = 30;
    private static final long REFRESH_COOLDOWN_MILLIS = 20_000;

    private final BrokerAccountService brokerAccountService;
    private final BrokerService brokerService;
    private final BrokerAccountMarketStatusSnapshotService snapshotService;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final Executor executor;
    private final Set<Long> activeRefreshes = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<Long, Long> lastRefreshRequests = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Object> accountLocks = new ConcurrentHashMap<>();

    public BrokerAccountMarketStatusSyncService(
            BrokerAccountService brokerAccountService,
            BrokerService brokerService,
            BrokerAccountMarketStatusSnapshotService snapshotService,
            UserRepository userRepository,
            SimpMessagingTemplate messagingTemplate,
            @Qualifier("brokerTaskExecutor") Executor executor) {
        this.brokerAccountService = brokerAccountService;
        this.brokerService = brokerService;
        this.snapshotService = snapshotService;
        this.userRepository = userRepository;
        this.messagingTemplate = messagingTemplate;
        this.executor = executor;
    }

    public OrderValidityWindow getCurrentWindow(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        Optional<BrokerAccountMarketStatusSnapshot> snapshot =
                findMatchingSnapshot(brokerAccountId, apiEnvironment);
        if (snapshot.isPresent()) {
            BrokerAccountMarketStatusSnapshot current = snapshot.get();
            if (current.getSnapshotAt().isBefore(
                    LocalDateTime.now().minusSeconds(SNAPSHOT_MAX_AGE_SECONDS))) {
                requestRefresh(userId, brokerAccountId, accountNo, brokerName, apiEnvironment);
                return OrderValidityWindow.UNAVAILABLE;
            }
            return current.getMarketWindow();
        }

        return syncInitialSnapshot(
                userId, brokerAccountId, accountNo, brokerName, apiEnvironment)
                .getMarketWindow();
    }

    public void requestRefresh(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        if (userId == null || brokerAccountId == null || accountNo == null
                || brokerName == null || !"TASTYTRADE".equalsIgnoreCase(brokerName)) {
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

        try {
            executor.execute(() -> refresh(
                    userId, brokerAccountId, accountNo, brokerName, apiEnvironment));
        } catch (RejectedExecutionException exception) {
            activeRefreshes.remove(brokerAccountId);
            log.warn("Market status sync task was rejected broker={} errorType={}",
                    brokerName, exception.getClass().getSimpleName());
        }
    }

    private BrokerAccountMarketStatusSnapshot syncInitialSnapshot(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        Object lock = accountLocks.computeIfAbsent(brokerAccountId, ignored -> new Object());
        synchronized (lock) {
            Optional<BrokerAccountMarketStatusSnapshot> existing =
                    findMatchingSnapshot(brokerAccountId, apiEnvironment);
            if (existing.isPresent()) {
                return existing.get();
            }
            return synchronize(userId, brokerAccountId, accountNo, brokerName, apiEnvironment);
        }
    }

    private void refresh(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        Object lock = accountLocks.computeIfAbsent(brokerAccountId, ignored -> new Object());
        try {
            synchronized (lock) {
                synchronize(userId, brokerAccountId, accountNo, brokerName, apiEnvironment);
            }
            notifyUser(userId);
        } catch (RuntimeException exception) {
            log.warn("Market status sync failed broker={} errorType={}",
                    brokerName, exception.getClass().getSimpleName());
        } finally {
            activeRefreshes.remove(brokerAccountId);
        }
    }

    private BrokerAccountMarketStatusSnapshot synchronize(
            Long userId,
            Long brokerAccountId,
            String accountNo,
            String brokerName,
            String apiEnvironment) {
        BrokerAccountDto currentAccount = brokerAccountService
                .findActiveBoundTastytradeAccountForSync(userId, accountNo)
                .orElseThrow(() -> new IllegalStateException(
                        "Account binding changed before market status refresh"));
        if (!Objects.equals(currentAccount.getId(), brokerAccountId)
                || !Objects.equals(currentAccount.getCurrentBindingUserId(), userId)
                || !accountNo.equals(currentAccount.getAccountNo())
                || !brokerName.equalsIgnoreCase(currentAccount.getBrokerCode())
                || !normalizeEnvironment(apiEnvironment)
                        .equals(normalizeEnvironment(currentAccount.getApiEnvironment()))) {
            throw new IllegalStateException(
                    "Account scope changed before market status refresh");
        }

        OrderValidityWindow window =
                brokerService.getOrderValidityWindow(brokerName, accountNo);
        if (window == null) {
            throw new BrokerApiException(
                    brokerName, 502, "Broker returned an invalid market status response");
        }
        return snapshotService.save(brokerAccountId, apiEnvironment, window);
    }

    private Optional<BrokerAccountMarketStatusSnapshot> findMatchingSnapshot(
            Long brokerAccountId, String apiEnvironment) {
        String normalizedEnvironment = normalizeEnvironment(apiEnvironment);
        return snapshotService.find(brokerAccountId)
                .filter(snapshot -> Objects.equals(
                        normalizeEnvironment(snapshot.getSourceEnvironment()),
                        normalizedEnvironment));
    }

    private void notifyUser(Long userId) {
        userRepository.findById(userId).ifPresent(user -> {
            try {
                messagingTemplate.convertAndSendToUser(
                        user.getUserId(), MARKET_STATUS_QUEUE,
                        Map.of("type", "MARKET_STATUS_UPDATED"));
            } catch (RuntimeException exception) {
                log.warn("Could not notify user about market status update errorType={}",
                        exception.getClass().getSimpleName());
            }
        });
    }

    private String normalizeEnvironment(String environment) {
        return environment == null ? "" : environment.trim().toUpperCase(Locale.ROOT);
    }
}
