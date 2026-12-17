package com.tradex.flashtrade.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.dto.MarketData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MarketDataServiceTest {

    @Mock private RedisTemplate<String, String> redisTemplate;
    @Mock private ValueOperations<String, String> valueOperations;

    private MarketDataService marketDataService;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        marketDataService = new MarketDataService(redisTemplate, new ObjectMapper());
    }

    @Test
    void cachesQuotesByUserAndSelectedBrokerAccount() {
        MarketData quote = MarketData.builder()
                .symbol("AAPL")
                .lastPrice(new BigDecimal("201.25"))
                .build();

        marketDataService.put(7L, 41L, quote);

        verify(valueOperations).set(
                eq("market:user:7:41:AAPL"), anyString(), eq(Duration.ofSeconds(5)));
    }

    @Test
    void readsOnlyTheSelectedUsersAccountCache() {
        when(valueOperations.get("market:user:7:41:AAPL"))
                .thenReturn("{\"symbol\":\"AAPL\",\"lastPrice\":201.25,\"timestamp\":1}");

        assertThat(marketDataService.get(7L, 41L, "AAPL"))
                .get()
                .extracting(MarketData::getLastPrice)
                .isEqualTo(new BigDecimal("201.25"));

        verify(valueOperations).get("market:user:7:41:AAPL");
        verify(valueOperations, never()).get("market:user:8:41:AAPL");
    }
}
