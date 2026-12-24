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

    private String sandboxBaseUrl = "https://api.cert.tastyworks.com";
    private String apiVersion = "20261012";
    private int orderHistoryLookbackDays = 3650;
    private boolean orderDryRunEnabled;

    public String getBaseUrl() { return baseUrl; }
    public String getSandboxBaseUrl() { return sandboxBaseUrl; }
    public String getApiVersion() { return apiVersion; }
    public int getOrderHistoryLookbackDays() { return orderHistoryLookbackDays; }
    public boolean isOrderDryRunEnabled() { return orderDryRunEnabled; }

    public String getBaseUrl(BrokerMode mode) {
        return mode == BrokerMode.SANDBOX ? sandboxBaseUrl : baseUrl;
    }

    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public void setSandboxBaseUrl(String sandboxBaseUrl) { this.sandboxBaseUrl = sandboxBaseUrl; }
    public void setApiVersion(String apiVersion) { this.apiVersion = apiVersion; }
    public void setOrderDryRunEnabled(boolean orderDryRunEnabled) {
        this.orderDryRunEnabled = orderDryRunEnabled;
    }
    public void setOrderHistoryLookbackDays(int orderHistoryLookbackDays) {
        this.orderHistoryLookbackDays = orderHistoryLookbackDays;
    }

}
