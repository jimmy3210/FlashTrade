package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerDevAccountCreateRequest;
import com.tradex.flashtrade.dto.admin.BrokerDevAccountResponse;
import com.tradex.flashtrade.dto.admin.BrokerDevAccountUpdateRequest;
import com.tradex.flashtrade.dto.admin.BrokerOptionResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.security.TenantScopeService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;

@Service
public class BrokerDevAccountService {

    private final JdbcTemplate jdbc;
    private final TenantScopeService tenantScopeService;
    private final BrokerCredentialEncryptionService encryptionService;

    public BrokerDevAccountService(
            JdbcTemplate jdbc,
            TenantScopeService tenantScopeService,
            BrokerCredentialEncryptionService encryptionService) {
        this.jdbc = jdbc;
        this.tenantScopeService = tenantScopeService;
        this.encryptionService = encryptionService;
    }

    public List<BrokerOptionResponse> listBrokers() {
        tenantScopeService.requirePlatformAdmin();
        return jdbc.query(
                "SELECT id, broker_code, broker_name, is_active FROM t_broker " +
                        "WHERE is_active = 1 ORDER BY broker_name, id",
                (rs, rowNum) -> new BrokerOptionResponse(
                        rs.getLong("id"),
                        rs.getString("broker_code"),
                        rs.getString("broker_name"),
                        rs.getBoolean("is_active")));
    }

    public List<BrokerDevAccountResponse> listAccounts(Long brokerId, boolean includeInactive) {
        tenantScopeService.requirePlatformAdmin();
        String sql = "SELECT d.id, d.broker_id, b.broker_code, b.broker_name, d.is_active, " +
                "d.app_key, d.app_secret, d.created_at, d.updated_at " +
                "FROM t_broker_dev_account d " +
                "JOIN t_broker b ON b.id = d.broker_id " +
                (brokerId == null ? "" : "WHERE d.broker_id = ? ") +
                (brokerId == null
                        ? (includeInactive ? "" : "WHERE d.is_active = 1 ")
                        : (includeInactive ? "" : "AND d.is_active = 1 ")) +
                "ORDER BY b.broker_name, d.id";
        return brokerId == null
                ? jdbc.query(sql, this::mapResponse)
                : jdbc.query(sql, this::mapResponse, brokerId);
    }

    public BrokerDevAccountResponse getAccount(Long id) {
        tenantScopeService.requirePlatformAdmin();
        return findAccount(id);
    }

