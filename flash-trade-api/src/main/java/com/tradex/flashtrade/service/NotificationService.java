package com.tradex.flashtrade.service;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.notification.BrokerIncidentNotificationSettingsRequest;
import com.tradex.flashtrade.dto.notification.BrokerIncidentNotificationSettingsResponse;
import com.tradex.flashtrade.dto.notification.NotificationCampaignRequest;
import com.tradex.flashtrade.dto.notification.NotificationCampaignResponse;
import com.tradex.flashtrade.dto.notification.NotificationInboxResponse;
import com.tradex.flashtrade.dto.notification.NotificationItemResponse;
import com.tradex.flashtrade.dto.notification.NotificationItemType;
import com.tradex.flashtrade.dto.notification.NotificationScheduleType;
import com.tradex.flashtrade.dto.notification.NotificationTargetType;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.security.TenantScopeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.Set;

@Service
public class NotificationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationService.class);
    private static final int MAX_INBOX_SIZE = 100;
    private static final String BROKER_API_UNAVAILABLE_TITLE = "服务暂时不可用";
    private static final String BROKER_API_UNAVAILABLE_CONTENT =
            "部分账户服务暂时不可用。如交易操作结果未确认，请先核对订单状态，勿重复提交。服务恢复后会再通知。";
    private static final String BROKER_API_RECOVERED_TITLE = "服务已恢复";
    private static final String BROKER_API_RECOVERED_CONTENT =
            "相关服务已恢复。若此前有交易操作结果未确认，请先核对订单状态，再继续操作。";
    private static final String SYSTEM_CAMPAIGN_TARGETS =
            "'BROKER_API_UNAVAILABLE', 'BROKER_API_RECOVERED'";
    private static final String INCIDENT_RECIPIENT_SCOPE =
            """
            FROM t_user_broker_account_binding binding
            JOIN users u ON u.id = binding.user_id
            JOIN t_broker_account ba ON ba.id = binding.broker_account_id
            JOIN t_broker b ON b.id = ba.broker_id
            JOIN t_company target_company
              ON target_company.id = ba.company_id AND target_company.is_active = 1
            JOIN t_broker_api_incident_notification_company target_company_scope
              ON target_company_scope.company_id = ba.company_id
            WHERE u.enabled = 1 AND u.role = 'ROLE_TRADER'
              AND ba.status = 'ACTIVE' AND ba.company_id = u.company_id
              AND (UPPER(b.broker_code) = ? OR UPPER(b.broker_name) = ?)
              AND UPPER(ba.api_environment) = ?
            """;
    private static final String CAMPAIGN_COLUMNS =
            "id, title, content, target_type, target_id, schedule_type, starts_at, ends_at, " +
            "zone_id, next_run_at, active, created_at, last_dispatched_at, last_recipient_count";

    private final JdbcTemplate jdbc;
    private final TenantScopeService tenantScopeService;
    private final AuditLogger auditLogger;

    public NotificationService(
            JdbcTemplate jdbc,
            TenantScopeService tenantScopeService,
            AuditLogger auditLogger) {
        this.jdbc = jdbc;
        this.tenantScopeService = tenantScopeService;
        this.auditLogger = auditLogger;
    }

    @Transactional(readOnly = true)
    public BrokerIncidentNotificationSettingsResponse getBrokerIncidentNotificationSettings() {
        return readBrokerIncidentNotificationSettings(false);
    }

    @Transactional
    public BrokerIncidentNotificationSettingsResponse updateBrokerIncidentNotificationSettings(
            BrokerIncidentNotificationSettingsRequest request) {
        if (request == null || request.enabled() == null || request.companyIds() == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "自动故障通知设置无效");
        }
        if (tenantScopeService.currentCompanyScope().isPresent()) {
            throw new AccessDeniedException("Only super administrators can update global notification settings");
        }

        List<Long> companyIds = validateIncidentNotificationCompanies(
                request.enabled(),
                request.companyIds());
        jdbc.update("""
                INSERT IGNORE INTO t_broker_api_incident_notification_settings
                    (id, enabled, updated_by)
                VALUES (1, 0, 'SYSTEM')
                """);
        BrokerIncidentNotificationSettingsResponse before =
                readBrokerIncidentNotificationSettings(true);
        jdbc.update(
                """
                UPDATE t_broker_api_incident_notification_settings
                SET enabled = ?, updated_by = ?, updated_at = UTC_TIMESTAMP(6)
                WHERE id = 1
                """,
                request.enabled(),
                currentUsername());
        jdbc.update("DELETE FROM t_broker_api_incident_notification_company");
        for (Long companyId : companyIds) {
            jdbc.update(
                    "INSERT INTO t_broker_api_incident_notification_company (company_id) VALUES (?)",
                    companyId);
        }

        BrokerIncidentNotificationSettingsResponse updated =
                new BrokerIncidentNotificationSettingsResponse(request.enabled(), companyIds);
        auditLogger.logOperation(
                null,
                currentUsername(),
                "UPDATE_BROKER_INCIDENT_NOTIFICATION_SETTINGS",
                "NOTIFICATION_SETTINGS",
                1L,
                "自动故障通知设置",
                before,
                updated,
                "更新自动故障通知设置",
                null,
                "/api/v1/admin/notifications/broker-incident-settings",
                "PUT",
                200,
                null);
        return updated;
    }

    @Transactional
    public NotificationCampaignResponse createCampaign(NotificationCampaignRequest request) {
        OptionalLong companyScope = tenantScopeService.currentCompanyScope();
        ZoneId zone = parseZone(request.zoneId());
        LocalDateTime startsAt = utc(request.startsAt());
        LocalDateTime endsAt = request.endsAt() == null ? null : utc(request.endsAt());
        if (endsAt != null && endsAt.isBefore(startsAt)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "结束时间不能早于开始时间");
        }
        if (request.scheduleType() == NotificationScheduleType.ONCE && endsAt != null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "一次性通知不能设置重复结束时间");
        }
        if (request.scheduleType() != NotificationScheduleType.ONCE && endsAt != null) {
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            LocalDateTime firstOccurrenceAt = startsAt.isAfter(now) ? startsAt : now;
            validateRepeatingEndTime(
                    request.scheduleType(),
                    startsAt,
                    zone.getId(),
                    endsAt,
                    firstOccurrenceAt);
        }

        Long targetId = validateTarget(request.targetType(), request.targetId(), companyScope);
        Long scopeCompanyId = resolveScopeCompany(request.targetType(), targetId, companyScope);
        String title = normalizeTitle(request.title(), request.content());
        String content = request.content().trim();

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    """
                    INSERT INTO t_notification_campaign
                        (title, content, target_type, target_id, scope_company_id, schedule_type,
                         starts_at, ends_at, zone_id, next_run_at, active, created_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?)
                    """,
                    Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, title);
            statement.setString(2, content);
            statement.setString(3, request.targetType().name());
            statement.setObject(4, targetId);
            statement.setObject(5, scopeCompanyId);
            statement.setString(6, request.scheduleType().name());
            statement.setObject(7, startsAt);
            statement.setObject(8, endsAt);
            statement.setString(9, zone.getId());
            statement.setObject(10, startsAt);
            statement.setString(11, currentUsername());
            return statement;
        }, keyHolder);

        Number generatedId = keyHolder.getKey();
        if (generatedId == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "创建通知失败");
        }
        NotificationCampaignResponse created = getCampaign(generatedId.longValue(), companyScope);
        auditLogger.logOperation(
                null,
                currentUsername(),
                "CREATE_NOTIFICATION",
                "NOTIFICATION",
                generatedId.longValue(),
                "通知计划",
                null,
                targetId,
                "创建通知活动",
                null,
                "/api/v1/admin/notifications",
                "POST",
                201,
                null);
        return created;
    }

    @Transactional
    public void updateCampaign(Long campaignId, NotificationCampaignRequest request) {
        OptionalLong companyScope = tenantScopeService.currentCompanyScope();
        lockEditableCampaign(campaignId, companyScope);

        ZoneId zone = parseZone(request.zoneId());
        LocalDateTime startsAt = utc(request.startsAt());
        LocalDateTime endsAt = request.endsAt() == null ? null : utc(request.endsAt());
        if (endsAt != null && endsAt.isBefore(startsAt)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "结束时间不能早于开始时间");
        }
        if (request.scheduleType() == NotificationScheduleType.ONCE && endsAt != null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "一次性通知不能设置重复结束时间");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime nextRunAt;
        if (request.scheduleType() == NotificationScheduleType.ONCE) {
            if (!startsAt.isAfter(now)) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "一次性通知的开始时间必须晚于当前时间");
            }
            nextRunAt = startsAt;
        } else {
            CampaignJob updatedSchedule = new CampaignJob(
                    campaignId,
                    request.title(),
                    request.content(),
                    request.targetType(),
                    request.targetId(),
                    request.scheduleType(),
                    startsAt,
                    endsAt,
                    zone.getId(),
                    startsAt);
            nextRunAt = nextOccurrenceAfter(updatedSchedule, now);
            if (endsAt != null) {
                validateRepeatingEndTime(
                        request.scheduleType(),
                        startsAt,
                        zone.getId(),
                        endsAt,
                        nextRunAt);
            }
        }

        Long targetId = validateTarget(request.targetType(), request.targetId(), companyScope);
        String title = normalizeTitle(request.title(), request.content());
        String content = request.content().trim();
        String sql = """
                UPDATE t_notification_campaign
                SET title = ?, content = ?, target_type = ?, target_id = ?, schedule_type = ?,
                    starts_at = ?, ends_at = ?, zone_id = ?, next_run_at = ?,
                    updated_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND active = 1 AND deleted_at IS NULL
                """ + (companyScope.isPresent() ? " AND scope_company_id = ?" : "");
        int updated = companyScope.isPresent()
                ? jdbc.update(
                        sql,
                        title,
                        content,
                        request.targetType().name(),
                        targetId,
                        request.scheduleType().name(),
                        startsAt,
                        endsAt,
                        zone.getId(),
                        nextRunAt,
                        campaignId,
                        companyScope.getAsLong())
                : jdbc.update(
                        sql,
                        title,
                        content,
                        request.targetType().name(),
                        targetId,
                        request.scheduleType().name(),
                        startsAt,
                        endsAt,
                        zone.getId(),
                        nextRunAt,
                        campaignId);
        if (updated != 1) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "通知计划不存在或已停用");
        }
        auditLogger.logOperation(
                null,
                currentUsername(),
                "UPDATE_NOTIFICATION",
                "NOTIFICATION",
                campaignId,
                null,
                null,
                targetId,
                "更新通知计划",
                null,
                "/api/v1/admin/notifications/" + campaignId,
                "PUT",
                200,
                null);
    }

    @Transactional(readOnly = true)
    public List<NotificationCampaignResponse> listCampaigns() {
        OptionalLong scope = tenantScopeService.currentCompanyScope();
        String sql = "SELECT " + CAMPAIGN_COLUMNS + " FROM t_notification_campaign " +
                "WHERE deleted_at IS NULL AND target_type NOT IN (" + SYSTEM_CAMPAIGN_TARGETS + ") " +
                (scope.isPresent() ? "AND scope_company_id = ? " : "") +
                "ORDER BY created_at DESC, id DESC";
        if (scope.isPresent()) {
            return jdbc.query(sql, (rs, row) -> mapCampaign(rs), scope.getAsLong());
        }
        return jdbc.query(sql, (rs, row) -> mapCampaign(rs));
    }

    @Transactional
    public void deactivateCampaign(Long campaignId) {
        OptionalLong scope = tenantScopeService.currentCompanyScope();
        String sql = "UPDATE t_notification_campaign SET active = 0, next_run_at = NULL, " +
                "updated_at = UTC_TIMESTAMP(6) WHERE id = ? AND active = 1 AND deleted_at IS NULL " +
                "AND target_type NOT IN (" + SYSTEM_CAMPAIGN_TARGETS + ")" +
                (scope.isPresent() ? " AND scope_company_id = ?" : "");
        int updated = scope.isPresent()
                ? jdbc.update(sql, campaignId, scope.getAsLong())
                : jdbc.update(sql, campaignId);
        if (updated != 1) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "通知活动不存在或已停用");
        }
        auditLogger.logOperation(
                null,
                currentUsername(),
                "DEACTIVATE_NOTIFICATION",
                "NOTIFICATION",
                campaignId,
                null,
                null,
                campaignId,
                "停用通知活动",
                null,
                "/api/v1/admin/notifications/" + campaignId + "/deactivate",
                "PATCH",
                200,
                null);
    }

    @Transactional
    public void deleteCampaign(Long campaignId) {
        OptionalLong scope = tenantScopeService.currentCompanyScope();
        String sql = """
                UPDATE t_notification_campaign
                SET active = 0, next_run_at = NULL, deleted_at = UTC_TIMESTAMP(6),
                    updated_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND deleted_at IS NULL
                  AND target_type NOT IN (
                """ + SYSTEM_CAMPAIGN_TARGETS + ")" +
                (scope.isPresent() ? " AND scope_company_id = ?" : "");
        int updated = scope.isPresent()
                ? jdbc.update(sql, campaignId, scope.getAsLong())
                : jdbc.update(sql, campaignId);
        if (updated != 1) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "通知计划不存在");
        }
        auditLogger.logOperation(
                null,
                currentUsername(),
                "DELETE_NOTIFICATION",
                "NOTIFICATION",
                campaignId,
                null,
                null,
                campaignId,
                "删除通知计划，保留已送达通知",
                null,
                "/api/v1/admin/notifications/" + campaignId,
                "DELETE",
                200,
                null);
    }

    @Transactional(readOnly = true)
    public NotificationInboxResponse getInbox(Long userId, int requestedLimit) {
        int limit = Math.max(1, Math.min(requestedLimit, MAX_INBOX_SIZE));
        List<NotificationItemResponse> items = jdbc.query(
                """
                SELECT notification.id, notification.title, notification.content,
                       campaign.target_type, notification.delivered_at, notification.read_at
                FROM t_user_notification notification
                JOIN t_notification_campaign campaign ON campaign.id = notification.campaign_id
                WHERE notification.user_id = ?
                  AND notification.delivered_at >= UTC_TIMESTAMP(6) - INTERVAL 7 DAY
                ORDER BY notification.delivered_at DESC, notification.id DESC
                LIMIT ?
                """,
                (rs, row) -> new NotificationItemResponse(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("content"),
                        NotificationItemType.fromCampaignTarget(rs.getString("target_type")),
                        offsetUtc(rs.getTimestamp("delivered_at").toLocalDateTime()),
                        rs.getTimestamp("read_at") == null
                                ? null
                                : offsetUtc(rs.getTimestamp("read_at").toLocalDateTime())),
                userId,
                limit);
        Long unreadCount = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM t_user_notification
                WHERE user_id = ?
                  AND read_at IS NULL
                  AND delivered_at >= UTC_TIMESTAMP(6) - INTERVAL 7 DAY
                """,
                Long.class,
                userId);
        return new NotificationInboxResponse(items, unreadCount == null ? 0 : unreadCount);
    }

    @Transactional
    public Long notifyBrokerApiUnavailable(String brokerName, String apiEnvironment) {
        String broker = normalizeIncidentScope(brokerName);
        String environment = normalizeIncidentScope(apiEnvironment);
        BrokerIncidentNotificationSettingsResponse settings =
                readBrokerIncidentNotificationSettings(true);
        jdbc.update(
                "DELETE FROM t_broker_api_incident_recipient WHERE broker_name = ? AND api_environment = ?",
                broker,
                environment);
        if (!settings.enabled() || settings.companyIds().isEmpty()) {
            return null;
        }
        Integer recipientCount = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT u.id) " + INCIDENT_RECIPIENT_SCOPE,
                Integer.class,
                broker,
                broker,
                environment);
        if (recipientCount == null || recipientCount == 0) {
            return null;
        }
        jdbc.update(
                """
                INSERT IGNORE INTO t_broker_api_incident_recipient
                    (broker_name, api_environment, user_id)
                SELECT DISTINCT ?, ?, u.id
                """ + INCIDENT_RECIPIENT_SCOPE,
                broker,
                environment,
                broker,
                broker,
                environment);
        int recipients = recipientCountForIncident(broker, environment);
        if (recipients == 0) {
            return null;
        }

        Long campaignId = createSystemCampaign(
                "BROKER_API_UNAVAILABLE",
                BROKER_API_UNAVAILABLE_TITLE,
                BROKER_API_UNAVAILABLE_CONTENT);
        int delivered = jdbc.update(
                """
                INSERT INTO t_user_notification
                    (campaign_id, user_id, title, content, scheduled_for, delivered_at)
                SELECT ?, recipient.user_id, ?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
                FROM t_broker_api_incident_recipient recipient
                WHERE recipient.broker_name = ? AND recipient.api_environment = ?
                """,
                campaignId,
                BROKER_API_UNAVAILABLE_TITLE,
                BROKER_API_UNAVAILABLE_CONTENT,
                broker,
                environment);
        recordSystemCampaignDelivery(campaignId, delivered);
        LOGGER.info("Broker API outage notifications created recipientCount={}", delivered);
        return campaignId;
    }

    @Transactional
    public void notifyBrokerApiRecovered(
            String brokerName,
            String apiEnvironment,
            Long outageCampaignId) {
        String broker = normalizeIncidentScope(brokerName);
        String environment = normalizeIncidentScope(apiEnvironment);
        BrokerIncidentNotificationSettingsResponse settings =
                readBrokerIncidentNotificationSettings(true);
        if (outageCampaignId != null && settings.enabled()) {
            int recipientCount = recipientCountForIncident(broker, environment);
            if (recipientCount > 0) {
                Long campaignId = createSystemCampaign(
                        "BROKER_API_RECOVERED",
                        BROKER_API_RECOVERED_TITLE,
                        BROKER_API_RECOVERED_CONTENT);
                int delivered = jdbc.update(
                        """
                        INSERT INTO t_user_notification
                            (campaign_id, user_id, title, content, scheduled_for, delivered_at)
                        SELECT ?, recipient.user_id, ?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
                        FROM t_broker_api_incident_recipient recipient
                        WHERE recipient.broker_name = ? AND recipient.api_environment = ?
                        """,
                        campaignId,
                        BROKER_API_RECOVERED_TITLE,
                        BROKER_API_RECOVERED_CONTENT,
                        broker,
                        environment);
                recordSystemCampaignDelivery(campaignId, delivered);
                LOGGER.info("Broker API recovery notifications created recipientCount={}", delivered);
            }
        }
        jdbc.update(
                "DELETE FROM t_broker_api_incident_recipient WHERE broker_name = ? AND api_environment = ?",
                broker,
                environment);
    }

    private int recipientCountForIncident(String broker, String environment) {
        Integer count = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM t_broker_api_incident_recipient recipient
                WHERE recipient.broker_name = ? AND recipient.api_environment = ?
                """,
                Integer.class,
                broker,
                environment);
        return count == null ? 0 : count;
    }

    private BrokerIncidentNotificationSettingsResponse readBrokerIncidentNotificationSettings(
            boolean lockForUpdate) {
        String settingsSql = """
                SELECT enabled
                FROM t_broker_api_incident_notification_settings
                WHERE id = 1
                """ + (lockForUpdate ? " FOR UPDATE" : "");
        List<Integer> enabledValues = jdbc.queryForList(settingsSql, Integer.class);
        if (enabledValues.isEmpty()) {
            return new BrokerIncidentNotificationSettingsResponse(false, List.of());
        }
        List<Long> companyIds = jdbc.queryForList(
                """
                SELECT company_id
                FROM t_broker_api_incident_notification_company
                ORDER BY company_id
                """,
                Long.class);
        return new BrokerIncidentNotificationSettingsResponse(
                enabledValues.getFirst() != 0,
                companyIds);
    }

    private List<Long> validateIncidentNotificationCompanies(
            boolean enabled,
            List<Long> requestedCompanyIds) {
        Set<Long> uniqueCompanyIds = new HashSet<>();
        for (Long companyId : requestedCompanyIds) {
            if (companyId == null || companyId <= 0 || !uniqueCompanyIds.add(companyId)) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "通知对象公司无效");
            }
        }
        if (enabled && uniqueCompanyIds.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "开启自动故障通知时至少选择一家公司");
        }
        if (uniqueCompanyIds.isEmpty()) {
            return List.of();
        }

        List<Long> companyIds = uniqueCompanyIds.stream().sorted().toList();
        String placeholders = String.join(",", Collections.nCopies(companyIds.size(), "?"));
        String sql = "SELECT id FROM t_company WHERE id IN (" + placeholders + ")"
                + (enabled ? " AND is_active = 1" : "");
        List<Long> existingCompanyIds = jdbc.queryForList(sql, Long.class, companyIds.toArray());
        if (existingCompanyIds.size() != companyIds.size()) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    enabled ? "通知对象公司不存在或已停用" : "通知对象公司不存在");
        }
        return companyIds;
    }

    private Long createSystemCampaign(String targetType, String title, String content) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    """
                    INSERT INTO t_notification_campaign
                        (title, content, target_type, target_id, scope_company_id, schedule_type,
                         starts_at, ends_at, zone_id, next_run_at, active, created_by,
                         last_dispatched_at, last_recipient_count)
                    VALUES (?, ?, ?, NULL, NULL, 'ONCE', UTC_TIMESTAMP(6), NULL, 'UTC',
                            NULL, 0, 'SYSTEM', UTC_TIMESTAMP(6), 0)
                    """,
                    Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, title);
            statement.setString(2, content);
            statement.setString(3, targetType);
            return statement;
        }, keyHolder);
        Number generatedId = keyHolder.getKey();
        if (generatedId == null) {
            throw new IllegalStateException("Unable to create broker incident notification campaign");
        }
        return generatedId.longValue();
    }

    private void recordSystemCampaignDelivery(Long campaignId, int recipientCount) {
        jdbc.update(
                """
                UPDATE t_notification_campaign
                SET last_dispatched_at = UTC_TIMESTAMP(6), last_recipient_count = ?,
                    updated_at = UTC_TIMESTAMP(6)
                WHERE id = ?
                """,
                recipientCount,
                campaignId);
    }

    private String normalizeIncidentScope(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Broker incident notification scope is required");
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    @Transactional
    public void markRead(Long userId, Long notificationId) {
        int updated = jdbc.update(
                """
                UPDATE t_user_notification
                SET read_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND user_id = ? AND read_at IS NULL
                  AND delivered_at >= UTC_TIMESTAMP(6) - INTERVAL 7 DAY
                """,
                notificationId,
                userId);
        if (updated == 0) {
            Integer exists = jdbc.queryForObject(
                    """
                    SELECT COUNT(*) FROM t_user_notification
                    WHERE id = ? AND user_id = ?
                      AND delivered_at >= UTC_TIMESTAMP(6) - INTERVAL 7 DAY
                    """,
                    Integer.class,
                    notificationId,
                    userId);
            if (exists == null || exists == 0) {
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "通知不存在");
            }
        }
    }

    @Transactional
    public int markAllRead(Long userId) {
        return jdbc.update(
                """
                UPDATE t_user_notification
                SET read_at = UTC_TIMESTAMP(6)
                WHERE user_id = ? AND read_at IS NULL
                  AND delivered_at >= UTC_TIMESTAMP(6) - INTERVAL 7 DAY
                """,
                userId);
    }

    @Scheduled(cron = "0 15 3 * * *", zone = "UTC")
    @Transactional
    public void purgeExpiredNotifications() {
        int deleted = jdbc.update(
                """
                DELETE FROM t_user_notification
                WHERE delivered_at < UTC_TIMESTAMP(6) - INTERVAL 7 DAY
                """);
        if (deleted > 0) {
            LOGGER.info("Expired user notifications purged count={}", deleted);
        }
    }

    @Scheduled(fixedDelayString = "${app.notifications.dispatch-interval-ms:15000}")
    @Transactional
    public void dispatchDueCampaigns() {
        List<CampaignJob> dueCampaigns = jdbc.query(
                """
                SELECT id, title, content, target_type, target_id, schedule_type, starts_at,
                       ends_at, zone_id, next_run_at
                FROM t_notification_campaign
                WHERE active = 1 AND deleted_at IS NULL
                  AND next_run_at <= UTC_TIMESTAMP(6)
                ORDER BY next_run_at, id
                LIMIT 50
                FOR UPDATE SKIP LOCKED
                """,
                (rs, row) -> new CampaignJob(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("content"),
                        NotificationTargetType.valueOf(rs.getString("target_type")),
                        (Long) rs.getObject("target_id"),
                        NotificationScheduleType.valueOf(rs.getString("schedule_type")),
                        rs.getTimestamp("starts_at").toLocalDateTime(),
                        rs.getTimestamp("ends_at") == null
                                ? null
                                : rs.getTimestamp("ends_at").toLocalDateTime(),
                        rs.getString("zone_id"),
                        rs.getTimestamp("next_run_at").toLocalDateTime()));

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        for (CampaignJob campaign : dueCampaigns) {
            if (campaign.endsAt() != null && !campaign.endsAt().isAfter(now)) {
                jdbc.update(
                        """
                        UPDATE t_notification_campaign
                        SET active = 0, next_run_at = NULL, updated_at = UTC_TIMESTAMP(6)
                        WHERE id = ?
                        """,
                        campaign.id());
                continue;
            }
            int recipientCount = deliver(campaign);
            if (campaign.scheduleType() == NotificationScheduleType.ONCE) {
                jdbc.update(
                        """
                        UPDATE t_notification_campaign
                        SET active = 0, next_run_at = NULL,
                            last_dispatched_at = UTC_TIMESTAMP(6), last_recipient_count = ?,
                            updated_at = UTC_TIMESTAMP(6)
                        WHERE id = ?
                        """,
                        recipientCount,
                        campaign.id());
            } else {
                LocalDateTime nextRun = nextOccurrenceAfter(campaign, now);
                boolean ended = campaign.endsAt() != null && nextRun.isAfter(campaign.endsAt());
                jdbc.update(
                        """
                        UPDATE t_notification_campaign
                        SET active = ?, next_run_at = ?,
                            last_dispatched_at = UTC_TIMESTAMP(6), last_recipient_count = ?,
                            updated_at = UTC_TIMESTAMP(6)
                        WHERE id = ?
                        """,
                        !ended,
                        ended ? null : nextRun,
                        recipientCount,
                        campaign.id());
            }
        }
    }

    private int deliver(CampaignJob campaign) {
        String userFilter;
        Object[] args;
        switch (campaign.targetType()) {
            case ALL -> {
                userFilter = "WHERE enabled = 1 AND role = 'ROLE_TRADER'";
                args = new Object[]{campaign.id(), campaign.title(), campaign.content(),
                        campaign.nextRunAt()};
            }
            case COMPANY -> {
                userFilter = "WHERE enabled = 1 AND role = 'ROLE_TRADER' AND company_id = ?";
                args = new Object[]{campaign.id(), campaign.title(), campaign.content(),
                        campaign.nextRunAt(), campaign.targetId()};
            }
            case USER -> {
                userFilter = "WHERE enabled = 1 AND role = 'ROLE_TRADER' AND id = ?";
                args = new Object[]{campaign.id(), campaign.title(), campaign.content(),
                        campaign.nextRunAt(), campaign.targetId()};
            }
            default -> throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "通知目标类型无效");
        }
        jdbc.update(
                """
                INSERT INTO t_user_notification
                    (campaign_id, user_id, title, content, scheduled_for, delivered_at)
                SELECT ?, id, ?, ?, ?, UTC_TIMESTAMP(6)
                FROM users
                """ + userFilter + " ON DUPLICATE KEY UPDATE read_at = read_at",
                args);
        Integer recipientCount = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM t_user_notification
                WHERE campaign_id = ? AND scheduled_for = ?
                """,
                Integer.class,
                campaign.id(),
                campaign.nextRunAt());
        int recipients = recipientCount == null ? 0 : recipientCount;
        LOGGER.info("Notification campaign dispatched campaignId={} recipientCount={}",
                campaign.id(), recipients);
        return recipients;
    }

    private Long validateTarget(
            NotificationTargetType targetType,
            Long requestedTargetId,
            OptionalLong companyScope) {
        if (targetType == NotificationTargetType.ALL) {
            if (requestedTargetId != null || companyScope.isPresent()) {
                throw new AccessDeniedException("Only a platform administrator may send to all users");
            }
            return null;
        }
        if (requestedTargetId == null || requestedTargetId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "必须指定有效的通知对象");
        }
        if (targetType == NotificationTargetType.COMPANY) {
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_company WHERE id = ? AND is_active = 1",
                    Integer.class,
                    requestedTargetId);
            if (exists == null || exists == 0) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "目标公司不存在或未启用");
            }
            if (companyScope.isPresent() && companyScope.getAsLong() != requestedTargetId) {
                throw new AccessDeniedException("Company is outside the current user's scope");
            }
            return requestedTargetId;
        }

        Long companyId = jdbc.query(
                "SELECT company_id FROM users WHERE id = ? AND enabled = 1 AND role = 'ROLE_TRADER'",
                rs -> rs.next() ? rs.getLong(1) : null,
                requestedTargetId);
        if (companyId == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "目标用户不存在或已停用");
        }
        if (companyScope.isPresent() && companyScope.getAsLong() != companyId) {
            throw new AccessDeniedException("User is outside the current user's company scope");
        }
        return requestedTargetId;
    }

    private Long resolveScopeCompany(
            NotificationTargetType targetType,
            Long targetId,
            OptionalLong companyScope) {
        if (companyScope.isPresent()) {
            return companyScope.getAsLong();
        }
        if (targetType == NotificationTargetType.USER) {
            return jdbc.queryForObject(
                    "SELECT company_id FROM users WHERE id = ?",
                    Long.class,
                    targetId);
        }
        return null;
    }

    private NotificationCampaignResponse getCampaign(Long id, OptionalLong scope) {
        String sql = "SELECT " + CAMPAIGN_COLUMNS + " FROM t_notification_campaign WHERE id = ?" +
                " AND deleted_at IS NULL" +
                " AND target_type NOT IN (" + SYSTEM_CAMPAIGN_TARGETS + ")" +
                (scope.isPresent() ? " AND scope_company_id = ?" : "");
        List<NotificationCampaignResponse> campaigns = scope.isPresent()
                ? jdbc.query(sql, (rs, row) -> mapCampaign(rs), id, scope.getAsLong())
                : jdbc.query(sql, (rs, row) -> mapCampaign(rs), id);
        if (campaigns.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "通知活动不存在");
        }
        return campaigns.get(0);
    }

    private void lockEditableCampaign(Long campaignId, OptionalLong companyScope) {
        String sql = """
                SELECT id
                FROM t_notification_campaign
                WHERE id = ? AND active = 1 AND deleted_at IS NULL
                  AND target_type NOT IN (
                """ + SYSTEM_CAMPAIGN_TARGETS + ")" +
                (companyScope.isPresent() ? " AND scope_company_id = ?" : "") +
                " FOR UPDATE";
        List<Long> matches = companyScope.isPresent()
                ? jdbc.query(sql, (rs, row) -> rs.getLong("id"), campaignId, companyScope.getAsLong())
                : jdbc.query(sql, (rs, row) -> rs.getLong("id"), campaignId);
        if (matches.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "通知计划不存在或已停用");
        }
    }

    private NotificationCampaignResponse mapCampaign(java.sql.ResultSet rs) throws java.sql.SQLException {
        java.sql.Timestamp lastDispatchedAt = rs.getTimestamp("last_dispatched_at");
        Number lastRecipientCount = (Number) rs.getObject("last_recipient_count");
        return new NotificationCampaignResponse(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("content"),
                NotificationTargetType.valueOf(rs.getString("target_type")),
                (Long) rs.getObject("target_id"),
                NotificationScheduleType.valueOf(rs.getString("schedule_type")),
                offsetUtc(rs.getTimestamp("starts_at").toLocalDateTime()),
                rs.getTimestamp("ends_at") == null
                        ? null
                        : offsetUtc(rs.getTimestamp("ends_at").toLocalDateTime()),
                rs.getString("zone_id"),
                rs.getTimestamp("next_run_at") == null
                        ? null
                        : offsetUtc(rs.getTimestamp("next_run_at").toLocalDateTime()),
                rs.getBoolean("active"),
                offsetUtc(rs.getTimestamp("created_at").toLocalDateTime()),
                lastDispatchedAt == null
                        ? null
                        : offsetUtc(lastDispatchedAt.toLocalDateTime()),
                lastRecipientCount == null ? null : lastRecipientCount.longValue());
    }

    private LocalDateTime nextOccurrenceAfter(CampaignJob campaign, LocalDateTime nowUtc) {
        return nextOccurrenceAfter(
                campaign.scheduleType(),
                campaign.startsAt(),
                campaign.zoneId(),
                nowUtc);
    }

    private LocalDateTime nextOccurrenceAfter(
            NotificationScheduleType scheduleType,
            LocalDateTime startsAt,
            String zoneId,
            LocalDateTime nowUtc) {
        ZoneId zone = parseZone(zoneId);
        ZonedDateTime base = startsAt.atZone(ZoneOffset.UTC).withZoneSameInstant(zone);
        ZonedDateTime now = nowUtc.atZone(ZoneOffset.UTC).withZoneSameInstant(zone);
        ZonedDateTime next;
        switch (scheduleType) {
            case DAILY -> {
                long days = Math.max(0, ChronoUnit.DAYS.between(base.toLocalDate(), now.toLocalDate()));
                next = base.plusDays(days);
                if (!next.isAfter(now)) next = next.plusDays(1);
            }
            case WEEKLY -> {
                long weeks = Math.max(0, ChronoUnit.WEEKS.between(base.toLocalDate(), now.toLocalDate()));
                next = base.plusWeeks(weeks);
                if (!next.isAfter(now)) next = next.plusWeeks(1);
            }
            case MONTHLY -> {
                long months = Math.max(0, ChronoUnit.MONTHS.between(
                        YearMonth.from(base), YearMonth.from(now)));
                next = monthlyOccurrence(base, months);
                if (!next.isAfter(now)) next = monthlyOccurrence(base, months + 1);
            }
            case ONCE -> throw new IllegalStateException("One-time campaigns have no next occurrence");
            default -> throw new IllegalStateException("Unsupported notification recurrence");
        }
        return next.withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private void validateRepeatingEndTime(
            NotificationScheduleType scheduleType,
            LocalDateTime startsAt,
            String zoneId,
            LocalDateTime endsAt,
            LocalDateTime firstOccurrenceAt) {
        LocalDateTime secondOccurrenceAt =
                nextOccurrenceAfter(scheduleType, startsAt, zoneId, firstOccurrenceAt);
        if (!endsAt.isAfter(secondOccurrenceAt)) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "结束时间必须晚于第二次计划发送时间，否则重复计划无法至少发送两次");
        }
    }

    private ZonedDateTime monthlyOccurrence(ZonedDateTime base, long monthsFromStart) {
        YearMonth targetMonth = YearMonth.from(base).plusMonths(monthsFromStart);
        int day = Math.min(base.getDayOfMonth(), targetMonth.lengthOfMonth());
        return ZonedDateTime.of(
                targetMonth.atDay(day),
                base.toLocalTime(),
                base.getZone());
    }

    private ZoneId parseZone(String zoneId) {
        try {
            return ZoneId.of(zoneId);
        } catch (RuntimeException exception) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "时区无效");
        }
    }

    private LocalDateTime utc(OffsetDateTime value) {
        return value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private OffsetDateTime offsetUtc(LocalDateTime value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private String normalizeTitle(String title, String content) {
        if (title != null && !title.isBlank()) return title.trim();
        String normalized = content.trim().replaceAll("\\s+", " ");
        return normalized.length() > 100 ? normalized.substring(0, 100) : normalized;
    }

    private String currentUsername() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("Authentication is required");
        }
        return authentication.getName();
    }

    private record CampaignJob(
            Long id,
            String title,
            String content,
            NotificationTargetType targetType,
            Long targetId,
            NotificationScheduleType scheduleType,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            String zoneId,
            LocalDateTime nextRunAt) {
    }
}
