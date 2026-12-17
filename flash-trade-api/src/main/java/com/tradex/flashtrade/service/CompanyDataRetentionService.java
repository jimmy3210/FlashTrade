package com.tradex.flashtrade.service;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.admin.CompanyDataRetentionResponse;
import com.tradex.flashtrade.dto.admin.CompanyDataRetentionUpdateRequest;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.security.TenantScopeService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CompanyDataRetentionService {

    private static final String API_PATH = "/api/v1/admin/companies/";
    private static final RowMapper<CompanyDataRetentionResponse> RESPONSE_MAPPER =
            CompanyDataRetentionService::mapResponse;

    private final JdbcTemplate jdbc;
    private final TenantScopeService tenantScopeService;
    private final AuditLogger auditLogger;

    public CompanyDataRetentionService(
            JdbcTemplate jdbc,
            TenantScopeService tenantScopeService,
            AuditLogger auditLogger) {
        this.jdbc = jdbc;
        this.tenantScopeService = tenantScopeService;
        this.auditLogger = auditLogger;
    }

    @Transactional(readOnly = true)
    public CompanyDataRetentionResponse getPolicy(Long companyId) {
        tenantScopeService.assertCompanyAccess(companyId);
        return findPolicy(companyId);
    }

    @Transactional
    public CompanyDataRetentionResponse updatePolicy(
            Long companyId,
            CompanyDataRetentionUpdateRequest request,
            String requestIp,
            String userAgent) {
        tenantScopeService.assertCompanyAccess(companyId);
        if (request == null || !isSupportedRetentionDays(request.retentionDays())) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT, "业务数据保留期限只能选择 90、120 或 180 天");
        }

        CompanyDataRetentionResponse oldPolicy = findPolicyForUpdate(companyId);
        int updated = jdbc.update(
                """
                UPDATE t_company
                   SET data_retention_days = ?,
                       data_retention_updated_at = CURRENT_TIMESTAMP(6)
                 WHERE id = ?
                """,
                request.retentionDays(),
                companyId);
        if (updated != 1) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "公司不存在");
        }

        CompanyDataRetentionResponse newPolicy = findPolicy(companyId);
        auditLogger.logOperation(
                null,
                currentUsername(),
                "UPDATE_COMPANY_DATA_RETENTION",
                "COMPANY",
                companyId,
                Long.toString(companyId),
                oldPolicy,
                newPolicy,
                "更新公司业务数据保留期限",
                requestIp,
                API_PATH + companyId + "/data-retention",
                "PUT",
                200,
                userAgent);
        return newPolicy;
    }

    static boolean isSupportedRetentionDays(Integer days) {
        return days != null && (days == 90 || days == 120 || days == 180);
    }

    private CompanyDataRetentionResponse findPolicy(Long companyId) {
        List<CompanyDataRetentionResponse> policies = jdbc.query(
                """
                SELECT id, data_retention_days, data_retention_updated_at
                  FROM t_company
                 WHERE id = ?
                """,
                RESPONSE_MAPPER,
                companyId);
        if (policies.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "公司不存在");
        }
        return policies.get(0);
    }

    private CompanyDataRetentionResponse findPolicyForUpdate(Long companyId) {
        List<CompanyDataRetentionResponse> policies = jdbc.query(
                """
                SELECT id, data_retention_days, data_retention_updated_at
                  FROM t_company
                 WHERE id = ?
                 FOR UPDATE
                """,
                RESPONSE_MAPPER,
                companyId);
        if (policies.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "公司不存在");
        }
        return policies.get(0);
    }

    private static CompanyDataRetentionResponse mapResponse(
            ResultSet resultSet, int rowNumber) throws SQLException {
        return new CompanyDataRetentionResponse(
                resultSet.getLong("id"),
                resultSet.getInt("data_retention_days"),
                resultSet.getTimestamp("data_retention_updated_at").toLocalDateTime());
    }

    private String currentUsername() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? null : authentication.getName();
    }
}
