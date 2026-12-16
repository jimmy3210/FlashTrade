package com.tradex.flashtrade.mock.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class TastyworksMockStrategy extends AbstractBrokerMockStrategy {

    public TastyworksMockStrategy() {
        super("TASTYWORKS", "tw-ord-");
    }

    @Autowired
    public TastyworksMockStrategy(MockAccountStateStore stateStore, ObjectMapper objectMapper) {
        super("TASTYWORKS", "tw-ord-", stateStore, objectMapper);
    }

    @Override
    public boolean supports(String brokerName) {
        return "TASTYWORKS".equalsIgnoreCase(brokerName);
    }

}
