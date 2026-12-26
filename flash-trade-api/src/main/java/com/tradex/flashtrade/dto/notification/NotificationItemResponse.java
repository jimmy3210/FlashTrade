package com.tradex.flashtrade.dto.notification;

import java.time.OffsetDateTime;

public record NotificationItemResponse(
        Long id,
        String title,
        String content,
        NotificationItemType type,
        OffsetDateTime deliveredAt,
        OffsetDateTime readAt
) {
    public boolean isRead() {
        return readAt != null;
    }
}
