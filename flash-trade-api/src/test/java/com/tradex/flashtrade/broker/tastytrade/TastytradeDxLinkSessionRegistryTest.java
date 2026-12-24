package com.tradex.flashtrade.broker.tastytrade;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BusinessException;

class TastytradeDxLinkSessionRegistryTest {

    @Test
    void deniesSessionWhenSharedEnvironmentLeaseLimitIsReached() {
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                ArgumentMatchers.<RedisScript<Long>>any(),
                ArgumentMatchers.<String>anyList(), any(), any(), any()))
                .thenReturn(1L, 0L);
        TastytradeDxLinkSessionRegistry registry = new TastytradeDxLinkSessionRegistry(
                redisTemplate, "https://api.tastyworks.com");

        assertTrue(registry.tryAcquire());
        assertFalse(registry.tryAcquire());
    }

    @Test
    void failsClosedWhenRedisCannotCoordinateSessionLeases() {
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                ArgumentMatchers.<RedisScript<Long>>any(),
                ArgumentMatchers.<String>anyList(), any(), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("redis unavailable"));
        TastytradeDxLinkSessionRegistry registry = new TastytradeDxLinkSessionRegistry(
                redisTemplate, "https://api.tastyworks.com");

        assertThrows(BusinessException.class, registry::tryAcquire);
    }

    @Test
    void coordinatesLiveAndSandboxSessionsIndependently() {
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                ArgumentMatchers.<RedisScript<Long>>any(),
                ArgumentMatchers.<String>anyList(), any(), any(), any()))
                .thenReturn(1L);
        TastytradeDxLinkSessionRegistry registry = new TastytradeDxLinkSessionRegistry(
                redisTemplate, "https://api.tastyworks.com");

        assertTrue(registry.tryAcquire(BrokerMode.PRODUCTION));
        assertTrue(registry.tryAcquire(BrokerMode.SANDBOX));

        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(redisTemplate, org.mockito.Mockito.times(2)).execute(
                ArgumentMatchers.<RedisScript<Long>>any(),
                keys.capture(), any(), any(), any());
        assertFalse(keys.getAllValues().get(0).equals(keys.getAllValues().get(1)));
    }
}
