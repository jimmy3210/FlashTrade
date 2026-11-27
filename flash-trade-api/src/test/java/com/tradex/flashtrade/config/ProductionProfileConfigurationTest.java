package com.tradex.flashtrade.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class ProductionProfileConfigurationTest {

    @Test
    void productionConfigurationDefaultsToMockAndKeepsOnlyTastytradeEligible() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application-prod", new ClassPathResource("application-prod.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("app.broker.allowed-modes")).isEqualTo("MOCK");
        assertThat(environment.getProperty("app.broker.production-brokers")).isEqualTo("TASTYTRADE");
        assertThat(environment.getProperty("app.schwab.client-id")).isEmpty();
        assertThat(environment.getProperty("app.schwab.client-secret")).isEmpty();
        assertThat(environment.getProperty("app.schwab.redirect-uri"))
                .isEqualTo("https://127.0.0.1");
    }

    @Test
    void productionConfigurationRequiresExplicitEnvironmentOptIn() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("APP_BROKER_ALLOWED_MODES", "MOCK,PRODUCTION");
        new YamlPropertySourceLoader()
                .load("application-prod", new ClassPathResource("application-prod.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("app.broker.allowed-modes"))
                .isEqualTo("MOCK,PRODUCTION");
    }

    @Test
    void sandboxConfigurationUsesTastytradeSandboxAndKeepsMarketStreamDisabled() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("TASTYTRADE_SANDBOX_BASE_URL", "https://api.cert.tastyworks.com");
        new YamlPropertySourceLoader()
                .load("application-sandbox", new ClassPathResource("application-sandbox.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("app.broker.allowed-modes")).isEqualTo("MOCK,SANDBOX");
        assertThat(environment.getProperty("app.tastytrade.sandbox-base-url"))
                .isEqualTo("https://api.cert.tastyworks.com");
        assertThat(environment.getProperty("app.tastytrade.market-stream.enabled")).isEqualTo("false");
    }
}
