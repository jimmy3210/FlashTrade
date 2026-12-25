package com.tradex.flashtrade.exception;

public class BrokerHttpResponseException extends BrokerApiException {

    public BrokerHttpResponseException(String brokerName, int statusCode, String message) {
        super(brokerName, statusCode, message);
    }
}
