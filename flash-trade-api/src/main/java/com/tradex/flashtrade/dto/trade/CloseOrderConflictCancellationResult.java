package com.tradex.flashtrade.dto.trade;

import java.math.BigDecimal;

public record CloseOrderConflictCancellationResult(
        String symbol,
        String side,
        BigDecimal quantity,
        String status) {
}
