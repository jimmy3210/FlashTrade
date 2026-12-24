package com.tradex.flashtrade.broker.tastytrade.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradeQuoteToken {
    private String token;
    @JsonProperty("dxlink-url")
    private String dxlinkUrl;

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
    public String getDxlinkUrl() { return dxlinkUrl; }
    public void setDxlinkUrl(String dxlinkUrl) { this.dxlinkUrl = dxlinkUrl; }
}
