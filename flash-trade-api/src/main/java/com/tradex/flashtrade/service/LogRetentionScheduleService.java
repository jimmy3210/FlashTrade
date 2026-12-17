package com.tradex.flashtrade.service;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.admin.LogRetentionScheduleResponse;
import com.tradex.flashtrade.dto.admin.LogRetentionScheduleUpdateRequest;
import com.tradex.flashtrade.entity.LogRetentionSchedule;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.LogRetentionScheduleRepository;
import com.tradex.flashtrade.security.TenantScopeService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;

@Service
public class LogRetentionScheduleService {

    private static final long GLOBAL_SCHEDULE_ID = 1L;
    private static final String API_PATH = "/api/v1/admin/log-retention-policies/schedule";
    private static final String TIME_ZONE = "America/New_York";
    private static final LocalTime LATEST_STOP_TIME = LocalTime.of(4, 0);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final LogRetentionScheduleRepository repository;
    private final TenantScopeService tenantScopeService;
    private final AuditLogger auditLogger;

    public LogRetentionScheduleService(
            LogRetentionScheduleRepository repository,
            TenantScopeService tenantScopeService,
            AuditLogger auditLogger) {
        this.repository = repository;
        this.tenantScopeService = tenantScopeService;
        this.auditLogger = auditLogger;
    }

    @Transactional(readOnly = true)
    public LogRetentionScheduleResponse getSchedule() {
        tenantScopeService.requirePlatformAdmin();
        return toResponse(findSchedule());
    }

    @Transactional
    public LogRetentionScheduleResponse updateSchedule(
            LogRetentionScheduleUpdateRequest request,
            String requestIp,
            String userAgent) {
        tenantScopeService.requirePlatformAdmin();
        if (request == null || request.archiveRetentionDays() == null
                || request.archiveRetentionDays() < 30
                || request.archiveRetentionDays() % 30 != 0) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT, "归档保留天数必须是至少 30 天的 30 天倍数");
        }

        LocalTime startTime = parseTime(request.startTime());
        LocalTime stopTime = parseTime(request.stopTime());
        if (!stopTime.isAfter(startTime) || stopTime.isAfter(LATEST_STOP_TIME)) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "停止时间必须晚于开始时间且不得晚于纽约时间 04:00");
        }

        LogRetentionSchedule schedule = findSchedule();
        Map<String, Object> oldValue = toAuditValue(schedule);
        schedule.setArchiveRetentionDays(request.archiveRetentionDays());
        schedule.setStartTime(startTime);
        schedule.setStopTime(stopTime);
        schedule.setTimeZone(TIME_ZONE);
        schedule.setUpdatedAt(LocalDateTime.now());
        LogRetentionSchedule saved = repository.save(schedule);

        auditLogger.logOperation(
                null,
                currentUsername(),
                "UPDATE_LOG_RETENTION_SCHEDULE",
                "LOG_RETENTION_SCHEDULE",
                saved.getId(),
                "GLOBAL",
                oldValue,
                toAuditValue(saved),
                "更新全局日志归档和清理时间",
                requestIp,
                API_PATH,
                "PUT",
                200,
                userAgent);
        return toResponse(saved);
    }

    private LogRetentionSchedule findSchedule() {
        LogRetentionSchedule schedule = repository.findById(GLOBAL_SCHEDULE_ID)
                .orElseThrow(() -> new IllegalStateException(
                        "Global log retention schedule is not configured"));
        if (schedule.getArchiveRetentionDays() == null
                || schedule.getArchiveRetentionDays() < 30
                || schedule.getArchiveRetentionDays() % 30 != 0
                || schedule.getStartTime() == null
                || schedule.getStopTime() == null
                || !schedule.getStopTime().isAfter(schedule.getStartTime())
                || schedule.getStopTime().isAfter(LATEST_STOP_TIME)
                || !TIME_ZONE.equals(schedule.getTimeZone())) {
            throw new IllegalStateException("Global log retention schedule is invalid");
        }
        return schedule;
    }

    private LocalTime parseTime(String value) {
        try {
            return LocalTime.parse(value, TIME_FORMAT);
        } catch (DateTimeParseException exception) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT, "执行时间必须使用 HH:mm 格式");
        }
    }

    private LogRetentionScheduleResponse toResponse(LogRetentionSchedule schedule) {
        return new LogRetentionScheduleResponse(
                schedule.getArchiveRetentionDays(),
                schedule.getStartTime().format(TIME_FORMAT),
                schedule.getStopTime().format(TIME_FORMAT),
                schedule.getTimeZone(),
                schedule.getUpdatedAt());
    }

    private Map<String, Object> toAuditValue(LogRetentionSchedule schedule) {
        Map<String, Object> value = new HashMap<>();
        value.put("archiveRetentionDays", schedule.getArchiveRetentionDays());
        value.put("startTime", schedule.getStartTime().format(TIME_FORMAT));
        value.put("stopTime", schedule.getStopTime().format(TIME_FORMAT));
        value.put("timeZone", schedule.getTimeZone());
        return value;
    }

    private String currentUsername() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? null : authentication.getName();
    }
}
