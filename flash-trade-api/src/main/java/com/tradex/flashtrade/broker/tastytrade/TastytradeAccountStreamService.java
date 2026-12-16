package com.tradex.flashtrade.broker.tastytrade;

import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.config.BrokerSyncProperties.AccountMapping;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerService;
import com.tradex.flashtrade.service.BrokerSyncService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

@Service
public class TastytradeAccountStreamService implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TastytradeAccountStreamService.class);
    private static final Duration REFRESH_DEBOUNCE = Duration.ofSeconds(1);
    private static final Duration POSITION_REFRESH_DEBOUNCE = Duration.ofMillis(500);
    private static final Duration HEARTBEAT_INTERVAL = Duration.ofSeconds(20);

    private final TastytradeTokenService tokenService;
    private final TastytradeProperties tastytradeProperties;
    private final BrokerSyncProperties brokerSyncProperties;
    private final BrokerConfigService brokerConfigService;
    private final BrokerAccountService accountService;
    private final BrokerService brokerService;
    private final BrokerSyncService brokerSyncService;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private volatile Map<String, AccountMapping> accountsByNumber = Map.of();
    private volatile List<String> accountNumbers = List.of();
    private final AtomicLong requestId = new AtomicLong();
    private final Map<String, ScheduledFuture<?>> pendingRefreshes = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> pendingPositionRefreshes =
            new ConcurrentHashMap<>();
    private final ScheduledThreadPoolExecutor refreshExecutor = new ScheduledThreadPoolExecutor(1, runnable -> {
        Thread thread = new Thread(runnable, "tastytrade-account-refresh");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService connectionExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "tastytrade-account-stream");
        thread.setDaemon(true);
        return thread;
    });
    private final ReactorNettyWebSocketClient webSocketClient = new ReactorNettyWebSocketClient();

    private volatile boolean running;
    private volatile boolean connectionStarted;
    private volatile boolean connected;
    private volatile Sinks.Many<String> outbound;
    private volatile BrokerMode streamMode;
    private volatile String streamAccountNumber;

    @Autowired
    public TastytradeAccountStreamService(
            TastytradeTokenService tokenService,
            TastytradeProperties tastytradeProperties,
            BrokerSyncProperties brokerSyncProperties,
            BrokerConfigService brokerConfigService,
            BrokerService brokerService,
            BrokerSyncService brokerSyncService,
            ObjectMapper objectMapper,
            BrokerAccountService accountService,
            @Value("${app.tastytrade.account-stream.enabled:false}") boolean enabled) {
        this.tokenService = tokenService;
        this.tastytradeProperties = tastytradeProperties;
        this.brokerSyncProperties = brokerSyncProperties;
        this.brokerConfigService = brokerConfigService;
        this.accountService = accountService;
        this.brokerService = brokerService;
        this.brokerSyncService = brokerSyncService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.refreshExecutor.setRemoveOnCancelPolicy(true);
        refreshAccountMappings(false);

    }

    public TastytradeAccountStreamService(
            TastytradeTokenService tokenService,
            TastytradeProperties tastytradeProperties,
            BrokerSyncProperties brokerSyncProperties,
            BrokerConfigService brokerConfigService,
            BrokerService brokerService,
            BrokerSyncService brokerSyncService,
            ObjectMapper objectMapper,
            boolean enabled) {
        this(tokenService, tastytradeProperties, brokerSyncProperties, brokerConfigService,
                brokerService, brokerSyncService, objectMapper, null, enabled);
    }

    public boolean isEnabled() {
        if (!enabled || !brokerSyncProperties.isEnabled()) {
            return false;
        }
        refreshAccountMappings();
        if (accountNumbers.isEmpty()) return false;
        try {
            BrokerMode selectedMode = resolveStreamMode();
            if (selectedMode == null || selectedMode == BrokerMode.MOCK) {
                return false;
            }
            brokerConfigService.requireAccountMode("TASTYTRADE", selectedMode);
            streamMode = selectedMode;
            return true;
        } catch (BusinessException | BrokerApiException | DataAccessException exception) {
            log.warn("Tastytrade account stream disabled because account environment is unavailable ({})",
                    exception.getClass().getSimpleName());
            return false;
        }
    }

    private void refreshAccountMappings() {
        refreshAccountMappings(true);
    }

    private void refreshAccountMappings(boolean includeBoundAccounts) {
        Map<String, AccountMapping> configuredAccounts = new HashMap<>();
        Set<String> ambiguousAccounts = new HashSet<>();
        for (AccountMapping mapping : brokerSyncProperties.getAccounts()) {
            if (mapping == null || mapping.getUserId() == null
                    || !"TASTYTRADE".equalsIgnoreCase(mapping.getBrokerName())
                    || mapping.getAccountId() == null || mapping.getAccountId().isBlank()) {
                continue;
            }
            addAccountMapping(configuredAccounts, ambiguousAccounts, mapping);
        }
        if (includeBoundAccounts && accountService != null) {
            try {
                for (var account : accountService.getActiveBoundTastytradeAccountsForSync()) {
                    AccountMapping mapping = new AccountMapping();
                    mapping.setUserId(account.getCurrentBindingUserId());
                    mapping.setBrokerName("TASTYTRADE");
                    mapping.setAccountId(account.getAccountNo());
                    mapping.setBrokerAccountId(account.getId());
                    addAccountMapping(configuredAccounts, ambiguousAccounts, mapping);
                }
            } catch (DataAccessException exception) {
                log.warn("Could not refresh bound Tastytrade account mappings ({})",
                        exception.getClass().getSimpleName());
            }
        }
        ambiguousAccounts.forEach(configuredAccounts::remove);
        if (!ambiguousAccounts.isEmpty()) {
            log.warn("Skipping ambiguous Tastytrade account mappings");
        }
        this.accountsByNumber = Map.copyOf(configuredAccounts);
        this.accountNumbers = List.copyOf(configuredAccounts.keySet());
    }

    private void addAccountMapping(
            Map<String, AccountMapping> accounts,
            Set<String> ambiguousAccounts,
            AccountMapping mapping) {
        String accountNumber = mapping.getAccountId().trim();
        if (ambiguousAccounts.contains(accountNumber)) return;
        AccountMapping existing = accounts.putIfAbsent(accountNumber, mapping);
        if (existing == null) return;
        if (!existing.getUserId().equals(mapping.getUserId())) {
            accounts.remove(accountNumber);
            ambiguousAccounts.add(accountNumber);
        } else if (mapping.getBrokerAccountId() != null) {
            existing.setBrokerAccountId(mapping.getBrokerAccountId());
        }
    }

    private BrokerMode resolveStreamMode() {
        BrokerMode selectedMode = null;
        for (String accountNumber : accountNumbers) {
            if (accountService == null) return null;
            BrokerMode accountMode = accountService.getTastytradeModeForAccount(accountNumber);
            if (accountMode == null || accountMode == BrokerMode.MOCK) {
                return null;
            }
            if (selectedMode != null && selectedMode != accountMode) {
                log.warn("Tastytrade account stream disabled because accounts use mixed environments");
                return null;
            }
            selectedMode = accountMode;
        }
        if (selectedMode == null || !tokenService.credentialsMatch(accountNumbers, selectedMode)) {
            log.warn("Tastytrade account stream disabled because accounts do not share one validated OAuth grant");
            return null;
        }
        streamAccountNumber = accountNumbers.get(0);
        return selectedMode;
    }

    @Override
    public void start() {
        running = true;
        if (isEnabled() && !connectionStarted) {
            connectionStarted = true;
            connectionExecutor.submit(this::connectLoop);
        }
    }

    private void connectLoop() {
        long backoffSeconds = 5;
        while (running) {
            boolean acknowledged = false;
            try {
                URI endpoint = accountStreamerEndpoint();
                String token = tokenService.getSessionToken(streamMode, streamAccountNumber);
                webSocketClient.execute(endpoint, session -> handleSession(session, token)).block();
                acknowledged = connected;
            } catch (Exception exception) {
                log.warn("Tastytrade account stream disconnected ({})",
                        exception.getClass().getSimpleName());
            } finally {
                acknowledged |= connected;
                connected = false;
                outbound = null;
            }
            if (!running) break;
            long delaySeconds = backoffSeconds;
            backoffSeconds = acknowledged ? 5 : Math.min(backoffSeconds * 2, 60);
            try {
                Thread.sleep(TimeUnit.SECONDS.toMillis(delaySeconds));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        connectionStarted = false;
    }

    private URI accountStreamerEndpoint() {
        BrokerMode mode = streamMode;
        URI restEndpoint = URI.create(tastytradeProperties.getBaseUrl(mode));
        String host = restEndpoint.getHost();
        if (!"https".equalsIgnoreCase(restEndpoint.getScheme())) {
            throw new IllegalStateException("Tastytrade REST endpoint must use HTTPS");
        }
        if (mode == BrokerMode.SANDBOX && "api.cert.tastyworks.com".equalsIgnoreCase(host)) {
            return URI.create("wss://streamer.cert.tastyworks.com");
        }
        if (mode == BrokerMode.PRODUCTION && "api.tastyworks.com".equalsIgnoreCase(host)) {
            return URI.create("wss://streamer.tastyworks.com");
        }
        throw new IllegalStateException("Tastytrade REST host does not match the enabled broker mode");
    }

    private Mono<Void> handleSession(WebSocketSession session, String initialToken) {
        Sinks.Many<String> sink = Sinks.many().replay().limit(16);
        outbound = sink;
        connected = false;
        emit(connectMessage(initialToken));

        Flux<String> heartbeats = Flux.interval(HEARTBEAT_INTERVAL)
                .filter(ignored -> connected)
                .flatMap(ignored -> Mono.fromCallable(
                                () -> tokenService.getSessionToken(streamMode, streamAccountNumber))
                        .subscribeOn(Schedulers.boundedElastic())
                        .map(this::heartbeatMessage));
        Flux<WebSocketMessage> outboundMessages = Flux.merge(sink.asFlux(), heartbeats)
                .map(session::textMessage);
        Mono<Void> receive = session.receive()
                .map(WebSocketMessage::getPayloadAsText)
                .doOnNext(this::handleFrame)
                .then();
        return Mono.when(session.send(outboundMessages), receive);
    }

    private Map<String, Object> connectMessage(String token) {
        return Map.of(
                "action", "connect",
                "value", accountNumbers,
                "auth-token", token,
                "request-id", requestId.incrementAndGet());
    }

    private String heartbeatMessage(String token) {
        return json(Map.of(
                "action", "heartbeat",
                "auth-token", token,
                "request-id", requestId.incrementAndGet()));
    }

    private void handleFrame(String text) {
        JsonNode frame;
        try {
            frame = objectMapper.readTree(text);
        } catch (JsonProcessingException exception) {
            log.warn("Ignoring malformed Tastytrade account stream message");
            return;
        }

        if ("error".equalsIgnoreCase(frame.path("status").asText())) {
            throw new IllegalStateException("Tastytrade account stream rejected a message");
        }
        if ("connect".equals(frame.path("action").asText())
                && "ok".equalsIgnoreCase(frame.path("status").asText())) {
            validateConnectedAccounts(frame.path("value"));
            connected = true;
            log.info("Tastytrade account stream connected environment={} accountCount={}",
                    streamMode, accountNumbers.size());
            return;
        }

        String notificationType = frame.path("type").asText();
        if (!notificationType.isBlank()) {
            handleNotification(frame);
        }
    }

    private void validateConnectedAccounts(JsonNode value) {
        if (!value.isArray()) {
            throw new IllegalStateException("Tastytrade account stream returned an invalid account acknowledgement");
        }
        Set<String> acknowledged = new HashSet<>();
        value.forEach(account -> acknowledged.add(account.asText()));
        if (!acknowledged.equals(Set.copyOf(accountNumbers))) {
            throw new IllegalStateException("Tastytrade account stream acknowledged an unexpected account scope");
        }
    }

    void handleNotification(JsonNode notification) {
        String notificationType = notification.path("type").asText();
        JsonNode data = notification.path("data");
        if (notificationType.isBlank() || !data.isObject()) return;
        String accountNumber = data.path("account-number").asText();
        AccountMapping mapping = accountsByNumber.get(accountNumber);
        if (mapping != null) {
            if (isPositionAffectingNotification(notificationType, data)) {
                schedulePositionRefresh(accountNumber, mapping);
            } else {
                scheduleRefresh(accountNumber, mapping);
            }
        }
    }

    private boolean isPositionAffectingNotification(String notificationType, JsonNode data) {
        if ("Position".equalsIgnoreCase(notificationType)) {
            return true;
        }
        if (!"Order".equalsIgnoreCase(notificationType)) {
            return false;
        }
        if ("Filled".equalsIgnoreCase(data.path("status").asText())) {
            return true;
        }
        JsonNode legs = data.path("legs");
        if (!legs.isArray()) {
            return false;
        }
        for (JsonNode leg : legs) {
            JsonNode fills = leg.path("fills");
            if (fills.isArray() && !fills.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void schedulePositionRefresh(String accountNumber, AccountMapping mapping) {
        AtomicReference<ScheduledFuture<?>> scheduledReference = new AtomicReference<>();
        ScheduledFuture<?> scheduled = refreshExecutor.schedule(() -> {
            pendingPositionRefreshes.remove(accountNumber, scheduledReference.get());
            try {
                brokerService.evictAccountCache("TASTYTRADE", accountNumber);
                brokerSyncService.requestTastytradePositionRefresh(mapping);
            } catch (Exception exception) {
                log.warn("Tastytrade position refresh request failed ({})",
                        exception.getClass().getSimpleName());
            }
        }, POSITION_REFRESH_DEBOUNCE.toMillis(), TimeUnit.MILLISECONDS);
        scheduledReference.set(scheduled);
        ScheduledFuture<?> previous = pendingPositionRefreshes.put(accountNumber, scheduled);
        if (previous != null) {
            previous.cancel(false);
        }
    }

    private void scheduleRefresh(String accountNumber, AccountMapping mapping) {
        AtomicReference<ScheduledFuture<?>> scheduledReference = new AtomicReference<>();
        ScheduledFuture<?> scheduled = refreshExecutor.schedule(() -> {
            pendingRefreshes.remove(accountNumber, scheduledReference.get());
            try {
                brokerService.evictAccountCache("TASTYTRADE", accountNumber);
                brokerSyncService.syncAccount(mapping);
            } catch (Exception exception) {
                log.warn("Tastytrade account refresh failed ({})",
                        exception.getClass().getSimpleName());
            }
        }, REFRESH_DEBOUNCE.toMillis(), TimeUnit.MILLISECONDS);
        scheduledReference.set(scheduled);
        ScheduledFuture<?> previous = pendingRefreshes.put(accountNumber, scheduled);
        if (previous != null) {
            previous.cancel(false);
        }
    }

    private void emit(Map<String, Object> message) {
        Sinks.Many<String> sink = outbound;
        if (sink != null && !sink.tryEmitNext(json(message)).isSuccess()) {
            throw new IllegalStateException("Could not queue Tastytrade account stream message");
        }
    }

    private String json(Map<String, Object> message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode Tastytrade account stream message", exception);
        }
    }

    @Override
    public void stop() {
        running = false;
        Sinks.Many<String> currentOutbound = outbound;
        if (currentOutbound != null) currentOutbound.tryEmitComplete();
        pendingRefreshes.values().forEach(future -> future.cancel(false));
        pendingRefreshes.clear();
        pendingPositionRefreshes.values().forEach(future -> future.cancel(false));
        pendingPositionRefreshes.clear();
        connectionExecutor.shutdownNow();
        refreshExecutor.shutdownNow();
        connected = false;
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
