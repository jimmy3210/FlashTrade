package com.tradex.flashtrade.mock.service;

public class MockResourceNotFoundException extends RuntimeException {
    public MockResourceNotFoundException(String message) {
        super(message);
    }
}
