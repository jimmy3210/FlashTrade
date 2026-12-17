package com.tradex.flashtrade.dto.trade;

import java.util.List;

public record CloseAllPositionsExecutionResponse(
        String clientOperationId,
        boolean allAccepted,
        List<CloseOrderExecutionResult> results) {
    public CloseAllPositionsExecutionResponse {
        results = List.copyOf(results);
    }
}
