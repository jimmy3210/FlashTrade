package com.tradex.flashtrade.dto.admin;

public record BrokerOptionResponse(
        Long id,
        String brokerCode,
        String brokerName,
        boolean active) {
}
