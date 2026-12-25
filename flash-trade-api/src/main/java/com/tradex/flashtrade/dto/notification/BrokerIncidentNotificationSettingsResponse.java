package com.tradex.flashtrade.dto.notification;

import java.util.List;

public record BrokerIncidentNotificationSettingsResponse(
        boolean enabled,
        List<Long> companyIds
) {}
