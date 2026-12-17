package com.tradex.flashtrade.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(
        name = "order_submission_attempts",
        indexes = {
            @Index(name = "idx_submission_attempt_order", columnList = "order_id, started_at"),
            @Index(name = "idx_submission_attempt_support", columnList = "provider_support_identifier"),
            @Index(name = "idx_submission_attempt_scope", columnList = "user_id, broker_account_id, started_at")
        })
public class OrderSubmissionAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "broker_account_id")
    private Long brokerAccountId;

    @Column(name = "broker_name", nullable = false, length = 50)
    private String brokerName;

    @Column(name = "client_order_id", length = 100)
    private String clientOrderId;

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(nullable = false, length = 10)
    private String side;

    @Column(nullable = false, precision = 15, scale = 4)
    private BigDecimal quantity;

    @Column(name = "order_type", length = 20)
    private String orderType;

    @Column(name = "time_in_force", length = 20)
    private String timeInForce;

    @Column(name = "limit_price", precision = 15, scale = 4)
    private BigDecimal limitPrice;

    @Column(name = "broker_mode", length = 20)
    private String brokerMode;

    @Column(nullable = false, length = 20)
    private String operation = "SUBMIT";

    @Column(name = "attempt_number", nullable = false)
    private Integer attemptNumber = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderSubmissionAttemptOutcome outcome = OrderSubmissionAttemptOutcome.IN_PROGRESS;

    @Column(name = "http_status")
    private Integer httpStatus;

    @Column(name = "provider_code", length = 128)
    private String providerCode;

    @Column(name = "provider_message", length = 512)
    private String providerMessage;

    @Column(name = "provider_errors", columnDefinition = "TEXT")
    private String providerErrors;

    @Column(name = "provider_warnings", columnDefinition = "TEXT")
    private String providerWarnings;

    @Column(name = "provider_request_id", length = 128)
    private String providerRequestId;

    @Column(name = "provider_support_identifier", length = 128)
    private String providerSupportIdentifier;

    @Column(name = "external_order_id", length = 100)
    private String externalOrderId;

    @Column(name = "failure_type", length = 100)
    private String failureType;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @PrePersist
    protected void onCreate() {
        if (startedAt == null) {
            startedAt = LocalDateTime.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Long getBrokerAccountId() { return brokerAccountId; }
    public void setBrokerAccountId(Long brokerAccountId) { this.brokerAccountId = brokerAccountId; }
    public String getBrokerName() { return brokerName; }
    public void setBrokerName(String brokerName) { this.brokerName = brokerName; }
    public String getClientOrderId() { return clientOrderId; }
    public void setClientOrderId(String clientOrderId) { this.clientOrderId = clientOrderId; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public String getSide() { return side; }
    public void setSide(String side) { this.side = side; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public String getOrderType() { return orderType; }
    public void setOrderType(String orderType) { this.orderType = orderType; }
    public String getTimeInForce() { return timeInForce; }
    public void setTimeInForce(String timeInForce) { this.timeInForce = timeInForce; }
    public BigDecimal getLimitPrice() { return limitPrice; }
    public void setLimitPrice(BigDecimal limitPrice) { this.limitPrice = limitPrice; }
    public String getBrokerMode() { return brokerMode; }
    public void setBrokerMode(String brokerMode) { this.brokerMode = brokerMode; }
    public String getOperation() { return operation; }
    public void setOperation(String operation) { this.operation = operation; }
    public Integer getAttemptNumber() { return attemptNumber; }
    public void setAttemptNumber(Integer attemptNumber) { this.attemptNumber = attemptNumber; }
    public OrderSubmissionAttemptOutcome getOutcome() { return outcome; }
    public void setOutcome(OrderSubmissionAttemptOutcome outcome) { this.outcome = outcome; }
    public Integer getHttpStatus() { return httpStatus; }
    public void setHttpStatus(Integer httpStatus) { this.httpStatus = httpStatus; }
    public String getProviderCode() { return providerCode; }
    public void setProviderCode(String providerCode) { this.providerCode = providerCode; }
    public String getProviderMessage() { return providerMessage; }
    public void setProviderMessage(String providerMessage) { this.providerMessage = providerMessage; }
    public String getProviderErrors() { return providerErrors; }
    public void setProviderErrors(String providerErrors) { this.providerErrors = providerErrors; }
    public String getProviderWarnings() { return providerWarnings; }
    public void setProviderWarnings(String providerWarnings) { this.providerWarnings = providerWarnings; }
    public String getProviderRequestId() { return providerRequestId; }
    public void setProviderRequestId(String providerRequestId) { this.providerRequestId = providerRequestId; }
    public String getProviderSupportIdentifier() { return providerSupportIdentifier; }
    public void setProviderSupportIdentifier(String providerSupportIdentifier) {
        this.providerSupportIdentifier = providerSupportIdentifier;
    }
    public String getExternalOrderId() { return externalOrderId; }
    public void setExternalOrderId(String externalOrderId) { this.externalOrderId = externalOrderId; }
    public String getFailureType() { return failureType; }
    public void setFailureType(String failureType) { this.failureType = failureType; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
}
