package com.tradex.flashtrade.broker.etrade.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.tradex.flashtrade.config.BrokerMode;

class EtradePropertiesTest {

    @Test
    void sandboxAndProductionConsumerCredentialsAreEnvironmentSpecific() {
        EtradeProperties properties = new EtradeProperties();
        properties.setConsumerKey("legacy-key");
        properties.setConsumerSecret("legacy-secret");
        properties.setSandboxConsumerKey("sandbox-key");
        properties.setSandboxConsumerSecret("sandbox-secret");
        properties.setProductionConsumerKey("production-key");
        properties.setProductionConsumerSecret("production-secret");

        assertThat(properties.getConsumerKey(BrokerMode.SANDBOX))
                .isEqualTo("sandbox-key");
        assertThat(properties.getConsumerSecret(BrokerMode.SANDBOX))
                .isEqualTo("sandbox-secret");
        assertThat(properties.getConsumerKey(BrokerMode.PRODUCTION))
                .isEqualTo("production-key");
        assertThat(properties.getConsumerSecret(BrokerMode.PRODUCTION))
                .isEqualTo("production-secret");
    }

    @Test
    void missingEnvironmentCredentialsFallBackToLegacyValues() {
        EtradeProperties properties = new EtradeProperties();
        properties.setConsumerKey("legacy-key");
        properties.setConsumerSecret("legacy-secret");

        assertThat(properties.getConsumerKey(BrokerMode.SANDBOX))
                .isEqualTo("legacy-key");
        assertThat(properties.getConsumerSecret(BrokerMode.PRODUCTION))
                .isEqualTo("legacy-secret");
    }
}
