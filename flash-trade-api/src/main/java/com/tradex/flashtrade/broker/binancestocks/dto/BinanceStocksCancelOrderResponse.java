package com.tradex.flashtrade.broker.binancestocks.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksCancelOrderResponse {

    @JsonProperty("orderId")
    private String orderId;

    @JsonProperty("status")
    private String status;

    public String getOrderId() {
        return orderId;
    }

    public String getStatus() {
        return status;
    }
}
