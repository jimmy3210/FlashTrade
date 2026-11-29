package com.tradex.flashtrade.mock.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.mock.dto.MockOrderRequest;
import com.tradex.flashtrade.mock.dto.MockOrderResponse;
import com.tradex.flashtrade.mock.dto.MockOrderPreview;
import com.tradex.flashtrade.mock.dto.MockComplexOrderRequest;
import com.tradex.flashtrade.mock.dto.MockComplexOrderResponse;
import com.tradex.flashtrade.mock.dto.MockPosition;
import com.tradex.flashtrade.mock.dto.MockTrade;
import com.tradex.flashtrade.mock.dto.MockWatchlistItem;

@Service
public class BrokerMockService {

    /**
     * 独立券商 API 测试桩：返回接口测试数据，不维护模拟账户账本或撮合状态。
     */
    private final List<BrokerMockStrategy> strategies;
    private final MockOrderRequestValidator orderRequestValidator;
    private final boolean scenariosEnabled;

    public BrokerMockService(List<BrokerMockStrategy> strategies,
                             MockOrderRequestValidator orderRequestValidator,
                             @Value("${flashtrade.mock.scenarios.enabled:false}") boolean scenariosEnabled) {
        this.strategies = strategies;
        this.orderRequestValidator = orderRequestValidator;
        this.scenariosEnabled = scenariosEnabled;
    }

    public List<MockPosition> getPositions(String brokerName, String accountId) {
        return strategyFor(brokerName).getPositions(accountId);
    }

    public List<MockOrderResponse> getOrders(String brokerName, String accountId) {
        return strategyFor(brokerName).getOrders(accountId);
    }

    public List<MockTrade> getTrades(String brokerName, String accountId) {
        return strategyFor(brokerName).getTrades(accountId);
    }

    public List<MockWatchlistItem> getWatchlist(String brokerName) {
        return strategyFor(brokerName).getWatchlist();
    }

    public MockOrderResponse placeOrder(String brokerName, String accountId, MockOrderRequest request) {
        orderRequestValidator.validate(request);
        return placeOrderValidated(brokerName, accountId, request);
    }

    public MockOrderResponse getOrderStatus(String brokerName, String accountId, String orderId) {
        return strategyFor(brokerName).getOrderStatus(accountId, orderId);
    }

    public MockOrderPreview previewOrder(String brokerName, MockOrderRequest request) {
        orderRequestValidator.validate(request);
        return strategyFor(brokerName).previewOrder(request);
    }

    public MockOrderResponse replaceOrder(
            String brokerName, String accountId, String orderId, MockOrderRequest request) {
        orderRequestValidator.validate(request);
        return strategyFor(brokerName).replaceOrder(accountId, orderId, request);
    }

    public MockComplexOrderResponse placeComplexOrder(
            String brokerName, String accountId, MockComplexOrderRequest request) {
        return strategyFor(brokerName).placeComplexOrder(accountId, request);
    }

    public MockComplexOrderResponse cancelComplexOrder(
            String brokerName, String accountId, String complexOrderId) {
        return strategyFor(brokerName).cancelComplexOrder(accountId, complexOrderId);
    }

    public MockScenarioResult placeOrder(String brokerName, String accountId,
                                         MockOrderRequest request, String scenarioName) {
        orderRequestValidator.validate(request);
        return switch (parseScenario(scenarioName)) {
            case SUCCESS -> new MockScenarioResult(HttpStatus.OK,
                    placeOrderValidated(brokerName, accountId, request));
            case BUSINESS_REJECTED -> new MockScenarioResult(HttpStatus.OK,
                    new MockOrderResponse(null, request.symbol(), request.side(), request.orderType(),
                            request.quantity(), request.limitPrice(), "REJECTED"));
            case DEPENDENCY_UNAVAILABLE -> errorResult(HttpStatus.SERVICE_UNAVAILABLE,
                    "MOCK_DOWNSTREAM_UNAVAILABLE",
                    "The mock downstream is unavailable before accepting the request.",
                    Map.of("requestAccepted", false, "outcomeUnknown", false, "retryable", false));
            case UNKNOWN_OUTCOME -> errorResult(HttpStatus.GATEWAY_TIMEOUT,
                    "MOCK_OUTCOME_UNKNOWN",
                    "The order outcome is unknown; do not resubmit automatically.",
                    Map.of("outcomeUnknown", true, "retryable", false));
        };
    }

    public Map<String, Object> cancelOrder(String brokerName, String accountId, String orderId) {
        return strategyFor(brokerName).cancelOrder(accountId, orderId);
    }

    private BrokerMockStrategy strategyFor(String brokerName) {
        return strategies.stream()
                .filter(strategy -> !strategy.isFallback() && strategy.supports(brokerName))
                .findFirst()
                .orElseGet(() -> strategies.stream()
                        .filter(BrokerMockStrategy::isFallback)
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("No mock strategy found for broker=" + brokerName)));
    }

    private MockOrderResponse placeOrderValidated(String brokerName, String accountId,
                                                  MockOrderRequest request) {
        return strategyFor(brokerName).placeOrder(accountId, request);
    }

    private MockOrderScenario parseScenario(String scenarioName) {
        if (scenarioName == null || scenarioName.isBlank()) {
            return MockOrderScenario.SUCCESS;
        }
        MockOrderScenario scenario;
        try {
            scenario = MockOrderScenario.valueOf(scenarioName.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new MockOrderValidationException(Map.of(
                    "X-Mock-Scenario",
                    "must be SUCCESS, BUSINESS_REJECTED, DEPENDENCY_UNAVAILABLE, or UNKNOWN_OUTCOME"));
        }
        if (scenario != MockOrderScenario.SUCCESS && !scenariosEnabled) {
            throw new MockOrderValidationException(Map.of(
                    "X-Mock-Scenario", "scenario overrides are disabled"));
        }
        return scenario;
    }

    private MockScenarioResult errorResult(HttpStatus status, String code, String message,
                                          Map<String, Object> data) {
        return new MockScenarioResult(status, Map.of(
                "code", code,
                "message", message,
                "data", data
        ));
    }

    public record MockScenarioResult(HttpStatus status, Object body) {
    }

    private enum MockOrderScenario {
        SUCCESS,
        BUSINESS_REJECTED,
        DEPENDENCY_UNAVAILABLE,
        UNKNOWN_OUTCOME
    }
}
