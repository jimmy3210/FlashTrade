package com.tradex.flashtrade.mock.dto;

import java.time.LocalDateTime;

public record MockOrderResponse(
        String id,
        String symbol,
        String side,
        String orderType,
        int quantity,
        Double limitPrice,
        String status,
        String positionEffect,
        String timeInForce,
        Double stopPrice,
        LocalDateTime createdAt,
        LocalDateTime filledAt
) {
    public MockOrderResponse(
            String id, String symbol, String side, String orderType,
            int quantity, Double limitPrice, String status) {
        this(id, symbol, side, orderType, quantity, limitPrice, status,
                null, null, null, null, null);
    }
}
