package com.tradex.flashtrade.dto.trade;

import java.util.List;

public record CloseAllPositionsPreviewResponse(
        String clientOperationId,
        String snapshotFingerprint,
        String conflictFingerprint,
        List<CloseOrderPlan> orders,
        List<CloseOrderConflict> conflicts) {
    public CloseAllPositionsPreviewResponse {
        orders = List.copyOf(orders);
        conflicts = List.copyOf(conflicts);
    }
}
