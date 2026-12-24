package com.tradex.flashtrade.mock.dto;

import java.time.LocalDateTime;

public record MockOrderResponse(
        String id,
        String symbol,
        String side,
        String orderType,
        int quantity,
        int filledQuantity,
        Double limitPrice,
        Double averageFillPrice,
        String status,
        String positionEffect,
        String timeInForce,
        Double stopPrice,
        LocalDateTime createdAt,
        LocalDateTime filledAt,
        String clientOrderId
) {
    public MockOrderResponse(
            String id, String symbol, String side, String orderType,
            int quantity, Double limitPrice, String status) {
        this(id, symbol, side, orderType, quantity, 0, limitPrice, null, status,
                null, null, null, null, null, null);
    }
}
