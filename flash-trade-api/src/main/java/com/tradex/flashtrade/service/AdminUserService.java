package com.tradex.flashtrade.service;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.admin.UserAdminDto;
import com.tradex.flashtrade.dto.admin.UserCreateRequest;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.security.PasswordPolicy;
import com.tradex.flashtrade.security.TenantScopeService;

import jakarta.validation.constraints.NotNull;

@Service
@Validated
public class AdminUserService {

    private static final String USER_SELECT = "SELECT u.id AS user_id, u.user_id AS login_id, u.user_name AS username, u.role, u.enabled, " +
            "u.company_id AS company_id, c.name AS company_name, " +
            "u.platform_fee_per_10000_shares_units AS platform_fee_units, " +
            "a.account_no AS account_user_id, b.broker_code AS broker_name " +
            "FROM users u " +
            "LEFT JOIN t_user_broker_account_binding binding ON binding.user_id = u.id " +
            "LEFT JOIN t_broker_account a ON a.id = binding.broker_account_id " +
            "AND a.company_id = u.company_id " +
            "LEFT JOIN t_broker b ON a.broker_id = b.id " +
            "LEFT JOIN t_company c ON c.id = u.company_id ";

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final TenantScopeService tenantScopeService;
    private final AuditLogger auditLogger;
    private final PlatformFeePolicy platformFeePolicy;

