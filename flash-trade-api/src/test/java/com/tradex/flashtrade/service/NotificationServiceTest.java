package com.tradex.flashtrade.service;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.notification.NotificationCampaignRequest;
import com.tradex.flashtrade.dto.notification.NotificationScheduleType;
import com.tradex.flashtrade.dto.notification.NotificationTargetType;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;

import java.time.OffsetDateTime;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TenantScopeService tenantScopeService = mock(TenantScopeService.class);
    private final AuditLogger auditLogger = mock(AuditLogger.class);
    private final NotificationService service =
            new NotificationService(jdbc, tenantScopeService, auditLogger);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void companyAdminCannotCreateBroadcastCampaign() {
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        var request = new NotificationCampaignRequest(
                "Maintenance",
                "Scheduled maintenance",
                NotificationTargetType.ALL,
                null,
                NotificationScheduleType.ONCE,
                OffsetDateTime.parse("2026-07-01T10:00:00Z"),
                null,
                "UTC");

        assertThatThrownBy(() -> service.createCampaign(request))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(jdbc);
    }

    @Test
    void companyAdminCannotTargetAnotherCompany() {
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(99L))).thenReturn(1);
        var request = new NotificationCampaignRequest(
                "Maintenance",
                "Scheduled maintenance",
                NotificationTargetType.COMPANY,
                99L,
                NotificationScheduleType.ONCE,
                OffsetDateTime.parse("2026-07-01T10:00:00Z"),
                null,
                "UTC");

        assertThatThrownBy(() -> service.createCampaign(request))
                .isInstanceOf(AccessDeniedException.class);

        verify(jdbc, never()).update(any(PreparedStatementCreator.class), any(KeyHolder.class));
    }

    @Test
    void markReadAlwaysScopesTheNotificationToItsOwner() {
        when(jdbc.update(
                contains("WHERE id = ? AND user_id = ?"),
                eq(100L),
                eq(200L)))
                .thenReturn(1);

        service.markRead(200L, 100L);

        verify(jdbc).update(
                contains("WHERE id = ? AND user_id = ?"),
                eq(100L),
                eq(200L));
    }

    @Test
    void expiredNotificationsArePurgedAfterTheInboxRetentionWindow() {
        service.purgeExpiredNotifications();

        verify(jdbc).update(contains("WHERE delivered_at < UTC_TIMESTAMP(6) - INTERVAL 7 DAY"));
    }
}
