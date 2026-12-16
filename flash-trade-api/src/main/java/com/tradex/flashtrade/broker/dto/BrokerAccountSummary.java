package com.tradex.flashtrade.broker.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class BrokerAccountSummary {
    private String accountId;
    private String brokerName;
    private BigDecimal cashBalance;
    private BigDecimal buyingPower;
    private BigDecimal netLiquidatingValue;
    private LocalDateTime lastUpdatedAt;
    private String syncStatus;
    private boolean stale;
    private String sourceEnvironment;

    public BrokerAccountSummary() {}

    public BrokerAccountSummary(String accountId, String brokerName, BigDecimal cashBalance,
                                BigDecimal buyingPower, BigDecimal netLiquidatingValue) {
        this(accountId, brokerName, cashBalance, buyingPower, netLiquidatingValue,
                null, null, false, null);
    }

    public BrokerAccountSummary(String accountId, String brokerName, BigDecimal cashBalance,
                                BigDecimal buyingPower, BigDecimal netLiquidatingValue,
                                LocalDateTime lastUpdatedAt, String syncStatus,
                                boolean stale, String sourceEnvironment) {
        this.accountId = accountId;
        this.brokerName = brokerName;
        this.cashBalance = cashBalance;
        this.buyingPower = buyingPower;
        this.netLiquidatingValue = netLiquidatingValue;
        this.lastUpdatedAt = lastUpdatedAt;
        this.syncStatus = syncStatus;
        this.stale = stale;
        this.sourceEnvironment = sourceEnvironment;
    }

    public String getAccountId() { return accountId; }
    public String getBrokerName() { return brokerName; }
    public BigDecimal getCashBalance() { return cashBalance; }
    public BigDecimal getBuyingPower() { return buyingPower; }
    public BigDecimal getNetLiquidatingValue() { return netLiquidatingValue; }
    public LocalDateTime getLastUpdatedAt() { return lastUpdatedAt; }
    public String getSyncStatus() { return syncStatus; }
    public boolean isStale() { return stale; }
    public String getSourceEnvironment() { return sourceEnvironment; }
}
