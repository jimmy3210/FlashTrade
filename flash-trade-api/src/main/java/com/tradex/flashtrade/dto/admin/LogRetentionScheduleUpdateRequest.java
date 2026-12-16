package com.tradex.flashtrade.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record LogRetentionScheduleUpdateRequest(
        @NotNull @Positive Integer archiveRetentionDays,
        @NotBlank @Pattern(regexp = "^(?:[01]\\d|2[0-3]):[0-5]\\d$")
        String startTime,
        @NotBlank @Pattern(regexp = "^(?:[01]\\d|2[0-3]):[0-5]\\d$")
        String stopTime) {}
