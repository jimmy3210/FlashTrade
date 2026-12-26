package com.tradex.flashtrade.broker.binancestocks.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

@Component
@RefreshScope
@ConfigurationProperties(prefix = "app.binance-stocks")
public class BinanceStocksProperties {

    private String baseUrl = "https://api.binance.com";
    private int recvWindowMs = 5000;
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 15000;
    private boolean tradingEnabled = false;

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public int getRecvWindowMs() {
        return recvWindowMs;
    }

    public void setRecvWindowMs(int recvWindowMs) {
        this.recvWindowMs = recvWindowMs;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public boolean isTradingEnabled() {
        return tradingEnabled;
    }

    public void setTradingEnabled(boolean tradingEnabled) {
        this.tradingEnabled = tradingEnabled;
    }
}
