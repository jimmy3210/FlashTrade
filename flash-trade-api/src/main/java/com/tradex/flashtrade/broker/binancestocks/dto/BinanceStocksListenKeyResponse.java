package com.tradex.flashtrade.broker.binancestocks.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksListenKeyResponse {

    @JsonProperty("listenKey")
    private String listenKey;

    public String getListenKey() {
        return listenKey;
    }
}
