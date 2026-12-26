package com.tradex.flashtrade.dto.portfolio;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonIgnore;

public record PortfolioSyncStatusResponse(
        @JsonIgnore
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
