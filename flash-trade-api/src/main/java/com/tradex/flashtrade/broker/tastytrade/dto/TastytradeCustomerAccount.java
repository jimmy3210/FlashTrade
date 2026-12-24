package com.tradex.flashtrade.broker.tastytrade.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TastytradeCustomerAccount {
    @JsonProperty("account-number")
    private String accountNumber;
    private String nickname;
    @JsonProperty("margin-or-cash")
    private String marginOrCash;

    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getMarginOrCash() { return marginOrCash; }
    public void setMarginOrCash(String marginOrCash) { this.marginOrCash = marginOrCash; }
}
