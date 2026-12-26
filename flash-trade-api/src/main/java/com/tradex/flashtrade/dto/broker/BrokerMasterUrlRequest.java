package com.tradex.flashtrade.dto.broker;

public record BrokerMasterUrlRequest(
        String mockBaseUrl,
        String sandboxBaseUrl,
        String productionBaseUrl) {
}
