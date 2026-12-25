package com.tradex.flashtrade.dto.trade;

import java.util.List;

public record CloseAllConflictCancellationResponse(
        String clientOperationId,
        boolean allTerminal,
        List<CloseOrderConflictCancellationResult> results) {
    public CloseAllConflictCancellationResponse {
        results = List.copyOf(results);
    }
}
