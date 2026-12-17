package com.tradex.flashtrade.broker.tastytrade.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradePosition {
    private String symbol;
    private BigDecimal quantity;
    @JsonProperty("quantity-direction")
    private String quantityDirection;
    @JsonProperty("average-open-price")
    private BigDecimal averageOpenPrice;
    private BigDecimal mark;
    @JsonProperty("mark-price")
    private BigDecimal markPrice;
    private BigDecimal multiplier;

    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public String getQuantityDirection() { return quantityDirection; }
    public void setQuantityDirection(String quantityDirection) { this.quantityDirection = quantityDirection; }
    public BigDecimal getAverageOpenPrice() { return averageOpenPrice; }
    public void setAverageOpenPrice(BigDecimal averageOpenPrice) { this.averageOpenPrice = averageOpenPrice; }
    public BigDecimal getMark() { return mark; }
    public void setMark(BigDecimal mark) { this.mark = mark; }
    public BigDecimal getMarkPrice() { return markPrice; }
    public void setMarkPrice(BigDecimal markPrice) { this.markPrice = markPrice; }
    public BigDecimal getMultiplier() { return multiplier; }
    public void setMultiplier(BigDecimal multiplier) { this.multiplier = multiplier; }
}
