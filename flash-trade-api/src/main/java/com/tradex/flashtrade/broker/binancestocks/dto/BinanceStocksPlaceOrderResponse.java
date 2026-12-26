package com.tradex.flashtrade.broker.binancestocks.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksPlaceOrderResponse {

    @JsonProperty("status")
    private String status;

    @JsonProperty("orderId")
    private String orderId;

    @JsonProperty("clientOrderId")
    private String clientOrderId;

    public String getStatus() {
        return status;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getClientOrderId() {
        return clientOrderId;
    }
}
