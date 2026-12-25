package com.tradex.flashtrade.broker.tradier;

import com.tradex.flashtrade.broker.tradier.config.TradierProperties;
import com.tradex.flashtrade.config.BrokerMode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TradierRequestRateLimiterTest {

    @Test
    void usesOfficialHeadroomAndSeparateOperationCategories() {
        TradierProperties properties = new TradierProperties();
        TradierRequestRateLimiter limiter =
                new TradierRequestRateLimiter(null, properties);

        assertThat(limiter.allowedPerMinute(
                BrokerMode.PRODUCTION,
                TradierRequestRateLimiter.Lane.STANDARD)).isEqualTo(108);
        assertThat(limiter.allowedPerMinute(
                BrokerMode.PRODUCTION,
                TradierRequestRateLimiter.Lane.MARKET)).isEqualTo(108);
        assertThat(limiter.allowedPerMinute(
                BrokerMode.PRODUCTION,
                TradierRequestRateLimiter.Lane.TRADING)).isEqualTo(54);
        assertThat(limiter.allowedPerMinute(
                BrokerMode.SANDBOX,
                TradierRequestRateLimiter.Lane.STANDARD)).isEqualTo(54);
        assertThat(limiter.allowedPerMinute(
                BrokerMode.SANDBOX,
                TradierRequestRateLimiter.Lane.MARKET)).isEqualTo(54);
        assertThat(limiter.allowedPerMinute(
                BrokerMode.SANDBOX,
                TradierRequestRateLimiter.Lane.TRADING)).isEqualTo(54);
    }

    @Test
    void customLimitsAreReturnedAndRetryDelayIsCappedByJitterBase() {
        TradierProperties properties = new TradierProperties();
        properties.setProductionStandardPerMinute(90);
        properties.setProductionMarketPerMinute(100);
        properties.setProductionTradingPerMinute(40);
        properties.setSandboxTradingPerMinute(30);
        properties.setRetryBaseDelayMillis(100);
        TradierRequestRateLimiter limiter =
                new TradierRequestRateLimiter(null, properties);

        assertThat(limiter.allowedPerMinute(
                BrokerMode.PRODUCTION,
                TradierRequestRateLimiter.Lane.STANDARD)).isEqualTo(90);
        assertThat(limiter.allowedPerMinute(
                BrokerMode.SANDBOX,
                TradierRequestRateLimiter.Lane.TRADING)).isEqualTo(30);
        assertThat(limiter.retryDelayMillis(1)).isBetween(100L, 200L);
        assertThat(limiter.retryDelayMillis(3)).isBetween(400L, 500L);
    }
}
