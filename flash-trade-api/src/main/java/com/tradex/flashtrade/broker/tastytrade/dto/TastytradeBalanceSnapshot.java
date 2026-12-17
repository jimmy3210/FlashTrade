package com.tradex.flashtrade.broker.tastytrade.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradeBalanceSnapshot {
    @JsonProperty("account-number")
    private String accountNumber;
    @JsonProperty("snapshot-date")
    private String snapshotDate;
    @JsonProperty("time-of-day")
    private String timeOfDay;
    private String currency;
    @JsonProperty("cash-balance")
    private BigDecimal cashBalance;
    @JsonProperty("net-liquidating-value")
    private BigDecimal netLiquidatingValue;
    @JsonProperty("cash-available-to-withdraw")
    private BigDecimal cashAvailableToWithdraw;
    @JsonProperty("equity-buying-power")
    private BigDecimal equityBuyingPower;
    @JsonProperty("derivative-buying-power")
    private BigDecimal derivativeBuyingPower;
    @JsonProperty("available-trading-funds")
    private BigDecimal availableTradingFunds;

    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }
    public String getSnapshotDate() { return snapshotDate; }
    public void setSnapshotDate(String snapshotDate) { this.snapshotDate = snapshotDate; }
    public String getTimeOfDay() { return timeOfDay; }
    public void setTimeOfDay(String timeOfDay) { this.timeOfDay = timeOfDay; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public BigDecimal getCashBalance() { return cashBalance; }
    public void setCashBalance(BigDecimal cashBalance) { this.cashBalance = cashBalance; }
    public BigDecimal getNetLiquidatingValue() { return netLiquidatingValue; }
    public void setNetLiquidatingValue(BigDecimal netLiquidatingValue) {
        this.netLiquidatingValue = netLiquidatingValue;
    }
    public BigDecimal getCashAvailableToWithdraw() { return cashAvailableToWithdraw; }
    public void setCashAvailableToWithdraw(BigDecimal cashAvailableToWithdraw) {
        this.cashAvailableToWithdraw = cashAvailableToWithdraw;
    }
    public BigDecimal getEquityBuyingPower() { return equityBuyingPower; }
    public void setEquityBuyingPower(BigDecimal equityBuyingPower) {
        this.equityBuyingPower = equityBuyingPower;
    }
    public BigDecimal getDerivativeBuyingPower() { return derivativeBuyingPower; }
    public void setDerivativeBuyingPower(BigDecimal derivativeBuyingPower) {
        this.derivativeBuyingPower = derivativeBuyingPower;
    }
    public BigDecimal getAvailableTradingFunds() { return availableTradingFunds; }
    public void setAvailableTradingFunds(BigDecimal availableTradingFunds) {
        this.availableTradingFunds = availableTradingFunds;
    }
}
