package com.tradex.flashtrade.mock.service;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.tradex.flashtrade.mock.dto.MockOrderRequest;

class BrokerMockServiceTest {

    @Test
    void brokerSpecificStrategyWinsWhenFallbackAppearsFirst() {
        BrokerMockService service = new BrokerMockService(
                List.of(new DefaultMockStrategy(), new EtradeMockStrategy()),
                new MockOrderRequestValidator(),
                false);

        var response = service.placeOrder(
                "ETRADE",
                "demo-001",
                new MockOrderRequest("AAPL", "BUY", "LIMIT", 1, 0.01));

        assertTrue(response.id().startsWith("etrade-ord-"));
    }

    @Test
    void unknownBrokerUsesFallbackStrategy() {
        BrokerMockService service = new BrokerMockService(
                List.of(new EtradeMockStrategy(), new DefaultMockStrategy()),
                new MockOrderRequestValidator(),
                false);

        var response = service.placeOrder(
                "UNKNOWN",
                "demo-001",
                new MockOrderRequest("AAPL", "BUY", "LIMIT", 1, 0.01));

        assertTrue(response.id().startsWith("default-ord-"));
    }

    @Test
    void nonDefaultScenariosAreDisabledByDefault() {
        BrokerMockService service = new BrokerMockService(
                List.of(new DefaultMockStrategy()),
                new MockOrderRequestValidator(),
                false);

        MockOrderValidationException exception = assertThrows(
                MockOrderValidationException.class,
                () -> service.placeOrder(
                        "DEFAULT",
                        "demo-001",
                        new MockOrderRequest("AAPL", "BUY", "LIMIT", 1, 0.01),
                        "UNKNOWN_OUTCOME"));

        assertTrue(exception.getFieldErrors().containsKey("X-Mock-Scenario"));
    }
}
