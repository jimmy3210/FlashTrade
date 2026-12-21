package com.tradex.flashtrade.dto.notification;

import java.time.OffsetDateTime;

public record NotificationCampaignResponse(
        Long id,
        String title,
        String content,
        NotificationTargetType targetType,
        Long targetId,
        NotificationScheduleType scheduleType,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        String zoneId,
        OffsetDateTime nextRunAt,
        boolean active,
        OffsetDateTime createdAt,
        OffsetDateTime lastDispatchedAt,
        Long lastRecipientCount
) {}
