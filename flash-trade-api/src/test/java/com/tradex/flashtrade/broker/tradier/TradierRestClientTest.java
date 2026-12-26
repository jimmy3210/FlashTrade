package com.tradex.flashtrade.broker.tradier;

import com.tradex.flashtrade.broker.tradier.config.TradierProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.service.BrokerAccountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class TradierRestClientTest {

    private static final String SANDBOX_BASE_URL = "http://sandbox.test/v1";

    @Mock
    private BrokerAccountService brokerAccountService;

    private RestClient.Builder builder;
    private MockRestServiceServer server;
    private TradierRestClient client;

    @BeforeEach
    void setUp() {
        TradierProperties properties = new TradierProperties();
        properties.setEnvironment("SANDBOX");
        properties.setSandboxBaseUrl(SANDBOX_BASE_URL);
        properties.setSandboxAccessToken("global-sandbox-token");
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new TradierRestClient(properties, brokerAccountService, builder);
        when(brokerAccountService.getTradierModeForAccount("sandbox-account"))
                .thenReturn(BrokerMode.SANDBOX);
        when(brokerAccountService.getTradierAccessTokenForAccount(
                "sandbox-account", BrokerMode.SANDBOX))
                .thenReturn("account-sandbox-token");
    }

    @Test
    void sandboxBalancesUseSandboxHostAndBearerToken() {
        server.expect(requestTo(SANDBOX_BASE_URL + "/accounts/sandbox-account/balances"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer account-sandbox-token"))
                .andRespond(withSuccess("""
                        {"balances":{"cash":{"cash_available":"100000.00"},"buying_power":"200000.00"}}
                        """, MediaType.APPLICATION_JSON));

        var response = client.getBalances("sandbox-account");

        assertThat(response.path("balances").isObject()).isTrue();
        server.verify();
    }

    @Test
    void sandboxQuotesUseMarketsEndpointAndBearerToken() {
        server.expect(requestTo(SANDBOX_BASE_URL + "/markets/quotes?symbols=AAPL,MSFT"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer account-sandbox-token"))
                .andRespond(withSuccess("""
                        {"quotes":{"quote":[
                          {"symbol":"AAPL","last":"195.30","bid":"195.20","ask":"195.35"},
                          {"symbol":"MSFT","last":"424.00","bid":"423.90","ask":"424.10"}
                        ]}}
                        """, MediaType.APPLICATION_JSON));

        var response = client.getQuotes("sandbox-account", "AAPL,MSFT");

        assertThat(response.path("quotes").path("quote")).hasSize(2);
        server.verify();
    }

    @Test
    void sandboxMarketClockUsesMarketsEndpointAndAccountToken() {
        server.expect(requestTo(SANDBOX_BASE_URL + "/markets/clock"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer account-sandbox-token"))
                .andRespond(withSuccess("""
                        {"clock":{"state":"open"}}
                        """, MediaType.APPLICATION_JSON));

        var response = client.getMarketClock("sandbox-account");

        assertThat(response.path("clock").path("state").asText()).isEqualTo("open");
        server.verify();
    }

    @Test
    void sandboxPlaceOrderUsesFormParametersAndBearerToken() {
        LinkedMultiValueMap<String, String> parameters =
                client.orderParameters("BUY", "AAPL", 10, "limit", "day",
                        java.math.BigDecimal.valueOf(195.30));
        server.expect(requestTo(SANDBOX_BASE_URL + "/accounts/sandbox-account/orders"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer account-sandbox-token"))
                .andRespond(withSuccess("""
                        {"order":{"id":"sandbox-order-1","status":"ok"}}
                        """, MediaType.APPLICATION_JSON));

        var response = client.placeOrder("sandbox-account", parameters);

        assertThat(response.path("order").path("id").asText())
                .isEqualTo("sandbox-order-1");
        server.verify();
    }
}
