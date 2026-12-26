package com.tradex.flashtrade.broker.binancestocks.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksTrade {

    @JsonProperty("executionId")
    private String executionId;

    @JsonProperty("orderId")
    private String orderId;

    @JsonProperty("symbol")
    private String symbol;

    @JsonProperty("quote")
    private String quote;

    @JsonProperty("side")
    private String side;

    @JsonProperty("orderType")
    private String orderType;

    @JsonProperty("price")
    private String price;

    @JsonProperty("qty")
    private String qty;

    @JsonProperty("total")
    private String total;

    @JsonProperty("executionAt")
    private Long executionAt;

    @JsonProperty("updatedAt")
    private Long updatedAt;

    public String getExecutionId() {
        return executionId;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getSymbol() {
        return symbol;
    }

    public String getQuote() {
        return quote;
    }

    public String getSide() {
        return side;
    }

    public String getOrderType() {
        return orderType;
    }

    public String getPrice() {
        return price;
    }

    public String getQty() {
        return qty;
    }

    public String getTotal() {
        return total;
    }

    public Long getExecutionAt() {
        return executionAt;
    }

    public Long getUpdatedAt() {
        return updatedAt;
    }
}
