package com.tradex.flashtrade.dto.notification;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record BrokerIncidentNotificationSettingsRequest(
        @NotNull Boolean enabled,
        @NotNull List<@NotNull @Positive Long> companyIds
) {}
