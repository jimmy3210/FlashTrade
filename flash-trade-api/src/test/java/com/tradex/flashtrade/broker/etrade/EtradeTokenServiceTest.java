package com.tradex.flashtrade.broker.etrade;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.tradex.flashtrade.broker.etrade.config.EtradeProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.service.BrokerAccountCredentialStore;

@ExtendWith(MockitoExtension.class)
class EtradeTokenServiceTest {

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private BrokerAccountCredentialStore credentialStore;

    private EtradeTokenService service;

    @BeforeEach
    void setUp() {
        EtradeProperties properties = new EtradeProperties();
        properties.setTokenCacheKeyPrefix("etrade:oauth:token");
        service = new EtradeTokenService(properties, redisTemplate, credentialStore);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void sandboxAndProductionTokensUseSeparateRedisKeys() {
        service.storeTokens(
                "account-001",
                BrokerMode.SANDBOX,
                "sandbox-token",
                "sandbox-secret");

        verify(valueOperations).set(
                "etrade:oauth:token:account-001:SANDBOX:access_token",
                "sandbox-token",
                23,
                TimeUnit.HOURS);
        verify(valueOperations).set(
                "etrade:oauth:token:account-001:SANDBOX:token_secret",
                "sandbox-secret",
                23,
                TimeUnit.HOURS);

        service.storeTokens(
                "account-001",
                BrokerMode.PRODUCTION,
                "production-token",
                "production-secret");

        verify(valueOperations).set(
                "etrade:oauth:token:account-001:access_token",
                "production-token",
                23,
                TimeUnit.HOURS);
        verify(valueOperations).set(
                "etrade:oauth:token:account-001:token_secret",
                "production-secret",
                23,
                TimeUnit.HOURS);
    }

    @Test
    void redisMissLoadsSandboxCredentialsFromEncryptedAccountStore() {
        when(valueOperations.get(
                "etrade:oauth:token:account-001:SANDBOX:access_token"))
                .thenReturn(null);
        when(valueOperations.get(
                "etrade:oauth:token:account-001:SANDBOX:token_secret"))
                .thenReturn(null);
        when(credentialStore.getAccessTokenForBrokerAccount(
                "ETRADE", "account-001", "SANDBOX", "ACCESS_TOKEN"))
                .thenReturn("sandbox-token");
        when(credentialStore.getAccessTokenForBrokerAccount(
                "ETRADE", "account-001", "SANDBOX", "TOKEN_SECRET"))
                .thenReturn("sandbox-secret");

        org.assertj.core.api.Assertions.assertThat(
                service.getAccessToken("account-001", BrokerMode.SANDBOX))
                .isEqualTo("sandbox-token");
        org.assertj.core.api.Assertions.assertThat(
                service.getTokenSecret("account-001", BrokerMode.SANDBOX))
                .isEqualTo("sandbox-secret");

        verify(valueOperations).set(
                "etrade:oauth:token:account-001:SANDBOX:access_token",
                "sandbox-token",
                23,
                TimeUnit.HOURS);
        verify(valueOperations).set(
                "etrade:oauth:token:account-001:SANDBOX:token_secret",
                "sandbox-secret",
                23,
                TimeUnit.HOURS);
    }
}
