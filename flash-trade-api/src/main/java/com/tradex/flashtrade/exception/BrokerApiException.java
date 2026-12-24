package com.tradex.flashtrade.exception;

import com.tradex.flashtrade.broker.dto.BrokerResponseDetails;

/**
 * 券商 API 调用失败时抛出的异常
 */
public class BrokerApiException extends RuntimeException {

    private final String brokerName;
    private final int    statusCode;
    private final BrokerResponseDetails responseDetails;

    public BrokerApiException(String brokerName, int statusCode, String message) {
        this(brokerName, statusCode, message, (BrokerResponseDetails) null);
    }

    public BrokerApiException(
            String brokerName,
            int statusCode,
            String message,
            BrokerResponseDetails responseDetails) {
        super(message);
        this.brokerName = brokerName;
        this.statusCode = statusCode;
        this.responseDetails = responseDetails;
    }

    public BrokerApiException(String brokerName, int statusCode, String message, Throwable cause) {
        super(message, cause);
        this.brokerName = brokerName;
        this.statusCode = statusCode;
        this.responseDetails = null;
    }

    public String getBrokerName() { return brokerName; }
    public int    getStatusCode() { return statusCode; }
    public BrokerResponseDetails getResponseDetails() { return responseDetails; }
}
