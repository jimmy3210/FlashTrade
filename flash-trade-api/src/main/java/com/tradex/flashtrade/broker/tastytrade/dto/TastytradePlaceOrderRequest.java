package com.tradex.flashtrade.broker.tastytrade.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class TastytradePlaceOrderRequest {
    @JsonProperty("time-in-force")
    private String time_in_force = "Day";
    @JsonProperty("order-type")
    private String order_type;
    private String price;
    @JsonProperty("price-effect")
    private String price_effect;
    // NOTE: Requests use external-identifier; ext-client-order-id is response-only.
    @JsonProperty("external-identifier")
    private String external_identifier;
    private String source = "FlashTrade";
    private List<TastytradeOrderLeg> legs = new ArrayList<>();

    public String getTime_in_force() { return time_in_force; }
    public void setTime_in_force(String value) { this.time_in_force = value; }
    public String getOrder_type() { return order_type; }
    public void setOrder_type(String value) { this.order_type = value; }
    public String getPrice() { return price; }
    public void setPrice(BigDecimal value) {
        this.price = value == null ? null : value.toPlainString();
    }
    public String getPrice_effect() { return price_effect; }
    public void setPrice_effect(String value) { this.price_effect = value; }
    public String getExternal_identifier() { return external_identifier; }
    public void setExternal_identifier(String value) { this.external_identifier = value; }
    public String getSource() { return source; }
    public void setSource(String value) { this.source = value; }
    public List<TastytradeOrderLeg> getLegs() { return legs; }
    public void setLegs(List<TastytradeOrderLeg> legs) { this.legs = legs; }

    public static class TastytradeOrderLeg {
        @JsonProperty("instrument-type")
        private String instrument_type = "Equity";
        private String symbol;
        private String quantity;
        private String action;

        public String getInstrument_type() { return instrument_type; }
        public void setInstrument_type(String value) { this.instrument_type = value; }
        public String getSymbol() { return symbol; }
        public void setSymbol(String value) { this.symbol = value; }
        public String getQuantity() { return quantity; }
        public void setQuantity(int value) { this.quantity = Integer.toString(value); }
        public String getAction() { return action; }
        public void setAction(String value) { this.action = value; }
    }
}
