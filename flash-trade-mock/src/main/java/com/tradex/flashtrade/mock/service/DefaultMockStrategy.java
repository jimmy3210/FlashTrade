package com.tradex.flashtrade.mock.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.mock.dto.MockWatchlistItem;

@Component
public class DefaultMockStrategy extends AbstractBrokerMockStrategy {

    public DefaultMockStrategy() {
        super("DEFAULT", "default-ord-");
    }

    @Autowired
    public DefaultMockStrategy(MockAccountStateStore stateStore, ObjectMapper objectMapper) {
        super("DEFAULT", "default-ord-", stateStore, objectMapper);
    }

    @Override
    public boolean supports(String brokerName) {
        return "DEFAULT".equalsIgnoreCase(brokerName);
    }

    @Override
    public boolean isFallback() {
        return true;
    }

    @Override
    public List<MockWatchlistItem> getWatchlist() {
        return List.of(new MockWatchlistItem("AAPL", "Apple Inc.", 193.26, 1.28));
    }

}
