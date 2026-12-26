package com.tradex.flashtrade.broker.binancestocks.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksQuoteResponse {

    @JsonProperty("symbol")
    private String symbol;

    @JsonProperty("bidPrice")
    private String bidPrice;

    @JsonProperty("askPrice")
    private String askPrice;

    @JsonProperty("bidQty")
    private String bidQty;

    @JsonProperty("askQty")
    private String askQty;

    @JsonProperty("timestamp")
    private Long timestamp;

    public String getSymbol() {
        return symbol;
    }

    public String getBidPrice() {
        return bidPrice;
    }

    public String getAskPrice() {
        return askPrice;
    }

    public String getBidQty() {
        return bidQty;
    }

    public String getAskQty() {
        return askQty;
    }

    public Long getTimestamp() {
        return timestamp;
    }
}
