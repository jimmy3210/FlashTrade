package com.tradex.flashtrade.dto.trade;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record CloseAllPositionsPreviewRequest(
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F]{32}$")
        String clientOperationId) {
}
