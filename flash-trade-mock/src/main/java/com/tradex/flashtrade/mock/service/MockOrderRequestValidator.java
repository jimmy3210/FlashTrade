package com.tradex.flashtrade.mock.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.tradex.flashtrade.mock.dto.MockOrderRequest;

@Component
public class MockOrderRequestValidator {

    public void validate(MockOrderRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        if (request == null) {
            fieldErrors.put("request", "must not be null");
        } else {
            if ("LIMIT".equals(request.orderType()) && request.limitPrice() == null) {
                fieldErrors.put("limitPrice", "is required for LIMIT orders");
            }
            if ("MARKET".equals(request.orderType()) && request.limitPrice() != null) {
                fieldErrors.put("limitPrice", "must be omitted for MARKET orders");
            }
            if (request.limitPrice() != null && !Double.isFinite(request.limitPrice())) {
                fieldErrors.put("limitPrice", "must be a finite number");
            }
            if (request.positionEffect() != null
                    && !request.positionEffect().equals("OPEN")
                    && !request.positionEffect().equals("CLOSE")) {
                fieldErrors.put("positionEffect", "must be OPEN or CLOSE");
            }
            if (request.timeInForce() != null
                    && !java.util.Set.of("DAY", "GTC", "IOC", "FOK").contains(request.timeInForce())) {
                fieldErrors.put("timeInForce", "must be DAY, GTC, IOC, or FOK");
            }
        }
        if (!fieldErrors.isEmpty()) {
            throw new MockOrderValidationException(fieldErrors);
        }
    }
}
