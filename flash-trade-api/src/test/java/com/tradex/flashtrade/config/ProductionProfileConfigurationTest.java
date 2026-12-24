package com.tradex.flashtrade.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ProductionProfileConfigurationTest {

    @Test
    void productionConfigurationDoesNotDefineAccountEnvironmentAdmission() throws IOException {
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
        assertThat(environment.getProperty("app.broker.allowed-modes")).isNull();
        assertThat(environment.getProperty("app.broker.production-brokers")).isNull();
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
    void sandboxConfigurationUsesTastytradeSandboxAndEnablesMarketStream() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("TASTYTRADE_SANDBOX_BASE_URL", "https://api.cert.tastyworks.com");
        new YamlPropertySourceLoader()
                .load("application-sandbox", new ClassPathResource("application-sandbox.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("app.broker.allowed-modes")).isNull();
        assertThat(environment.getProperty("app.tastytrade.sandbox-base-url"))
                .isEqualTo("https://api.cert.tastyworks.com");
        assertThat(environment.getProperty("app.tastytrade.market-stream.enabled")).isEqualTo("true");
    }

    @Test
    void developmentConfigServerKeepsProductionAndSandboxUrlsSeparate() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("TASTYTRADE_PRODUCTION_BASE_URL", "https://api.tastyworks.com");
        environment.setProperty("TASTYTRADE_SANDBOX_BASE_URL", "https://api.cert.tastyworks.com");
        new YamlPropertySourceLoader()
                .load("flashtradeapi-dev",
                        new FileSystemResource(Path.of("docker", "config-repo", "flashtradeapi-dev.yml")))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("app.tastytrade.base-url"))
                .isEqualTo("https://api.tastyworks.com");
        assertThat(environment.getProperty("app.tastytrade.sandbox-base-url"))
                .isEqualTo("https://api.cert.tastyworks.com");
    }
}
