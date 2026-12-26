package com.tradex.flashtrade.mock.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.tradex.flashtrade.mock.service.BrokerMockService;
import com.tradex.flashtrade.mock.service.DefaultMockStrategy;
import com.tradex.flashtrade.mock.service.EtradeMockStrategy;
import com.tradex.flashtrade.mock.service.MockOrderRequestValidator;
import com.tradex.flashtrade.mock.service.MockAccountStateStore;
import com.tradex.flashtrade.mock.service.SchwabMockStrategy;
import com.tradex.flashtrade.mock.service.TastytradeMockStrategy;
import com.tradex.flashtrade.mock.service.TradierMockStrategy;
import com.tradex.flashtrade.mock.service.TastyworksMockStrategy;

@WebMvcTest(value = MockBrokerController.class, properties = "flashtrade.mock.scenarios.enabled=true")
@Import({BrokerMockService.class, MockOrderRequestValidator.class, MockRequestExceptionHandler.class,
        EtradeMockStrategy.class, SchwabMockStrategy.class,
        TastytradeMockStrategy.class, TradierMockStrategy.class,
        TastyworksMockStrategy.class, DefaultMockStrategy.class})
class MockBrokerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private MockAccountStateStore stateStore;

    @Test
    void positionsEndpointStartsEmpty() throws Exception {
        mockMvc.perform(get("/mock/accounts/empty-account/positions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/mock/accounts/empty-account/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void brokerSpecificPositionEndpointsStartEmpty() throws Exception {
        mockMvc.perform(get("/mock/etrade/accounts/etrade-empty/positions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/mock/schwab/accounts/schwab-empty/positions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void watchlistEndpointReturnsDemoData() throws Exception {
        mockMvc.perform(get("/mock/watchlist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("AAPL"));
    }

    @Test
    void placeOrderEndpointReturnsFilledOrPartiallyFilledOrder() throws Exception {
        String accountId = "client-operation-account";
        String payload = "{\"symbol\":\"AAPL\",\"side\":\"BUY\",\"orderType\":\"LIMIT\",\"quantity\":10,\"limitPrice\":185.25}";

        MvcResult result = mockMvc.perform(post("/mock/accounts/{accountId}/orders", accountId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andReturn();
        var order = objectMapper.readTree(result.getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(order.path("status").asText())
                .isIn("FILLED", "PARTIALLY_FILLED");
        org.assertj.core.api.Assertions.assertThat(order.path("filledQuantity").asInt())
                .isBetween(1, order.path("quantity").asInt());
        mockMvc.perform(get("/mock/accounts/{accountId}/positions", accountId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("AAPL"))
                .andExpect(jsonPath("$[0].quantity").value(order.path("filledQuantity").asInt()));
    }

    @Test
    void businessRejectionScenarioReturnsExplicitNotAcceptedError() throws Exception {
        mockMvc.perform(post("/mock/tastytrade/accounts/demo-001/orders")
                        .header("X-Mock-Scenario", "BUSINESS_REJECTED")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validLimitOrder()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("MOCK_ORDER_REJECTED"))
                .andExpect(jsonPath("$.data.requestAccepted").value(false));
    }

    @Test
    void failSymbolRotatesThroughErrorResponses() throws Exception {
        String payload = "{\"symbol\":\"fAiL-test\",\"side\":\"BUY\",\"orderType\":\"MARKET\",\"quantity\":10,\"marketExecutionPrice\":100}";
        int[] statuses = {422, 429, 400, 504};
        String[] codes = {
                "MOCK_ORDER_REJECTED", "MOCK_RATE_LIMITED",
                "MOCK_INVALID_SYMBOL", "MOCK_OUTCOME_UNKNOWN"
        };

        for (int index = 0; index < statuses.length; index++) {
            var result = mockMvc.perform(post("/mock/tastytrade/accounts/fail-demo/orders")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().is(statuses[index]))
                    .andExpect(jsonPath("$.code").value(codes[index]))
                    .andReturn();
            var body = objectMapper.readTree(result.getResponse().getContentAsString());
            if (index < 3) {
                org.assertj.core.api.Assertions.assertThat(body.path("data").path("requestAccepted").asBoolean())
                        .isFalse();
            } else {
                org.assertj.core.api.Assertions.assertThat(body.path("data").path("outcomeUnknown").asBoolean())
                        .isTrue();
                org.assertj.core.api.Assertions.assertThat(body.path("data").path("retryable").asBoolean())
                        .isFalse();
            }
        }
    }

    @Test
    void dependencyUnavailableScenarioStatesRequestWasNotAccepted() throws Exception {
        mockMvc.perform(post("/mock/schwab/accounts/demo-001/orders")
                        .header("X-Mock-Scenario", "DEPENDENCY_UNAVAILABLE")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validLimitOrder()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MOCK_DOWNSTREAM_UNAVAILABLE"))
                .andExpect(jsonPath("$.data.requestAccepted").value(false))
                .andExpect(jsonPath("$.data.retryable").value(false));
    }

    @Test
    void unknownOutcomeScenarioExplicitlyDisallowsBlindRetry() throws Exception {
        mockMvc.perform(post("/mock/etrade/accounts/demo-001/orders")
                        .header("X-Mock-Scenario", "UNKNOWN_OUTCOME")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validLimitOrder()))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.code").value("MOCK_OUTCOME_UNKNOWN"))
                .andExpect(jsonPath("$.data.outcomeUnknown").value(true))
                .andExpect(jsonPath("$.data.retryable").value(false));
    }

    @Test
    void unsupportedMockScenarioReturnsValidationError() throws Exception {
        mockMvc.perform(post("/mock/accounts/demo-001/orders")
                        .header("X-Mock-Scenario", "NOT_A_SCENARIO")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validLimitOrder()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MOCK_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.data.fieldErrors['X-Mock-Scenario']").exists());
    }

    @Test
    void minimumValidLimitOrderIsAccepted() throws Exception {
        String payload = "{\"symbol\":\"AAPL\",\"side\":\"BUY\",\"orderType\":\"LIMIT\",\"quantity\":1,\"limitPrice\":0.01}";

        mockMvc.perform(post("/mock/tastytrade/accounts/demo-001/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantity").value(1))
                .andExpect(jsonPath("$.limitPrice").value(0.01))
                .andExpect(jsonPath("$.status").value("FILLED"))
                .andExpect(jsonPath("$.filledQuantity").value(1));
    }

    @Test
    void missingCoreFieldsUseTheCommonErrorShape() throws Exception {
        mockMvc.perform(post("/mock/accounts/demo-001/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MOCK_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.data.fieldErrors.symbol").exists())
                .andExpect(jsonPath("$.data.fieldErrors.side").exists())
                .andExpect(jsonPath("$.data.fieldErrors.orderType").exists())
                .andExpect(jsonPath("$.data.fieldErrors.quantity").exists());
    }

    @Test
    void sharedOrderValidationRejectsInvalidFieldsForEveryBrokerRoute() throws Exception {
        String payload = "{\"symbol\":\"AAPL\",\"side\":\"HOLD\",\"orderType\":\"LIMIT\",\"quantity\":0,\"limitPrice\":-1}";

        mockMvc.perform(post("/mock/tastytrade/accounts/demo-001/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MOCK_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.data.fieldErrors.side").exists())
                .andExpect(jsonPath("$.data.fieldErrors.quantity").exists())
                .andExpect(jsonPath("$.data.fieldErrors.limitPrice").exists());

        mockMvc.perform(post("/mock/schwab/accounts/demo-001/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MOCK_VALIDATION_ERROR"));
    }

    @Test
    void orderTypeSpecificFieldsAreValidatedBySharedValidator() throws Exception {
        mockMvc.perform(post("/mock/accounts/demo-001/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"symbol\":\"AAPL\",\"side\":\"BUY\",\"orderType\":\"LIMIT\",\"quantity\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.fieldErrors.limitPrice").value("is required for LIMIT orders"));

        mockMvc.perform(post("/mock/accounts/demo-001/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"symbol\":\"AAPL\",\"side\":\"BUY\",\"orderType\":\"MARKET\",\"quantity\":10,\"limitPrice\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.fieldErrors.limitPrice").value("must be omitted for MARKET orders"));
    }

    @Test
    void sharedOrderCancellationUsesTheSelectedBrokerStrategy() throws Exception {
        String accountId = "schwab-cancel-account";
        String orderId = placePartiallyFilledOrder("schwab", accountId);

        mockMvc.perform(post("/mock/schwab/accounts/{accountId}/orders/{orderId}/cancel",
                        accountId, orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.broker").value("SCHWAB"))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void mockOrderLifecycleSupportsPreviewPlaceStatusReplaceAndCancel() throws Exception {
        String accountId = "tastytrade-lifecycle-account";
        mockMvc.perform(post("/mock/tastytrade/accounts/{accountId}/orders/preview", accountId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validLimitOrder()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        String orderId = placePartiallyFilledOrder("tastytrade", accountId);

        mockMvc.perform(get("/mock/tastytrade/accounts/{accountId}/orders/{orderId}",
                        accountId, orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_FILLED"));

        mockMvc.perform(put("/mock/tastytrade/accounts/{accountId}/orders/{orderId}",
                        accountId, orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"symbol\":\"AAPL\",\"side\":\"BUY\",\"orderType\":\"LIMIT\",\"quantity\":30,\"limitPrice\":190.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantity").value(30));

        mockMvc.perform(post("/mock/tastytrade/accounts/{accountId}/orders/{orderId}/cancel",
                        accountId, orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void tradierMockLifecycleAndMarketShapeMatchTheTradierAdapter() throws Exception {
        mockMvc.perform(get("/mock/tradier/accounts/tradier-lifecycle-account/balances"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balances.cash").value("100000.00"));

        mockMvc.perform(get("/mock/tradier/accounts/tradier-lifecycle-account/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.mode").value("MOCK"));

        mockMvc.perform(get("/mock/tradier/watchlist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("AAPL"));

        mockMvc.perform(get("/mock/tradier/markets/quotes")
                        .param("symbols", "AAPL,MSFT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quotes.quote").isArray())
                .andExpect(header().string("X-Ratelimit-Allowed", "120"));

        String accountId = "tradier-lifecycle-account";
        String orderId = placePartiallyFilledOrder("tradier", accountId);

        mockMvc.perform(get(
                        "/mock/tradier/accounts/{accountId}/orders/{orderId}",
                        accountId, orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));

        mockMvc.perform(post(
                        "/mock/tradier/accounts/{accountId}/orders/{orderId}/cancel",
                        accountId, orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void complexOrderLifecycleSupportsPlacementAndCancellation() throws Exception {
        String request = """
                {
                  "type": "OTOCO",
                  "triggerOrder": {
                    "orderType": "Limit",
                    "price": 190.00,
                    "timeInForce": "Day",
                    "legs": [{"instrumentType":"Equity","symbol":"AAPL","action":"Buy to Open","quantity":1}]
                  },
                  "orders": [{
                    "orderType": "Limit",
                    "price": 195.00,
                    "timeInForce": "Day",
                    "legs": [{"instrumentType":"Equity","symbol":"AAPL","action":"Sell to Close","quantity":1}]
                  }]
                }
                """;
        MvcResult placed = mockMvc.perform(post("/mock/tastytrade/accounts/demo-001/complex-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();
        String orderId = objectMapper.readTree(placed.getResponse().getContentAsString())
                .get("id").asText();

        mockMvc.perform(post(
                        "/mock/tastytrade/accounts/demo-001/complex-orders/{orderId}/cancel", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void unknownMockOrderCannotBeCancelledAsIfSuccessful() throws Exception {
        mockMvc.perform(post("/mock/tastytrade/accounts/demo-001/orders/not-found/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MOCK_RESOURCE_NOT_FOUND"));
    }

    @Test
    void malformedOrderJsonUsesCommonValidationResponse() throws Exception {
        mockMvc.perform(post("/mock/accounts/demo-001/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MOCK_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.data.fieldErrors.requestBody").exists());
    }

    private String validLimitOrder() {
        return "{\"symbol\":\"AAPL\",\"side\":\"BUY\",\"orderType\":\"LIMIT\",\"quantity\":10,\"limitPrice\":185.25}";
    }

    private String placePartiallyFilledOrder(String broker, String accountId) throws Exception {
        for (int attempt = 0; attempt < 32; attempt++) {
            MvcResult result = mockMvc.perform(post(
                            "/mock/{broker}/accounts/{accountId}/orders", broker, accountId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(validLimitOrder()))
                    .andExpect(status().isOk())
                    .andReturn();
            var order = objectMapper.readTree(result.getResponse().getContentAsString());
            if ("PARTIALLY_FILLED".equals(order.path("status").asText())) {
                return order.path("id").asText();
            }
        }
        throw new AssertionError("Expected a client-created partially filled order");
    }
}
