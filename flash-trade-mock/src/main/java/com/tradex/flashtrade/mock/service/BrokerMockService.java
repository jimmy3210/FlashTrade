package com.tradex.flashtrade.mock.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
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

    private static final List<MockOrderScenario> FAIL_SCENARIOS = List.of(
            MockOrderScenario.BUSINESS_REJECTED,
            MockOrderScenario.RATE_LIMITED,
            MockOrderScenario.INVALID_SYMBOL,
            MockOrderScenario.UNKNOWN_OUTCOME);

    /**
     * 独立券商 API 测试桩：模拟账户从空状态开始，仅维护请求产生的订单、持仓和成交状态。
     */
    private final List<BrokerMockStrategy> strategies;
    private final MockOrderRequestValidator orderRequestValidator;
    private final boolean scenariosEnabled;
    private final Map<String, AtomicInteger> failScenarioIndices = new ConcurrentHashMap<>();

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

    public MockScenarioResult placeOrder(String brokerName, String accountId, MockOrderRequest request) {
        return placeOrder(brokerName, accountId, request, null);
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
        MockOrderScenario scenario = parseScenario(scenarioName);
        if (scenario == MockOrderScenario.SUCCESS && isFailureSymbol(request.symbol())) {
            scenario = nextFailScenario(brokerName, accountId, request.symbol());
        }
        return switch (scenario) {
            case SUCCESS -> new MockScenarioResult(HttpStatus.OK,
                    placeOrderValidated(brokerName, accountId, request));
            case BUSINESS_REJECTED -> notAcceptedResult(HttpStatus.UNPROCESSABLE_ENTITY,
                    "MOCK_ORDER_REJECTED", "The mock broker rejected the order before accepting it.");
            case INVALID_SYMBOL -> notAcceptedResult(HttpStatus.BAD_REQUEST,
                    "MOCK_INVALID_SYMBOL", "The mock broker does not recognize this test symbol.");
            case RATE_LIMITED -> notAcceptedResult(HttpStatus.TOO_MANY_REQUESTS,
                    "MOCK_RATE_LIMITED", "The mock broker rate limit was reached before accepting the order.");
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
                    "must be SUCCESS, BUSINESS_REJECTED, INVALID_SYMBOL, RATE_LIMITED, "
                            + "DEPENDENCY_UNAVAILABLE, or UNKNOWN_OUTCOME"));
        }
        if (scenario != MockOrderScenario.SUCCESS && !scenariosEnabled) {
            throw new MockOrderValidationException(Map.of(
                    "X-Mock-Scenario", "scenario overrides are disabled"));
        }
        return scenario;
    }

    private boolean isFailureSymbol(String symbol) {
        return symbol.trim().toUpperCase(Locale.ROOT).contains("FAIL");
    }

    private MockOrderScenario nextFailScenario(String brokerName, String accountId, String symbol) {
        String key = brokerName.toUpperCase(Locale.ROOT) + ":" + accountId + ":"
                + symbol.trim().toUpperCase(Locale.ROOT);
        int index = failScenarioIndices.computeIfAbsent(key, ignored -> new AtomicInteger())
                .getAndIncrement();
        return FAIL_SCENARIOS.get(Math.floorMod(index, FAIL_SCENARIOS.size()));
    }

    private MockScenarioResult notAcceptedResult(HttpStatus status, String code, String message) {
        return errorResult(status, code, message,
                Map.of("requestAccepted", false, "outcomeUnknown", false, "retryable", false));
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
        INVALID_SYMBOL,
        RATE_LIMITED,
        DEPENDENCY_UNAVAILABLE,
        UNKNOWN_OUTCOME
    }
}
