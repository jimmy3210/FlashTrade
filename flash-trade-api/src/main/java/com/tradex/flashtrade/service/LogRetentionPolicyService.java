package com.tradex.flashtrade.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.admin.LogRetentionPolicyResponse;
import com.tradex.flashtrade.dto.admin.LogRetentionPolicyUpdateRequest;
import com.tradex.flashtrade.entity.LogRetentionPolicy;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.LogRetentionPolicyRepository;
import com.tradex.flashtrade.security.TenantScopeService;

@Service
public class LogRetentionPolicyService {

    private static final String API_PATH = "/api/v1/admin/log-retention-policies";
    private static final List<String> SUPPORTED_LOG_TYPES =
            List.of("OPERATION", "LOGIN", "API_CALL", "SYSTEM_EVENT");
    private static final Set<String> SUPPORTED_LOG_TYPE_SET = Set.copyOf(SUPPORTED_LOG_TYPES);

    private final LogRetentionPolicyRepository repository;
    private final TenantScopeService tenantScopeService;
    private final AuditLogger auditLogger;

    public LogRetentionPolicyService(
            LogRetentionPolicyRepository repository,
            TenantScopeService tenantScopeService,
            AuditLogger auditLogger) {
        this.repository = repository;
        this.tenantScopeService = tenantScopeService;
        this.auditLogger = auditLogger;
    }

    @Transactional(readOnly = true)
    public List<LogRetentionPolicyResponse> listPolicies() {
        tenantScopeService.requirePlatformAdmin();
        Map<String, LogRetentionPolicy> policiesByType = new HashMap<>();
        for (LogRetentionPolicy policy : repository.findAll()) {
            if (!SUPPORTED_LOG_TYPE_SET.contains(policy.getLogType())) {
                throw new IllegalStateException("Unsupported persisted log retention type");
            }
            policiesByType.put(policy.getLogType(), policy);
        }

        List<LogRetentionPolicyResponse> responses = new ArrayList<>(SUPPORTED_LOG_TYPES.size());
        for (String logType : SUPPORTED_LOG_TYPES) {
            responses.add(toResponse(logType, policiesByType.get(logType)));
        }
        return List.copyOf(responses);
    }

    @Transactional
    public LogRetentionPolicyResponse updatePolicy(
            String logTypeValue,
            LogRetentionPolicyUpdateRequest request,
            String requestIp,
            String userAgent) {
        tenantScopeService.requirePlatformAdmin();
        String logType = normalizeLogType(logTypeValue);
        if (request == null || request.retentionDays() == null || request.retentionDays() <= 0
                || request.enabled() == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "保留天数和有效开关均为必填项");
        }

        LogRetentionPolicy policy = repository.findByLogType(logType);
        boolean creating = policy == null;
        Map<String, Object> oldValue = creating ? null : toAuditValue(policy);
        if (creating) {
            policy = new LogRetentionPolicy();
            policy.setLogType(logType);
        }
        policy.setRetentionDays(request.retentionDays());
        policy.setEnabled(request.enabled());
        policy.setUpdatedAt(LocalDateTime.now());
        LogRetentionPolicy saved = repository.save(policy);

        auditLogger.logOperation(
                null,
                currentUsername(),
                creating ? "CREATE_LOG_RETENTION_POLICY" : "UPDATE_LOG_RETENTION_POLICY",
                "LOG_RETENTION_POLICY",
                saved.getId(),
                logType,
                oldValue,
                toAuditValue(saved),
                creating ? "创建日志保留策略" : "更新日志保留策略",
                requestIp,
                API_PATH + "/" + logType,
                "PUT",
                200,
                userAgent);

        return toResponse(logType, saved);
    }

    private String normalizeLogType(String value) {
        if (value == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "不支持的日志类型");
        }
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!SUPPORTED_LOG_TYPE_SET.contains(normalized)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "不支持的日志类型");
        }
        return normalized;
    }

    private LogRetentionPolicyResponse toResponse(String logType, LogRetentionPolicy policy) {
        boolean configured = policy != null
                && policy.getRetentionDays() != null
                && policy.getRetentionDays() > 0;
        return new LogRetentionPolicyResponse(
                logType,
                configured,
                configured && Boolean.TRUE.equals(policy.getEnabled()),
                policy == null ? null : policy.getRetentionDays(),
                policy == null ? null : policy.getUpdatedAt());
    }

    private Map<String, Object> toAuditValue(LogRetentionPolicy policy) {
        Map<String, Object> value = new HashMap<>();
        value.put("logType", policy.getLogType());
        value.put("retentionDays", policy.getRetentionDays());
        value.put("enabled", policy.getEnabled());
        return value;
    }

    private String currentUsername() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? null : authentication.getName();
    }
}
