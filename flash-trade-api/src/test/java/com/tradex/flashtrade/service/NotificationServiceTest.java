package com.tradex.flashtrade.service;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.notification.NotificationCampaignResponse;
import com.tradex.flashtrade.dto.notification.NotificationCampaignRequest;
import com.tradex.flashtrade.dto.notification.NotificationScheduleType;
import com.tradex.flashtrade.dto.notification.NotificationTargetType;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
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
    void createRecurringCampaignRejectsEndBeforeSecondOccurrence() {
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        OffsetDateTime startsAt = OffsetDateTime.now(ZoneOffset.UTC).plusDays(1);
        var request = new NotificationCampaignRequest(
                "Weekly maintenance",
                "Scheduled maintenance",
                NotificationTargetType.ALL,
                null,
                NotificationScheduleType.WEEKLY,
                startsAt,
                startsAt.plusDays(2),
                "UTC");

        assertThatThrownBy(() -> service.createCampaign(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("第二次计划发送时间");

        verifyNoInteractions(jdbc);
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

    @Test
    void listCampaignsMapsUnsignedRecipientCountWithoutAssumingJdbcNumberType()
            throws Exception {
        LocalDateTime createdAt = LocalDateTime.of(2026, 12, 19, 12, 0);
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("id")).thenReturn(17L);
        when(row.getString("title")).thenReturn("Test notification");
        when(row.getString("content")).thenReturn("Test content");
        when(row.getString("target_type")).thenReturn("ALL");
        when(row.getObject("target_id")).thenReturn(null);
        when(row.getString("schedule_type")).thenReturn("ONCE");
        when(row.getTimestamp("starts_at")).thenReturn(Timestamp.valueOf(createdAt));
        when(row.getTimestamp("ends_at")).thenReturn(null);
        when(row.getString("zone_id")).thenReturn("UTC");
        when(row.getTimestamp("next_run_at")).thenReturn(null);
        when(row.getBoolean("active")).thenReturn(false);
        when(row.getTimestamp("created_at")).thenReturn(Timestamp.valueOf(createdAt));
        when(row.getTimestamp("last_dispatched_at")).thenReturn(Timestamp.valueOf(createdAt));
        when(row.getObject("last_recipient_count")).thenReturn(3L);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(contains("FROM t_notification_campaign"), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> rowMapper = invocation.getArgument(1);
                    return List.of(rowMapper.mapRow(row, 0));
                });

        NotificationCampaignResponse campaign = service.listCampaigns().get(0);

        org.assertj.core.api.Assertions.assertThat(campaign.lastRecipientCount())
                .isEqualTo(3L);
        verify(jdbc).query(contains("deleted_at IS NULL"), any(RowMapper.class));
    }

    @Test
    void updateCampaignReplacesFutureScheduleForAnActiveCampaign() {
        authenticateAsAdmin();
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(contains("FOR UPDATE"), any(RowMapper.class), eq(17L)))
                .thenReturn(List.of(17L));
        when(jdbc.update(contains("SET title = ?"), any(Object[].class))).thenReturn(1);
        var request = new NotificationCampaignRequest(
                "Updated maintenance",
                "Updated scheduled maintenance",
                NotificationTargetType.ALL,
                null,
                NotificationScheduleType.ONCE,
                OffsetDateTime.now(ZoneOffset.UTC).plusDays(1),
                null,
                "UTC");

        service.updateCampaign(17L, request);

        verify(jdbc).update(
                contains("WHERE id = ? AND active = 1 AND deleted_at IS NULL"),
                any(Object[].class));
        verify(auditLogger).logOperation(
                null,
                "admin",
                "UPDATE_NOTIFICATION",
                "NOTIFICATION",
                17L,
                null,
                null,
                null,
                "更新通知计划",
                null,
                "/api/v1/admin/notifications/17",
                "PUT",
                200,
                null);
    }

    @Test
    void companyAdminCannotUpdateCampaignToAnotherCompany() {
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        when(jdbc.query(contains("FOR UPDATE"), any(RowMapper.class), eq(17L), eq(42L)))
                .thenReturn(List.of(17L));
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(99L)))
                .thenReturn(1);
        var request = new NotificationCampaignRequest(
                "Maintenance",
                "Scheduled maintenance",
                NotificationTargetType.COMPANY,
                99L,
                NotificationScheduleType.WEEKLY,
                OffsetDateTime.now(ZoneOffset.UTC).plusDays(1),
                null,
                "UTC");

        assertThatThrownBy(() -> service.updateCampaign(17L, request))
                .isInstanceOf(AccessDeniedException.class);

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void updateOneTimeCampaignRejectsPastStartTime() {
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(contains("FOR UPDATE"), any(RowMapper.class), eq(17L)))
                .thenReturn(List.of(17L));
        var request = new NotificationCampaignRequest(
                "Maintenance",
                "Scheduled maintenance",
                NotificationTargetType.ALL,
                null,
                NotificationScheduleType.ONCE,
                OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1),
                null,
                "UTC");

        assertThatThrownBy(() -> service.updateCampaign(17L, request))
                .isInstanceOf(com.tradex.flashtrade.exception.BusinessException.class)
                .hasMessageContaining("开始时间必须晚于当前时间");

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void updateRecurringCampaignRejectsEndBeforeSecondUpcomingOccurrence() {
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(contains("FOR UPDATE"), any(RowMapper.class), eq(17L)))
                .thenReturn(List.of(17L));
        OffsetDateTime startsAt = OffsetDateTime.now(ZoneOffset.UTC).plusDays(1);
        var request = new NotificationCampaignRequest(
                "Weekly maintenance",
                "Scheduled maintenance",
                NotificationTargetType.ALL,
                null,
                NotificationScheduleType.WEEKLY,
                startsAt,
                startsAt.plusDays(2),
                "UTC");

        assertThatThrownBy(() -> service.updateCampaign(17L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("第二次计划发送时间");

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void deletingCampaignSoftDeletesItAndPreservesDeliveredNotifications() {
        authenticateAsAdmin();
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        when(jdbc.update(
                contains("deleted_at = UTC_TIMESTAMP(6)"),
                eq(17L),
                eq(42L)))
                .thenReturn(1);

        service.deleteCampaign(17L);

        verify(jdbc).update(
                contains("SET active = 0, next_run_at = NULL, deleted_at = UTC_TIMESTAMP(6)"),
                eq(17L),
                eq(42L));
        verify(jdbc, never()).update(
                contains("DELETE FROM t_user_notification"),
                any(Object[].class));
        verify(auditLogger).logOperation(
                null,
                "admin",
                "DELETE_NOTIFICATION",
                "NOTIFICATION",
                17L,
                null,
                null,
                17L,
                "删除通知计划，保留已送达通知",
                null,
                "/api/v1/admin/notifications/17",
                "DELETE",
                200,
                null);
    }

    @Test
    void oneTimeDispatchStoresRecipientCountBeforeDeactivatingCampaign() throws Exception {
        long campaignId = 17L;
        LocalDateTime scheduledFor = LocalDateTime.of(2026, 12, 20, 12, 0);
        stubDueCampaign(dueOnceCampaign(campaignId, scheduledFor));
        when(jdbc.queryForObject(
                contains("WHERE campaign_id = ? AND scheduled_for = ?"),
                eq(Integer.class),
                eq(campaignId),
                eq(scheduledFor)))
                .thenReturn(3);

        service.dispatchDueCampaigns();

        verify(jdbc).query(
                contains("active = 1 AND deleted_at IS NULL"),
                any(RowMapper.class));
        verify(jdbc).update(contains("INSERT INTO t_user_notification"), any(Object[].class));
        verify(jdbc).update(
                argThat(sql -> sql.contains("last_dispatched_at = UTC_TIMESTAMP(6)")
                        && sql.contains("last_recipient_count = ?")),
                eq(3),
                eq(campaignId));
    }

    @Test
    void oneTimeDispatchRecordsZeroRecipientsWithoutClaimingNotifications() throws Exception {
        long campaignId = 18L;
        LocalDateTime scheduledFor = LocalDateTime.of(2026, 12, 20, 12, 0);
        stubDueCampaign(dueOnceCampaign(campaignId, scheduledFor));
        when(jdbc.queryForObject(
                contains("WHERE campaign_id = ? AND scheduled_for = ?"),
                eq(Integer.class),
                eq(campaignId),
                eq(scheduledFor)))
                .thenReturn(0);

        service.dispatchDueCampaigns();

        verify(jdbc).update(
                argThat(sql -> sql.contains("last_dispatched_at = UTC_TIMESTAMP(6)")
                        && sql.contains("last_recipient_count = ?")),
                eq(0),
                eq(campaignId));
    }

    private void stubDueCampaign(ResultSet campaignRow) throws Exception {
        when(jdbc.query(contains("FOR UPDATE SKIP LOCKED"), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> rowMapper = invocation.getArgument(1);
                    return List.of(rowMapper.mapRow(campaignRow, 0));
                });
    }

    private void authenticateAsAdmin() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin", "test", List.of()));
    }

    private ResultSet dueOnceCampaign(long id, LocalDateTime scheduledFor) throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("id")).thenReturn(id);
        when(row.getString("title")).thenReturn("Test notification");
        when(row.getString("content")).thenReturn("Test content");
        when(row.getString("target_type")).thenReturn("ALL");
        when(row.getObject("target_id")).thenReturn(null);
        when(row.getString("schedule_type")).thenReturn("ONCE");
        when(row.getTimestamp("starts_at"))
                .thenReturn(Timestamp.valueOf(scheduledFor.minusMinutes(1)));
        when(row.getTimestamp("ends_at")).thenReturn(null);
        when(row.getString("zone_id")).thenReturn(ZoneOffset.UTC.getId());
        when(row.getTimestamp("next_run_at")).thenReturn(Timestamp.valueOf(scheduledFor));
        return row;
    }
}
