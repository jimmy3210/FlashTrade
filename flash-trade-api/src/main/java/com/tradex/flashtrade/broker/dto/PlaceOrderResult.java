package com.tradex.flashtrade.broker.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.tradex.flashtrade.entity.OrderStatus;

/** 下单 / 撤单操作结果 DTO */
public class PlaceOrderResult {

    private boolean success;
    @JsonProperty("id")
    private Long localOrderId;
    @JsonIgnore
    private String  externalOrderId;  // 券商侧订单 ID
    private String  message;
    private boolean outcomeUnknown;
    private boolean orderNotSubmitted;
    private OrderStatus orderStatus;
    private BigDecimal filledQuantity;
    private BigDecimal averageFillPrice;
    private LocalDateTime filledAt;
    private BrokerResponseDetails responseDetails;

    public PlaceOrderResult() {}

    private PlaceOrderResult(Builder b) {
        this.success         = b.success;
        this.localOrderId    = b.localOrderId;
        this.externalOrderId = b.externalOrderId;
        this.message         = b.message;
        this.outcomeUnknown  = b.outcomeUnknown;
        this.orderNotSubmitted = b.orderNotSubmitted;
        this.orderStatus     = b.orderStatus;
        this.filledQuantity  = b.filledQuantity;
        this.averageFillPrice = b.averageFillPrice;
        this.filledAt        = b.filledAt;
        this.responseDetails = b.responseDetails;
    }

    public static Builder builder() { return new Builder(); }

    public boolean isSuccess()          { return success; }
    public Long getLocalOrderId()       { return localOrderId; }
    public void setLocalOrderId(Long v) { this.localOrderId = v; }
    public String  getExternalOrderId() { return externalOrderId; }
    public String  getMessage()         { return message; }
    @JsonIgnore
    public boolean isOutcomeUnknown()   { return outcomeUnknown; }
    @JsonIgnore
    public boolean isOrderNotSubmitted() { return orderNotSubmitted; }
    @JsonIgnore
    public OrderStatus getOrderStatus() { return orderStatus; }
    @JsonIgnore
    public BigDecimal getFilledQuantity() { return filledQuantity; }
    @JsonIgnore
    public BigDecimal getAverageFillPrice() { return averageFillPrice; }
    @JsonIgnore
    public LocalDateTime getFilledAt() { return filledAt; }
    @JsonIgnore
    public BrokerResponseDetails getResponseDetails() { return responseDetails; }

    public void setSuccess(boolean v)          { this.success = v; }
    public void setExternalOrderId(String v)   { this.externalOrderId = v; }
    public void setMessage(String v)           { this.message = v; }
    public void setOutcomeUnknown(boolean v)   { this.outcomeUnknown = v; }
    public void setOrderNotSubmitted(boolean v) { this.orderNotSubmitted = v; }
    public void setOrderStatus(OrderStatus v)  { this.orderStatus = v; }
    public void setFilledQuantity(BigDecimal v) { this.filledQuantity = v; }
    public void setAverageFillPrice(BigDecimal v) { this.averageFillPrice = v; }
    public void setFilledAt(LocalDateTime v)   { this.filledAt = v; }
    public void setResponseDetails(BrokerResponseDetails v) { this.responseDetails = v; }

    public static class Builder {
        private boolean success;
        private Long localOrderId;
        private String  externalOrderId;
        private String  message;
        private boolean outcomeUnknown;
        private boolean orderNotSubmitted;
        private OrderStatus orderStatus;
        private BigDecimal filledQuantity;
        private BigDecimal averageFillPrice;
        private LocalDateTime filledAt;
        private BrokerResponseDetails responseDetails;

        public Builder success(boolean v)          { this.success = v;         return this; }
        public Builder localOrderId(Long v)        { this.localOrderId = v;    return this; }
        public Builder externalOrderId(String v)   { this.externalOrderId = v; return this; }
        public Builder message(String v)           { this.message = v;         return this; }
        public Builder outcomeUnknown(boolean v)   { this.outcomeUnknown = v;  return this; }
        public Builder orderNotSubmitted(boolean v) {
            this.orderNotSubmitted = v;
            return this;
        }
        public Builder orderStatus(OrderStatus v)   { this.orderStatus = v;     return this; }
        public Builder filledQuantity(BigDecimal v) { this.filledQuantity = v;  return this; }
        public Builder averageFillPrice(BigDecimal v) { this.averageFillPrice = v; return this; }
        public Builder filledAt(LocalDateTime v)     { this.filledAt = v;        return this; }
        public Builder responseDetails(BrokerResponseDetails v) {
            this.responseDetails = v;
            return this;
        }
        public PlaceOrderResult build()            { return new PlaceOrderResult(this); }
    }
}
