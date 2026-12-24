package com.tradex.flashtrade.dto.trade;

import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;

public record CloseOrderExecutionResult(
        String symbol,
        OrderSide side,
        PositionEffect positionEffect,
        int quantity,
        String status,
        String externalOrderId,
        String message) {
}
