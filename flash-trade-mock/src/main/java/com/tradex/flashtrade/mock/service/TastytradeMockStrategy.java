package com.tradex.flashtrade.mock.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.mock.dto.MockWatchlistItem;

@Component
public class TastytradeMockStrategy extends AbstractBrokerMockStrategy {

    public TastytradeMockStrategy() {
        super("TASTYTRADE", "tt-ord-");
    }

    @Autowired
    public TastytradeMockStrategy(MockAccountStateStore stateStore, ObjectMapper objectMapper) {
        super("TASTYTRADE", "tt-ord-", stateStore, objectMapper);
    }

    @Override
    public boolean supports(String brokerName) {
        return "TASTYTRADE".equalsIgnoreCase(brokerName);
    }

    @Override
    public List<MockWatchlistItem> getWatchlist() {
        return List.of(
                new MockWatchlistItem("SPY", "SPDR S&P 500 ETF Trust", 510.20, 0.92),
                new MockWatchlistItem("QQQ", "Invesco QQQ Trust", 390.50, 1.14),
                new MockWatchlistItem("AAPL", "Apple Inc.", 195.30, 0.68)
        );
    }

}
