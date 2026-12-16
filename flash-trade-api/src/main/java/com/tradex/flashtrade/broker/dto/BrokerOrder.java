package com.tradex.flashtrade.broker.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.tradex.flashtrade.entity.PositionEffect;

/**
 * 券商侧订单对象（统一数据格式）
 */
public class BrokerOrder {

    private String externalOrderId;
    private String clientOrderId;
    private String symbol;
    private String side;        // BUY / SELL
    private PositionEffect positionEffect;
    private BigDecimal quantity;
    private BigDecimal filledQuantity;
    private BigDecimal price;
    private BigDecimal averageFillPrice;
    private String orderType;
    private String timeInForce;
    private BigDecimal stopPrice;
    private String status;      // PENDING / FILLED / PARTIALLY_FILLED / CANCELLED / REJECTED
    private LocalDateTime createdAt;
    private LocalDateTime filledAt;

    public BrokerOrder() {}

    private BrokerOrder(Builder b) {
        this.externalOrderId = b.externalOrderId;
        this.clientOrderId   = b.clientOrderId;
        this.symbol          = b.symbol;
        this.side            = b.side;
        this.positionEffect  = b.positionEffect;
        this.quantity        = b.quantity;
        this.filledQuantity  = b.filledQuantity;
        this.price           = b.price;
        this.averageFillPrice = b.averageFillPrice;
        this.orderType       = b.orderType;
        this.timeInForce     = b.timeInForce;
        this.stopPrice       = b.stopPrice;
        this.status          = b.status;
        this.createdAt       = b.createdAt;
        this.filledAt        = b.filledAt;
    }

    public static Builder builder() { return new Builder(); }

    public String getExternalOrderId() { return externalOrderId; }
    public String getClientOrderId()   { return clientOrderId; }
    public String getSymbol()          { return symbol; }
    public String getSide()            { return side; }
    public PositionEffect getPositionEffect() { return positionEffect; }
    public BigDecimal getQuantity()    { return quantity; }
    public BigDecimal getFilledQuantity() { return filledQuantity; }
    public BigDecimal getPrice()       { return price; }
    public BigDecimal getAverageFillPrice() { return averageFillPrice; }
    public String getOrderType()       { return orderType; }
    public String getTimeInForce()    { return timeInForce; }
    public BigDecimal getStopPrice()  { return stopPrice; }
    public String getStatus()          { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getFilledAt()  { return filledAt; }

    public static class Builder {
        private String externalOrderId;
        private String clientOrderId;
        private String symbol;
        private String side;
        private PositionEffect positionEffect;
        private BigDecimal quantity;
        private BigDecimal filledQuantity;
        private BigDecimal price;
        private BigDecimal averageFillPrice;
        private String orderType;
        private String timeInForce;
        private BigDecimal stopPrice;
        private String status;
        private LocalDateTime createdAt;
        private LocalDateTime filledAt;

        public Builder externalOrderId(String v)    { this.externalOrderId = v; return this; }
        public Builder clientOrderId(String v)      { this.clientOrderId = v; return this; }
        public Builder symbol(String v)             { this.symbol          = v; return this; }
        public Builder side(String v)               { this.side            = v; return this; }
        public Builder positionEffect(PositionEffect v) { this.positionEffect = v; return this; }
        public Builder quantity(BigDecimal v)       { this.quantity        = v; return this; }
        public Builder filledQuantity(BigDecimal v) { this.filledQuantity  = v; return this; }
        public Builder price(BigDecimal v)          { this.price           = v; return this; }
        public Builder averageFillPrice(BigDecimal v) { this.averageFillPrice = v; return this; }
        public Builder orderType(String v)           { this.orderType       = v; return this; }
        public Builder timeInForce(String v)         { this.timeInForce     = v; return this; }
        public Builder stopPrice(BigDecimal v)        { this.stopPrice       = v; return this; }
        public Builder status(String v)             { this.status          = v; return this; }
        public Builder createdAt(LocalDateTime v)   { this.createdAt       = v; return this; }
        public Builder filledAt(LocalDateTime v)    { this.filledAt        = v; return this; }
        public BrokerOrder build()                  { return new BrokerOrder(this); }
    }
}
