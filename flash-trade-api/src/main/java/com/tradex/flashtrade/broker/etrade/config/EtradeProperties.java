package com.tradex.flashtrade.broker.etrade.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import com.tradex.flashtrade.config.BrokerMode;

/**
 * E*TRADE API 配置属性
 * <p>
 * 对应 {@code app.etrade.*} 配置项。<br>
 * E*TRADE 使用 OAuth 1.0a 进行签名认证。
 * 敏感字段（consumerKey / consumerSecret）通过环境变量注入。
 */
@Component
@RefreshScope
@ConfigurationProperties(prefix = "app.etrade")
public class EtradeProperties {

    /** OAuth 1.0a Consumer Key（来自 E*TRADE 开发者门户） */
    private String consumerKey;

    /** OAuth 1.0a Consumer Secret */
    private String consumerSecret;

    /** Sandbox OAuth 1.0a Consumer Key；为空时回退到 consumerKey */
    private String sandboxConsumerKey;

    /** Sandbox OAuth 1.0a Consumer Secret；为空时回退到 consumerSecret */
    private String sandboxConsumerSecret;

    /** Production OAuth 1.0a Consumer Key；为空时回退到 consumerKey */
    private String productionConsumerKey;

    /** Production OAuth 1.0a Consumer Secret；为空时回退到 consumerSecret */
    private String productionConsumerSecret;

    /** E*TRADE Production API 基础 URL */
    private String baseUrl = "https://api.etrade.com/v1";

    /** E*TRADE Sandbox API 基础 URL */
    private String sandboxBaseUrl = "https://apisb.etrade.com/v1";

    /** OAuth 1.0a 请求 Token URL */
    private String requestTokenUrl = "https://api.etrade.com/oauth/request_token";

    /** OAuth 1.0a Access Token URL */
    private String accessTokenUrl = "https://api.etrade.com/oauth/access_token";

    /** Redis 中存储 Access Token 的缓存键前缀 */
    private String tokenCacheKeyPrefix = "etrade:oauth:token";

    /** HTTP 连接超时（毫秒） */
    private int connectTimeoutMs = 5000;

    /** HTTP 读取超时（毫秒） */
    private int readTimeoutMs = 15000;

    // --- Getters & Setters ---

    public String getConsumerKey()                     { return consumerKey; }
    public void setConsumerKey(String v)               { this.consumerKey = v; }

    public String getConsumerSecret()                  { return consumerSecret; }
    public void setConsumerSecret(String v)            { this.consumerSecret = v; }

    public String getSandboxConsumerKey()              { return sandboxConsumerKey; }
    public void setSandboxConsumerKey(String v)        { this.sandboxConsumerKey = v; }

    public String getSandboxConsumerSecret()           { return sandboxConsumerSecret; }
    public void setSandboxConsumerSecret(String v)     { this.sandboxConsumerSecret = v; }

    public String getProductionConsumerKey()           { return productionConsumerKey; }
    public void setProductionConsumerKey(String v)     { this.productionConsumerKey = v; }

    public String getProductionConsumerSecret()        { return productionConsumerSecret; }
    public void setProductionConsumerSecret(String v)  { this.productionConsumerSecret = v; }

    public String getConsumerKey(BrokerMode mode) {
        if (mode == BrokerMode.SANDBOX && hasText(sandboxConsumerKey)) {
            return sandboxConsumerKey;
        }
        if (mode == BrokerMode.PRODUCTION && hasText(productionConsumerKey)) {
            return productionConsumerKey;
        }
        return consumerKey;
    }

    public String getConsumerSecret(BrokerMode mode) {
        if (mode == BrokerMode.SANDBOX && hasText(sandboxConsumerSecret)) {
            return sandboxConsumerSecret;
        }
        if (mode == BrokerMode.PRODUCTION && hasText(productionConsumerSecret)) {
            return productionConsumerSecret;
        }
        return consumerSecret;
    }

    public String getBaseUrl()                         { return baseUrl; }
    public void setBaseUrl(String v)                   { this.baseUrl = v; }

    public String getSandboxBaseUrl()                  { return sandboxBaseUrl; }
    public void setSandboxBaseUrl(String v)            { this.sandboxBaseUrl = v; }

    public String getBaseUrl(BrokerMode mode) {
        return mode == BrokerMode.SANDBOX ? sandboxBaseUrl : baseUrl;
    }

    public String getRequestTokenUrl()                 { return requestTokenUrl; }
    public void setRequestTokenUrl(String v)           { this.requestTokenUrl = v; }

    public String getAccessTokenUrl()                  { return accessTokenUrl; }
    public void setAccessTokenUrl(String v)            { this.accessTokenUrl = v; }

    public String getTokenCacheKeyPrefix()             { return tokenCacheKeyPrefix; }
    public void setTokenCacheKeyPrefix(String v)       { this.tokenCacheKeyPrefix = v; }

    public int getConnectTimeoutMs()                   { return connectTimeoutMs; }
    public void setConnectTimeoutMs(int v)             { this.connectTimeoutMs = v; }

    public int getReadTimeoutMs()                      { return readTimeoutMs; }
    public void setReadTimeoutMs(int v)                { this.readTimeoutMs = v; }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

}
