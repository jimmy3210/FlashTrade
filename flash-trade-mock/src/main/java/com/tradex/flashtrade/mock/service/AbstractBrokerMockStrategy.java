package com.tradex.flashtrade.mock.service;

import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.tradex.flashtrade.mock.dto.MockComplexOrderRequest;
import com.tradex.flashtrade.mock.dto.MockComplexOrderResponse;
import com.tradex.flashtrade.mock.dto.MockOrderRequest;
import com.tradex.flashtrade.mock.dto.MockOrderResponse;
import com.tradex.flashtrade.mock.dto.MockOrderPreview;
import com.tradex.flashtrade.mock.dto.MockPosition;
import com.tradex.flashtrade.mock.dto.MockTrade;

abstract class AbstractBrokerMockStrategy implements BrokerMockStrategy {

    private final String brokerName;
    private final String orderIdPrefix;
    private final Map<String, Map<String, MockOrderResponse>> orderStatesByAccount = new ConcurrentHashMap<>();
    private final Map<String, Map<String, MockComplexOrderResponse>> complexOrderStatesByAccount =
            new ConcurrentHashMap<>();

    protected AbstractBrokerMockStrategy(String brokerName, String orderIdPrefix) {
        this.brokerName = brokerName;
        this.orderIdPrefix = orderIdPrefix;
    }

    @Override
    public final MockOrderResponse placeOrder(String accountId, MockOrderRequest request) {
        MockOrderResponse order = orderFromRequest(
                orderIdPrefix + UUID.randomUUID().toString().substring(0, 8), request);
        orderStates(accountId).put(order.id(), order);
        return order;
    }

    @Override
    public final Map<String, Object> cancelOrder(String accountId, String orderId) {
        MockOrderResponse current = getOrderStatus(accountId, orderId);
        if (!"PENDING".equals(current.status())) {
            throw new MockOrderStateException("Only pending mock orders can be cancelled");
        }
        MockOrderResponse cancelled = copyWithStatus(current, "CANCELLED");
        orderStates(accountId).put(orderId, cancelled);
        return Map.of("broker", brokerName, "status", cancelled.status(), "orderId", orderId);
    }

    @Override
    public final MockOrderResponse getOrderStatus(String accountId, String orderId) {
        MockOrderResponse stored = orderStates(accountId).get(orderId);
        if (stored != null) {
            return stored;
        }
        return getOrders(accountId).stream()
                .filter(order -> order.id().equals(orderId))
                .findFirst()
                .orElseThrow(() -> new MockResourceNotFoundException("Mock order not found"));
    }

    @Override
    public final MockOrderPreview previewOrder(MockOrderRequest request) {
        BigDecimal unitPrice = request.limitPrice() == null
                ? BigDecimal.valueOf(100)
                : BigDecimal.valueOf(request.limitPrice());
        return new MockOrderPreview(true, "Received",
                unitPrice.multiply(BigDecimal.valueOf(request.quantity())),
                "BUY".equals(request.side()) ? "DEBIT" : "CREDIT",
                List.of(), "Mock order preview accepted");
    }

    @Override
    public final MockOrderResponse replaceOrder(
            String accountId, String orderId, MockOrderRequest request) {
        MockOrderResponse current = getOrderStatus(accountId, orderId);
        if (!"PENDING".equals(current.status())) {
            throw new MockOrderStateException("Only pending mock orders can be replaced");
        }
        MockOrderResponse replacement = orderFromRequest(orderId, request);
        orderStates(accountId).put(orderId, replacement);
        return replacement;
    }

    @Override
    public final MockComplexOrderResponse placeComplexOrder(
            String accountId, MockComplexOrderRequest request) {
        String id = "mock-complex-" + UUID.randomUUID().toString().substring(0, 8);
        MockComplexOrderResponse response = new MockComplexOrderResponse(id, request.type(), "PENDING");
        complexOrderStates(accountId).put(id, response);
        return response;
    }

    @Override
    public final MockComplexOrderResponse cancelComplexOrder(String accountId, String complexOrderId) {
        MockComplexOrderResponse current = complexOrderStates(accountId).get(complexOrderId);
        if (current == null) {
            throw new MockResourceNotFoundException("Mock complex order not found");
        }
        if (!"PENDING".equals(current.status())) {
            throw new MockOrderStateException("Only pending mock complex orders can be cancelled");
        }
        MockComplexOrderResponse cancelled =
                new MockComplexOrderResponse(current.id(), current.type(), "CANCELLED");
        complexOrderStates(accountId).put(complexOrderId, cancelled);
        return cancelled;
    }

    @Override
    public abstract List<MockPosition> getPositions(String accountId);

    @Override
    public abstract List<MockOrderResponse> getOrders(String accountId);

    @Override
    public abstract List<MockTrade> getTrades(String accountId);

    protected final List<MockOrderResponse> includeOrderState(
            String accountId, List<MockOrderResponse> demoOrders) {
        Map<String, MockOrderResponse> merged = new LinkedHashMap<>();
        demoOrders.forEach(order -> merged.put(order.id(), order));
        orderStates(accountId).forEach(merged::put);
        return new ArrayList<>(merged.values());
    }

    private MockOrderResponse orderFromRequest(String id, MockOrderRequest request) {
        return new MockOrderResponse(id, request.symbol(), request.side(), request.orderType(),
                request.quantity(), request.limitPrice(), "PENDING", request.positionEffect(),
                request.timeInForce(), request.stopPrice(), LocalDateTime.now(), null);
    }

    private MockOrderResponse copyWithStatus(MockOrderResponse order, String status) {
        return new MockOrderResponse(order.id(), order.symbol(), order.side(), order.orderType(),
                order.quantity(), order.limitPrice(), status, order.positionEffect(),
                order.timeInForce(), order.stopPrice(), order.createdAt(), order.filledAt());
    }

    private Map<String, MockOrderResponse> orderStates(String accountId) {
        return orderStatesByAccount.computeIfAbsent(accountId, ignored -> new ConcurrentHashMap<>());
    }

    private Map<String, MockComplexOrderResponse> complexOrderStates(String accountId) {
        return complexOrderStatesByAccount.computeIfAbsent(accountId, ignored -> new ConcurrentHashMap<>());
    }
}
