package com.tradex.flashtrade.broker.tastytrade.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradeTradingStatus {
    @JsonProperty("is-closed")
    private boolean closed;
    @JsonProperty("is-frozen")
    private boolean frozen;
    @JsonProperty("is-closing-only")
    private boolean closingOnly;
    @JsonProperty("is-cryptocurrency-closing-only")
    private boolean cryptocurrencyClosingOnly;
    @JsonProperty("is-futures-closing-only")
    private boolean futuresClosingOnly;
    @JsonProperty("is-risk-reducing-only")
    private boolean riskReducingOnly;
    @JsonProperty("is-cryptocurrency-enabled")
    private boolean cryptocurrencyEnabled;

    public boolean isClosed() { return closed; }
    public void setClosed(boolean closed) { this.closed = closed; }
    public boolean isFrozen() { return frozen; }
    public void setFrozen(boolean frozen) { this.frozen = frozen; }
    public boolean isClosingOnly() { return closingOnly; }
    public void setClosingOnly(boolean closingOnly) { this.closingOnly = closingOnly; }
    public boolean isCryptocurrencyClosingOnly() { return cryptocurrencyClosingOnly; }
    public void setCryptocurrencyClosingOnly(boolean cryptocurrencyClosingOnly) {
        this.cryptocurrencyClosingOnly = cryptocurrencyClosingOnly;
    }
    public boolean isFuturesClosingOnly() { return futuresClosingOnly; }
    public void setFuturesClosingOnly(boolean futuresClosingOnly) {
        this.futuresClosingOnly = futuresClosingOnly;
    }
    public boolean isRiskReducingOnly() { return riskReducingOnly; }
    public void setRiskReducingOnly(boolean riskReducingOnly) { this.riskReducingOnly = riskReducingOnly; }
    public boolean isCryptocurrencyEnabled() { return cryptocurrencyEnabled; }
    public void setCryptocurrencyEnabled(boolean cryptocurrencyEnabled) {
        this.cryptocurrencyEnabled = cryptocurrencyEnabled;
    }
}
