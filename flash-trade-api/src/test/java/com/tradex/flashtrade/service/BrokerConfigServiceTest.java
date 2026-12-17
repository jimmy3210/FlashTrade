package com.tradex.flashtrade.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;

import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

class BrokerConfigServiceTest {

    @Test
    void globalModeIsAlwaysMockAndAccountEnvironmentIsReadOnlyDeploymentMetadata() {
        BrokerConfigService service = service(new TastytradeProperties(),
                new StandardEnvironment(), "MOCK,SANDBOX,PRODUCTION", "TASTYTRADE");

        assertEquals(BrokerMode.MOCK, service.getEffectiveMode("TASTYTRADE"));
        assertEquals("MOCK", service.getBrokerConfig("TASTYTRADE").getMode());
        assertTrue(service.getBrokerConfig("TASTYTRADE")
                .getAvailableAccountEnvironments().contains("SANDBOX"));
        assertThrows(BusinessException.class, () -> service.getEffectiveMode("UNKNOWN"));
    }

    @Test
    void availableEnvironmentsDependOnDeploymentPolicyRatherThanGlobalCredentials() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("sandbox");
        BrokerConfigService service = service(new TastytradeProperties(),
                environment, "MOCK,SANDBOX,PRODUCTION", "TASTYTRADE");

        assertEquals(java.util.List.of("MOCK", "SANDBOX"),
                service.getBrokerConfig("TASTYTRADE").getAvailableAccountEnvironments());
        service.requireAccountMode("TASTYTRADE", BrokerMode.SANDBOX);
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.requireAccountMode("TASTYTRADE", BrokerMode.PRODUCTION));
        assertEquals(ErrorCode.INVALID_STATE, exception.getErrorCode());
    }

    @Test
    void devProfileOffersTastytradeSandboxButNeverProduction() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("dev");
        BrokerConfigService service = service(new TastytradeProperties(),
                environment, "MOCK,SANDBOX,PRODUCTION", "");

        assertEquals(java.util.List.of("MOCK", "SANDBOX"),
                service.getBrokerConfig("TASTYTRADE").getAvailableAccountEnvironments());
        assertTrue(service.getBrokerConfig("SCHWAB").getAvailableAccountEnvironments().isEmpty());
        service.requireAccountMode("TASTYTRADE", BrokerMode.SANDBOX);
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.requireAccountMode("TASTYTRADE", BrokerMode.PRODUCTION));
        assertEquals(ErrorCode.INVALID_STATE, exception.getErrorCode());
    }

    @Test
    void testProfileRemainsMockOnly() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("test");
        BrokerConfigService service = service(new TastytradeProperties(),
                environment, "MOCK,SANDBOX,PRODUCTION", "TASTYTRADE");

        assertEquals(java.util.List.of("MOCK"),
                service.getBrokerConfig("TASTYTRADE").getAvailableAccountEnvironments());
    }

    @Test
    void prodProfileOffersLiveOnlyWhenExplicitlyAllowedForTastytrade() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("prod");

        BrokerConfigService defaultService = service(new TastytradeProperties(),
                environment, "MOCK", "TASTYTRADE");
        assertEquals(java.util.List.of("MOCK"),
                defaultService.getBrokerConfig("TASTYTRADE").getAvailableAccountEnvironments());
        assertThrows(BusinessException.class,
                () -> defaultService.requireAccountMode("TASTYTRADE", BrokerMode.PRODUCTION));

        BrokerConfigService liveEnabledService = service(new TastytradeProperties(),
                environment, "MOCK,PRODUCTION", "TASTYTRADE");
        assertEquals(java.util.List.of("MOCK", "LIVE"),
                liveEnabledService.getBrokerConfig("TASTYTRADE").getAvailableAccountEnvironments());
        liveEnabledService.requireAccountMode("TASTYTRADE", BrokerMode.PRODUCTION);
    }

    @Test
    void rejectsNonCanonicalTastytradeOriginsAndDoesNotOfferTheirEnvironment() {
        TastytradeProperties properties = new TastytradeProperties();
        properties.setSandboxBaseUrl("https://attacker.example/");
        BrokerConfigService service = service(properties,
                new StandardEnvironment(), "MOCK,SANDBOX,PRODUCTION", "TASTYTRADE");

        assertFalse(service.getBrokerConfig("TASTYTRADE")
                .getAvailableAccountEnvironments().contains("SANDBOX"));
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.requireAccountMode("TASTYTRADE", BrokerMode.SANDBOX));
        assertEquals(ErrorCode.BROKER_UNAVAILABLE, exception.getErrorCode());
    }

    private BrokerConfigService service(
            TastytradeProperties properties,
            StandardEnvironment environment,
            String allowedModes,
            String productionBrokers) {
        return new BrokerConfigService(properties, environment, allowedModes, productionBrokers);
    }
}
