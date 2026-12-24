package com.tradex.flashtrade.mock.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.mock.dto.MockWatchlistItem;

@Component
public class EtradeMockStrategy extends AbstractBrokerMockStrategy {

    public EtradeMockStrategy() {
        super("ETRADE", "etrade-ord-");
    }

    @Autowired
    public EtradeMockStrategy(MockAccountStateStore stateStore, ObjectMapper objectMapper) {
        super("ETRADE", "etrade-ord-", stateStore, objectMapper);
    }

    @Override
    public boolean supports(String brokerName) {
        return "ETRADE".equalsIgnoreCase(brokerName);
    }

    @Override
    public List<MockWatchlistItem> getWatchlist() {
        return List.of(new MockWatchlistItem("AAPL", "Apple Inc.", 193.26, 1.28),
                new MockWatchlistItem("AMZN", "Amazon.com", 188.90, 0.74));
    }

}
