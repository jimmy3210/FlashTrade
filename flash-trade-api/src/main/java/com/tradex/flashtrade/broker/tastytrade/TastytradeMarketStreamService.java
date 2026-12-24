package com.tradex.flashtrade.broker.tastytrade;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.MarketDataService;
import com.tradex.flashtrade.service.MarketPushService;
import com.tradex.flashtrade.service.MarketSchedulerService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

@Service
public class TastytradeMarketStreamService implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TastytradeMarketStreamService.class);
    private static final int FEED_CHANNEL = 3;
    private static final String SETUP_VERSION = "0.1-DXF-JS/0.3.0";
    private static final int MAX_DXLINK_SUBSCRIPTIONS_PER_SESSION = 25_000;
    private static final int SUBSCRIPTIONS_PER_SYMBOL = 3;
    private static final int MAX_DXLINK_CHANGES_PER_MINUTE = 10_000;
    private static final int MAX_SYMBOLS_PER_SESSION =
            MAX_DXLINK_CHANGES_PER_MINUTE / SUBSCRIPTIONS_PER_SYMBOL;
    private static final long SUBSCRIPTION_CHANGE_WINDOW_NANOS = Duration.ofMinutes(1).toNanos();
    private static final Duration SESSION_SLOT_RETRY_DELAY = Duration.ofSeconds(30);
    private static final Duration SESSION_LEASE_RENEWAL_INTERVAL = Duration.ofSeconds(10);

    private final TastytradeRestClient restClient;
    private final BrokerConfigService brokerConfigService;
    private final BrokerAccountService accountService;
    private final TastytradeTokenService tokenService;
    private final MarketDataService marketDataService;
    private final MarketPushService marketPushService;
    private final MarketSchedulerService marketScheduler;
    private final ObjectMapper objectMapper;
    private final TastytradeDxLinkSessionRegistry sessionRegistry;
    private final boolean enabled;
    private final ReactorNettyWebSocketClient webSocketClient = new ReactorNettyWebSocketClient();
    private final BrokerMode fixedMode;
    private final ExecutorService executor;
    private final Map<BrokerMode, TastytradeMarketStreamService> environmentStreams =
            new ConcurrentHashMap<>();
    private final Set<String> desiredSymbols = ConcurrentHashMap.newKeySet();
    private final Set<String> sentSymbols = new HashSet<>();
    private final Map<String, MarketData> latestData = new ConcurrentHashMap<>();
    private final AtomicBoolean firstMarketEventLogged = new AtomicBoolean();
    private final Deque<SubscriptionChange> subscriptionChangeHistory = new ArrayDeque<>();
    private int subscriptionChangesInWindow;

    private volatile boolean running;
    private volatile boolean connectionStarted;
    private volatile boolean feedReady;
    private volatile Sinks.Many<String> outbound;
    private volatile String currentToken;
    private volatile String streamAccountNumber;
    private volatile BrokerMode streamMode;

    @org.springframework.beans.factory.annotation.Autowired
    public TastytradeMarketStreamService(
            TastytradeRestClient restClient,
            BrokerConfigService brokerConfigService,
            BrokerAccountService accountService,
            TastytradeTokenService tokenService,
            MarketDataService marketDataService,
            MarketPushService marketPushService,
            MarketSchedulerService marketScheduler,
            ObjectMapper objectMapper,
            TastytradeDxLinkSessionRegistry sessionRegistry,
            @Value("${app.tastytrade.market-stream.enabled:false}") boolean enabled) {
        this(restClient, brokerConfigService, accountService, tokenService,
                marketDataService, marketPushService, marketScheduler, objectMapper,
                sessionRegistry, enabled, null);
    }

    private TastytradeMarketStreamService(
            TastytradeRestClient restClient,
            BrokerConfigService brokerConfigService,
            BrokerAccountService accountService,
            TastytradeTokenService tokenService,
            MarketDataService marketDataService,
            MarketPushService marketPushService,
            MarketSchedulerService marketScheduler,
            ObjectMapper objectMapper,
            TastytradeDxLinkSessionRegistry sessionRegistry,
            boolean enabled,
            BrokerMode fixedMode) {
        this.restClient = restClient;
        this.brokerConfigService = brokerConfigService;
        this.accountService = accountService;
        this.tokenService = tokenService;
        this.marketDataService = marketDataService;
        this.marketPushService = marketPushService;
        this.marketScheduler = marketScheduler;
        this.objectMapper = objectMapper;
        this.sessionRegistry = sessionRegistry;
        this.enabled = enabled;
        this.fixedMode = fixedMode;
        String threadName = fixedMode == null
                ? "tastytrade-market-stream-manager"
                : "tastytrade-market-stream-" + fixedMode.name().toLowerCase();
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
    }

    public TastytradeMarketStreamService(
            TastytradeRestClient restClient,
            BrokerConfigService brokerConfigService,
            MarketDataService marketDataService,
            MarketPushService marketPushService,
            ObjectMapper objectMapper,
            TastytradeDxLinkSessionRegistry sessionRegistry,
            boolean enabled) {
        this(restClient, brokerConfigService, null, null, marketDataService, marketPushService,
                objectMapper, sessionRegistry, enabled);
    }

    public TastytradeMarketStreamService(
            TastytradeRestClient restClient,
            BrokerConfigService brokerConfigService,
            BrokerAccountService accountService,
            TastytradeTokenService tokenService,
            MarketDataService marketDataService,
            MarketPushService marketPushService,
            ObjectMapper objectMapper,
            TastytradeDxLinkSessionRegistry sessionRegistry,
            boolean enabled) {
        this(restClient, brokerConfigService, accountService, tokenService,
                marketDataService, marketPushService, null, objectMapper, sessionRegistry, enabled);
    }

    public boolean isEnabled() {
        if (fixedMode == null) {
            return externalModes().stream().anyMatch(this::hasEligibleAccounts);
        }
        return hasEligibleAccounts(fixedMode);
    }

    private boolean hasEligibleAccounts(BrokerMode mode) {
        if (!enabled) {
            log.debug("Tastytrade market stream is disabled by configuration");
            return false;
        }
        if (accountService == null || tokenService == null) {
            log.debug("Tastytrade market stream is unavailable because account or token services are missing");
            return false;
        }
        try {
            var accounts = accountService.getActiveBoundTastytradeAccountsForSync();
            if (accounts.isEmpty()) {
                log.debug("Tastytrade market stream has no eligible active bound accounts");
                return false;
            }
            List<String> accountNumbers = accounts.stream()
                    .map(account -> account.getAccountNo())
                    .filter(accountNumber -> accountService.getTastytradeModeForAccount(accountNumber) == mode)
                    .toList();
            if (accountNumbers.isEmpty()) {
                log.debug("Tastytrade market stream has no active accounts for environment={}", mode);
                return false;
            }
            if (!tokenService.credentialsMatch(accountNumbers, mode)) {
                log.warn("Tastytrade market stream disabled because active external accounts do not share one validated OAuth grant account_count={}",
                        accountNumbers.size());
                return false;
            }
            brokerConfigService.requireAccountMode("TASTYTRADE", mode);
            if (fixedMode != null) {
                streamAccountNumber = accountNumbers.getFirst();
                streamMode = mode;
            }
            log.debug("Tastytrade market stream is eligible environment={} active_external_account_count={}",
                    mode, accountNumbers.size());
            return true;
        } catch (BusinessException | BrokerApiException | org.springframework.dao.DataAccessException exception) {
            log.warn("Tastytrade market stream disabled for environment={} because account authorization is unavailable ({})",
                    mode, exception.getClass().getSimpleName());
            return false;
        }
    }

    private List<BrokerMode> externalModes() {
        return List.of(BrokerMode.PRODUCTION, BrokerMode.SANDBOX);
    }

    public boolean isStreaming() {
        if (fixedMode == null) {
            return environmentStreams.values().stream()
                    .anyMatch(TastytradeMarketStreamService::isStreaming);
        }
        return feedReady && outbound != null;
    }

    public boolean isStreaming(String apiEnvironment) {
        BrokerMode mode = switch (apiEnvironment == null
                ? "" : apiEnvironment.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "LIVE", "PRODUCTION" -> BrokerMode.PRODUCTION;
            case "SANDBOX" -> BrokerMode.SANDBOX;
            default -> null;
        };
        if (mode == null) return false;
        if (fixedMode != null) return fixedMode == mode && isStreaming();
        TastytradeMarketStreamService stream = environmentStreams.get(mode);
        return stream != null && stream.isStreaming();
    }

    public synchronized void updateSubscriptions(Set<String> symbols) {
        if (fixedMode == null) {
            updateEnvironmentSubscriptions(symbols);
            return;
        }
        if (!isEnabled()) return;

        Set<String> normalized = new HashSet<>();
        for (String symbol : symbols) {
            if (symbol != null && symbol.matches("[A-Za-z][A-Za-z0-9.\\-]{0,9}")) {
                normalized.add(symbol.toUpperCase());
            }
        }
        if (marketScheduler != null) {
            normalized.retainAll(marketScheduler.getSubscribedSymbolsForBroker(
                    "TASTYTRADE", apiEnvironmentForMode(streamMode)));
        }
        if (normalized.size() > MAX_DXLINK_SUBSCRIPTIONS_PER_SESSION / SUBSCRIPTIONS_PER_SYMBOL) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade DXLink 每个会话最多支持 8333 个当前行情标的");
        }
        if (normalized.size() > MAX_SYMBOLS_PER_SESSION) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                    "Tastytrade DXLink 当前系统单会话最多订阅 3333 个行情标的");
        }
        if (feedReady) {
            recordSubscriptionChanges(countChangesBetween(normalized, sentSymbols));
        }
        latestData.keySet().removeIf(symbol -> !normalized.contains(symbol));
        desiredSymbols.clear();
        desiredSymbols.addAll(normalized);

        if (!desiredSymbols.isEmpty() && running && !connectionStarted) {
            connectionStarted = true;
            executor.submit(this::connectLoop);
        }
        if (feedReady) {
            sendSubscriptionDelta(true);
        }
    }

    private void updateEnvironmentSubscriptions(Set<String> symbols) {
        Set<String> normalized = normalizeSymbols(symbols);
        Set<String> combinedSymbols = new HashSet<>();
        for (BrokerMode mode : externalModes()) {
            if (!hasEligibleAccounts(mode)) {
                stopEnvironmentStream(mode);
                continue;
            }
            Set<String> modeSymbols = marketScheduler == null
                    ? normalized
                    : marketScheduler.getSubscribedSymbolsForBroker(
                            "TASTYTRADE", apiEnvironmentForMode(mode));
            modeSymbols = normalizeSymbols(modeSymbols);
            combinedSymbols.addAll(modeSymbols);
            TastytradeMarketStreamService stream = environmentStreams.get(mode);
            if (modeSymbols.isEmpty()) {
                if (stream != null) stream.updateSubscriptions(Set.of());
                continue;
            }
            if (stream == null) {
                stream = new TastytradeMarketStreamService(
                        restClient,
                        brokerConfigService,
                        accountService,
                        tokenService,
                        marketDataService,
                        marketPushService,
                        marketScheduler,
                        objectMapper,
                        sessionRegistry,
                        enabled,
                        mode);
                environmentStreams.put(mode, stream);
            }
            stream.updateSubscriptions(modeSymbols);
            if (running) stream.start();
        }
        desiredSymbols.clear();
        desiredSymbols.addAll(combinedSymbols);
    }

    private Set<String> normalizeSymbols(Set<String> symbols) {
        Set<String> normalized = new HashSet<>();
        for (String symbol : symbols) {
            if (symbol != null && symbol.matches("[A-Za-z][A-Za-z0-9.\\-]{0,9}")) {
                normalized.add(symbol.toUpperCase(java.util.Locale.ROOT));
            }
        }
        return normalized;
    }

    private void stopEnvironmentStream(BrokerMode mode) {
        TastytradeMarketStreamService stream = environmentStreams.remove(mode);
        if (stream != null) stream.stop();
    }

    private String apiEnvironmentForMode(BrokerMode mode) {
        return switch (mode) {
            case SANDBOX -> "SANDBOX";
            case PRODUCTION -> "LIVE";
            case MOCK -> "MOCK";
        };
    }

    private void connectLoop() {
        while (running && !desiredSymbols.isEmpty()) {
            boolean leaseAcquired = false;
            boolean sessionSlotUnavailable = true;
            try {
                leaseAcquired = sessionRegistry.tryAcquire(streamMode);
                if (leaseAcquired) {
                    sessionSlotUnavailable = false;
                    log.debug("Connecting to Tastytrade DXLink environment={} subscribed_symbol_count={}",
                            streamMode, desiredSymbols.size());
                    publishRestSnapshotIfSupported();
                    var quoteToken = restClient.getQuoteToken(streamAccountNumber, streamMode);
                    URI uri = validatedDxLinkUri(quoteToken.getDxlinkUrl());
                    webSocketClient.execute(uri, session -> handleSession(session, quoteToken.getToken())).block();
                } else {
                    log.warn("Tastytrade DXLink session limit reached; retrying after {} seconds",
                            SESSION_SLOT_RETRY_DELAY.toSeconds());
                }
            } catch (Exception exception) {
                log.warn("Tastytrade market stream connection failed ({})",
                        exception.getClass().getSimpleName());
            } finally {
                outbound = null;
                currentToken = null;
                feedReady = false;
                synchronized (this) {
                    sentSymbols.clear();
                }
                if (leaseAcquired) {
                    sessionRegistry.release(streamMode);
                }
            }
            if (running && !desiredSymbols.isEmpty()) {
                try {
                    Thread.sleep((sessionSlotUnavailable
                            ? SESSION_SLOT_RETRY_DELAY
                            : Duration.ofSeconds(5)).toMillis());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        connectionStarted = false;
    }

    private void publishRestSnapshotIfSupported() {
        if (streamMode != BrokerMode.PRODUCTION || marketScheduler == null || desiredSymbols.isEmpty()) {
            return;
        }
        try {
            var snapshots = restClient.getBatchMarketData(
                    streamAccountNumber, List.copyOf(desiredSymbols), streamMode);
            snapshots.forEach((symbol, snapshot) -> {
                latestData.put(symbol.toUpperCase(), snapshot);
                marketScheduler.publishTastytradeStreamQuote(snapshot);
            });
        } catch (RuntimeException exception) {
            log.warn("Tastytrade REST market snapshot unavailable before DXLink connection error_type={}",
                    exception.getClass().getSimpleName());
        }
    }

    private Mono<Void> handleSession(WebSocketSession session, String token) {
        Sinks.Many<String> sink = Sinks.many().replay().limit(64);
        outbound = sink;
        currentToken = token;
        this.feedReady = false;
        firstMarketEventLogged.set(false);
        synchronized (this) {
            sentSymbols.clear();
            subscriptionChangeHistory.clear();
            subscriptionChangesInWindow = 0;
        }
        emit(Map.of(
                "type", "SETUP",
                "channel", 0,
                "version", SETUP_VERSION,
                "keepaliveTimeout", 60,
                "acceptKeepaliveTimeout", 60));

        Flux<WebSocketMessage> outboundMessages = Flux.merge(
                sink.asFlux().map(session::textMessage),
                Flux.interval(java.time.Duration.ofSeconds(30))
                        .map(tick -> session.textMessage(json(Map.of(
                                "type", "KEEPALIVE", "channel", 0)))));
        Mono<Void> receive = session.receive()
                .map(WebSocketMessage::getPayloadAsText)
                .doOnNext(this::handleFrame)
                .then();
        Mono<Void> leaseRenewal = Flux.interval(SESSION_LEASE_RENEWAL_INTERVAL)
                .concatMap(ignored -> Mono.fromCallable(() -> sessionRegistry.renew(streamMode))
                        .subscribeOn(Schedulers.boundedElastic())
                        .flatMap(renewed -> {
                            if (renewed) return Mono.<Void>empty();
                            log.warn("Tastytrade DXLink session lease lost; closing connection");
                            return session.close(CloseStatus.GOING_AWAY);
                        }))
                .doOnError(exception -> log.error(
                        "Tastytrade DXLink session lease renewal failed error_type={}",
                        exception.getClass().getSimpleName()))
                .then();
        return Mono.when(session.send(outboundMessages), receive, leaseRenewal);
    }

    private void handleFrame(String text) {
        JsonNode frame;
        try {
            frame = objectMapper.readTree(text);
        } catch (JsonProcessingException exception) {
            log.warn("Ignoring malformed Tastytrade stream frame");
            return;
        }
        String type = frame.path("type").asText();
        switch (type) {
            case "AUTH_STATE" -> {
                if ("UNAUTHORIZED".equals(frame.path("state").asText())) {
                    log.debug("Tastytrade DXLink requested authorization");
                    String token = currentToken;
                    if (token != null) {
                        emit(Map.of("type", "AUTH", "channel", 0, "token", token));
                    }
                } else if ("AUTHORIZED".equals(frame.path("state").asText())) {
                    log.debug("Tastytrade DXLink authorization succeeded");
                    emit(Map.of("type", "CHANNEL_REQUEST", "channel", FEED_CHANNEL,
                            "service", "FEED", "parameters", Map.of("contract", "AUTO")));
                }
            }
            case "CHANNEL_OPENED" -> emit(feedSetup());
            case "FEED_CONFIG" -> {
                feedReady = true;
                log.debug("Tastytrade DXLink feed configured environment={} subscribed_symbol_count={}",
                        streamMode, desiredSymbols.size());
                sendSubscriptionDelta();
            }
            case "FEED_DATA" -> handleFeedData(frame.path("data"));
            case "ERROR" -> log.warn("Tastytrade DXLink reported an error");
            default -> {
            }
        }
    }

    private Map<String, Object> feedSetup() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("Quote", List.of("eventType", "eventSymbol", "bidPrice", "askPrice", "bidSize", "askSize"));
        fields.put("Trade", List.of("eventType", "eventSymbol", "price", "dayVolume", "size"));
        fields.put("Summary", List.of("eventType", "eventSymbol", "prevDayClosePrice"));
        return Map.of("type", "FEED_SETUP", "channel", FEED_CHANNEL,
                "acceptAggregationPeriod", 0.1, "acceptDataFormat", "COMPACT",
                "acceptEventFields", fields);
    }

    private synchronized void sendSubscriptionDelta() {
        sendSubscriptionDelta(false);
    }

    private synchronized void sendSubscriptionDelta(boolean alreadyRecorded) {
        if (!feedReady || outbound == null) return;
        Set<String> addSymbols = new HashSet<>(desiredSymbols);
        addSymbols.removeAll(sentSymbols);
        Set<String> removeSymbols = new HashSet<>(sentSymbols);
        removeSymbols.removeAll(desiredSymbols);
        if (addSymbols.isEmpty() && removeSymbols.isEmpty()) return;
        if (!alreadyRecorded) {
            recordSubscriptionChanges(countChangeEntries(addSymbols, removeSymbols));
        }

        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "FEED_SUBSCRIPTION");
        frame.put("channel", FEED_CHANNEL);
        if (sentSymbols.isEmpty()) frame.put("reset", true);
        frame.put("add", subscriptionEntries(addSymbols));
        if (!removeSymbols.isEmpty()) frame.put("remove", subscriptionEntries(removeSymbols));
        emit(frame);
        sentSymbols.clear();
        sentSymbols.addAll(desiredSymbols);
    }

    private int countChangesBetween(Set<String> desired, Set<String> current) {
        Set<String> addSymbols = new HashSet<>(desired);
        addSymbols.removeAll(current);
        Set<String> removeSymbols = new HashSet<>(current);
        removeSymbols.removeAll(desired);
        return countChangeEntries(addSymbols, removeSymbols);
    }

    private int countChangeEntries(Set<String> addSymbols, Set<String> removeSymbols) {
        return (addSymbols.size() + removeSymbols.size()) * SUBSCRIPTIONS_PER_SYMBOL;
    }

    private void recordSubscriptionChanges(int changeCount) {
        if (changeCount == 0) return;

        long now = System.nanoTime();
        while (!subscriptionChangeHistory.isEmpty()
                && now - subscriptionChangeHistory.peekFirst().recordedAtNanos()
                        >= SUBSCRIPTION_CHANGE_WINDOW_NANOS) {
            subscriptionChangesInWindow -= subscriptionChangeHistory.removeFirst().count();
        }
        if (changeCount > MAX_DXLINK_CHANGES_PER_MINUTE
                || subscriptionChangesInWindow + changeCount > MAX_DXLINK_CHANGES_PER_MINUTE) {
            log.warn("Tastytrade DXLink subscription change rejected requested_changes={} window_changes={}",
                    changeCount, subscriptionChangesInWindow);
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                    "Tastytrade DXLink 每分钟订阅变更超过 10000 次限制");
        }
        subscriptionChangeHistory.addLast(new SubscriptionChange(now, changeCount));
        subscriptionChangesInWindow += changeCount;
    }

    private List<Map<String, String>> subscriptionEntries(Set<String> symbols) {
        List<Map<String, String>> entries = new ArrayList<>();
        for (String symbol : symbols) {
            entries.add(Map.of("type", "Quote", "symbol", symbol));
            entries.add(Map.of("type", "Trade", "symbol", symbol));
            entries.add(Map.of("type", "Summary", "symbol", symbol));
        }
        return entries;
    }

    private void handleFeedData(JsonNode data) {
        if (!data.isArray()) return;
        for (JsonNode wrappedEvent : data) {
            JsonNode event = wrappedEvent.size() == 2 && wrappedEvent.get(1).isArray()
                    ? wrappedEvent.get(1) : wrappedEvent;
            if (!event.isArray() || event.size() < 3) continue;
            String eventType = event.get(0).asText();
            String symbol = event.get(1).asText();
            if (!desiredSymbols.contains(symbol.toUpperCase())) continue;
            if (firstMarketEventLogged.compareAndSet(false, true)) {
                log.debug("First Tastytrade DXLink market event received environment={} event_type={}",
                        streamMode, eventType);
            }

            MarketData previous = latestData.get(symbol.toUpperCase());
            BigDecimal last = previous == null ? null : previous.getLastPrice();
            BigDecimal previousClose = previous == null ? null : previous.getPreviousClose();
            BigDecimal bid = previous == null ? null : previous.getBidPrice();
            BigDecimal ask = previous == null ? null : previous.getAskPrice();
            long quoteTimestamp = previous == null ? 0 : previous.getTimestamp();
            if ("Quote".equals(eventType) && event.size() >= 4) {
                BigDecimal updatedBid = decimal(event.get(2));
                BigDecimal updatedAsk = decimal(event.get(3));
                if (updatedBid != null) bid = updatedBid;
                if (updatedAsk != null) ask = updatedAsk;
                if (updatedBid != null && updatedAsk != null) {
                    quoteTimestamp = System.currentTimeMillis();
                }
            } else if ("Trade".equals(eventType)) {
                BigDecimal updatedLast = decimal(event.get(2));
                if (updatedLast == null) continue;
                last = updatedLast;
            } else if ("Summary".equals(eventType)) {
                BigDecimal updatedPreviousClose = decimal(event.get(2));
                if (updatedPreviousClose == null) continue;
                previousClose = updatedPreviousClose;
            } else {
                continue;
            }
            MarketData marketData = MarketData.builder()
                    .symbol(symbol.toUpperCase())
                    .lastPrice(last)
                    .previousClose(previousClose)
                    .bidPrice(bid)
                    .askPrice(ask)
                    .timestamp(quoteTimestamp)
                    .source("TASTYTRADE_DXLINK")
                    .environment(streamMode == null ? null : streamMode.name())
                    .build();
            latestData.put(symbol.toUpperCase(), marketData);
            if (marketScheduler != null) {
                marketScheduler.publishTastytradeStreamQuote(marketData);
            } else {
                marketDataService.put(marketData);
                marketPushService.pushMarketData(marketData);
            }
        }
    }

    private BigDecimal decimal(JsonNode node) {
        if (node == null || node.isNull() || !node.isNumber()) return null;
        try {
            return new BigDecimal(node.asText());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private URI validatedDxLinkUri(String url) {
        URI uri = URI.create(url);
        String host = uri.getHost();
        if (!"wss".equalsIgnoreCase(uri.getScheme())
                || host == null
                || !host.toLowerCase().endsWith(".dxfeed.com")
                || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) {
            throw new BrokerApiException("TASTYTRADE", 502, "Invalid DXLink endpoint");
        }
        return uri;
    }

    private void emit(Map<String, Object> frame) {
        Sinks.Many<String> sink = outbound;
        if (sink != null && !sink.tryEmitNext(json(frame)).isSuccess()) {
            throw new IllegalStateException("Could not queue DXLink frame");
        }
    }

    private String json(Map<String, Object> frame) {
        try {
            return objectMapper.writeValueAsString(frame);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not encode DXLink frame", exception);
        }
    }

    private record SubscriptionChange(long recordedAtNanos, int count) {
    }

    @Override
    public void start() {
        running = true;
        if (fixedMode == null) {
            environmentStreams.values().forEach(TastytradeMarketStreamService::start);
        } else if (!desiredSymbols.isEmpty() && !connectionStarted) {
            connectionStarted = true;
            executor.submit(this::connectLoop);
        }
    }

    @Override
    public void stop() {
        running = false;
        if (fixedMode == null) {
            environmentStreams.values().forEach(TastytradeMarketStreamService::stop);
            environmentStreams.clear();
        }
        Sinks.Many<String> currentOutbound = outbound;
        if (currentOutbound != null) currentOutbound.tryEmitComplete();
        executor.shutdownNow();
        connectionStarted = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }
}
