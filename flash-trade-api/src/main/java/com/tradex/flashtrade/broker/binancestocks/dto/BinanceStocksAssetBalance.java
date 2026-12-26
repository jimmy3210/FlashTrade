package com.tradex.flashtrade.broker.binancestocks.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksAssetBalance {

    @JsonProperty("asset")
    private String asset;

    @JsonProperty("free")
    private String free;

    @JsonProperty("locked")
    private String locked;

    @JsonProperty("freeze")
    private String freeze;

    @JsonProperty("withdrawing")
    private String withdrawing;

    @JsonProperty("ipoable")
    private String ipoable;

    @JsonProperty("btcValuation")
    private String btcValuation;

    public String getAsset() {
        return asset;
    }

    public String getFree() {
        return free;
    }

    public String getLocked() {
        return locked;
    }

    public String getFreeze() {
        return freeze;
    }

    public String getWithdrawing() {
        return withdrawing;
    }

    public String getIpoable() {
        return ipoable;
    }

    public String getBtcValuation() {
        return btcValuation;
    }
}
