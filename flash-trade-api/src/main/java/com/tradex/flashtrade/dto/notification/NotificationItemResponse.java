package com.tradex.flashtrade.dto.notification;

import java.time.OffsetDateTime;

public record NotificationItemResponse(
        Long id,
        String title,
        String content,
        OffsetDateTime deliveredAt,
        OffsetDateTime readAt
) {
    public boolean isRead() {
        return readAt != null;
    }
}
