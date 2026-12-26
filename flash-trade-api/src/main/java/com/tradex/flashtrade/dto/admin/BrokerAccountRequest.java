package com.tradex.flashtrade.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Schema(description = "创建 / 更新券商账户请求；更新时券商和 API 环境必须与创建时一致")
public class BrokerAccountRequest {

    @Schema(description = "所属公司 ID")
    @NotNull
    private Long companyId;

    @Schema(description = "券商名称或编码")
    @NotBlank
    private String brokerName;

    @Schema(description = "券商账户号")
    @NotBlank
    private String accountNo;

    @Schema(description = "账户类型，CASH 或 MARGIN")
    private String accountType;

    @Schema(description = "账户状态，ACTIVE/SUSPENDED/CLOSED")
    private String status;

    @Schema(description = "开发者账号 ID，可选")
    private Long devAccountId;

    @Schema(description = "账户 API 环境；Tastytrade/Tradier 支持 MOCK/SANDBOX/LIVE，E*TRADE 支持 MOCK/SANDBOX，Binance Stocks 支持 MOCK/LIVE，其他券商当前仅支持 MOCK")
    private String apiEnvironment;

    @Schema(description = "Tastytrade OAuth Client Secret；仅创建/更新 Tastytrade 外部环境账户时使用",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String tastytradeClientSecret;

    @Schema(description = "Tastytrade personal Grant Refresh Token；仅创建/更新 Tastytrade 外部环境账户时使用",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String tastytradeRefreshToken;

    @Schema(description = "Tradier Sandbox 或 Production Access Token；仅保存对应环境",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String tradierAccessToken;

    @Schema(description = "E*TRADE OAuth 1.0a Access Token；仅保存对应 Sandbox 环境",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String etradeAccessToken;

    @Schema(description = "E*TRADE OAuth 1.0a Token Secret；仅保存对应 Sandbox 环境",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String etradeTokenSecret;

    @Schema(description = "Binance Stocks API Key；仅保存对应 LIVE 环境",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String binanceStocksApiKey;

    @Schema(description = "Binance Stocks API Secret；仅保存对应 LIVE 环境",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String binanceStocksSecretKey;

    public Long getCompanyId() { return companyId; }
    public void setCompanyId(Long companyId) { this.companyId = companyId; }

    public String getBrokerName() { return brokerName; }
    public void setBrokerName(String brokerName) { this.brokerName = brokerName; }

    public String getAccountNo() { return accountNo; }
    public void setAccountNo(String accountNo) { this.accountNo = accountNo; }

    public String getAccountType() { return accountType; }
    public void setAccountType(String accountType) { this.accountType = accountType; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Long getDevAccountId() { return devAccountId; }
    public void setDevAccountId(Long devAccountId) { this.devAccountId = devAccountId; }

    public String getApiEnvironment() { return apiEnvironment; }
    public void setApiEnvironment(String apiEnvironment) { this.apiEnvironment = apiEnvironment; }

    public String getTastytradeClientSecret() { return tastytradeClientSecret; }
    public void setTastytradeClientSecret(String tastytradeClientSecret) {
        this.tastytradeClientSecret = tastytradeClientSecret;
    }

    public String getTastytradeRefreshToken() { return tastytradeRefreshToken; }
    public void setTastytradeRefreshToken(String tastytradeRefreshToken) {
        this.tastytradeRefreshToken = tastytradeRefreshToken;
    }

    public String getTradierAccessToken() { return tradierAccessToken; }
    public void setTradierAccessToken(String tradierAccessToken) {
        this.tradierAccessToken = tradierAccessToken;
    }

    public String getEtradeAccessToken() { return etradeAccessToken; }
    public void setEtradeAccessToken(String etradeAccessToken) {
        this.etradeAccessToken = etradeAccessToken;
    }

    public String getEtradeTokenSecret() { return etradeTokenSecret; }
    public void setEtradeTokenSecret(String etradeTokenSecret) {
        this.etradeTokenSecret = etradeTokenSecret;
    }

    public String getBinanceStocksApiKey() {
        return binanceStocksApiKey;
    }

    public void setBinanceStocksApiKey(String binanceStocksApiKey) {
        this.binanceStocksApiKey = binanceStocksApiKey;
    }

    public String getBinanceStocksSecretKey() {
        return binanceStocksSecretKey;
    }

    public void setBinanceStocksSecretKey(String binanceStocksSecretKey) {
        this.binanceStocksSecretKey = binanceStocksSecretKey;
    }
}
