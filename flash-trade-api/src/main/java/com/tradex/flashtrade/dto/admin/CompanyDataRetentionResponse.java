package com.tradex.flashtrade.dto.admin;

import java.time.LocalDateTime;

public record CompanyDataRetentionResponse(
        Long companyId,
        Integer retentionDays,
        LocalDateTime updatedAt) {}
