package com.tradex.flashtrade.broker.dto;

public class BrokerTradingStatus {
    private String accountId;
    private String brokerName;
    private boolean closed;
    private boolean frozen;
    private boolean closingOnly;
    private boolean cryptocurrencyEnabled;

    public BrokerTradingStatus() {}

    public BrokerTradingStatus(String accountId, String brokerName, boolean closed,
                               boolean frozen, boolean closingOnly, boolean cryptocurrencyEnabled) {
        this.accountId = accountId;
        this.brokerName = brokerName;
        this.closed = closed;
        this.frozen = frozen;
        this.closingOnly = closingOnly;
        this.cryptocurrencyEnabled = cryptocurrencyEnabled;
    }

    public String getAccountId() { return accountId; }
    public String getBrokerName() { return brokerName; }
    public boolean isClosed() { return closed; }
    public boolean isFrozen() { return frozen; }
    public boolean isClosingOnly() { return closingOnly; }
    public boolean isCryptocurrencyEnabled() { return cryptocurrencyEnabled; }
}
