package com.tradex.flashtrade.broker.dto;

import java.math.BigDecimal;

import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 下单请求 DTO */
public class OrderRequest {

    @NotBlank(message = "股票代码不能为空")
    private String    symbol;

    @NotNull(message = "买卖方向不能为空")
    private OrderSide side;           // BUY / SELL

    @Schema(description = "可选开平仓意图；普通下单省略时由后端依据券商当前持仓推断。改单必须保持原订单意图。",
            example = "OPEN")
    private PositionEffect positionEffect;

    @NotNull(message = "委托类型不能为空")
    private OrderType orderType;      // MARKET / LIMIT

    @Min(value = 1, message = "委托数量至少为 1")
    private int       quantity;

    @DecimalMin(value = "0.01", message = "限价必须 > 0")
    private BigDecimal limitPrice;    // LIMIT 单时必填

    @DecimalMin(value = "0.00", message = "止损价必须 >= 0")
    private BigDecimal stopPrice;     // STOP / STOP_LIMIT 单时可选

    @DecimalMin(value = "0.01", message = "名义金额必须 > 0")
    private BigDecimal notional;      // BUY MARKET 单时可选，按金额下单

    private String timeInForce = "DAY";   // DAY / GTC / IOC / FOK

    @Size(max = 100, message = "幂等 ID 长度不能超过 100")
    private String clientOrderId;  // 幂等 ID（客户端生成，防重复下单）

    public OrderRequest() {}

    public String     getSymbol()        { return symbol; }
    public OrderSide  getSide()          { return side; }
    public PositionEffect getPositionEffect() { return positionEffect; }
    public OrderType  getOrderType()     { return orderType; }
    public int        getQuantity()      { return quantity; }
    public BigDecimal getLimitPrice()    { return limitPrice; }
    public BigDecimal getStopPrice()     { return stopPrice; }
    public BigDecimal getNotional()      { return notional; }
    public String     getTimeInForce()   { return timeInForce; }
    public String     getClientOrderId() { return clientOrderId; }

    public void setSymbol(String v)        { this.symbol = v; }
    public void setSide(OrderSide v)       { this.side = v; }
    public void setPositionEffect(PositionEffect v) { this.positionEffect = v; }
    public void setOrderType(OrderType v)  { this.orderType = v; }
    public void setQuantity(int v)         { this.quantity = v; }
    public void setLimitPrice(BigDecimal v){ this.limitPrice = v; }
    public void setStopPrice(BigDecimal v) { this.stopPrice = v; }
    public void setNotional(BigDecimal v)  { this.notional = v; }
    public void setTimeInForce(String v)   { this.timeInForce = v; }
    public void setClientOrderId(String v) { this.clientOrderId = v; }

    public enum OrderType { MARKET, LIMIT }
}
