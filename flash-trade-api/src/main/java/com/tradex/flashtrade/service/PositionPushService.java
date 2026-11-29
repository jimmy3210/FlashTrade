package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.portfolio.PositionPushMessage;
import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.dto.portfolio.PositionView;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.UserRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.simp.user.SimpSubscription;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@Service
public class PositionPushService {

    private static final Logger log = LoggerFactory.getLogger(PositionPushService.class);
    private static final String POSITION_QUEUE        = "/queue/positions";
    private static final String PORTFOLIO_QUEUE       = "/queue/portfolio";
    private static final long   DEBOUNCE_DELAY_MS     = 500;

    private final SimpMessagingTemplate messagingTemplate;
    private final SimpUserRegistry simpUserRegistry;
    private final UserRepository userRepository;
    private final TradeExecutionService tradeExecutionService;
    private final PortfolioSnapshotService portfolioSnapshotService;
    private final PositionAggregatorService aggregatorService;
    private final ScheduledExecutorService debounceExecutor;
    private final ConcurrentHashMap<Long, ScheduledFuture<?>> pendingPush;

    public PositionPushService(SimpMessagingTemplate messagingTemplate,
                               SimpUserRegistry simpUserRegistry,
                               UserRepository userRepository,
                               TradeExecutionService tradeExecutionService,
                               PortfolioSnapshotService portfolioSnapshotService,
                               PositionAggregatorService aggregatorService) {
        this.messagingTemplate = messagingTemplate;
        this.simpUserRegistry = simpUserRegistry;
        this.userRepository = userRepository;
        this.tradeExecutionService = tradeExecutionService;
        this.portfolioSnapshotService = portfolioSnapshotService;
        this.aggregatorService = aggregatorService;
        this.debounceExecutor = Executors.newSingleThreadScheduledExecutor(
                r -> new Thread(r, "position-debounce"));
        this.pendingPush = new ConcurrentHashMap<>();
    }

    /**
     * 每 30 秒只向订阅私有队列的已认证用户推送其绑定账户数据。
     */
    @Scheduled(fixedDelayString = "${app.websocket.push-interval-ms:30000}")
    public void pushLivePositionsToSubscribers() {
        for (SimpUser simpUser : simpUserRegistry.getUsers()) {
            boolean subscribed = simpUser.getSessions().stream()
                    .flatMap(session -> session.getSubscriptions().stream())
                    .map(SimpSubscription::getDestination)
                    .anyMatch(destination -> ("/user" + POSITION_QUEUE).equals(destination)
                            || ("/user" + PORTFOLIO_QUEUE).equals(destination));
            if (subscribed) {
                userRepository.findByUsername(simpUser.getName())
                        .ifPresent(user -> pushPositionsForUser(user.getId()));
            }
        }
    }

    /**
     * 触发指定用户的持仓更新推送（防抖 500ms）。
     * 连续调用时仅在最后一次调用 500ms 后发送一次。
     */
    public void pushPositionsForUser(Long userId) {
        ScheduledFuture<?> existing = pendingPush.remove(userId);
        if (existing != null) {
            existing.cancel(false);
        }
        ScheduledFuture<?> future = debounceExecutor.schedule(() -> {
            pendingPush.remove(userId);
            pushPositionsSafely(userId);
        }, DEBOUNCE_DELAY_MS, TimeUnit.MILLISECONDS);
        pendingPush.put(userId, future);
    }

    public void doPush(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
        List<PositionResponse> positions =
                portfolioSnapshotService.getPositionsFromSnapshot(user.getUsername());
        String accountId = tradeExecutionService.getAuthorizedAccountId(user.getUsername(), null);
        List<OrderResponse> orders =
                portfolioSnapshotService.getOrdersFromSnapshot(user.getUsername());
        List<PositionView> views = aggregatorService.aggregateLive(
                userId, accountId, positions, orders);

        messagingTemplate.convertAndSendToUser(
                user.getUsername(), POSITION_QUEUE, new PositionPushMessage(positions));
        messagingTemplate.convertAndSendToUser(user.getUsername(), PORTFOLIO_QUEUE, views);
    }

    private void pushPositionsSafely(Long userId) {
        try {
            doPush(userId);
        } catch (BrokerApiException exception) {
            log.warn("Live position push failed broker={} statusCode={}",
                    exception.getBrokerName(), exception.getStatusCode());
        } catch (BusinessException exception) {
            log.warn("Live position push skipped userId={} errorCode={}",
                    userId, exception.getErrorCode().getCode());
        }
    }

    @PreDestroy
    public void shutdown() {
        debounceExecutor.shutdownNow();
    }
}
