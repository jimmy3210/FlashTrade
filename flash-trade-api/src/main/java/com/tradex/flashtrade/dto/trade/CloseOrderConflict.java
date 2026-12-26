package com.tradex.flashtrade.dto.trade;

import java.math.BigDecimal;

public record CloseOrderConflict(
        String symbol,
        String side,
        BigDecimal quantity,
        String status,
        boolean cancellable) {
}
