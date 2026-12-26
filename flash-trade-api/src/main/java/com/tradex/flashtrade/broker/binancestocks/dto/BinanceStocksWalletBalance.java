package com.tradex.flashtrade.broker.binancestocks.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class BinanceStocksWalletBalance {

    @JsonProperty("activate")
    private Boolean activate;

    @JsonProperty("balance")
    private String balance;

    @JsonProperty("walletName")
    private String walletName;

    @JsonProperty("assetBalances")
    private List<BinanceStocksAssetBalance> assetBalances;

    public Boolean getActivate() {
        return activate;
    }

    public String getBalance() {
        return balance;
    }

    public String getWalletName() {
        return walletName;
    }

    public List<BinanceStocksAssetBalance> getAssetBalances() {
        return assetBalances;
    }
}
