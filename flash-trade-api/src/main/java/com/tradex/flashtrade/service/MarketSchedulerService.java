package com.tradex.flashtrade.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.broker.tastytrade.TastytradeMarketStreamService;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

/**
 * 按用户当前绑定账户调度行情，并合并同账户的标的请求。
 */
@Service
public class MarketSchedulerService {

    private static final Logger log = LoggerFactory.getLogger(MarketSchedulerService.class);
    private static final int DEFAULT_MAX_SYMBOLS = 30;
    private static final long MARKET_DIAGNOSTIC_INTERVAL_NANOS = 30_000_000_000L;
    private static final long MARKET_FETCH_FAILURE_BACKOFF_NANOS = 30_000_000_000L;
    private static final long TASTYTRADE_REST_FALLBACK_INTERVAL_NANOS = 5_000_000_000L;

    private final ConcurrentHashMap<UserSymbolKey, MarketSubscription> subscriptions =
            new ConcurrentHashMap<>();
    private final Set<AccountKey> fetchingAccounts = ConcurrentHashMap.newKeySet();
    private final Set<UserSymbolKey> highPrioritySymbols = ConcurrentHashMap.newKeySet();
    private final Set<String> unsupportedMarketDataBrokers = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Integer> maxSymbolsByBroker = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<AccountKey, Long> lastBatchDiagnosticMillis =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<AccountKey, Long> lastFailureLogMillis =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<AccountKey, Long> nextFetchAttemptNanos =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<AccountKey, Long> nextTastytradeFallbackFetchNanos =
            new ConcurrentHashMap<>();
    private final AtomicBoolean noActiveSubscriptionsReported = new AtomicBoolean();
    private final AtomicInteger tickCount = new AtomicInteger();

    private final Map<String, BrokerClient> brokerMap;
    private final MarketDataService marketDataService;
    private final ObjectProvider<MarketPushService> marketPushService;
    private final ObjectProvider<TastytradeMarketStreamService> tastytradeMarketStreamService;
    private final JdbcTemplate jdbc;

    public MarketSchedulerService(
            List<BrokerClient> brokerClients,
            MarketDataService marketDataService,
            ObjectProvider<MarketPushService> marketPushService,
            ObjectProvider<TastytradeMarketStreamService> tastytradeMarketStreamService,
            JdbcTemplate jdbc) {
        this.marketDataService = marketDataService;
        this.marketPushService = marketPushService;
        this.tastytradeMarketStreamService = tastytradeMarketStreamService;
        this.jdbc = jdbc;
        this.brokerMap = brokerClients.stream()
                .collect(Collectors.toMap(
                        client -> client.getBrokerName().toUpperCase(Locale.ROOT),
                        Function.identity()));
    }

