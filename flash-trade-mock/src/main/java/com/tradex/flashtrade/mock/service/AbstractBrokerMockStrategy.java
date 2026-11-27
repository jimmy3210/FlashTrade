package com.tradex.flashtrade.mock.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.tradex.flashtrade.mock.dto.MockOrderRequest;
import com.tradex.flashtrade.mock.dto.MockOrderResponse;
import com.tradex.flashtrade.mock.dto.MockPosition;
import com.tradex.flashtrade.mock.dto.MockTrade;

abstract class AbstractBrokerMockStrategy implements BrokerMockStrategy {

    private final String brokerName;
    private final String orderIdPrefix;

    protected AbstractBrokerMockStrategy(String brokerName, String orderIdPrefix) {
        this.brokerName = brokerName;
        this.orderIdPrefix = orderIdPrefix;
    }

    @Override
    public final MockOrderResponse placeOrder(String accountId, MockOrderRequest request) {
        return new MockOrderResponse(orderIdPrefix + UUID.randomUUID().toString().substring(0, 8),
                request.symbol(), request.side(), request.orderType(), request.quantity(),
                request.limitPrice(), "PENDING");
    }

    @Override
    public final Map<String, Object> cancelOrder(String accountId, String orderId) {
        return Map.of("broker", brokerName, "status", "CANCELLED", "orderId", orderId);
    }

    @Override
    public abstract List<MockPosition> getPositions(String accountId);

    @Override
    public abstract List<MockOrderResponse> getOrders(String accountId);

    @Override
    public abstract List<MockTrade> getTrades(String accountId);
}
