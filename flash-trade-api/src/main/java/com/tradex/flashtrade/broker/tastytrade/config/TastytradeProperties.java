package com.tradex.flashtrade.broker.tastytrade.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import com.tradex.flashtrade.config.BrokerMode;

/**
 * Tastytrade 连接配置
 */
@RefreshScope
@Component
@ConfigurationProperties(prefix = "app.tastytrade")
public class TastytradeProperties {

    /** REST API 根路径 */
    private String baseUrl = "https://api.tastyworks.com";

    /** OAuth2 凭证 */
    private String clientId;
    private String clientSecret;
    private String refreshToken;
    private String sandboxBaseUrl = "https://api.cert.tastyworks.com";
    private String sandboxClientSecret;
    private String sandboxRefreshToken;
    private String apiVersion = "20261012";
    private int orderHistoryLookbackDays = 3650;

    public String getBaseUrl() { return baseUrl; }
    public String getClientId() { return clientId; }
    public String getClientSecret() { return clientSecret; }
    public String getRefreshToken() { return refreshToken; }
    public String getSandboxBaseUrl() { return sandboxBaseUrl; }
    public String getSandboxClientSecret() { return sandboxClientSecret; }
    public String getSandboxRefreshToken() { return sandboxRefreshToken; }
    public String getApiVersion() { return apiVersion; }
    public int getOrderHistoryLookbackDays() { return orderHistoryLookbackDays; }

    public String getBaseUrl(BrokerMode mode) {
        return mode == BrokerMode.SANDBOX ? sandboxBaseUrl : baseUrl;
    }

    public String getClientSecret(BrokerMode mode) {
        return mode == BrokerMode.SANDBOX ? sandboxClientSecret : clientSecret;
    }

    public String getRefreshToken(BrokerMode mode) {
        return mode == BrokerMode.SANDBOX ? sandboxRefreshToken : refreshToken;
    }

    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public void setClientId(String clientId) { this.clientId = clientId; }
    public void setClientSecret(String clientSecret) { this.clientSecret = clientSecret; }
    public void setRefreshToken(String refreshToken) { this.refreshToken = refreshToken; }
    public void setSandboxBaseUrl(String sandboxBaseUrl) { this.sandboxBaseUrl = sandboxBaseUrl; }
    public void setSandboxClientSecret(String sandboxClientSecret) { this.sandboxClientSecret = sandboxClientSecret; }
    public void setSandboxRefreshToken(String sandboxRefreshToken) { this.sandboxRefreshToken = sandboxRefreshToken; }
    public void setApiVersion(String apiVersion) { this.apiVersion = apiVersion; }
    public void setOrderHistoryLookbackDays(int orderHistoryLookbackDays) {
        this.orderHistoryLookbackDays = orderHistoryLookbackDays;
    }

    public void setRefreshToken(BrokerMode mode, String refreshToken) {
        if (mode == BrokerMode.SANDBOX) {
            this.sandboxRefreshToken = refreshToken;
        } else {
            this.refreshToken = refreshToken;
        }
    }
}
