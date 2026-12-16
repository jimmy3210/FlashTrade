package com.tradex.flashtrade.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "position_lifecycle_sync_state")
public class PositionLifecycleSyncState {

    @Id
    @Column(name = "broker_account_id")
    private Long brokerAccountId;

    @Column(name = "last_processed_trade_id", nullable = false)
    private Long lastProcessedTradeId = 0L;

    @Column(name = "last_error_code", length = 40)
    private String lastErrorCode;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getBrokerAccountId() { return brokerAccountId; }
    public void setBrokerAccountId(Long brokerAccountId) { this.brokerAccountId = brokerAccountId; }
    public Long getLastProcessedTradeId() { return lastProcessedTradeId; }
    public void setLastProcessedTradeId(Long lastProcessedTradeId) {
        this.lastProcessedTradeId = lastProcessedTradeId;
    }
    public String getLastErrorCode() { return lastErrorCode; }
    public void setLastErrorCode(String lastErrorCode) { this.lastErrorCode = lastErrorCode; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
