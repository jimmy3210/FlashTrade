package com.tradex.flashtrade.dto.admin;

import java.time.LocalDateTime;

public record LogRetentionPolicyResponse(
        String logType,
        boolean configured,
        boolean enabled,
        Integer retentionDays,
        LocalDateTime updatedAt) {}
