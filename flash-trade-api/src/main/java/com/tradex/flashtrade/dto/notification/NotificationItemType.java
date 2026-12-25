package com.tradex.flashtrade.dto.notification;

public enum NotificationItemType {
    CAMPAIGN,
    BROKER_API_UNAVAILABLE,
    BROKER_API_RECOVERED;

    public static NotificationItemType fromCampaignTarget(String targetType) {
        return switch (targetType) {
            case "BROKER_API_UNAVAILABLE" -> BROKER_API_UNAVAILABLE;
            case "BROKER_API_RECOVERED" -> BROKER_API_RECOVERED;
            default -> CAMPAIGN;
        };
    }
}
