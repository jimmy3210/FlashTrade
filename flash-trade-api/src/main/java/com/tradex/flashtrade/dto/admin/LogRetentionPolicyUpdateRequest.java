package com.tradex.flashtrade.dto.admin;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record LogRetentionPolicyUpdateRequest(
        @NotNull @Positive Integer retentionDays,
        @NotNull Boolean enabled) {}
