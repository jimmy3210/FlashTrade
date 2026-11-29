package com.tradex.flashtrade.dto.trade;

import java.util.List;

public record CloseAllPositionsPreviewResponse(
        String clientOperationId,
        String snapshotFingerprint,
        List<CloseOrderPlan> orders) {
    public CloseAllPositionsPreviewResponse {
        orders = List.copyOf(orders);
    }
}
