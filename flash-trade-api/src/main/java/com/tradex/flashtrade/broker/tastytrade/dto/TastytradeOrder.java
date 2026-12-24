package com.tradex.flashtrade.broker.tastytrade.dto;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.tradex.flashtrade.broker.dto.BrokerResponseDetails;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradeOrder {
    private String id;
    private String symbol;
    private String side;
    private BigDecimal quantity;
    private BigDecimal price;
    private String status;
    @JsonProperty("received-at")
    private String receivedAt;
    @JsonProperty("order-type")
    private String orderType;
    @JsonProperty("time-in-force")
    private String timeInForce;
    @JsonProperty("price-effect")
    private String priceEffect;
    @JsonProperty("external-identifier")
    private String externalIdentifier;
    private String source;
    private List<TastytradeFill> fills = Collections.emptyList();
    private List<TastytradeOrderLeg> legs = Collections.emptyList();
    @JsonIgnore
    private BrokerResponseDetails responseDetails;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public String getSide() { return side; }
    public void setSide(String side) { this.side = side; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getReceivedAt() { return receivedAt; }
    public void setReceivedAt(String receivedAt) { this.receivedAt = receivedAt; }
    public String getOrderType() { return orderType; }
    public void setOrderType(String orderType) { this.orderType = orderType; }
    public String getTimeInForce() { return timeInForce; }
    public void setTimeInForce(String timeInForce) { this.timeInForce = timeInForce; }
    public String getPriceEffect() { return priceEffect; }
    public void setPriceEffect(String priceEffect) { this.priceEffect = priceEffect; }
    public String getExternalIdentifier() { return externalIdentifier; }
    public void setExternalIdentifier(String externalIdentifier) { this.externalIdentifier = externalIdentifier; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public List<TastytradeFill> getFills() { return fills; }
    public void setFills(List<TastytradeFill> fills) { this.fills = fills == null ? Collections.emptyList() : fills; }
    public List<TastytradeOrderLeg> getLegs() { return legs; }
    public void setLegs(List<TastytradeOrderLeg> legs) { this.legs = legs == null ? Collections.emptyList() : legs; }
    @JsonIgnore
    public BrokerResponseDetails getResponseDetails() { return responseDetails; }
    public void setResponseDetails(BrokerResponseDetails responseDetails) {
        this.responseDetails = responseDetails;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TastytradeFill {
        private String id;
        @JsonProperty("fill-id")
        private String fill_id;
        private BigDecimal quantity;
        @JsonAlias("fill-price")
        private BigDecimal price;
        @JsonAlias("filled-at")
        @JsonProperty("executed-at")
        private String filled_at;

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getFill_id() { return fill_id; }
        public void setFill_id(String fill_id) { this.fill_id = fill_id; }
        public BigDecimal getQuantity() { return quantity; }
        public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(BigDecimal price) { this.price = price; }
        public String getFilled_at() { return filled_at; }
        public void setFilled_at(String filled_at) { this.filled_at = filled_at; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TastytradeOrderLeg {
        @JsonProperty("instrument-type")
        private String instrumentType;
        private String symbol;
        private String action;
        private BigDecimal quantity;
        @JsonProperty("remaining-quantity")
        private BigDecimal remainingQuantity;
        private List<TastytradeFill> fills = Collections.emptyList();

        public String getInstrumentType() { return instrumentType; }
        public void setInstrumentType(String instrumentType) { this.instrumentType = instrumentType; }
        public String getSymbol() { return symbol; }
        public void setSymbol(String symbol) { this.symbol = symbol; }
        public String getAction() { return action; }
        public void setAction(String action) { this.action = action; }
        public BigDecimal getQuantity() { return quantity; }
        public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
        public BigDecimal getRemainingQuantity() { return remainingQuantity; }
        public void setRemainingQuantity(BigDecimal remainingQuantity) {
            this.remainingQuantity = remainingQuantity;
        }
        public List<TastytradeFill> getFills() { return fills; }
        public void setFills(List<TastytradeFill> fills) {
            this.fills = fills == null ? Collections.emptyList() : fills;
        }
    }
}
