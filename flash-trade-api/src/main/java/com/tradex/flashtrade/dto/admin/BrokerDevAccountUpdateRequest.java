package com.tradex.flashtrade.dto.admin;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BrokerDevAccountUpdateRequest(
        @NotNull Boolean active,
        @Size(max = 255) String appKey,
        @Size(max = 255) String appSecret) {
}
