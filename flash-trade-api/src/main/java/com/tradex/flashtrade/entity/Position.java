package com.tradex.flashtrade.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "positions",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_position_lifecycle_key",
        columnNames = "lifecycle_key"
    )
)
public class Position {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "broker_account_id")
    private Long brokerAccountId;

    @Column(name = "account_id", nullable = false, length = 50)
    private String accountId;

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(name = "lifecycle_key", nullable = false, length = 100)
    private String lifecycleKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private PositionLifecycleStatus status = PositionLifecycleStatus.OPEN;

    @Column(nullable = false, precision = 15, scale = 4)
    private BigDecimal quantity = BigDecimal.ZERO;

    @Column(name = "opening_quantity", nullable = false, precision = 15, scale = 4)
    private BigDecimal openingQuantity = BigDecimal.ZERO;

    @Column(name = "closed_quantity", nullable = false, precision = 15, scale = 4)
    private BigDecimal closedQuantity = BigDecimal.ZERO;

    @Column(name = "average_cost", nullable = false, precision = 15, scale = 4)
    private BigDecimal averageCost = BigDecimal.ZERO;

    @Column(name = "average_close_price", precision = 15, scale = 4)
    private BigDecimal averageClosePrice;

    @Column(name = "realized_pnl", precision = 15, scale = 4)
    private BigDecimal realizedPnl;

    @Column(name = "remaining_open_commission", nullable = false, precision = 15, scale = 4)
    private BigDecimal remainingOpenCommission = BigDecimal.ZERO;

    @Column(name = "current_price", precision = 15, scale = 4)
    private BigDecimal currentPrice;

    @Column(name = "market_value", precision = 15, scale = 4)
    private BigDecimal marketValue;

    @Column(name = "unrealized_pnl", precision = 15, scale = 4)
    private BigDecimal unrealizedPnl;

    @Column(name = "broker_name", nullable = false, length = 50)
    private String brokerName;

    @Column(name = "opened_at", nullable = false)
    private LocalDateTime openedAt;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Column(name = "opening_source", nullable = false, length = 32)
    private String openingSource;

    @Column(name = "closing_source", length = 32)
    private String closingSource;

    @Column(name = "history_quality", nullable = false, length = 32)
    private String historyQuality;

    @Column(name = "opening_trade_id")
    private Long openingTradeId;

    @Column(name = "closing_trade_id")
    private Long closingTradeId;

    @Column(name = "last_trade_at")
    private LocalDateTime lastTradeAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onUpdate() {
        LocalDateTime now = LocalDateTime.now();
        if (openedAt == null) {
            openedAt = now;
        }
        updatedAt = now;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public Long getBrokerAccountId() { return brokerAccountId; }
    public void setBrokerAccountId(Long brokerAccountId) { this.brokerAccountId = brokerAccountId; }

    public String getAccountId() { return accountId; }
    public void setAccountId(String accountId) { this.accountId = accountId; }

    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }

    public String getLifecycleKey() { return lifecycleKey; }
    public void setLifecycleKey(String lifecycleKey) { this.lifecycleKey = lifecycleKey; }

    public PositionLifecycleStatus getStatus() { return status; }
    public void setStatus(PositionLifecycleStatus status) { this.status = status; }

    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }

    public BigDecimal getOpeningQuantity() { return openingQuantity; }
    public void setOpeningQuantity(BigDecimal openingQuantity) { this.openingQuantity = openingQuantity; }

    public BigDecimal getClosedQuantity() { return closedQuantity; }
    public void setClosedQuantity(BigDecimal closedQuantity) { this.closedQuantity = closedQuantity; }

    public BigDecimal getAverageCost() { return averageCost; }
    public void setAverageCost(BigDecimal averageCost) { this.averageCost = averageCost; }

    public BigDecimal getAverageClosePrice() { return averageClosePrice; }
    public void setAverageClosePrice(BigDecimal averageClosePrice) { this.averageClosePrice = averageClosePrice; }

    public BigDecimal getRealizedPnl() { return realizedPnl; }
    public void setRealizedPnl(BigDecimal realizedPnl) { this.realizedPnl = realizedPnl; }

    public BigDecimal getRemainingOpenCommission() { return remainingOpenCommission; }
    public void setRemainingOpenCommission(BigDecimal remainingOpenCommission) {
        this.remainingOpenCommission = remainingOpenCommission;
    }

    public BigDecimal getCurrentPrice() { return currentPrice; }
    public void setCurrentPrice(BigDecimal currentPrice) { this.currentPrice = currentPrice; }

    public BigDecimal getMarketValue() { return marketValue; }
    public void setMarketValue(BigDecimal marketValue) { this.marketValue = marketValue; }

    public BigDecimal getUnrealizedPnl() { return unrealizedPnl; }
    public void setUnrealizedPnl(BigDecimal unrealizedPnl) { this.unrealizedPnl = unrealizedPnl; }

    public String getBrokerName() { return brokerName; }
    public void setBrokerName(String brokerName) { this.brokerName = brokerName; }

    public LocalDateTime getOpenedAt() { return openedAt; }
    public void setOpenedAt(LocalDateTime openedAt) { this.openedAt = openedAt; }

    public LocalDateTime getClosedAt() { return closedAt; }
    public void setClosedAt(LocalDateTime closedAt) { this.closedAt = closedAt; }

    public String getOpeningSource() { return openingSource; }
    public void setOpeningSource(String openingSource) { this.openingSource = openingSource; }

    public String getClosingSource() { return closingSource; }
    public void setClosingSource(String closingSource) { this.closingSource = closingSource; }

    public String getHistoryQuality() { return historyQuality; }
    public void setHistoryQuality(String historyQuality) { this.historyQuality = historyQuality; }

    public Long getOpeningTradeId() { return openingTradeId; }
    public void setOpeningTradeId(Long openingTradeId) { this.openingTradeId = openingTradeId; }

    public Long getClosingTradeId() { return closingTradeId; }
    public void setClosingTradeId(Long closingTradeId) { this.closingTradeId = closingTradeId; }

    public LocalDateTime getLastTradeAt() { return lastTradeAt; }
    public void setLastTradeAt(LocalDateTime lastTradeAt) { this.lastTradeAt = lastTradeAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
