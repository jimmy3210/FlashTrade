package com.tradex.flashtrade.dto.admin;

import jakarta.validation.constraints.NotNull;

public record CompanyDataRetentionUpdateRequest(@NotNull Integer retentionDays) {}