    public synchronized void assignSymbol(
            Long userId, String username, BrokerAccountDto account, String symbol) {
        if (userId == null || username == null || username.isBlank()
                || account == null || account.getId() == null
                || account.getAccountNo() == null || account.getAccountNo().isBlank()
                || account.getBrokerCode() == null || account.getBrokerCode().isBlank()) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "当前账户无法订阅行情");
        }

        String brokerName = account.getBrokerCode().trim().toUpperCase(Locale.ROOT);
        if (!brokerMap.containsKey(brokerName)) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "当前券商暂不支持行情");
        }

        String normalizedSymbol = symbol.trim().toUpperCase(Locale.ROOT);
        UserSymbolKey key = new UserSymbolKey(userId, account.getId(), normalizedSymbol);
        if (subscriptions.containsKey(key)) {
            return;
        }

        int maxSymbols = maxSymbolsByBroker.computeIfAbsent(brokerName, this::loadMaxSymbols);
        long assignedCount = subscriptions.values().stream()
                .filter(subscription -> subscription.accountId.equals(account.getId())
                        && subscription.brokerName.equals(brokerName))
                .count();
        if (assignedCount >= maxSymbols) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                    "当前账户的行情订阅容量已满");
        }

        subscriptions.put(key, new MarketSubscription(
                userId,
                account.getId(),
                username,
                brokerName,
                account.getAccountNo(),
                account.getApiEnvironment(),
                normalizedSymbol));
        log.debug("symbol [{}] 已为当前用户分配至所选券商行情源 broker={}",
                normalizedSymbol, brokerName);
    }

    public synchronized void releaseSymbol(Long userId, Long accountId, String symbol) {
        UserSymbolKey key = key(userId, accountId, symbol);
        MarketSubscription removed = subscriptions.remove(key);
        highPrioritySymbols.remove(key);
        if (removed != null && subscriptions.values().stream().noneMatch(subscription ->
                subscription.accountId.equals(removed.accountId)
                        && subscription.brokerName.equals(removed.brokerName))) {
            AccountKey accountKey = new AccountKey(removed.brokerName, removed.accountId);
            lastBatchDiagnosticMillis.remove(accountKey);
            lastFailureLogMillis.remove(accountKey);
            nextFetchAttemptNanos.remove(accountKey);
            nextTastytradeFallbackFetchNanos.remove(accountKey);
        }
    }

    public void setHighPriority(Long userId, Long accountId, String symbol) {
        highPrioritySymbols.add(key(userId, accountId, symbol));
    }

    public void clearHighPriority(Long userId, Long accountId, String symbol) {
        highPrioritySymbols.remove(key(userId, accountId, symbol));
    }

    public int getSubscriberCount(String symbol) {
        String normalizedSymbol = symbol.toUpperCase(Locale.ROOT);
        return (int) subscriptions.keySet().stream()
                .filter(subscription -> subscription.symbol.equals(normalizedSymbol))
                .count();
    }

    public Set<String> getSubscribedSymbols() {
        return subscriptions.keySet().stream()
                .map(UserSymbolKey::symbol)
                .collect(Collectors.toUnmodifiableSet());
    }

    public Set<String> getSubscribedSymbolsForBroker(String brokerName) {
        String normalizedBroker = brokerName.toUpperCase(Locale.ROOT);
        return subscriptions.values().stream()
                .filter(subscription -> normalizedBroker.equals(subscription.brokerName))
                .map(MarketSubscription::symbol)
                .collect(Collectors.toUnmodifiableSet());
    }

    public Set<String> getSubscribedSymbolsForBroker(String brokerName, String apiEnvironment) {
        String normalizedBroker = brokerName.toUpperCase(Locale.ROOT);
        String normalizedEnvironment = normalizeTastytradeEnvironment(apiEnvironment);
        if (normalizedEnvironment == null) {
            return Set.of();
        }
        return subscriptions.values().stream()
                .filter(subscription -> normalizedBroker.equals(subscription.brokerName)
                        && normalizedEnvironment.equals(
                                normalizeTastytradeEnvironment(subscription.apiEnvironment)))
                .map(MarketSubscription::symbol)
                .collect(Collectors.toUnmodifiableSet());
    }

    public void publishTastytradeStreamQuote(MarketData quote) {
        if (quote == null || quote.getSymbol() == null || quote.getSymbol().isBlank()) {
            return;
        }
        String quoteEnvironment = normalizeTastytradeEnvironment(quote.getEnvironment());
        if (quoteEnvironment == null || "MOCK".equals(quoteEnvironment)) {
            return;
        }
        String symbol = quote.getSymbol().toUpperCase(Locale.ROOT);
        subscriptions.values().stream()
                .filter(subscription -> "TASTYTRADE".equals(subscription.brokerName)
                        && symbol.equals(subscription.symbol)
                        && quoteEnvironment.equals(
                                normalizeTastytradeEnvironment(subscription.apiEnvironment)))
                .forEach(subscription -> {
                    marketDataService.put(subscription.userId, subscription.accountId, quote);
                    marketPushService.getObject().pushMarketData(subscription.username, quote);
                });
    }

    private String normalizeTastytradeEnvironment(String environment) {
        if (environment == null || environment.isBlank()) {
            return null;
        }
        return switch (environment.trim().toUpperCase(Locale.ROOT)) {
            case "LIVE", "PRODUCTION" -> "LIVE";
            case "SANDBOX" -> "SANDBOX";
            case "MOCK" -> "MOCK";
            default -> null;
        };
    }

    @Scheduled(fixedRate = 1000)
    public void fetchMarketData() {
        if (subscriptions.isEmpty()) {
            if (noActiveSubscriptionsReported.compareAndSet(false, true)) {
                log.info("Market quote scheduler has no active subscriptions");
            }
            return;
        }
        noActiveSubscriptionsReported.set(false);

        boolean fetchLowPriority = tickCount.incrementAndGet() % 3 == 0;
        boolean hasExternalTastytradeSubscriptions = subscriptions.values().stream()
                .anyMatch(this::isExternalTastytradeSubscription);
        TastytradeMarketStreamService tastytradeMarketStream = hasExternalTastytradeSubscriptions
                ? tastytradeMarketStreamService.getIfAvailable()
                : null;
        Map<AccountKey, List<MarketSubscription>> byAccount = subscriptions.values().stream()
                .collect(Collectors.groupingBy(subscription ->
                        new AccountKey(subscription.brokerName, subscription.accountId)));

        for (List<MarketSubscription> accountSubscriptions : byAccount.values()) {
            MarketSubscription subscribedAccount = accountSubscriptions.getFirst();
            boolean externalTastytrade =
                    isExternalTastytradeSubscription(subscribedAccount);
            boolean accountEnvironmentStreamActive = externalTastytrade
                    && tastytradeMarketStream != null
                    && tastytradeMarketStream.isStreaming(subscribedAccount.apiEnvironment);
            if (accountEnvironmentStreamActive) {
                continue;
            }
            if (externalTastytrade
                    && !supportsTastytradeRestFallback(subscribedAccount.apiEnvironment)) {
                continue;
            }
            List<MarketSubscription> selected = accountSubscriptions.stream()
                    .filter(subscription -> fetchLowPriority
                            || highPrioritySymbols.contains(new UserSymbolKey(
                                    subscription.userId,
                                    subscription.accountId,
                                    subscription.symbol)))
                    .toList();
            if (selected.isEmpty()) continue;

            MarketSubscription account = selected.getFirst();
            List<String> symbols = selected.stream()
                    .map(MarketSubscription::symbol)
                    .distinct()
                    .toList();
            AccountKey accountKey = new AccountKey(account.brokerName, account.accountId);
            Long nextAttempt = nextFetchAttemptNanos.get(accountKey);
            if ((nextAttempt != null && System.nanoTime() < nextAttempt)
                    || !fetchingAccounts.add(accountKey)) {
                continue;
            }
            if (externalTastytrade && !accountEnvironmentStreamActive
                    && !isTastytradeFallbackFetchDue(accountKey, System.nanoTime())) {
                fetchingAccounts.remove(accountKey);
                continue;
            }

            try {
                long fetchStartedAt = System.nanoTime();
                Map<String, MarketData> result = fetchFromBroker(
                        account.brokerName,
                        account.accountNo,
                        symbols,
                        accountKey);
                long quotesWithLast = result.values().stream()
                        .filter(quote -> quote.getLastPrice() != null)
                        .count();
                long quotesWithBid = result.values().stream()
                        .filter(quote -> quote.getBidPrice() != null)
                        .count();
                long quotesWithAsk = result.values().stream()
                        .filter(quote -> quote.getAskPrice() != null)
                        .count();
                log.debug(
                        "Market quote batch fetched broker={} requested_count={} returned_count={} "
                                + "last_count={} bid_count={} ask_count={} duration_ms={}",
                        account.brokerName,
                        symbols.size(),
                        result.size(),
                        quotesWithLast,
                        quotesWithBid,
                        quotesWithAsk,
                        (System.nanoTime() - fetchStartedAt) / 1_000_000);
                long now = System.nanoTime();
                if (shouldLogRateLimited(lastBatchDiagnosticMillis, accountKey, now)) {
                    log.info(
                            "Market quote batch diagnostic broker={} requested_count={} returned_count={} "
                                    + "last_count={} bid_count={} ask_count={} duration_ms={}",
                            account.brokerName,
                            symbols.size(),
                            result.size(),
                            quotesWithLast,
                            quotesWithBid,
                            quotesWithAsk,
                            (System.nanoTime() - fetchStartedAt) / 1_000_000);
                }

                for (MarketSubscription subscription : selected) {
                    MarketData quote = result.get(subscription.symbol);
                    if (quote == null) continue;
                    marketDataService.put(subscription.userId, subscription.accountId, quote);
                    marketPushService.getObject().pushMarketData(subscription.username, quote);
                }
            } finally {
                fetchingAccounts.remove(accountKey);
            }
        }
    }

    private boolean isExternalTastytradeSubscription(MarketSubscription subscription) {
        return "TASTYTRADE".equals(subscription.brokerName)
                && !"MOCK".equalsIgnoreCase(subscription.apiEnvironment);
    }

    private boolean supportsTastytradeRestFallback(String apiEnvironment) {
        return "LIVE".equals(normalizeTastytradeEnvironment(apiEnvironment));
    }

    private boolean isTastytradeFallbackFetchDue(AccountKey accountKey, long nowNanos) {
        AtomicBoolean due = new AtomicBoolean();
        nextTastytradeFallbackFetchNanos.compute(accountKey, (ignored, nextFetchNanos) -> {
            if (nextFetchNanos == null || nowNanos >= nextFetchNanos) {
                due.set(true);
                return nowNanos + TASTYTRADE_REST_FALLBACK_INTERVAL_NANOS;
            }
            return nextFetchNanos;
        });
        return due.get();
    }

    private int loadMaxSymbols(String brokerName) {
        try {
            String sql = "SELECT max_symbols_per_request FROM t_broker_api_limit "
                    + "WHERE broker_id = ? AND api_name = 'GET_BATCH_MARKET_DATA'";
            Integer value = jdbc.queryForObject(sql, Integer.class, brokerName);
            if (value != null && value > 0) return value;
        } catch (Exception exception) {
            log.debug("读取 [{}] 行情批量上限失败，将使用默认值 {}", brokerName, DEFAULT_MAX_SYMBOLS);
        }
        return DEFAULT_MAX_SYMBOLS;
    }

    private Map<String, MarketData> fetchFromBroker(
            String brokerName, String accountNo, List<String> symbols, AccountKey accountKey) {
        BrokerClient client = brokerMap.get(brokerName);
        if (client == null) {
            logUnsupportedBroker(brokerName);
            return Map.of();
        }

        try {
            Map<String, MarketData> result = client.getBatchMarketData(accountNo, symbols);
            nextFetchAttemptNanos.remove(accountKey);
            if (result == null || result.isEmpty()) return Map.of();
            return result.entrySet().stream()
                    .filter(entry -> entry.getKey() != null && entry.getValue() != null)
                    .collect(Collectors.toMap(
                            entry -> entry.getKey().toUpperCase(Locale.ROOT),
                            Map.Entry::getValue,
                            (first, ignored) -> first));
        } catch (UnsupportedOperationException exception) {
            logUnsupportedBroker(brokerName);
            return Map.of();
        } catch (Exception exception) {
            nextFetchAttemptNanos.put(
                    accountKey, System.nanoTime() + MARKET_FETCH_FAILURE_BACKOFF_NANOS);
            if (shouldLogRateLimited(
                    lastFailureLogMillis, accountKey, System.nanoTime())) {
                Integer statusCode = exception instanceof BrokerApiException brokerApiException
                        ? brokerApiException.getStatusCode()
                        : null;
                log.warn("行情拉取失败 broker={} requested_count={} errorType={} statusCode={} retry_after_seconds={}",
                        brokerName,
                        symbols.size(),
                        exception.getClass().getSimpleName(),
                        statusCode,
                        MARKET_FETCH_FAILURE_BACKOFF_NANOS / 1_000_000_000);
            }
            return Map.of();
        }
    }

    private boolean shouldLogRateLimited(
            ConcurrentHashMap<AccountKey, Long> lastLoggedAt, AccountKey accountKey, long now) {
        AtomicBoolean shouldLog = new AtomicBoolean();
        lastLoggedAt.compute(accountKey, (ignored, previous) -> {
            if (previous == null || now - previous >= MARKET_DIAGNOSTIC_INTERVAL_NANOS) {
                shouldLog.set(true);
                return now;
            }
            return previous;
        });
        return shouldLog.get();
    }

    private void logUnsupportedBroker(String brokerName) {
        if (unsupportedMarketDataBrokers.add(brokerName)) {
            log.warn("券商未实现批量行情接口，不会使用模拟价格 broker={}", brokerName);
        }
    }

    private UserSymbolKey key(Long userId, Long accountId, String symbol) {
        return new UserSymbolKey(userId, accountId, symbol.trim().toUpperCase(Locale.ROOT));
    }

    private record UserSymbolKey(Long userId, Long accountId, String symbol) {}

    private record AccountKey(String brokerName, Long accountId) {}

    private record MarketSubscription(
            Long userId,
            Long accountId,
            String username,
            String brokerName,
            String accountNo,
            String apiEnvironment,
            String symbol) {}
}