    @Autowired
    public AdminUserService(
            JdbcTemplate jdbc,
            PasswordEncoder passwordEncoder,
            TenantScopeService tenantScopeService,
            AuditLogger auditLogger,
            PlatformFeePolicy platformFeePolicy) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.tenantScopeService = tenantScopeService;
        this.auditLogger = auditLogger;
        this.platformFeePolicy = platformFeePolicy;
    }

    AdminUserService(
            JdbcTemplate jdbc,
            PasswordEncoder passwordEncoder,
            TenantScopeService tenantScopeService,
            AuditLogger auditLogger) {
        this(jdbc, passwordEncoder, tenantScopeService, auditLogger,
                new PlatformFeePolicy(new java.math.BigDecimal("0.004")));
    }

    public List<UserAdminDto> listUsers() {
        OptionalLong companyScope = tenantScopeService.currentCompanyScope();
        String sql = USER_SELECT +
                     (companyScope.isPresent() ? "WHERE u.company_id = ? " : "") +
                     "ORDER BY u.id";
        if (companyScope.isPresent()) {
            return jdbc.query(sql, (rs, rowNum) -> mapUserRow(rs), companyScope.getAsLong());
        }
        return jdbc.query(sql, (rs, rowNum) -> mapUserRow(rs));
    }

    public BigDecimal getDefaultPlatformFeePer10000Shares() {
        return platformFeePolicy.getDefaultRatePer10000Shares();
    }

    public UserAdminDto getUser(@NotNull Long userId) {
        OptionalLong companyScope = tenantScopeService.currentCompanyScope();
        String sql = USER_SELECT +
                     "WHERE u.id = ? " +
                     (companyScope.isPresent() ? "AND u.company_id = ?" : "");
        List<UserAdminDto> list = companyScope.isPresent()
                ? jdbc.query(sql, (rs, rowNum) -> mapUserRow(rs), userId, companyScope.getAsLong())
                : jdbc.query(sql, (rs, rowNum) -> mapUserRow(rs), userId);
        if (list.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在: " + userId);
        }
        return list.get(0);
    }

    @Transactional
    public UserAdminDto createUser(UserCreateRequest request) {
        tenantScopeService.requirePlatformAdmin();
        if (request == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "请求不能为空");
        }
        if (request.isPlatformFeeRateSpecified()) {
            platformFeePolicy.validateOverridePer10000Shares(
                    requestedPlatformFeePer10000Shares(request));
        }
        rejectBrokerBindingFields(request);
        if (request.getUserId() == null || request.getUserId().isBlank()
                || request.getUsername() == null || request.getUsername().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "登录 ID 和用户表示名不能为空");
        }
        Long companyId = request.getCompanyId();
        validateCompanyAssignment(companyId);
        String loginId = request.getUserId().trim();
        if (existsByUserId(loginId)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "登录 ID 已存在");
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "密码不能为空");
        }
        String username = request.getUsername().trim();
        PasswordPolicy.validateUserPassword(request.getPassword(), username, loginId);

        String hashed = passwordEncoder.encode(request.getPassword());

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (user_id, user_name, password_hash, role, company_id, platform_fee_per_10000_shares_units, enabled, created_at, updated_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, 1, NOW(), NOW())",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, loginId);
            ps.setString(2, username);
            ps.setString(3, hashed);
            ps.setString(4, "ROLE_TRADER");
            ps.setLong(5, companyId);
            BigDecimal ratePer10000Shares = requestedPlatformFeePer10000Shares(request);
            if (ratePer10000Shares == null) {
                ps.setNull(6, java.sql.Types.BIGINT);
            } else {
                ps.setLong(6, platformFeePolicy.toStorageUnitsPer10000Shares(ratePer10000Shares));
            }
            return ps;
        }, keyHolder);

        Number key = keyHolder.getKey();
        if (key == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "创建用户失败");
        }
        Long userId = key.longValue();
        UserAdminDto created = getUser(userId);
        auditLogger.logOperation(
                null,
                currentUsername(),
                "CREATE_USER_WITH_COMPANY",
                "USER",
                userId,
                created.getUsername(),
                null,
                companyId,
                "创建用户并分配公司 Scope",
                null,
                "/users",
                "POST",
                201,
                null);
        BigDecimal requestedRatePer10000Shares = requestedPlatformFeePer10000Shares(request);
        if (requestedRatePer10000Shares != null) {
            auditLogger.logOperation(
                    null,
                    currentUsername(),
                    "SET_USER_PLATFORM_FEE",
                    "USER",
                    userId,
                    created.getUsername(),
                    null,
                    requestedRatePer10000Shares,
                    "创建用户时设置专属平台手续费",
                    null,
                    "/users",
                    "POST",
                    201,
                    null);
        }
        return created;
    }

    @Transactional
    public UserAdminDto updateUser(Long userId, UserCreateRequest request) {
        tenantScopeService.requirePlatformAdmin();
        if (request == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "请求不能为空");
        }
        rejectBrokerBindingFields(request);
        if (request.getUserId() == null || request.getUsername() == null
                || request.getUsername().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "登录 ID 和用户表示名不能为空");
        }
        Long companyId = request.getCompanyId();
        validateCompanyAssignment(companyId);
        UserAdminDto existing = getUser(userId);
        boolean platformFeeSpecified = request.isPlatformFeeRateSpecified();
        BigDecimal platformFeePer10000Shares = platformFeeSpecified
                ? requestedPlatformFeePer10000Shares(request)
                : existing.getPlatformFeePer10000Shares();
        if (platformFeeSpecified) {
            platformFeePolicy.validateOverridePer10000Shares(platformFeePer10000Shares);
        }
        Long platformFeeUnits = platformFeePer10000Shares == null
                ? null
                : platformFeePolicy.toStorageUnitsPer10000Shares(platformFeePer10000Shares);
        if (request.getUserId().isBlank()
                || !Objects.equals(existing.getLoginId(), request.getUserId().trim())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "登录 ID 创建后不可修改");
        }
        if (!Objects.equals(existing.getCompanyId(), companyId) && hasCurrentBrokerAccountBinding(userId)) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "请先在用户账户绑定页面解除绑定，再变更用户所属公司");
        }
        boolean enabled = existing.getDeleteFlag() == 0;

        StringBuilder sql = new StringBuilder(
                "UPDATE users SET user_name = ?, company_id = ?, role = ?, enabled = ?, " +
                        "platform_fee_per_10000_shares_units = ?, updated_at = NOW()");
        if (request.getPassword() != null && !request.getPassword().isBlank()) {
            sql.append(", password_hash = ?, auth_version = auth_version + 1");
        }
        sql.append(" WHERE id = ?");

        String username = request.getUsername();
        String role = existing.getRole();
        String password = request.getPassword();
        if (password != null && !password.isBlank()) {
            PasswordPolicy.validateUserPassword(
                    password, username, existing.getLoginId());
            Object[] args = new Object[]{
                    username, companyId, role, enabled, platformFeeUnits,
                    passwordEncoder.encode(password), userId};
            jdbc.update(sql.toString(), args);
        } else {
            Object[] args = new Object[]{
                    username, companyId, role, enabled, platformFeeUnits, userId};
            jdbc.update(sql.toString(), args);
        }

        UserAdminDto updated = getUser(userId);
        if (!Objects.equals(existing.getCompanyId(), companyId)) {
            auditLogger.logOperation(
                    null,
                    currentUsername(),
                    "ASSIGN_USER_COMPANY",
                    "USER",
                    userId,
                    updated.getUsername(),
                    existing.getCompanyId(),
                    companyId,
                    "更新用户公司 Scope",
                    null,
                    "/users/" + userId,
                    "PUT",
                    200,
                    null);
        }
        if (!sameRate(existing.getPlatformFeePer10000Shares(), platformFeePer10000Shares)) {
            auditLogger.logOperation(
                    null,
                    currentUsername(),
                    "UPDATE_USER_PLATFORM_FEE",
                    "USER",
                    userId,
                    updated.getUsername(),
                    existing.getPlatformFeePer10000Shares(),
                    platformFeePer10000Shares,
                    "更新用户专属平台手续费",
                    null,
                    "/users/" + userId,
                    "PUT",
                    200,
                    null);
        }
        return updated;
    }

    @Transactional
    public void changePassword(Long userId, String password) {
        tenantScopeService.requirePlatformAdmin();
        if (password == null || password.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "密码不能为空");
        }
        UserAdminDto target = getUser(userId);
        PasswordPolicy.validateUserPassword(password, target.getUsername(), target.getLoginId());
        jdbc.update(
                "UPDATE users SET password_hash = ?, auth_version = auth_version + 1, updated_at = NOW() WHERE id = ?",
                passwordEncoder.encode(password),
                userId);
    }

    @Transactional
    public void setEnabled(Long userId, boolean enabled) {
        tenantScopeService.requirePlatformAdmin();
        if (!enabled) {
            int updated = jdbc.update(
                    "UPDATE users SET enabled = 0, updated_at = NOW() " +
                    "WHERE id = ? AND role <> 'ROLE_SUPER_ADMIN'",
                    userId);
            if (updated == 1) return;
            if (!existsByUserId(userId)) {
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在: " + userId);
            }
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "超级管理员不能通过普通用户状态接口停用");
        }
        if (!existsByUserId(userId)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在: " + userId);
        }
        jdbc.update("UPDATE users SET enabled = ?, updated_at = NOW() WHERE id = ?", enabled, userId);
    }

    private boolean existsByUserId(String userId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(1) FROM users WHERE user_id = ?", Integer.class, userId);
        return count != null && count > 0;
    }

    private void validateCompanyAssignment(Long companyId) {
        if (companyId == null || companyId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "必须指定有效的所属公司");
        }
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM t_company WHERE id = ? AND is_active = 1",
                Integer.class,
                companyId);
        if (count == null || count == 0) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "所属公司不存在或未启用");
        }
    }

    private boolean existsByUserId(Long userId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(1) FROM users WHERE id = ?", Integer.class, userId);
        return count != null && count > 0;
    }

    private boolean hasCurrentBrokerAccountBinding(Long userId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM t_user_broker_account_binding WHERE user_id = ?",
                Integer.class,
                userId);
        return count != null && count > 0;
    }

    private void rejectBrokerBindingFields(UserCreateRequest request) {
        boolean hasAccountUserId = request.getAccountUserId() != null
                && !request.getAccountUserId().isBlank();
        boolean hasBrokerName = request.getBrokerName() != null
                && !request.getBrokerName().isBlank();
        if (hasAccountUserId || hasBrokerName) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "用户管理接口不处理券商账户绑定，请使用券商账户管理接口");
        }
    }

    private UserAdminDto mapUserRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        UserAdminDto dto = new UserAdminDto();
        dto.setUserId(rs.getLong("user_id"));
        dto.setLoginId(rs.getString("login_id"));
        dto.setUsername(rs.getString("username"));
        dto.setRole(rs.getString("role"));
        dto.setDeleteFlag(rs.getBoolean("enabled") ? 0 : 1);
        Number companyId = (Number) rs.getObject("company_id");
        dto.setCompanyId(companyId == null ? null : companyId.longValue());
        dto.setCompanyName(rs.getString("company_name"));
        String accountNo = rs.getString("account_user_id");
        dto.setAccountUserId(accountNo == null ? null : BrokerAccountDto.maskAccountNo(accountNo));
        dto.setBrokerName(rs.getString("broker_name"));
        Number feeUnits = (Number) rs.getObject("platform_fee_units");
        dto.setPlatformFeePer10000Shares(feeUnits == null
                ? null
                : platformFeePolicy.fromStorageUnitsPer10000Shares(feeUnits.longValue()));
        dto.setDefaultPlatformFeePer10000Shares(platformFeePolicy.getDefaultRatePer10000Shares());
        return dto;
    }

    private BigDecimal requestedPlatformFeePer10000Shares(UserCreateRequest request) {
        try {
            return request.getRequestedPlatformFeePer10000Shares();
        } catch (IllegalStateException exception) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, exception.getMessage());
        }
    }

    private String currentUsername() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? null : authentication.getName();
    }

    private boolean sameRate(BigDecimal first, BigDecimal second) {
        return first == null ? second == null : second != null && first.compareTo(second) == 0;
    }
}
