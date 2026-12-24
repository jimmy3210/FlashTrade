package com.tradex.flashtrade.broker.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public class ComplexOrderRequest {
    @NotBlank
    private String type;
    @Valid
    @NotNull
    private ComplexOrderLeg triggerOrder;
    @Valid
    @NotEmpty
    private List<ComplexOrderLeg> orders = new ArrayList<>();

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public ComplexOrderLeg getTriggerOrder() { return triggerOrder; }
    public void setTriggerOrder(ComplexOrderLeg triggerOrder) { this.triggerOrder = triggerOrder; }
    public List<ComplexOrderLeg> getOrders() { return orders; }
    public void setOrders(List<ComplexOrderLeg> orders) { this.orders = orders; }

    public static class ComplexOrderLeg {
        private String orderType = "Limit";
        private BigDecimal price;
        private String priceEffect;
        private String timeInForce = "Day";
        @Valid
        @NotEmpty
        private List<ComplexLeg> legs = new ArrayList<>();

        public String getOrderType() { return orderType; }
        public void setOrderType(String orderType) { this.orderType = orderType; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(BigDecimal price) { this.price = price; }
        public String getPriceEffect() { return priceEffect; }
        public void setPriceEffect(String priceEffect) { this.priceEffect = priceEffect; }
        public String getTimeInForce() { return timeInForce; }
        public void setTimeInForce(String timeInForce) { this.timeInForce = timeInForce; }
        public List<ComplexLeg> getLegs() { return legs; }
        public void setLegs(List<ComplexLeg> legs) { this.legs = legs; }
    }

    public static class ComplexLeg {
        @NotBlank
        private String instrumentType = "Equity";
        @NotBlank
        private String symbol;
        @NotBlank
        private String action;
        @NotNull
        private Integer quantity;

        public String getInstrumentType() { return instrumentType; }
        public void setInstrumentType(String instrumentType) { this.instrumentType = instrumentType; }
        public String getSymbol() { return symbol; }
        public void setSymbol(String symbol) { this.symbol = symbol; }
        public String getAction() { return action; }
        public void setAction(String action) { this.action = action; }
        public Integer getQuantity() { return quantity; }
        public void setQuantity(Integer quantity) { this.quantity = quantity; }
    }
}
