package com.tradex.flashtrade.mock.service;

import java.util.List;

import org.springframework.stereotype.Component;

import com.tradex.flashtrade.mock.dto.MockOrderResponse;
import com.tradex.flashtrade.mock.dto.MockPosition;
import com.tradex.flashtrade.mock.dto.MockTrade;
import com.tradex.flashtrade.mock.dto.MockWatchlistItem;

@Component
public class EtradeMockStrategy extends AbstractBrokerMockStrategy {

    public EtradeMockStrategy() {
        super("ETRADE", "etrade-ord-");
    }

    @Override
    public boolean supports(String brokerName) {
        return "ETRADE".equalsIgnoreCase(brokerName);
    }

    @Override
    public List<MockPosition> getPositions(String accountId) {
        return List.of(
                new MockPosition("AAPL", 80, 178.25, 14260.00),
                new MockPosition("AMZN", 30, 195.00, 5850.00)
        );
    }

    @Override
    public List<MockOrderResponse> getOrders(String accountId) {
        return includeOrderState(accountId,
                List.of(new MockOrderResponse("etrade-ord-001", "AAPL", "BUY", "LIMIT", 80, 178.25, "FILLED")));
    }

    @Override
    public List<MockTrade> getTrades(String accountId) {
        return List.of(new MockTrade("etrade-trd-001", "AAPL", "BUY", 80, 178.25, "2026-07-14T08:00:00"));
    }

    @Override
    public List<MockWatchlistItem> getWatchlist() {
        return List.of(new MockWatchlistItem("AAPL", "Apple Inc.", 193.26, 1.28),
                new MockWatchlistItem("AMZN", "Amazon.com", 188.90, 0.74));
    }

}
