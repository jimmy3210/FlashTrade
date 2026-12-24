package com.tradex.flashtrade.dto.notification;

import java.util.List;

public record NotificationInboxResponse(
        List<NotificationItemResponse> items,
        long unreadCount
) {}
