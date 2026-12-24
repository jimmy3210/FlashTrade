package com.tradex.flashtrade.broker.tastytrade;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

@Component
public class TastytradeDxLinkSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(TastytradeDxLinkSessionRegistry.class);
    private static final int MAX_SESSIONS_PER_ENVIRONMENT = 5;
    private static final long SESSION_LEASE_MILLIS = 30_000;

    private static final RedisScript<Long> CLAIM_SCRIPT = new DefaultRedisScript<>("""
            local redisTime = redis.call('TIME')
            local now = tonumber(redisTime[1]) * 1000 + math.floor(tonumber(redisTime[2]) / 1000)
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)
            local current = redis.call('ZSCORE', KEYS[1], ARGV[1])
            if current then
              redis.call('ZADD', KEYS[1], now + tonumber(ARGV[3]), ARGV[1])
              redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[3]) * 2)
              return 1
            end
            if redis.call('ZCARD', KEYS[1]) >= tonumber(ARGV[2]) then
              return 0
            end
            redis.call('ZADD', KEYS[1], now + tonumber(ARGV[3]), ARGV[1])
            redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[3]) * 2)
            return 1
            """, Long.class);

    private static final RedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>("""
            local removed = redis.call('ZREM', KEYS[1], ARGV[1])
            if redis.call('ZCARD', KEYS[1]) == 0 then
              redis.call('DEL', KEYS[1])
            end
            return removed
            """, Long.class);

    private final RedisTemplate<String, String> redisTemplate;
    private final String registryKey;
    private final String sessionId = UUID.randomUUID().toString();

    public TastytradeDxLinkSessionRegistry(
            RedisTemplate<String, String> redisTemplate,
            @Value("${app.tastytrade.base-url:https://api.tastyworks.com}") String baseUrl) {
        this.redisTemplate = redisTemplate;
        this.registryKey = registryKey(baseUrl);
    }

    public boolean tryAcquire() {
        return claim(registryKey);
    }

    public boolean tryAcquire(BrokerMode mode) {
        return claim(registryKey(mode));
    }

    public boolean renew() {
        return claim(registryKey);
    }

    public boolean renew(BrokerMode mode) {
        return claim(registryKey(mode));
    }

    public void release() {
        release(registryKey);
    }

    public void release(BrokerMode mode) {
        release(registryKey(mode));
    }

    private void release(String key) {
        try {
            Long removed = redisTemplate.execute(RELEASE_SCRIPT, List.of(key), sessionId);
            if (removed == null) {
                log.error("Tastytrade DXLink session lease release returned no result");
            }
        } catch (DataAccessException exception) {
            log.error("Tastytrade DXLink session lease release failed error_type={}",
                    exception.getClass().getSimpleName());
        }
    }

    private boolean claim(String key) {
        Long claimed;
        try {
            claimed = redisTemplate.execute(
                    CLAIM_SCRIPT,
                    List.of(key),
                    sessionId,
                    Integer.toString(MAX_SESSIONS_PER_ENVIRONMENT),
                    Long.toString(SESSION_LEASE_MILLIS));
        } catch (DataAccessException exception) {
            log.error("Tastytrade DXLink session lease operation failed error_type={}",
                    exception.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade DXLink 会话协调服务暂不可用");
        }
        if (claimed == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade DXLink 会话协调服务未返回结果");
        }
        return claimed == 1;
    }

    private String registryKey(BrokerMode mode) {
        return switch (mode) {
            case PRODUCTION -> registryKey("https://api.tastyworks.com");
            case SANDBOX -> registryKey("https://api.cert.tastyworks.com");
            case MOCK -> throw new IllegalArgumentException(
                    "MOCK does not have a Tastytrade DXLink session");
        };
    }

    private static String registryKey(String baseUrl) {
        String host = URI.create(baseUrl).getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Tastytrade REST base URL must include a host");
        }
        String environment = host.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.-]", "_");
        return "broker:tastytrade:dxlink-sessions:{" + environment + "}";
    }
}
