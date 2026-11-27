package com.tradex.flashtrade.broker.dto;

import java.math.BigDecimal;
import java.util.List;

public class BrokerOrderPreview {
    private boolean valid;
    private String status;
    private BigDecimal buyingPowerImpact;
    private String buyingPowerEffect;
    private List<String> warnings;
    private String message;

    public BrokerOrderPreview() {}

    public BrokerOrderPreview(boolean valid, String status, BigDecimal buyingPowerImpact,
                              String buyingPowerEffect, List<String> warnings, String message) {
        this.valid = valid;
        this.status = status;
        this.buyingPowerImpact = buyingPowerImpact;
        this.buyingPowerEffect = buyingPowerEffect;
        this.warnings = warnings;
        this.message = message;
    }

    public boolean isValid() { return valid; }
    public String getStatus() { return status; }
    public BigDecimal getBuyingPowerImpact() { return buyingPowerImpact; }
    public String getBuyingPowerEffect() { return buyingPowerEffect; }
    public List<String> getWarnings() { return warnings; }
    public String getMessage() { return message; }
}
