package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;
import org.springframework.web.socket.messaging.SessionUnsubscribeEvent;

import com.tradex.flashtrade.broker.tastytrade.TastytradeMarketStreamService;
import java.security.Principal;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按已认证用户和其当前绑定账户管理行情订阅。
 */
@Service
public class SubscriptionManager {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionManager.class);
    static final String MARKET_DESTINATION_PREFIX = "/user/queue/market/";

    private final ConcurrentHashMap<SubscriptionKey, Set<String>> subscriptionToSessions =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<SubscriptionKey>> sessionToSubscriptions =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, SessionContext> sessionContexts =
            new ConcurrentHashMap<>();

    private final MarketSchedulerService marketScheduler;
    private final StockService stockService;
    private final UserLookupService userLookupService;
    private final BrokerAccountService brokerAccountService;
    private final ObjectProvider<TastytradeMarketStreamService> tastytradeMarketStream;

    @org.springframework.beans.factory.annotation.Autowired
    public SubscriptionManager(
            MarketSchedulerService marketScheduler,
            StockService stockService,
            UserLookupService userLookupService,
            BrokerAccountService brokerAccountService,
            ObjectProvider<TastytradeMarketStreamService> tastytradeMarketStream) {
        this.marketScheduler = marketScheduler;
        this.stockService = stockService;
        this.userLookupService = userLookupService;
        this.brokerAccountService = brokerAccountService;
        this.tastytradeMarketStream = tastytradeMarketStream;
    }

    public SubscriptionManager(
            MarketSchedulerService marketScheduler,
            StockService stockService,
            UserLookupService userLookupService,
            BrokerAccountService brokerAccountService) {
        this(marketScheduler, stockService, userLookupService, brokerAccountService, null);
    }

    public synchronized void subscribe(String sessionId, String username, String symbol) {
        String normalizedSymbol = symbol.trim().toUpperCase(Locale.ROOT);
        stockService.validateAndRegister(normalizedSymbol);
        SessionContext context = getOrCreateSessionContext(sessionId, username);
        SubscriptionKey key = new SubscriptionKey(
                context.userId, context.account.getId(), normalizedSymbol);

        Set<String> sessions = subscriptionToSessions.get(key);
        if (sessions == null) {
            marketScheduler.assignSymbol(
                    context.userId, context.username, context.account, normalizedSymbol);
            marketScheduler.setHighPriority(
                    context.userId, context.account.getId(), normalizedSymbol);
            sessions = ConcurrentHashMap.newKeySet();
            subscriptionToSessions.put(key, sessions);
        }
        sessions.add(sessionId);
        sessionToSubscriptions.computeIfAbsent(sessionId, ignored -> ConcurrentHashMap.newKeySet())
                .add(key);
        if ("TASTYTRADE".equalsIgnoreCase(context.account.getBrokerCode())) {
            refreshTastytradeMarketStreamSubscriptions();
        }
        log.info("用户行情订阅已建立 symbol={} broker={}",
                normalizedSymbol, context.account.getBrokerCode());
    }

    public synchronized void unsubscribe(String sessionId, String symbol) {
        String normalizedSymbol = symbol.trim().toUpperCase(Locale.ROOT);
        Set<SubscriptionKey> keys = sessionToSubscriptions.get(sessionId);
        if (keys == null) return;

        for (SubscriptionKey key : Set.copyOf(keys)) {
            if (!key.symbol.equals(normalizedSymbol)) continue;
            removeSessionSubscription(sessionId, key);
        }
        refreshTastytradeMarketStreamSubscriptions();
    }

    public synchronized void cleanupSession(String sessionId) {
        Set<SubscriptionKey> keys = sessionToSubscriptions.remove(sessionId);
        sessionContexts.remove(sessionId);
        if (keys == null || keys.isEmpty()) return;

        for (SubscriptionKey key : keys) {
            Set<String> sessions = subscriptionToSessions.get(key);
            if (sessions != null) {
                sessions.remove(sessionId);
                if (sessions.isEmpty() && subscriptionToSessions.remove(key, sessions)) {
                    marketScheduler.releaseSymbol(key.userId, key.accountId, key.symbol);
                    marketScheduler.clearHighPriority(key.userId, key.accountId, key.symbol);
                }
            }
            refreshTastytradeMarketStreamSubscriptions();
        }
    }

    @EventListener
    public void handleSubscribe(SessionSubscribeEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        String destination = accessor.getDestination();
        String sessionId = accessor.getSessionId();
        Principal principal = accessor.getUser();
        if (destination == null || sessionId == null
                || !destination.startsWith(MARKET_DESTINATION_PREFIX)) {
            return;
        }
        String symbol = destination.substring(MARKET_DESTINATION_PREFIX.length());
        if (symbol.isBlank()) return;
        if (!(principal instanceof Authentication authentication)
                || !authentication.isAuthenticated()
                || authentication.getAuthorities().stream()
                        .noneMatch(authority -> "ROLE_TRADER".equals(authority.getAuthority()))) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        SecurityContext previousContext = SecurityContextHolder.getContext();
        SecurityContext authenticatedContext = SecurityContextHolder.createEmptyContext();
        authenticatedContext.setAuthentication(authentication);
        SecurityContextHolder.setContext(authenticatedContext);
        try {
            subscribe(sessionId, authentication.getName(), symbol);
        } finally {
            SecurityContextHolder.setContext(previousContext);
        }
    }

    @EventListener
    public void handleUnsubscribe(SessionUnsubscribeEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        String destination = accessor.getDestination();
        String sessionId = accessor.getSessionId();
        if (destination == null || sessionId == null
                || !destination.startsWith(MARKET_DESTINATION_PREFIX)) {
            return;
        }
        String symbol = destination.substring(MARKET_DESTINATION_PREFIX.length());
        if (!symbol.isBlank()) {
            unsubscribe(sessionId, symbol);
        }
    }

    @EventListener
    public void handleDisconnect(SessionDisconnectEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        String sessionId = accessor.getSessionId();
        if (sessionId != null) {
            cleanupSession(sessionId);
        }
    }

    public int getSubscriberCount(String symbol) {
        String normalizedSymbol = symbol.toUpperCase(Locale.ROOT);
        return subscriptionToSessions.entrySet().stream()
                .filter(entry -> entry.getKey().symbol.equals(normalizedSymbol))
                .mapToInt(entry -> entry.getValue().size())
                .sum();
    }

    public Set<String> getSubscribedSymbols() {
        return Collections.unmodifiableSet(subscriptionToSessions.keySet().stream()
                .map(SubscriptionKey::symbol)
                .collect(java.util.stream.Collectors.toSet()));
    }

    private SessionContext getOrCreateSessionContext(String sessionId, String username) {
        SessionContext current = sessionContexts.get(sessionId);
        if (current != null) {
            if (!current.username.equals(username)) {
                throw new BusinessException(ErrorCode.ACCESS_DENIED);
            }
            return current;
        }

        Long userId = userLookupService.getUserIdByUsername(username);
        BrokerAccountDto account = brokerAccountService.getCurrentAccountForUser(userId);
        if (!userId.equals(account.getCurrentBindingUserId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        if (!"ACTIVE".equalsIgnoreCase(account.getStatus())) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "当前绑定的券商账户不可用");
        }

        SessionContext resolved = new SessionContext(username, userId, account);
        SessionContext existing = sessionContexts.putIfAbsent(sessionId, resolved);
        return existing == null ? resolved : existing;
    }

    private void removeSessionSubscription(String sessionId, SubscriptionKey key) {
        Set<String> sessions = subscriptionToSessions.get(key);
        if (sessions == null) return;

        sessions.remove(sessionId);
        Set<SubscriptionKey> sessionKeys = sessionToSubscriptions.get(sessionId);
        if (sessionKeys != null) {
            sessionKeys.remove(key);
            if (sessionKeys.isEmpty()) sessionToSubscriptions.remove(sessionId, sessionKeys);
        }

        if (sessions.isEmpty() && subscriptionToSessions.remove(key, sessions)) {
            marketScheduler.releaseSymbol(key.userId, key.accountId, key.symbol);
            marketScheduler.clearHighPriority(key.userId, key.accountId, key.symbol);
        }
    }

    private void refreshTastytradeMarketStreamSubscriptions() {
        if (tastytradeMarketStream == null) return;
        TastytradeMarketStreamService stream = tastytradeMarketStream.getIfAvailable();
        if (stream != null) {
            stream.updateSubscriptions(marketScheduler.getSubscribedSymbolsForBroker("TASTYTRADE"));
        }
    }

    private record SubscriptionKey(Long userId, Long accountId, String symbol) {}

    private record SessionContext(String username, Long userId, BrokerAccountDto account) {}
}
