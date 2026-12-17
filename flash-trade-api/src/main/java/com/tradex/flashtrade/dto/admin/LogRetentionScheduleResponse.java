package com.tradex.flashtrade.dto.admin;

import java.time.LocalDateTime;

public record LogRetentionScheduleResponse(
        Integer archiveRetentionDays,
        String startTime,
        String stopTime,
        String timeZone,
        LocalDateTime updatedAt) {}
