package com.tradex.flashtrade.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.dto.MarketData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * 行情缓存服务
 * <p>
 * 面向用户的行情按用户和当前账户隔离缓存；保留旧式全局缓存接口供兼容调用。
 */
@Service
public class MarketDataService {

    private static final Logger log = LoggerFactory.getLogger(MarketDataService.class);
    private static final String KEY_PREFIX = "market:";
    private static final Duration TTL = Duration.ofSeconds(5);

    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;

    public MarketDataService(RedisTemplate<String, String> redisTemplate,
                             ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper  = objectMapper;
    }

    /** 写入行情缓存 */
    public void put(MarketData data) {
        if (data == null || data.getSymbol() == null) return;
        put(KEY_PREFIX + data.getSymbol(), data);
    }

    public void put(Long userId, Long accountId, MarketData data) {
        String key = userScopedKey(userId, accountId, data == null ? null : data.getSymbol());
        if (key == null) return;
        put(key, data);
    }

    private void put(String key, MarketData data) {
        try {
            String value = objectMapper.writeValueAsString(data);
            redisTemplate.opsForValue().set(key, value, TTL);
        } catch (Exception e) {
            log.warn("写入行情缓存失败 symbol={}: {}", data.getSymbol(), e.getMessage());
        }
    }

    /** 读取行情缓存（返回 Optional，不抛异常） */
    public Optional<MarketData> get(String symbol) {
        return get(KEY_PREFIX + symbol, symbol);
    }

    public Optional<MarketData> get(Long userId, Long accountId, String symbol) {
        String key = userScopedKey(userId, accountId, symbol);
        return key == null ? Optional.empty() : get(key, symbol);
    }

    private Optional<MarketData> get(String key, String symbol) {
        try {
            String value = redisTemplate.opsForValue().get(key);
            if (value == null) return Optional.empty();
            return Optional.of(objectMapper.readValue(value, MarketData.class));
        } catch (Exception e) {
            log.warn("读取行情缓存失败 symbol={}: {}", symbol, e.getMessage());
            return Optional.empty();
        }
    }

    /** 获取最新价格，不存在时返回 null */
    public BigDecimal getLastPrice(String symbol) {
        return get(symbol).map(MarketData::getLastPrice).orElse(null);
    }

    public BigDecimal getLastPrice(Long userId, Long accountId, String symbol) {
        return get(userId, accountId, symbol).map(MarketData::getLastPrice).orElse(null);
    }

    private String userScopedKey(Long userId, Long accountId, String symbol) {
        if (userId == null || accountId == null || symbol == null || symbol.isBlank()) return null;
        return KEY_PREFIX + "user:" + userId + ":" + accountId + ":"
                + symbol.toUpperCase(Locale.ROOT);
    }
}
