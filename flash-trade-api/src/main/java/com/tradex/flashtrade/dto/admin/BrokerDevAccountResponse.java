package com.tradex.flashtrade.dto.admin;

import java.time.LocalDateTime;

public record BrokerDevAccountResponse(
        Long id,
        Long brokerId,
        String brokerCode,
        String brokerName,
        boolean active,
        boolean appKeyConfigured,
        boolean appSecretConfigured,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
