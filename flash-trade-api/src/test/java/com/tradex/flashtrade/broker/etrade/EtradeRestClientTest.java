package com.tradex.flashtrade.broker.etrade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.tradex.flashtrade.broker.etrade.config.EtradeProperties;
import com.tradex.flashtrade.config.BrokerMode;

@ExtendWith(MockitoExtension.class)
class EtradeRestClientTest {

    @Mock
    private EtradeTokenService tokenService;

    @Test
    void sandboxOAuthHeaderMatchesKnownHmacSha1Signature() {
        EtradeProperties properties = new EtradeProperties();
        properties.setSandboxConsumerKey("sandbox-key");
        properties.setSandboxConsumerSecret("sandbox-secret");
        EtradeRestClient client = new EtradeRestClient(properties, tokenService);
        when(tokenService.getAccessToken("account-key", BrokerMode.SANDBOX))
                .thenReturn("sandbox-token");
        when(tokenService.getTokenSecret("account-key", BrokerMode.SANDBOX))
                .thenReturn("sandbox-token-secret");

        String header = client.buildOAuthHeader(
                "GET",
                "https://apisb.etrade.com/v1/accounts/account-key/portfolio",
                "account-key",
                BrokerMode.SANDBOX,
                "0123456789abcdef",
                "1700000000");

        assertThat(header).isEqualTo(
                "OAuth oauth_consumer_key=\"sandbox-key\","
                        + "oauth_nonce=\"0123456789abcdef\","
                        + "oauth_signature=\"D%2FZVObYFoxTlBRjbWxfjFd8s540%3D\","
                        + "oauth_signature_method=\"HMAC-SHA1\","
                        + "oauth_timestamp=\"1700000000\","
                        + "oauth_token=\"sandbox-token\","
                        + "oauth_version=\"1.0\"");
    }

    @Test
    void productionOAuthHeaderUsesProductionConsumerCredentials() {
        EtradeProperties properties = new EtradeProperties();
        properties.setProductionConsumerKey("production-key");
        properties.setProductionConsumerSecret("production-secret");
        EtradeRestClient client = new EtradeRestClient(properties, tokenService);
        when(tokenService.getAccessToken("account-key", BrokerMode.PRODUCTION))
                .thenReturn("production-token");
        when(tokenService.getTokenSecret("account-key", BrokerMode.PRODUCTION))
                .thenReturn("production-token-secret");

        String header = client.buildOAuthHeader(
                "GET",
                "https://api.etrade.com/v1/accounts/account-key/portfolio",
                "account-key",
                BrokerMode.PRODUCTION,
                "fedcba9876543210",
                "1700000001");

        assertThat(header).contains("oauth_consumer_key=\"production-key\"");
        assertThat(header).contains("oauth_token=\"production-token\"");
        assertThat(header).contains("oauth_signature_method=\"HMAC-SHA1\"");
    }
}
