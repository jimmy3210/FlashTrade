package com.tradex.flashtrade.mock.service;

import java.util.Map;

public class MockOrderValidationException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public MockOrderValidationException(Map<String, String> fieldErrors) {
        super("Mock order request validation failed");
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
