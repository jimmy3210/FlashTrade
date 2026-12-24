package com.tradex.flashtrade.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BrokerDevAccountCreateRequest(
        @NotNull Long brokerId,
        @NotBlank @Size(max = 255) String appKey,
        @NotBlank @Size(max = 255) String appSecret) {
}
