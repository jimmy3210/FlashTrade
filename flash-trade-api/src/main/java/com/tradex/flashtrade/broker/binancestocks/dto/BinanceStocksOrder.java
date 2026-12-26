package com.tradex.flashtrade.broker.binancestocks.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksOrder {

    @JsonProperty("orderId")
    private String orderId;

    @JsonProperty("clientOrderId")
    private String clientOrderId;

    @JsonProperty("symbol")
    private String symbol;

    @JsonProperty("quote")
    private String quote;

    @JsonProperty("side")
    private String side;

    @JsonProperty("orderType")
    private String orderType;

    @JsonProperty("limitPrice")
    private String limitPrice;

    @JsonProperty("avgFilledPrice")
    private String avgFilledPrice;

    @JsonProperty("qty")
    private String qty;

    @JsonProperty("notional")
    private String notional;

    @JsonProperty("filledQty")
    private String filledQty;

    @JsonProperty("filledTotal")
    private String filledTotal;

    @JsonProperty("fee")
    private String fee;

    @JsonProperty("session")
    private String session;

    @JsonProperty("status")
    private String status;

    @JsonProperty("createdAt")
    private Long createdAt;

    @JsonProperty("updatedAt")
    private Long updatedAt;

    @JsonProperty("trades")
    private List<BinanceStocksTrade> trades;

    public String getOrderId() {
        return orderId;
    }

    public String getClientOrderId() {
        return clientOrderId;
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

    public String getLimitPrice() {
        return limitPrice;
    }

    public String getAvgFilledPrice() {
        return avgFilledPrice;
    }

    public String getQty() {
        return qty;
    }

    public String getNotional() {
        return notional;
    }

    public String getFilledQty() {
        return filledQty;
    }

    public String getFilledTotal() {
        return filledTotal;
    }

    public String getFee() {
        return fee;
    }

    public String getSession() {
        return session;
    }

    public String getStatus() {
        return status;
    }

    public Long getCreatedAt() {
        return createdAt;
    }

    public Long getUpdatedAt() {
        return updatedAt;
    }

    public List<BinanceStocksTrade> getTrades() {
        return trades;
    }
}
