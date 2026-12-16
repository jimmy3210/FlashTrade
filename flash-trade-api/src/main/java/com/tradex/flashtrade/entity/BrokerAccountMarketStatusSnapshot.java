package com.tradex.flashtrade.entity;

import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "broker_account_market_status_snapshot")
public class BrokerAccountMarketStatusSnapshot {

    @Id
    @Column(name = "broker_account_id")
    private Long brokerAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "market_window", nullable = false, length = 32)
    private OrderValidityWindow marketWindow;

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
    public OrderValidityWindow getMarketWindow() { return marketWindow; }
    public void setMarketWindow(OrderValidityWindow marketWindow) {
        this.marketWindow = marketWindow;
    }
    public String getSourceEnvironment() { return sourceEnvironment; }
    public void setSourceEnvironment(String sourceEnvironment) {
        this.sourceEnvironment = sourceEnvironment;
    }
    public LocalDateTime getSnapshotAt() { return snapshotAt; }
    public void setSnapshotAt(LocalDateTime snapshotAt) { this.snapshotAt = snapshotAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
