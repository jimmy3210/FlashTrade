package com.tradex.flashtrade.mock.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record MockOrderRequest(
        @NotBlank String symbol,
        @NotBlank @Pattern(regexp = "BUY|SELL", message = "must be BUY or SELL") String side,
        @NotBlank @Pattern(regexp = "MARKET|LIMIT", message = "must be MARKET or LIMIT") String orderType,
        @Min(value = 1, message = "must be at least 1") int quantity,
        @DecimalMin(value = "0.01", message = "must be at least 0.01") Double limitPrice,
        String positionEffect,
        String timeInForce,
        @DecimalMin(value = "0.00", message = "must be at least 0.00") Double stopPrice,
        @Size(max = 100, message = "must not exceed 100 characters") String clientOrderId,
        @DecimalMin(value = "0.01", message = "must be at least 0.01") Double marketExecutionPrice
) {
    public MockOrderRequest(String symbol, String side, String orderType, int quantity, Double limitPrice) {
        this(symbol, side, orderType, quantity, limitPrice, null, null, null, null, null);
    }

    public MockOrderRequest(
            String symbol, String side, String orderType, int quantity, Double limitPrice,
            String positionEffect, String timeInForce, Double stopPrice) {
        this(symbol, side, orderType, quantity, limitPrice,
                positionEffect, timeInForce, stopPrice, null, null);
    }
}
