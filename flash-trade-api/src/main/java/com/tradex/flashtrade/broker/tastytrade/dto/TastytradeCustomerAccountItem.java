package com.tradex.flashtrade.broker.tastytrade.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradeCustomerAccountItem {
    private TastytradeCustomerAccount account;
    @JsonProperty("authority-level")
    private String authorityLevel;

    public TastytradeCustomerAccount getAccount() { return account; }
    public void setAccount(TastytradeCustomerAccount account) { this.account = account; }
    public String getAuthorityLevel() { return authorityLevel; }
    public void setAuthorityLevel(String authorityLevel) { this.authorityLevel = authorityLevel; }
}
