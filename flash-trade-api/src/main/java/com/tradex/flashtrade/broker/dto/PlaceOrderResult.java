package com.tradex.flashtrade.broker.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.tradex.flashtrade.entity.OrderStatus;

/** 下单 / 撤单操作结果 DTO */
public class PlaceOrderResult {

    private boolean success;
    private String  externalOrderId;  // 券商侧订单 ID
    private String  message;
    private boolean outcomeUnknown;
    private OrderStatus orderStatus;

    public PlaceOrderResult() {}

    private PlaceOrderResult(Builder b) {
        this.success         = b.success;
        this.externalOrderId = b.externalOrderId;
        this.message         = b.message;
        this.outcomeUnknown  = b.outcomeUnknown;
        this.orderStatus     = b.orderStatus;
    }

    public static Builder builder() { return new Builder(); }

    public boolean isSuccess()          { return success; }
    public String  getExternalOrderId() { return externalOrderId; }
    public String  getMessage()         { return message; }
    @JsonIgnore
    public boolean isOutcomeUnknown()   { return outcomeUnknown; }
    @JsonIgnore
    public OrderStatus getOrderStatus() { return orderStatus; }

    public void setSuccess(boolean v)          { this.success = v; }
    public void setExternalOrderId(String v)   { this.externalOrderId = v; }
    public void setMessage(String v)           { this.message = v; }
    public void setOutcomeUnknown(boolean v)   { this.outcomeUnknown = v; }
    public void setOrderStatus(OrderStatus v)  { this.orderStatus = v; }

    public static class Builder {
        private boolean success;
        private String  externalOrderId;
        private String  message;
        private boolean outcomeUnknown;
        private OrderStatus orderStatus;

        public Builder success(boolean v)          { this.success = v;         return this; }
        public Builder externalOrderId(String v)   { this.externalOrderId = v; return this; }
        public Builder message(String v)           { this.message = v;         return this; }
        public Builder outcomeUnknown(boolean v)   { this.outcomeUnknown = v;  return this; }
        public Builder orderStatus(OrderStatus v)   { this.orderStatus = v;     return this; }
        public PlaceOrderResult build()            { return new PlaceOrderResult(this); }
    }
}
