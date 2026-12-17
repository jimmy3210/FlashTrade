package com.tradex.flashtrade.exception;

import com.tradex.flashtrade.broker.dto.BrokerResponseDetails;

public class BrokerResponseException extends BusinessException {

    private final String brokerName;
    private final int httpStatus;
    private final BrokerResponseDetails responseDetails;

    public BrokerResponseException(
            ErrorCode errorCode,
            String brokerName,
            int httpStatus,
            String message,
            BrokerResponseDetails responseDetails) {
        super(errorCode, message);
        this.brokerName = brokerName;
        this.httpStatus = httpStatus;
        this.responseDetails = responseDetails;
    }

    public String getBrokerName() {
        return brokerName;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public BrokerResponseDetails getResponseDetails() {
        return responseDetails;
    }
}
