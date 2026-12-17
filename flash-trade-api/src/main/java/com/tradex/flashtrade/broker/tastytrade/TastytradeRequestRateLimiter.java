package com.tradex.flashtrade.broker.tastytrade;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Component
public class TastytradeRequestRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(TastytradeRequestRateLimiter.class);
    private static final String BROKER = "tastytrade";
    static final String PRIORITY_ORDER_READ_ATTRIBUTE = "flashtrade.priority-order-read";
    private static final String GLOBAL_BUCKET = "broker:rate-limit:{" + BROKER + "}:global-read";
    private static final String LANE_BUCKET_PREFIX = "broker:rate-limit:{" + BROKER + "}:lane:";
    private static final long BUCKET_TTL_MILLIS = 120_000;
    private static final int MAX_RETRIES = 3;

    private static final String TOKEN_BUCKET_SCRIPT_SOURCE = """
            local function refill(key, capacity, rate, now)
              local values = redis.call('HMGET', key, 'tokens', 'updated')
              local tokens = tonumber(values[1]) or capacity
              local updated = tonumber(values[2]) or now
              if now > updated then
                tokens = math.min(capacity, tokens + (now - updated) * rate / 1000)
              end
              return tokens
            end

            local redisTime = redis.call('TIME')
            local now = tonumber(redisTime[1]) * 1000 + math.floor(tonumber(redisTime[2]) / 1000)
            local globalCapacity = tonumber(ARGV[1])
            local globalRate = tonumber(ARGV[2])
            local laneCapacity = tonumber(ARGV[3])
            local laneRate = tonumber(ARGV[4])
            local globalTokens = refill(KEYS[1], globalCapacity, globalRate, now)
            local laneTokens = refill(KEYS[2], laneCapacity, laneRate, now)
            local wait = 0
            if globalTokens < 1 then
              wait = math.max(wait, (1 - globalTokens) * 1000 / globalRate)
            end
            if laneTokens < 1 then
              wait = math.max(wait, (1 - laneTokens) * 1000 / laneRate)
            end
            if wait < 1 then
              globalTokens = globalTokens - 1
              laneTokens = laneTokens - 1
            end
            redis.call('HSET', KEYS[1], 'tokens', globalTokens, 'updated', now)
            redis.call('HSET', KEYS[2], 'tokens', laneTokens, 'updated', now)
            redis.call('PEXPIRE', KEYS[1], ARGV[5])
            redis.call('PEXPIRE', KEYS[2], ARGV[5])
            return math.ceil(wait)
            """;

    private static final RedisScript<Long> TOKEN_BUCKET_SCRIPT =
            new DefaultRedisScript<>(TOKEN_BUCKET_SCRIPT_SOURCE, Long.class);

    private final RedisTemplate<String, String> redisTemplate;
    private final int globalReadPerSecond;
    private final int accountReadPerSecond;
    private final int marketDataPerSecond;
    private final int authenticationPerSecond;
    private final int orderReadIntervalSeconds;
    private final int positionsReadIntervalSeconds;
    private final long maxWaitMillis;
    private final long retryBaseDelayMillis;

    public TastytradeRequestRateLimiter(
            RedisTemplate<String, String> redisTemplate,
            @Value("${app.tastytrade.request-limit.global-read-per-second:10}") int globalReadPerSecond,
            @Value("${app.tastytrade.request-limit.account-read-per-second:5}") int accountReadPerSecond,
            @Value("${app.tastytrade.request-limit.market-data-per-second:3}") int marketDataPerSecond,
            @Value("${app.tastytrade.request-limit.authentication-per-second:2}") int authenticationPerSecond,
            @Value("${app.tastytrade.request-limit.order-read-interval-seconds:3}") int orderReadIntervalSeconds,
            @Value("${app.tastytrade.request-limit.positions-read-interval-seconds:3}") int positionsReadIntervalSeconds,
            @Value("${app.tastytrade.request-limit.max-wait-millis:5000}") long maxWaitMillis,
            @Value("${app.tastytrade.request-limit.retry-base-delay-millis:1000}") long retryBaseDelayMillis) {
        this.redisTemplate = redisTemplate;
        this.globalReadPerSecond = globalReadPerSecond;
        this.accountReadPerSecond = accountReadPerSecond;
        this.marketDataPerSecond = marketDataPerSecond;
        this.authenticationPerSecond = authenticationPerSecond;
        this.orderReadIntervalSeconds = orderReadIntervalSeconds;
        this.positionsReadIntervalSeconds = positionsReadIntervalSeconds;
        this.maxWaitMillis = maxWaitMillis;
        this.retryBaseDelayMillis = retryBaseDelayMillis;
    }

    public ExchangeFilterFunction exchangeFilter() {
        return (request, next) -> exchangeAttempt(
                request, next, classify(request), operation(request), 0);
    }

    void acquire(Lane lane) {
        acquire(lane, lane.name().toLowerCase(Locale.ROOT));
    }

    private Mono<ClientResponse> exchangeAttempt(
            ClientRequest request, ExchangeFunction next, Lane lane, String operation, int retriesUsed) {
        return acquireAsync(lane, operation)
                .then(Mono.defer(() -> {
                    long startedAt = System.nanoTime();
                    logRequest(operation, retriesUsed + 1);
                    return next.exchange(request)
                            .flatMap(response -> handleResponse(
                                    request, next, lane, operation, retriesUsed, startedAt, response))
                            .onErrorResume(WebClientRequestException.class, exception ->
                                    handleNetworkFailure(
                                            request, next, lane, operation, retriesUsed, startedAt, exception));
                }));
    }

    private Mono<ClientResponse> handleResponse(
            ClientRequest request,
            ExchangeFunction next,
            Lane lane,
            String operation,
            int retriesUsed,
            long startedAt,
            ClientResponse response) {
        int status = response.statusCode().value();
        long elapsedMillis = elapsedMillis(startedAt);
        if (shouldRetryStatus(lane, status) && retriesUsed < MAX_RETRIES) {
            long delayMillis = retryDelayMillis(retriesUsed + 1);
            log.warn("Tastytrade REST retry operation={} status={} retry={} delay_ms={}",
                    operation, status, retriesUsed + 1, delayMillis);
            return response.releaseBody()
                    .then(Mono.delay(Duration.ofMillis(delayMillis)))
                    .then(exchangeAttempt(request, next, lane, operation, retriesUsed + 1));
        }
        logResponse(operation, retriesUsed + 1, status, elapsedMillis);
        long responseContentLength = response.headers().contentLength().orElse(-1L);
        AtomicLong responseBytes = new AtomicLong();
        AtomicLong bodyStartedAt = new AtomicLong();
        Flux<DataBuffer> monitoredBody = Flux.defer(() -> {
            bodyStartedAt.set(System.nanoTime());
            return response.bodyToFlux(DataBuffer.class)
                    .doOnNext(buffer -> responseBytes.addAndGet(buffer.readableByteCount()))
                    .doOnComplete(() -> log.debug(
                            "Tastytrade REST response body operation={} attempt={} content_length={} body_bytes={} body_read_ms={} exchange_to_body_complete_ms={}",
                            operation,
                            retriesUsed + 1,
                            responseContentLength,
                            responseBytes.get(),
                            elapsedMillis(bodyStartedAt.get()),
                            elapsedMillis(startedAt)))
                    .doOnError(exception -> log.debug(
                            "Tastytrade REST response body failed operation={} attempt={} body_read_ms={} failure_type={}",
                            operation,
                            retriesUsed + 1,
                            elapsedMillis(bodyStartedAt.get()),
                            exception.getClass().getSimpleName()));
        });
        ClientResponse timedResponse = ClientResponse.from(response)
                .body(monitoredBody)
                .build();
        return Mono.just(timedResponse);
    }

    private Mono<ClientResponse> handleNetworkFailure(
            ClientRequest request,
            ExchangeFunction next,
            Lane lane,
            String operation,
            int retriesUsed,
            long startedAt,
            WebClientRequestException exception) {
        if (isRead(lane) && retriesUsed < MAX_RETRIES) {
            long delayMillis = retryDelayMillis(retriesUsed + 1);
            log.warn("Tastytrade REST retry operation={} failure={} retry={} delay_ms={}",
                    operation, exception.getClass().getSimpleName(), retriesUsed + 1, delayMillis);
            return Mono.delay(Duration.ofMillis(delayMillis))
                    .then(exchangeAttempt(request, next, lane, operation, retriesUsed + 1));
        }
        logFailure(operation, retriesUsed + 1, elapsedMillis(startedAt), exception);
        return Mono.error(exception);
    }

    private Mono<Void> acquireAsync(Lane lane, String operation) {
        if (lane == Lane.ORDER_WRITE) {
            return Mono.<Void>empty();
        }
        return Mono.<Void>fromRunnable(() -> acquire(lane, operation))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private void acquire(Lane lane, String operation) {
        BucketLimit laneLimit = laneLimit(lane);
        if (globalReadPerSecond < 1 || laneLimit.capacity() < 1 || laneLimit.ratePerSecond() <= 0
                || maxWaitMillis < 0 || retryBaseDelayMillis < 0
                || orderReadIntervalSeconds < 1 || positionsReadIntervalSeconds < 1) {
            log.error("Tastytrade REST rate-limit configuration invalid operation={} lane={}", operation, lane);
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade 请求限速配置无效");
        }

        long startNanos = System.nanoTime();
        while (true) {
            Long waitMillis;
            try {
                waitMillis = redisTemplate.execute(
                        TOKEN_BUCKET_SCRIPT,
                        List.of(GLOBAL_BUCKET, LANE_BUCKET_PREFIX + lane.name().toLowerCase(Locale.ROOT)),
                        Integer.toString(globalReadPerSecond),
                        Integer.toString(globalReadPerSecond),
                        Integer.toString(laneLimit.capacity()),
                        Double.toString(laneLimit.ratePerSecond()),
                        Long.toString(BUCKET_TTL_MILLIS));
            } catch (DataAccessException exception) {
                log.error("Tastytrade REST rate-limit store unavailable operation={} lane={}",
                        operation, lane);
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Tastytrade 请求限速服务暂不可用");
            }
            if (waitMillis == null) {
                log.error("Tastytrade REST rate-limit store returned no result operation={} lane={}",
                        operation, lane);
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Tastytrade 请求限速服务未返回结果");
            }
            if (waitMillis <= 0) {
                long waitedMillis = elapsedMillis(startNanos);
                if (waitedMillis > 0) {
                    log.debug("Tastytrade REST rate-limit wait operation={} lane={} wait_ms={}",
                            operation, lane, waitedMillis);
                }
                return;
            }

            long elapsedMillis = elapsedMillis(startNanos);
            if (waitMillis > maxWaitMillis - elapsedMillis) {
                log.warn("Tastytrade REST locally throttled operation={} lane={} wait_ms={}",
                        operation, lane, waitMillis);
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                        "Tastytrade 请求繁忙，请稍后重试");
            }
            try {
                Thread.sleep(waitMillis);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Tastytrade 请求排队已中断");
            }
        }
    }

    Lane classify(ClientRequest request) {
        String path = request.url().getPath();
        HttpMethod method = request.method();
        if (method == HttpMethod.GET
                && path.matches("^/accounts/[^/]+/orders/[^/]+$")
                && request.attribute(PRIORITY_ORDER_READ_ATTRIBUTE)
                        .filter(Boolean.TRUE::equals)
                        .isPresent()) {
            return Lane.ORDER_READ_AFTER_SUBMIT;
        }
        if ("/oauth/token".equals(path)) {
            return Lane.AUTHENTICATION;
        }
        if ("/market-data/by-type".equals(path) || "/api-quote-tokens".equals(path)) {
            return Lane.MARKET_DATA;
        }
        if (path.matches("^/accounts/[^/]+/positions$") && method == HttpMethod.GET) {
            return Lane.POSITIONS_READ;
        }
        if (path.matches("^/accounts/[^/]+/(orders|complex-orders)(/.*)?$")) {
            return method == HttpMethod.GET ? Lane.ORDER_READ : Lane.ORDER_WRITE;
        }
        return method == HttpMethod.GET ? Lane.ACCOUNT_READ : Lane.ACCOUNT_WRITE;
    }

    private String operation(ClientRequest request) {
        String path = request.url().getPath();
        HttpMethod method = request.method();
        if (path.endsWith("/positions")) {
            return "positions.read";
        }
        if ("/market-data/by-type".equals(path)) {
            return "market-data.quote-snapshot";
        }
        if ("/api-quote-tokens".equals(path)) {
            return "market-data.quote-token";
        }
        if ("/oauth/token".equals(path)) {
            return "authentication.refresh-token";
        }
        if ("/watchlists".equals(path)) {
            return method == HttpMethod.GET ? "watchlists.read" : "watchlists.mutate";
        }
        if (method == HttpMethod.GET
                && path.matches("^/accounts/[^/]+/orders/[^/]+$")
                && request.attribute(PRIORITY_ORDER_READ_ATTRIBUTE)
                        .filter(Boolean.TRUE::equals)
                        .isPresent()) {
            return "orders.read-after-submit";
        }
        if (path.contains("/complex-orders")) {
            return method == HttpMethod.GET ? "complex-orders.read" : "complex-orders.mutate";
        }
        if (path.contains("/orders")) {
            if (path.endsWith("/dry-run")) {
                return "orders.preview";
            }
            if (path.endsWith("/orders")) {
                return method == HttpMethod.GET ? "orders.list" : "orders.submit";
            }
            return switch (method.name()) {
                case "GET" -> "orders.read";
                case "DELETE" -> "orders.cancel";
                case "PUT", "PATCH" -> "orders.replace";
                default -> "orders.mutate";
            };
        }
        return method.name().toLowerCase(Locale.ROOT) + ".account-data";
    }

    private BucketLimit laneLimit(Lane lane) {
        return switch (lane) {
            case ORDER_READ -> new BucketLimit(1, 1.0 / orderReadIntervalSeconds);
            case ORDER_READ_AFTER_SUBMIT -> new BucketLimit(globalReadPerSecond, globalReadPerSecond);
            case POSITIONS_READ -> new BucketLimit(1, 1.0 / positionsReadIntervalSeconds);
            case ACCOUNT_READ, ACCOUNT_WRITE -> new BucketLimit(accountReadPerSecond, accountReadPerSecond);
            case MARKET_DATA -> new BucketLimit(marketDataPerSecond, marketDataPerSecond);
            case AUTHENTICATION -> new BucketLimit(authenticationPerSecond, authenticationPerSecond);
            case ORDER_WRITE -> new BucketLimit(1, 1);
        };
    }

    private boolean shouldRetryStatus(Lane lane, int status) {
        if (status == 429) {
            return lane != Lane.AUTHENTICATION;
        }
        return isRead(lane) && (status == 408 || status >= 500);
    }

    private boolean isRead(Lane lane) {
        return switch (lane) {
            case ORDER_READ, ORDER_READ_AFTER_SUBMIT, POSITIONS_READ, ACCOUNT_READ, MARKET_DATA -> true;
            case AUTHENTICATION, ORDER_WRITE, ACCOUNT_WRITE -> false;
        };
    }

    private long retryDelayMillis(int retryNumber) {
        long baseDelay = Math.min(8_000, retryBaseDelayMillis);
        for (int retry = 1; retry < retryNumber; retry++) {
            baseDelay = Math.min(8_000, baseDelay * 2);
        }
        long jitter = baseDelay == 0 ? 0 : ThreadLocalRandom.current().nextLong(baseDelay / 2 + 1);
        return baseDelay + jitter;
    }

    private void logRequest(String operation, int attempt) {
        if (isImportantOperation(operation)) {
            log.info("Tastytrade REST request operation={} attempt={}", operation, attempt);
        } else {
            log.debug("Tastytrade REST request operation={} attempt={}", operation, attempt);
        }
    }

    private void logResponse(String operation, int attempt, int status, long elapsedMillis) {
        if (status >= 400) {
            log.warn("Tastytrade REST response operation={} attempt={} status={} exchange_to_headers_ms={}",
                    operation, attempt, status, elapsedMillis);
        } else if (isImportantOperation(operation)) {
            log.info("Tastytrade REST response operation={} attempt={} status={} exchange_to_headers_ms={}",
                    operation, attempt, status, elapsedMillis);
        } else {
            log.debug("Tastytrade REST response operation={} attempt={} status={} exchange_to_headers_ms={}",
                    operation, attempt, status, elapsedMillis);
        }
    }

    private void logFailure(String operation, int attempt, long elapsedMillis, Exception exception) {
        log.warn("Tastytrade REST failure operation={} attempt={} duration_ms={} error_type={}",
                operation, attempt, elapsedMillis, exception.getClass().getSimpleName());
    }

    private boolean isImportantOperation(String operation) {
        return operation.startsWith("orders.")
                || operation.startsWith("complex-orders.")
                || "positions.read".equals(operation);
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    enum Lane {
        ORDER_READ,
        ORDER_READ_AFTER_SUBMIT,
        POSITIONS_READ,
        ACCOUNT_READ,
        MARKET_DATA,
        AUTHENTICATION,
        ORDER_WRITE,
        ACCOUNT_WRITE
    }

    private record BucketLimit(int capacity, double ratePerSecond) {}
}
