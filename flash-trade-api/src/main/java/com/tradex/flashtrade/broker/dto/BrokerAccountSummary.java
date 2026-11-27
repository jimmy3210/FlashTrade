package com.tradex.flashtrade.broker.dto;

import java.math.BigDecimal;

public class BrokerAccountSummary {
    private String accountId;
    private String brokerName;
    private BigDecimal cashBalance;
    private BigDecimal buyingPower;
    private BigDecimal netLiquidatingValue;

    public BrokerAccountSummary() {}

    public BrokerAccountSummary(String accountId, String brokerName, BigDecimal cashBalance,
                                BigDecimal buyingPower, BigDecimal netLiquidatingValue) {
        this.accountId = accountId;
        this.brokerName = brokerName;
        this.cashBalance = cashBalance;
        this.buyingPower = buyingPower;
        this.netLiquidatingValue = netLiquidatingValue;
    }

    public String getAccountId() { return accountId; }
    public String getBrokerName() { return brokerName; }
    public BigDecimal getCashBalance() { return cashBalance; }
    public BigDecimal getBuyingPower() { return buyingPower; }
    public BigDecimal getNetLiquidatingValue() { return netLiquidatingValue; }
}
