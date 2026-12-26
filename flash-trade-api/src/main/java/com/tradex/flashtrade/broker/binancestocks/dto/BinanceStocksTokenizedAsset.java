package com.tradex.flashtrade.broker.binancestocks.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksTokenizedAsset {

    @JsonProperty("assetCode")
    private String assetCode;

    @JsonProperty("assetName")
    private String assetName;

    @JsonProperty("underlyingEquitySymbol")
    private String underlyingEquitySymbol;

    @JsonProperty("multiplier")
    private String multiplier;

    @JsonProperty("multiplierValid")
    private Boolean multiplierValid;

    public String getAssetCode() {
        return assetCode;
    }

    public String getAssetName() {
        return assetName;
    }

    public String getUnderlyingEquitySymbol() {
        return underlyingEquitySymbol;
    }

    public String getMultiplier() {
        return multiplier;
    }

    public Boolean getMultiplierValid() {
        return multiplierValid;
    }
}
