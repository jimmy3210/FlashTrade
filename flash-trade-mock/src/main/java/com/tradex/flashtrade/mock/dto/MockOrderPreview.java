package com.tradex.flashtrade.mock.dto;

import java.math.BigDecimal;
import java.util.List;

public record MockOrderPreview(
        boolean valid,
        String status,
        BigDecimal estimatedOrderValue,
        String debitOrCredit,
        List<String> warnings,
        String message
) {
}
