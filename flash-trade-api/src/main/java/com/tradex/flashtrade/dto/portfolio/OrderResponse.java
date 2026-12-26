package com.tradex.flashtrade.dto.portfolio;

import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderSource;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.PositionEffect;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Schema(description = "委托订单信息")
public class OrderResponse {

    @Schema(description = "订单 ID", example = "1")
    private Long id;
    @JsonIgnore
    @Schema(hidden = true)
    private String accountId;
    @Schema(description = "股票代码", example = "AAPL")
    private String symbol;
    @Schema(description = "买卖方向", example = "BUY")
    private OrderSide side;
    @Schema(description = "开平仓意图", example = "OPEN")
    private PositionEffect positionEffect;
    @Schema(description = "委托数量", example = "100")
    private BigDecimal quantity;
    @Schema(description = "已成交数量", example = "25")
    private BigDecimal filledQuantity;
    @Schema(description = "委托价格", example = "150.00")
    private BigDecimal price;
    @Schema(description = "订单状态", example = "FILLED")
    private OrderStatus status;
    @Schema(description = "订单来源", example = "BROKER")
    private OrderSource orderSource;
    @Schema(description = "订单类型", example = "LIMIT")
    private String orderType;
    @Schema(description = "有效期", example = "DAY")
    private String timeInForce;
    @Schema(description = "止损价格")
    private BigDecimal stopPrice;
    @JsonIgnore
    @Schema(hidden = true)
    private String brokerName;
    @JsonIgnore
    @Schema(hidden = true)
    private String externalOrderId;
    @Schema(description = "创建时间")
    private LocalDateTime createdAt;
    @Schema(description = "成交时间")
    private LocalDateTime filledAt;
    @Schema(description = "订单失败原因")
    private String failureReason;
    @Schema(description = "订单失败原因说明")
    private String failureReasonDetail;

    public OrderResponse() {}

    private OrderResponse(Builder b) {
        this.id              = b.id;
        this.accountId       = b.accountId;
        this.symbol          = b.symbol;
        this.side            = b.side;
        this.positionEffect  = b.positionEffect;
        this.quantity        = b.quantity;
        this.filledQuantity  = b.filledQuantity;
        this.price           = b.price;
        this.status          = b.status;
        this.orderSource     = b.orderSource;
        this.orderType       = b.orderType;
        this.timeInForce     = b.timeInForce;
        this.stopPrice       = b.stopPrice;
        this.brokerName      = b.brokerName;
        this.externalOrderId = b.externalOrderId;
        this.createdAt       = b.createdAt;
        this.filledAt        = b.filledAt;
        this.failureReason   = b.failureReason;
        this.failureReasonDetail = b.failureReasonDetail;
    }

    public static Builder builder() { return new Builder(); }

    public Long getId()                   { return id; }
    public String getAccountId()          { return accountId; }
    public String getSymbol()             { return symbol; }
    public OrderSide getSide()            { return side; }
    public PositionEffect getPositionEffect() { return positionEffect; }
    public BigDecimal getQuantity()       { return quantity; }
    public BigDecimal getFilledQuantity() { return filledQuantity; }
    public BigDecimal getPrice()          { return price; }
    public OrderStatus getStatus()        { return status; }
    public OrderSource getOrderSource()     { return orderSource; }
    public String getOrderType()            { return orderType; }
    public String getTimeInForce()          { return timeInForce; }
    public BigDecimal getStopPrice()        { return stopPrice; }
    public String getBrokerName()         { return brokerName; }
    public String getExternalOrderId()    { return externalOrderId; }
    public LocalDateTime getCreatedAt()   { return createdAt; }
    public LocalDateTime getFilledAt()    { return filledAt; }
    public String getFailureReason()      { return failureReason; }
    public String getFailureReasonDetail() { return failureReasonDetail; }

    public static class Builder {
        private Long id;
        private String accountId;
        private String symbol;
        private OrderSide side;
        private PositionEffect positionEffect;
        private BigDecimal quantity;
        private BigDecimal filledQuantity;
        private BigDecimal price;
        private OrderStatus status;
        private OrderSource orderSource;
        private String orderType;
        private String timeInForce;
        private BigDecimal stopPrice;
        private String brokerName;
        private String externalOrderId;
        private LocalDateTime createdAt;
        private LocalDateTime filledAt;
        private String failureReason;
        private String failureReasonDetail;

        public Builder id(Long v)                   { this.id              = v; return this; }
        public Builder accountId(String v)          { this.accountId       = v; return this; }
        public Builder symbol(String v)             { this.symbol          = v; return this; }
        public Builder side(OrderSide v)            { this.side            = v; return this; }
        public Builder positionEffect(PositionEffect v) { this.positionEffect = v; return this; }
        public Builder quantity(BigDecimal v)       { this.quantity        = v; return this; }
        public Builder filledQuantity(BigDecimal v) { this.filledQuantity  = v; return this; }
        public Builder price(BigDecimal v)          { this.price           = v; return this; }
        public Builder status(OrderStatus v)        { this.status          = v; return this; }
        public Builder orderSource(OrderSource v)     { this.orderSource     = v; return this; }
        public Builder orderType(String v)            { this.orderType       = v; return this; }
        public Builder timeInForce(String v)          { this.timeInForce     = v; return this; }
        public Builder stopPrice(BigDecimal v)        { this.stopPrice       = v; return this; }
        public Builder brokerName(String v)         { this.brokerName      = v; return this; }
        public Builder externalOrderId(String v)    { this.externalOrderId = v; return this; }
        public Builder createdAt(LocalDateTime v)   { this.createdAt       = v; return this; }
        public Builder filledAt(LocalDateTime v)    { this.filledAt        = v; return this; }
        public Builder failureReason(String v)       { this.failureReason   = v; return this; }
        public Builder failureReasonDetail(String v) { this.failureReasonDetail = v; return this; }
        public OrderResponse build()                { return new OrderResponse(this); }
    }
}
