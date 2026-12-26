package com.tradex.flashtrade.broker.tradier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import com.tradex.flashtrade.broker.tradier.config.TradierProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

@Component
public class TradierRequestRateLimiter {
    private static final Logger log =
            LoggerFactory.getLogger(TradierRequestRateLimiter.class);

    private static final String SCRIPT_SOURCE = """
            local redisTime = redis.call('TIME')
            local now = tonumber(redisTime[1]) * 1000 + math.floor(tonumber(redisTime[2]) / 1000)
            local values = redis.call('HMGET', KEYS[1], 'used', 'expires')
            local used = tonumber(values[1]) or 0
            local expires = tonumber(values[2]) or 0
            if expires == 0 or now >= expires then
              used = 0
              expires = now + 60000
            end
            local allowed = tonumber(ARGV[1])
            if used >= allowed then
              return {0, math.max(1, expires - now)}
            end
            used = used + 1
            redis.call('HSET', KEYS[1], 'used', used, 'expires', expires)
            redis.call('PEXPIRE', KEYS[1], math.max(60000, expires - now))
            return {1, 0}
            """;

    private static final RedisScript<List> SCRIPT =
            new DefaultRedisScript<>(SCRIPT_SOURCE, List.class);

    private final RedisTemplate<String, String> redisTemplate;
    private final TradierProperties properties;

    public TradierRequestRateLimiter(
            RedisTemplate<String, String> redisTemplate,
            TradierProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public enum Lane {
        STANDARD,
        MARKET,
        TRADING
    }

    public void acquire(BrokerMode mode, Lane lane, String accessToken) {
        validateConfiguration(mode, lane);
        int allowed = allowedPerMinute(mode, lane);
        String key = "broker:rate-limit:{tradier}:"
                + mode.name().toLowerCase()
                + ":" + lane.name().toLowerCase()
                + ":" + tokenFingerprint(accessToken);
        long startedAt = System.nanoTime();

        while (true) {
            List<?> result;
            try {
                result = redisTemplate.execute(
                        SCRIPT,
                        List.of(key),
                        Integer.toString(allowed));
            } catch (DataAccessException exception) {
                log.error("Tradier REST rate-limit store unavailable lane={} mode={} errorType={}",
                        lane, mode, exception.getClass().getSimpleName());
                throw new BusinessException(
                        ErrorCode.BROKER_UNAVAILABLE,
                        "Tradier 请求限速服务暂不可用");
            }
            if (result == null || result.size() != 2) {
                throw new BusinessException(
                        ErrorCode.BROKER_UNAVAILABLE,
                        "Tradier 请求限速服务未返回结果");
            }
            boolean admitted = Long.parseLong(result.get(0).toString()) == 1;
            if (admitted) {
                return;
            }
            long waitMillis = Long.parseLong(result.get(1).toString());
            long elapsedMillis =
                    Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            if (waitMillis > properties.getMaxWaitMillis() - elapsedMillis) {
                log.warn("Tradier REST locally throttled lane={} mode={} wait_ms={}",
                        lane, mode, waitMillis);
                throw new BusinessException(
                        ErrorCode.TOO_MANY_REQUESTS,
                        "请求繁忙，请稍后重试");
            }
            try {
                Thread.sleep(waitMillis);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new BusinessException(
                        ErrorCode.BROKER_UNAVAILABLE,
                        "Tradier 请求排队已中断");
            }
        }
    }

    public long retryDelayMillis(int retry) {
        long base = properties.getRetryBaseDelayMillis();
        long capped = base * (1L << Math.max(0, retry - 1));
        long jitter = ThreadLocalRandom.current().nextLong(0, base + 1);
        return capped + jitter;
    }

    public int maxReadRetries() {
        return Math.max(0, properties.getMaxReadRetries());
    }

    public int allowedPerMinute(BrokerMode mode, Lane lane) {
        if (mode == BrokerMode.SANDBOX) {
            return switch (lane) {
                case STANDARD -> properties.getSandboxStandardPerMinute();
                case MARKET -> properties.getSandboxMarketPerMinute();
                case TRADING -> properties.getSandboxTradingPerMinute();
            };
        }
        return switch (lane) {
            case STANDARD -> properties.getProductionStandardPerMinute();
            case MARKET -> properties.getProductionMarketPerMinute();
            case TRADING -> properties.getProductionTradingPerMinute();
        };
    }

    private void validateConfiguration(BrokerMode mode, Lane lane) {
        int allowed = allowedPerMinute(mode, lane);
        if (allowed < 1
                || properties.getMaxWaitMillis() < 0
                || properties.getRetryBaseDelayMillis() < 0
                || properties.getMaxReadRetries() < 0) {
            throw new BusinessException(
                    ErrorCode.BROKER_UNAVAILABLE,
                    "Tradier 请求限速配置无效");
        }
    }

    private String tokenFingerprint(String accessToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] value = digest.digest(
                    accessToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(value).substring(0, 32);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
