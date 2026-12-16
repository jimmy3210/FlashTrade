package com.tradex.flashtrade.broker.tastytrade.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradeBalances {
    @JsonProperty("account-number")
    private String accountNumber;
    @JsonProperty("cash-balance")
    private BigDecimal cashBalance;
    @JsonProperty("net-liquidating-value")
    private BigDecimal netLiquidatingValue;
    @JsonProperty("equity-buying-power")
    private BigDecimal equityBuyingPower;

    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }
    public BigDecimal getCashBalance() { return cashBalance; }
    public void setCashBalance(BigDecimal cashBalance) { this.cashBalance = cashBalance; }
    public BigDecimal getNetLiquidatingValue() { return netLiquidatingValue; }
    public void setNetLiquidatingValue(BigDecimal netLiquidatingValue) { this.netLiquidatingValue = netLiquidatingValue; }
    public BigDecimal getEquityBuyingPower() { return equityBuyingPower; }
    public void setEquityBuyingPower(BigDecimal equityBuyingPower) { this.equityBuyingPower = equityBuyingPower; }
}
