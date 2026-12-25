package com.tradex.flashtrade.broker.tradier.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

@Component
@RefreshScope
@ConfigurationProperties(prefix = "app.tradier")
public class TradierProperties {
    private String environment = "PRODUCTION";
    private String productionBaseUrl = "https://api.tradier.com/v1";
    private String sandboxBaseUrl = "https://sandbox.tradier.com/v1";
    private String accessToken;
    private String productionAccessToken;
    private String sandboxAccessToken;
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 15000;
    private int productionStandardPerMinute = 108;
    private int productionMarketPerMinute = 108;
    private int productionTradingPerMinute = 54;
    private int sandboxStandardPerMinute = 54;
    private int sandboxMarketPerMinute = 54;
    private int sandboxTradingPerMinute = 54;
    private int maxWaitMillis = 5000;
    private int retryBaseDelayMillis = 1000;
    private int maxReadRetries = 3;
    private boolean tradingEnabled = false;

    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; }
    public String getProductionBaseUrl() { return productionBaseUrl; }
    public void setProductionBaseUrl(String productionBaseUrl) { this.productionBaseUrl = productionBaseUrl; }
    public String getSandboxBaseUrl() { return sandboxBaseUrl; }
    public void setSandboxBaseUrl(String sandboxBaseUrl) { this.sandboxBaseUrl = sandboxBaseUrl; }
    public String getAccessToken() { return accessToken; }
    public void setAccessToken(String accessToken) { this.accessToken = accessToken; }
    public String getProductionAccessToken() { return productionAccessToken; }
    public void setProductionAccessToken(String productionAccessToken) { this.productionAccessToken = productionAccessToken; }
    public String getSandboxAccessToken() { return sandboxAccessToken; }
    public void setSandboxAccessToken(String sandboxAccessToken) { this.sandboxAccessToken = sandboxAccessToken; }
    public int getConnectTimeoutMs() { return connectTimeoutMs; }
    public void setConnectTimeoutMs(int connectTimeoutMs) { this.connectTimeoutMs = connectTimeoutMs; }
    public int getReadTimeoutMs() { return readTimeoutMs; }
    public void setReadTimeoutMs(int readTimeoutMs) { this.readTimeoutMs = readTimeoutMs; }
    public int getProductionStandardPerMinute() { return productionStandardPerMinute; }
    public void setProductionStandardPerMinute(int value) { productionStandardPerMinute = value; }
    public int getProductionMarketPerMinute() { return productionMarketPerMinute; }
    public void setProductionMarketPerMinute(int value) { productionMarketPerMinute = value; }
    public int getProductionTradingPerMinute() { return productionTradingPerMinute; }
    public void setProductionTradingPerMinute(int value) { productionTradingPerMinute = value; }
    public int getSandboxStandardPerMinute() { return sandboxStandardPerMinute; }
    public void setSandboxStandardPerMinute(int value) { sandboxStandardPerMinute = value; }
    public int getSandboxMarketPerMinute() { return sandboxMarketPerMinute; }
    public void setSandboxMarketPerMinute(int value) { sandboxMarketPerMinute = value; }
    public int getSandboxTradingPerMinute() { return sandboxTradingPerMinute; }
    public void setSandboxTradingPerMinute(int value) { sandboxTradingPerMinute = value; }
    public int getMaxWaitMillis() { return maxWaitMillis; }
    public void setMaxWaitMillis(int value) { maxWaitMillis = value; }
    public int getRetryBaseDelayMillis() { return retryBaseDelayMillis; }
    public void setRetryBaseDelayMillis(int value) { retryBaseDelayMillis = value; }
    public int getMaxReadRetries() { return maxReadRetries; }
    public void setMaxReadRetries(int value) { maxReadRetries = value; }
    public boolean isTradingEnabled() { return tradingEnabled; }
    public void setTradingEnabled(boolean tradingEnabled) { this.tradingEnabled = tradingEnabled; }
}
