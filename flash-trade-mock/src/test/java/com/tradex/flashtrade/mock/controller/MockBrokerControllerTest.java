package com.tradex.flashtrade.mock.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.tradex.flashtrade.mock.service.BrokerMockService;
import com.tradex.flashtrade.mock.service.DefaultMockStrategy;
import com.tradex.flashtrade.mock.service.EtradeMockStrategy;
import com.tradex.flashtrade.mock.service.MockOrderRequestValidator;
import com.tradex.flashtrade.mock.service.SchwabMockStrategy;
import com.tradex.flashtrade.mock.service.TastytradeMockStrategy;
import com.tradex.flashtrade.mock.service.TastyworksMockStrategy;

@WebMvcTest(value = MockBrokerController.class, properties = "flashtrade.mock.scenarios.enabled=true")
@Import({BrokerMockService.class, MockOrderRequestValidator.class, MockRequestExceptionHandler.class,
        EtradeMockStrategy.class, SchwabMockStrategy.class,
        TastytradeMockStrategy.class, TastyworksMockStrategy.class, DefaultMockStrategy.class})
class MockBrokerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void positionsEndpointReturnsDemoData() throws Exception {
        mockMvc.perform(get("/mock/accounts/demo-001/positions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("XYZ"));
    }

    @Test
    void brokerSpecificRoutesReturnDifferentDemoData() throws Exception {
        mockMvc.perform(get("/mock/etrade/accounts/demo-001/positions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("AAPL"))
                .andExpect(jsonPath("$[1].symbol").value("AMZN"));

        mockMvc.perform(get("/mock/schwab/accounts/demo-001/positions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("MSFT"))
                .andExpect(jsonPath("$[1].symbol").value("NVDA"));
    }

    @Test
    void watchlistEndpointReturnsDemoData() throws Exception {
        mockMvc.perform(get("/mock/watchlist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].symbol").value("AAPL"));
    }

    @Test
    void placeOrderEndpointReturnsPendingOrder() throws Exception {
        String payload = "{\"symbol\":\"AAPL\",\"side\":\"BUY\",\"orderType\":\"LIMIT\",\"quantity\":10,\"limitPrice\":185.25}";

        mockMvc.perform(post("/mock/accounts/demo-001/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void businessRejectionScenarioReturnsRejectedOrderWithoutExternalId() throws Exception {
        mockMvc.perform(post("/mock/tastytrade/accounts/demo-001/orders")
                        .header("X-Mock-Scenario", "BUSINESS_REJECTED")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validLimitOrder()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.id").value(Matchers.nullValue()));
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
                .andExpect(jsonPath("$.limitPrice").value(0.01));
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
        mockMvc.perform(post("/mock/tastytrade/accounts/demo-001/orders/order-001/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.broker").value("TASTYTRADE"))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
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
}
