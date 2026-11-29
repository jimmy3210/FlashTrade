package com.tradex.flashtrade.dto.trade;

import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;

public record CloseOrderPlan(
        String symbol,
        OrderSide side,
        PositionEffect positionEffect,
        int quantity,
        OrderRequest.OrderType orderType,
        String timeInForce) {
}
