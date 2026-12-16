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

        assertThat(environment.getProperty("spring.flyway.locations"))
                .isEqualTo("classpath:db/migration");
        assertThat(environment.getProperty("springdoc.api-docs.enabled"))
                .isEqualTo("false");
        assertThat(environment.getProperty("springdoc.swagger-ui.enabled"))
                .isEqualTo("false");
        assertThat(environment.getProperty("app.broker.allowed-modes")).isEqualTo("MOCK");
        assertThat(environment.getProperty("app.broker.production-brokers")).isEqualTo("TASTYTRADE");
        assertThat(environment.getProperty("app.security.bootstrap-super-admin.enabled"))
                .isEqualTo("false");
        assertThat(environment.getProperty("app.schwab.client-id")).isEmpty();
        assertThat(environment.getProperty("app.schwab.client-secret")).isEmpty();
        assertThat(environment.getProperty("app.schwab.redirect-uri"))
                .isEqualTo("https://127.0.0.1");
    }

    @Test
    void developmentFlywayLoadsOnlyTheFreshBaselineByDefault() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application-dev", new ClassPathResource("application-dev.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("spring.flyway.locations"))
                .isEqualTo("classpath:db/migration");
        assertThat(environment.getProperty("spring.flyway.baseline-on-migrate"))
                .isEqualTo("false");
    }

    @Test
    void dbSeedProfilesSelectOnlyTheirEnvironmentSeedLocations() throws IOException {
        MockEnvironment developmentEnvironment = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application-db-seed-develop",
                        new ClassPathResource("application-db-seed-develop.yml"))
                .forEach(developmentEnvironment.getPropertySources()::addLast);

        assertThat(developmentEnvironment.getProperty("spring.flyway.locations"))
                .isEqualTo("classpath:db/seed/common,classpath:db/seed/develop");
        assertThat(developmentEnvironment.getProperty("spring.flyway.table"))
                .isEqualTo("flyway_seed_schema_history");
        assertThat(developmentEnvironment.getProperty("spring.flyway.baseline-on-migrate"))
                .isEqualTo("true");

        MockEnvironment productionEnvironment = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application-db-seed-prod",
                        new ClassPathResource("application-db-seed-prod.yml"))
                .forEach(productionEnvironment.getPropertySources()::addLast);

        assertThat(productionEnvironment.getProperty("spring.flyway.locations"))
                .isEqualTo("classpath:db/seed/common,classpath:db/seed/prod");
        assertThat(productionEnvironment.getProperty("spring.flyway.table"))
                .isEqualTo("flyway_seed_schema_history");
        assertThat(productionEnvironment.getProperty("spring.flyway.baseline-on-migrate"))
                .isEqualTo("true");
    }

    @Test
    void testFlywayLoadsOnlyStructureMigrationsByDefault() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application-test", new ClassPathResource("application-test.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("spring.flyway.locations"))
                .isEqualTo("classpath:db/migration");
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
    void sandboxConfigurationUsesTastytradeSandboxAndEnablesMarketStream() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("TASTYTRADE_SANDBOX_BASE_URL", "https://api.cert.tastyworks.com");
        new YamlPropertySourceLoader()
                .load("application-sandbox", new ClassPathResource("application-sandbox.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("app.broker.allowed-modes")).isEqualTo("MOCK,SANDBOX");
        assertThat(environment.getProperty("app.tastytrade.sandbox-base-url"))
                .isEqualTo("https://api.cert.tastyworks.com");
        assertThat(environment.getProperty("app.tastytrade.market-stream.enabled")).isEqualTo("true");
    }
}
