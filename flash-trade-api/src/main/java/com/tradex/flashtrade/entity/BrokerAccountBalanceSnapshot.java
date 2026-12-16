package com.tradex.flashtrade.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "broker_account_balance_snapshot")
public class BrokerAccountBalanceSnapshot {

    @Id
    @Column(name = "broker_account_id")
    private Long brokerAccountId;

    @Column(name = "cash_balance", precision = 24, scale = 8)
    private BigDecimal cashBalance;

    @Column(name = "buying_power", precision = 24, scale = 8)
    private BigDecimal buyingPower;

    @Column(name = "net_liquidating_value", precision = 24, scale = 8)
    private BigDecimal netLiquidatingValue;

    @Column(name = "source_environment", length = 16)
    private String sourceEnvironment;

    @Column(name = "snapshot_at", nullable = false)
    private LocalDateTime snapshotAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    private void updateTimestamp() {
        updatedAt = LocalDateTime.now();
    }

    public Long getBrokerAccountId() { return brokerAccountId; }
    public void setBrokerAccountId(Long brokerAccountId) { this.brokerAccountId = brokerAccountId; }
    public BigDecimal getCashBalance() { return cashBalance; }
    public void setCashBalance(BigDecimal cashBalance) { this.cashBalance = cashBalance; }
    public BigDecimal getBuyingPower() { return buyingPower; }
    public void setBuyingPower(BigDecimal buyingPower) { this.buyingPower = buyingPower; }
    public BigDecimal getNetLiquidatingValue() { return netLiquidatingValue; }
    public void setNetLiquidatingValue(BigDecimal netLiquidatingValue) {
        this.netLiquidatingValue = netLiquidatingValue;
    }
    public String getSourceEnvironment() { return sourceEnvironment; }
    public void setSourceEnvironment(String sourceEnvironment) {
        this.sourceEnvironment = sourceEnvironment;
    }
    public LocalDateTime getSnapshotAt() { return snapshotAt; }
    public void setSnapshotAt(LocalDateTime snapshotAt) { this.snapshotAt = snapshotAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
