package com.tradex.flashtrade.dto.trade;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record CloseAllConflictCancellationRequest(
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F]{32}$")
        String clientOperationId,
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F]{64}$")
        String snapshotFingerprint,
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F]{64}$")
        String conflictFingerprint) {
}