    @Transactional
    public BrokerDevAccountResponse createAccount(BrokerDevAccountCreateRequest request) {
        tenantScopeService.requirePlatformAdmin();
        if (request == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "请求不能为空");
        }
        if (request.appKey() == null || request.appKey().isBlank()
                || request.appSecret() == null || request.appSecret().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "App Key 和 App Secret 不能为空");
        }
        requireActiveBroker(request.brokerId());
        String encryptedAppKey = encryptionService.encrypt(request.appKey());
        String encryptedAppSecret = encryptionService.encrypt(request.appSecret());
        jdbc.update(
                "INSERT INTO t_broker_dev_account " +
                        "(broker_id, app_key, app_secret, is_active, created_at) VALUES (?, ?, ?, 1, NOW())",
                request.brokerId(), encryptedAppKey, encryptedAppSecret);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (id == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "创建开发者账号失败");
        }
        BrokerDevAccountResponse created = findAccount(id);
        writeAudit("CREATE_BROKER_DEV_ACCOUNT", created, null,
                "创建开发者账号；App Key 和 App Secret 已加密保存");
        return created;
    }

    @Transactional
    public BrokerDevAccountResponse updateAccount(Long id, BrokerDevAccountUpdateRequest request) {
        tenantScopeService.requirePlatformAdmin();
        if (request == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "请求不能为空");
        }
        if (request.active() == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "必须指定开发者账号启用状态");
        }
        BrokerDevAccountResponse existing = lockAndFindAccount(id);
        if (!request.active() && existing.active() && isAccountReferenced(id)) {
            throw new BusinessException(
                    ErrorCode.INVALID_STATE,
                    "该开发者账号仍被券商账户引用，不能停用");
        }

        String appKey = nonBlank(request.appKey())
                ? encryptionService.encrypt(request.appKey())
                : null;
        String appSecret = nonBlank(request.appSecret())
                ? encryptionService.encrypt(request.appSecret())
                : null;

        jdbc.update(
                "UPDATE t_broker_dev_account SET is_active = ?, " +
                        "app_key = COALESCE(?, app_key), app_secret = COALESCE(?, app_secret) WHERE id = ?",
                request.active(), appKey, appSecret, id);

        BrokerDevAccountResponse updated = findAccount(id);
        writeAudit("UPDATE_BROKER_DEV_ACCOUNT", updated, existing.active(),
                "更新开发者账号；启用状态=" + updated.active()
                        + "；App Key 已配置=" + updated.appKeyConfigured()
                        + "；App Secret 已配置=" + updated.appSecretConfigured());
        return updated;
    }

    @Transactional
    public void deleteAccount(Long id) {
        tenantScopeService.requirePlatformAdmin();
        BrokerDevAccountResponse existing = lockAndFindAccount(id);
        if (isAccountReferenced(id)) {
            throw new BusinessException(
                    ErrorCode.INVALID_STATE,
                    "该开发者账号仍被券商账户引用，不能删除");
        }
        jdbc.update("DELETE FROM t_broker_dev_account WHERE id = ?", id);
        writeAudit("DELETE_BROKER_DEV_ACCOUNT", existing, existing.active(),
                "删除开发者账号");
    }

    private void requireActiveBroker(Long brokerId) {
        if (brokerId == null || brokerId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "必须选择有效券商");
        }
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM t_broker WHERE id = ? AND is_active = 1",
                Integer.class,
                brokerId);
        if (count == null || count == 0) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "券商不存在或未启用");
        }
    }

    private BrokerDevAccountResponse findAccount(Long id) {
        List<BrokerDevAccountResponse> accounts = jdbc.query(
                "SELECT d.id, d.broker_id, b.broker_code, b.broker_name, d.is_active, " +
                        "d.app_key, d.app_secret, d.created_at, d.updated_at " +
                        "FROM t_broker_dev_account d " +
                        "JOIN t_broker b ON b.id = d.broker_id WHERE d.id = ?",
                this::mapResponse,
                id);
        if (accounts.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "开发者账号不存在");
        }
        return accounts.get(0);
    }

    private BrokerDevAccountResponse lockAndFindAccount(Long id) {
        List<Long> matches = jdbc.query(
                "SELECT id FROM t_broker_dev_account WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> rs.getLong("id"),
                id);
        if (matches.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "开发者账号不存在");
        }
        return findAccount(id);
    }

    private BrokerDevAccountResponse mapResponse(ResultSet rs, int rowNum) throws SQLException {
        String appKey = rs.getString("app_key");
        String appSecret = rs.getString("app_secret");
        return new BrokerDevAccountResponse(
                rs.getLong("id"),
                rs.getLong("broker_id"),
                rs.getString("broker_code"),
                rs.getString("broker_name"),
                rs.getBoolean("is_active"),
                appKey != null && !appKey.isBlank(),
                appSecret != null && !appSecret.isBlank(),
                toLocalDateTime(rs.getTimestamp("created_at")),
                toLocalDateTime(rs.getTimestamp("updated_at")));
    }

    private java.time.LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private boolean isAccountReferenced(Long id) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM t_broker_account WHERE dev_account_id = ?",
                Integer.class,
                id);
        return count != null && count > 0;
    }

    private boolean nonBlank(String value) {
        return value != null && !value.isBlank();
    }

    private void writeAudit(
            String operation,
            BrokerDevAccountResponse account,
            Boolean previousActive,
            String summary) {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        jdbc.update(
                "INSERT INTO operation_log " +
                        "(operator_username, identity_type, operation, target_type, target_id, target_name, " +
                        "old_value, new_value, change_summary, request_path, request_method, http_status, created_at) " +
                        "VALUES (?, 'ADMIN', ?, 'BROKER_DEV_ACCOUNT', ?, ?, ?, ?, ?, ?, ?, ?, NOW())",
                username,
                operation,
                account.id(),
                account.brokerCode(),
                previousActive == null ? null : "{\"active\":" + previousActive + "}",
                operation.startsWith("DELETE") ? null : "{\"active\":" + account.active()
                        + ",\"appKeyConfigured\":" + account.appKeyConfigured()
                        + ",\"appSecretConfigured\":" + account.appSecretConfigured() + "}",
                summary,
                "/admin/broker-dev-accounts/" + account.id(),
                operation.startsWith("CREATE") ? "POST"
                        : operation.startsWith("UPDATE") ? "PUT" : "DELETE",
                200);
    }
}
