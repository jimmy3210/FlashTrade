package com.tradex.flashtrade.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record AdminCloseAllPositionsPreviewRequest(
        @NotNull @Positive Long userId,
        @NotBlank @Pattern(regexp = "^[0-9a-fA-F]{32}$") String clientOperationId) {
}
