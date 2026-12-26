package com.tradex.flashtrade.broker.binancestocks.dto;

import java.math.BigDecimal;

import com.tradex.flashtrade.broker.dto.OrderRequest;

public class BinanceStocksOrderRequest extends OrderRequest {

    private BigDecimal quantityDecimal;
    private String quoteAsset = "USDC";
    private String tradingSession = "RTH";
    private String walletType = "CARD";
    private boolean tokenize;
    private String tokenizedAssetSettleWalletType = "CARD";

    public BigDecimal getQuantityDecimal() {
        return quantityDecimal;
    }

    public void setQuantityDecimal(BigDecimal quantityDecimal) {
        this.quantityDecimal = quantityDecimal;
    }

    public String getQuoteAsset() {
        return quoteAsset;
    }

    public void setQuoteAsset(String quoteAsset) {
        this.quoteAsset = quoteAsset;
    }

    public String getTradingSession() {
        return tradingSession;
    }

    public void setTradingSession(String tradingSession) {
        this.tradingSession = tradingSession;
    }

    public String getWalletType() {
        return walletType;
    }

    public void setWalletType(String walletType) {
        this.walletType = walletType;
    }

    public boolean isTokenize() {
        return tokenize;
    }

    public void setTokenize(boolean tokenize) {
        this.tokenize = tokenize;
    }

    public String getTokenizedAssetSettleWalletType() {
        return tokenizedAssetSettleWalletType;
    }

    public void setTokenizedAssetSettleWalletType(
            String tokenizedAssetSettleWalletType) {
        this.tokenizedAssetSettleWalletType =
                tokenizedAssetSettleWalletType;
    }
}
