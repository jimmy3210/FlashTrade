package com.tradex.flashtrade.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.tradex.flashtrade.broker.etrade.config.EtradeProperties;
import com.tradex.flashtrade.broker.binancestocks.config.BinanceStocksProperties;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.broker.tradier.config.TradierProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

class BrokerConfigServiceTest {

    @Test
    void tastytradeAccountEnvironmentsAreIndependentOfDeploymentConfiguration() {
        BrokerConfigService service = new BrokerConfigService(new TastytradeProperties());

        assertEquals(java.util.List.of("MOCK", "SANDBOX", "LIVE"),
                service.getBrokerConfig("TASTYTRADE").getAvailableAccountEnvironments());
        service.requireAccountMode("TASTYTRADE", BrokerMode.MOCK);
        service.requireAccountMode("TASTYTRADE", BrokerMode.SANDBOX);
        service.requireAccountMode("TASTYTRADE", BrokerMode.PRODUCTION);
        assertEquals(BrokerMode.MOCK, service.getEffectiveMode("TASTYTRADE"));
    }

    @Test
    void otherBrokersRemainMockOnlyUntilAccountEnvironmentSupportIsImplemented() {
        BrokerConfigService service = new BrokerConfigService(new TastytradeProperties());

        assertTrue(service.getBrokerConfig("SCHWAB").getAvailableAccountEnvironments().isEmpty());
        service.requireAccountMode("SCHWAB", BrokerMode.MOCK);
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.requireAccountMode("SCHWAB", BrokerMode.PRODUCTION));
        assertEquals(ErrorCode.BROKER_UNAVAILABLE, exception.getErrorCode());
    }

    @Test
    void rejectsNonCanonicalTastytradeOriginsAndDoesNotOfferTheirEnvironment() {
        TastytradeProperties properties = new TastytradeProperties();
        properties.setSandboxBaseUrl("https://attacker.example/");
        BrokerConfigService service = new BrokerConfigService(properties);

        assertFalse(service.getBrokerConfig("TASTYTRADE")
                .getAvailableAccountEnvironments().contains("SANDBOX"));
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.requireAccountMode("TASTYTRADE", BrokerMode.SANDBOX));
        assertEquals(ErrorCode.BROKER_UNAVAILABLE, exception.getErrorCode());
    }

    @Test
    void tradierAccountEnvironmentsDoNotRequireGlobalAccessTokens() {
        TradierProperties properties = new TradierProperties();
        BrokerConfigService service = new BrokerConfigService(
                new TastytradeProperties(), properties);

        assertEquals(java.util.List.of("MOCK", "SANDBOX", "LIVE"),
                service.getBrokerConfig("TRADIER").getAvailableAccountEnvironments());
        service.requireAccountMode("TRADIER", BrokerMode.MOCK);
        service.requireAccountMode("TRADIER", BrokerMode.SANDBOX);
        service.requireAccountMode("TRADIER", BrokerMode.PRODUCTION);
    }

    @Test
    void tradierSandboxAndProductionRequireCanonicalHosts() {
        TradierProperties properties = new TradierProperties();
        BrokerConfigService service = new BrokerConfigService(
                new TastytradeProperties(), properties);

        service.requireAccountMode("TRADIER", BrokerMode.MOCK);
        service.requireAccountMode("TRADIER", BrokerMode.SANDBOX);
        service.requireAccountMode("TRADIER", BrokerMode.PRODUCTION);

        properties.setSandboxBaseUrl("https://attacker.example/v1");
        assertFalse(service.getBrokerConfig("TRADIER")
                .getAvailableAccountEnvironments().contains("SANDBOX"));
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.requireAccountMode("TRADIER", BrokerMode.SANDBOX));
        assertEquals(ErrorCode.BROKER_UNAVAILABLE, exception.getErrorCode());
    }

    @Test
    void etradeAccountEnvironmentsRequireCanonicalHosts() {
        EtradeProperties properties = new EtradeProperties();
        BrokerConfigService service = new BrokerConfigService(
                new TastytradeProperties(),
                new TradierProperties(),
                properties,
                null);

        assertEquals(java.util.List.of("MOCK", "SANDBOX"),
                service.getBrokerConfig("ETRADE").getAvailableAccountEnvironments());
        service.requireAccountMode("ETRADE", BrokerMode.MOCK);
        service.requireAccountMode("ETRADE", BrokerMode.SANDBOX);
        BusinessException productionException = assertThrows(BusinessException.class,
                () -> service.requireAccountMode("ETRADE", BrokerMode.PRODUCTION));
        assertEquals(ErrorCode.BROKER_UNAVAILABLE, productionException.getErrorCode());

        properties.setSandboxBaseUrl("https://attacker.example/v1");
        assertFalse(service.getBrokerConfig("ETRADE")
                .getAvailableAccountEnvironments().contains("SANDBOX"));
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.requireAccountMode("ETRADE", BrokerMode.SANDBOX));
        assertEquals(ErrorCode.BROKER_UNAVAILABLE, exception.getErrorCode());
    }

    @Test
    void binanceStocksOnlySupportsMockAndLive() {
        BinanceStocksProperties properties = new BinanceStocksProperties();
        BrokerConfigService service = new BrokerConfigService(
                new TastytradeProperties(),
                new TradierProperties(),
                new EtradeProperties(),
                properties,
                null);

        assertEquals(java.util.List.of("MOCK", "LIVE"),
                service.getBrokerConfig("BINANCE_STOCKS")
                        .getAvailableAccountEnvironments());
        service.requireAccountMode("BINANCE_STOCKS", BrokerMode.MOCK);
        service.requireAccountMode("BINANCE_STOCKS", BrokerMode.PRODUCTION);
        assertThrows(BusinessException.class,
                () -> service.requireAccountMode(
                        "BINANCE_STOCKS",
                        BrokerMode.SANDBOX));

        properties.setBaseUrl("https://attacker.example");
        assertFalse(service.getBrokerConfig("BINANCE_STOCKS")
                .getAvailableAccountEnvironments().contains("LIVE"));
    }

}
