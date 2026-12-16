package com.tradex.flashtrade.dto.notification;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

public record NotificationCampaignRequest(
        @Size(max = 100, message = "通知标题最多 100 个字符")
        String title,

        @NotBlank(message = "通知内容不可为空")
        @Size(max = 4000, message = "通知内容最多 4000 个字符")
        String content,

        @NotNull
        NotificationTargetType targetType,

        Long targetId,

        @NotNull
        NotificationScheduleType scheduleType,

        @NotNull
        OffsetDateTime startsAt,

        OffsetDateTime endsAt,

        @NotBlank
        @Size(max = 64)
        String zoneId
) {}
