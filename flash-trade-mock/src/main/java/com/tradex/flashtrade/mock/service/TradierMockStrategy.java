package com.tradex.flashtrade.mock.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.mock.dto.MockWatchlistItem;

@Component
public class TradierMockStrategy extends AbstractBrokerMockStrategy {

    public TradierMockStrategy() {
        super("TRADIER", "tradier-ord-");
    }

    @Autowired
    public TradierMockStrategy(MockAccountStateStore stateStore, ObjectMapper objectMapper) {
        super("TRADIER", "tradier-ord-", stateStore, objectMapper);
    }

    @Override
    public boolean supports(String brokerName) {
        return "TRADIER".equalsIgnoreCase(brokerName);
    }

    @Override
    public List<MockWatchlistItem> getWatchlist() {
        return List.of(
                new MockWatchlistItem("AAPL", "Apple Inc.", 195.30, 0.68),
                new MockWatchlistItem("SPY", "SPDR S&P 500 ETF Trust", 510.20, 0.92),
                new MockWatchlistItem("QQQ", "Invesco QQQ Trust", 390.50, 1.14)
        );
    }
}
