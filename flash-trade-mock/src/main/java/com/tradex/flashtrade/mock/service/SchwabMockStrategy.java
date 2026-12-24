package com.tradex.flashtrade.mock.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.mock.dto.MockWatchlistItem;

@Component
public class SchwabMockStrategy extends AbstractBrokerMockStrategy {

    public SchwabMockStrategy() {
        super("SCHWAB", "schwab-ord-");
    }

    @Autowired
    public SchwabMockStrategy(MockAccountStateStore stateStore, ObjectMapper objectMapper) {
        super("SCHWAB", "schwab-ord-", stateStore, objectMapper);
    }

    @Override
    public boolean supports(String brokerName) {
        return "SCHWAB".equalsIgnoreCase(brokerName);
    }

    @Override
    public List<MockWatchlistItem> getWatchlist() {
        return List.of(new MockWatchlistItem("MSFT", "Microsoft", 418.22, 1.36),
                new MockWatchlistItem("NVDA", "NVIDIA", 124.84, 2.19));
    }

}
