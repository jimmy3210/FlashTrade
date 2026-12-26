package com.tradex.flashtrade.broker.binancestocks.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksDisclaimerResponse {

    @JsonProperty("success")
    private Boolean success;

    public Boolean getSuccess() {
        return success;
    }
}
