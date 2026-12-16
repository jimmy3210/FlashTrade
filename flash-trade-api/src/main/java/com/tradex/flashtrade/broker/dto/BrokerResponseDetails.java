package com.tradex.flashtrade.broker.dto;

import java.util.List;

public record BrokerResponseDetails(
        Integer httpStatus,
        String providerCode,
        String providerMessage,
        List<String> errors,
        List<String> warnings,
        String requestId,
        String supportIdentifier) {

    public BrokerResponseDetails {
        errors = errors == null ? List.of() : List.copyOf(errors);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}
