package com.tradex.flashtrade.broker.tastytrade.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradeTransaction {
    private Long id;
    @JsonProperty("account-number")
    private String accountNumber;
    @JsonProperty("transaction-type")
    private String transactionType;
    @JsonProperty("transaction-sub-type")
    private String transactionSubType;
    private String symbol;
    @JsonProperty("underlying-symbol")
    private String underlyingSymbol;
    @JsonProperty("instrument-type")
    private String instrumentType;
    private String action;
    private BigDecimal quantity;
    private BigDecimal price;
    private BigDecimal commission;
    @JsonProperty("executed-at")
    private String executedAt;
    @JsonProperty("transaction-date")
    private String transactionDate;
    @JsonProperty("order-id")
    private Long orderId;
    @JsonProperty("ext-exec-id")
    private String externalExecutionId;
    @JsonProperty("exec-id")
    private String executionId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }
    public String getTransactionType() { return transactionType; }
    public void setTransactionType(String transactionType) { this.transactionType = transactionType; }
    public String getTransactionSubType() { return transactionSubType; }
    public void setTransactionSubType(String transactionSubType) { this.transactionSubType = transactionSubType; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public String getUnderlyingSymbol() { return underlyingSymbol; }
    public void setUnderlyingSymbol(String underlyingSymbol) { this.underlyingSymbol = underlyingSymbol; }
    public String getInstrumentType() { return instrumentType; }
    public void setInstrumentType(String instrumentType) { this.instrumentType = instrumentType; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public BigDecimal getCommission() { return commission; }
    public void setCommission(BigDecimal commission) { this.commission = commission; }
    public String getExecutedAt() { return executedAt; }
    public void setExecutedAt(String executedAt) { this.executedAt = executedAt; }
    public String getTransactionDate() { return transactionDate; }
    public void setTransactionDate(String transactionDate) { this.transactionDate = transactionDate; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getExternalExecutionId() { return externalExecutionId; }
    public void setExternalExecutionId(String externalExecutionId) { this.externalExecutionId = externalExecutionId; }
    public String getExecutionId() { return executionId; }
    public void setExecutionId(String executionId) { this.executionId = executionId; }
}
