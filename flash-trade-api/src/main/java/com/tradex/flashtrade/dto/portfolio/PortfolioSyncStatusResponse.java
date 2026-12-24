package com.tradex.flashtrade.dto.portfolio;

import java.time.LocalDateTime;

public record PortfolioSyncStatusResponse(
        String brokerName,
        SyncState orders,
        SyncState positions) {

    public record SyncState(
            String status,
            LocalDateTime lastAttemptAt,
            LocalDateTime lastSuccessAt,
            String errorCode) {
    }
}
