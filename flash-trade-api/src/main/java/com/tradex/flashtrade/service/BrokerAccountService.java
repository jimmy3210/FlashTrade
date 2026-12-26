package com.tradex.flashtrade.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.security.core.context.SecurityContextHolder;

import com.tradex.flashtrade.broker.tastytrade.TastytradeRestClient;
import com.tradex.flashtrade.broker.tastytrade.TastytradeTokenService;
import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.admin.BrokerAccountRequest;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.security.TenantScopeService;

import jakarta.validation.constraints.NotNull;

@Service
@Validated
public class BrokerAccountService {

    private static final List<String> VALID_ENVIRONMENTS = List.of("LIVE", "SANDBOX", "MOCK");
    private static final List<String> VALID_ACCOUNT_TYPES = List.of("CASH", "MARGIN");
    private static final List<String> VALID_STATUSES = List.of("ACTIVE", "SUSPENDED", "CLOSED");

    private final JdbcTemplate jdbc;
    private final TenantScopeService tenantScopeService;
    private final BrokerConfigService brokerConfigService;
    private final TastytradeTokenService tastytradeTokenService;
    private final TastytradeRestClient tastytradeRestClient;
    private final TastytradeAccountOAuthCredentialStore tastytradeCredentialStore;
    private final BrokerAccountCredentialStore brokerAccountCredentialStore;
    private final AuditLogger auditLogger;

    @Autowired
    public BrokerAccountService(
            JdbcTemplate jdbc,
            TenantScopeService tenantScopeService,
            BrokerConfigService brokerConfigService,
            TastytradeTokenService tastytradeTokenService,
            TastytradeRestClient tastytradeRestClient,
            TastytradeAccountOAuthCredentialStore tastytradeCredentialStore,
            BrokerAccountCredentialStore brokerAccountCredentialStore,
            AuditLogger auditLogger) {
        this.jdbc = jdbc;
        this.tenantScopeService = tenantScopeService;
        this.brokerConfigService = brokerConfigService;
        this.tastytradeTokenService = tastytradeTokenService;
        this.tastytradeRestClient = tastytradeRestClient;
        this.tastytradeCredentialStore = tastytradeCredentialStore;
        this.brokerAccountCredentialStore = brokerAccountCredentialStore;
        this.auditLogger = auditLogger;
    }

    public BrokerAccountService(JdbcTemplate jdbc, TenantScopeService tenantScopeService) {
        this.jdbc = jdbc;
        this.tenantScopeService = tenantScopeService;
        this.brokerConfigService = null;
        this.tastytradeTokenService = null;
        this.tastytradeRestClient = null;
        this.tastytradeCredentialStore = null;
        this.brokerAccountCredentialStore = null;
        this.auditLogger = null;
    }

    public List<BrokerAccountDto> listAccounts() {
        OptionalLong companyScope = tenantScopeService.currentCompanyScope();
        String sql = accountSelect(companyScope.isPresent())
                + (companyScope.isPresent() ? "WHERE a.company_id = ? " : "")
                + "ORDER BY a.id";
        if (companyScope.isPresent()) {
            return jdbc.query(sql, this::mapRow, companyScope.getAsLong());
        }
        return jdbc.query(sql, this::mapRow);
    }

    public BrokerAccountDto getAccount(@NotNull Long accountId) {
        OptionalLong companyScope = tenantScopeService.currentCompanyScope();
        String sql = accountSelect(companyScope.isPresent())
                + "WHERE a.id = ? "
                + (companyScope.isPresent() ? "AND a.company_id = ?" : "");
        List<BrokerAccountDto> list = companyScope.isPresent()
                ? jdbc.query(sql, this::mapRow, accountId, companyScope.getAsLong())
                : jdbc.query(sql, this::mapRow, accountId);
        if (list.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "券商账户不存在: " + accountId);
        }
        return list.get(0);
    }

    public String revealAccountNumber(@NotNull Long accountId) {
        tenantScopeService.requirePlatformAdmin();
        return getAccount(accountId).getAccountNo();
    }

    @Transactional
    public BrokerAccountDto createAccount(BrokerAccountRequest request) {
        tenantScopeService.requirePlatformAdmin();
        validateBrokerAccountRequest(request);
        Long brokerId = resolveBrokerId(request.getBrokerName());
        validateCompanyId(request.getCompanyId());
        validateDevAccountId(request.getDevAccountId(), brokerId, null);

        if (existsAccountForBrokerAndNumber(brokerId, request.getAccountNo())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "券商账户号已存在");
        }
        PendingTastytradeCredentials pendingCredentials =
                validateTastytradeCredentials(request, request.getAccountNo(), null);
        validateTradierAccessToken(request);
        validateEtradeCredentials(request, false);
        validateBinanceStocksCredentials(request, false);

        try {
            jdbc.update("INSERT INTO t_broker_account " +
                            "(company_id, broker_id, account_no, account_type, status, dev_account_id, api_environment, created_at) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, NOW())",
                    request.getCompanyId(), brokerId, request.getAccountNo(), request.getAccountType(),
                    request.getStatus(), request.getDevAccountId(), request.getApiEnvironment());
        } catch (DuplicateKeyException exception) {
            throw duplicateAccountException();
        }
        BrokerAccountDto created = getLatestAccountByBrokerAndNumber(brokerId, request.getAccountNo());
        saveTastytradeCredentials(created.getId(), pendingCredentials, "CREATE", "POST");
        saveTradierAccessToken(created, request);
        saveEtradeCredentials(created, request);
        saveBinanceStocksCredentials(created, request);
        return created;
    }

    @Transactional
    public BrokerAccountDto updateAccount(Long accountId, BrokerAccountRequest request) {
        tenantScopeService.requirePlatformAdmin();
        validateBrokerAccountRequest(request);
        BrokerAccountDto existing = getAccount(accountId);
        String existingAccountNo = existing.getAccountNo();
        if (!existingAccountNo.equals(request.getAccountNo())
                && !BrokerAccountDto.maskAccountNo(existingAccountNo).equals(request.getAccountNo())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "券商账户号为只读字段，不能修改");
        }
        if (request.getCompanyId() == null || !request.getCompanyId().equals(existing.getCompanyId())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "账户所属公司创建后不可修改");
        }
        Long brokerId = resolveBrokerId(request.getBrokerName());
        if (!brokerId.equals(existing.getBrokerId())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "券商账户创建成功后绑定的券商不可修改；如需其他券商，请创建独立账户");
        }
        String existingEnvironment = existing.getApiEnvironment();
        if (existingEnvironment == null || existingEnvironment.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "券商账户缺少有效的 API 环境配置；请按受控数据修复流程处理");
        }
        if (!normalizeEnvironment(existingEnvironment).equals(request.getApiEnvironment())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "券商账户创建成功后绑定的 API 环境不可修改；如需其他环境，请创建独立账户");
        }
        validateDevAccountId(request.getDevAccountId(), brokerId, existing.getDevAccountId());
        PendingTastytradeCredentials pendingCredentials =
                validateTastytradeCredentials(request, existingAccountNo, existing);
        validateTradierAccessToken(request);
        validateEtradeCredentials(request, true);
        validateBinanceStocksCredentials(request, true);

        try {
            jdbc.update("UPDATE t_broker_account SET account_type = ?, status = ?, dev_account_id = ? WHERE id = ?",
                    request.getAccountType(), request.getStatus(), request.getDevAccountId(), accountId);
        } catch (DuplicateKeyException exception) {
            throw duplicateAccountException();
        }
        if ("CLOSED".equals(request.getStatus())
                || !"TASTYTRADE".equalsIgnoreCase(request.getBrokerName())) {
            deleteTastytradeCredentials(accountId, existingAccountNo, "UPDATE");
        } else {
            saveTastytradeCredentials(accountId, pendingCredentials, "UPDATE", "PUT");
        }
        saveTradierAccessToken(getAccount(accountId), request);
        saveEtradeCredentials(getAccount(accountId), request);
        saveBinanceStocksCredentials(getAccount(accountId), request);
        return getAccount(accountId);
    }

    @Transactional
    public void deleteAccount(Long accountId) {
        tenantScopeService.requirePlatformAdmin();
        BrokerAccountDto existing = getAccount(accountId);
        deleteTastytradeCredentials(accountId, existing.getAccountNo(), "DELETE");
        if (brokerAccountCredentialStore != null) {
            for (String environment : List.of("MOCK", "SANDBOX", "LIVE")) {
                brokerAccountCredentialStore.deleteCredential(
                        accountId, environment, "ACCESS_TOKEN");
                brokerAccountCredentialStore.deleteCredential(
                        accountId, environment, "TOKEN_SECRET");
                brokerAccountCredentialStore.deleteCredential(
                        accountId, environment, "API_KEY");
                brokerAccountCredentialStore.deleteCredential(
                        accountId, environment, "API_SECRET");
            }
        }
        if (existing.getStatus() != null && existing.getStatus().equals("CLOSED")) {
            return;
        }
        jdbc.update("UPDATE t_broker_account SET status = 'CLOSED' WHERE id = ?", accountId);
    }

    /**
     * 获取用户当前绑定的券商账户
     */
    public BrokerAccountDto getCurrentAccountForUser(@NotNull Long userId) {
        return findCurrentAccountForUser(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "用户未绑定券商账户: " + userId));
    }

    public Optional<BrokerAccountDto> findCurrentAccountForUser(@NotNull Long userId) {
        OptionalLong companyScope = tenantScopeService.currentCompanyScopeForUser(userId);
        String sql = "SELECT a.id, a.company_id, c.name AS company_name, a.broker_id, " +
                     "b.broker_code, b.broker_name, " +
                     "a.account_no, a.account_type, a.status, a.dev_account_id, a.api_environment, " +
                     "u_bind.user_name AS current_binding_user, " +
                     "u_bind.id AS current_binding_user_id " +
                     "FROM t_broker_account a " +
                     "JOIN t_user_broker_account_binding binding ON a.id = binding.broker_account_id " +
                     "JOIN users u_bind ON binding.user_id = u_bind.id " +
                     "JOIN t_company c ON c.id = a.company_id AND c.is_active = 1 " +
                     "LEFT JOIN t_broker b ON a.broker_id = b.id " +
                     "WHERE u_bind.id = ? AND u_bind.enabled = 1 AND a.company_id = u_bind.company_id " +
                     "AND (SELECT COUNT(1) FROM t_user_broker_account_binding other_binding " +
                     "WHERE other_binding.broker_account_id = a.id) = 1 " +
                     (companyScope.isPresent() ? "AND a.company_id = ?" : "");
        List<BrokerAccountDto> list = companyScope.isPresent()
                ? jdbc.query(sql, this::mapRow, userId, companyScope.getAsLong())
                : jdbc.query(sql, this::mapRow, userId);
        return list.stream().findFirst();
    }

    public List<BrokerAccountDto> getActiveBoundTastytradeAccountsForSync() {
        String sql = "SELECT a.id, a.company_id, c.name AS company_name, a.broker_id, " +
                     "b.broker_code, b.broker_name, a.account_no, a.account_type, a.status, " +
                     "a.dev_account_id, a.api_environment, u_bind.user_name AS current_binding_user, " +
                     "u_bind.id AS current_binding_user_id " +
                     "FROM t_broker_account a " +
                     "JOIN t_user_broker_account_binding binding ON a.id = binding.broker_account_id " +
                     "JOIN users u_bind ON binding.user_id = u_bind.id " +
                     "JOIN t_company c ON c.id = a.company_id AND c.is_active = 1 " +
                     "JOIN t_broker b ON a.broker_id = b.id " +
                     "WHERE b.broker_code = 'TASTYTRADE' AND a.status = 'ACTIVE' " +
                     "AND u_bind.enabled = 1 AND a.company_id = u_bind.company_id " +
                     "AND (SELECT COUNT(1) FROM t_user_broker_account_binding other_binding " +
                     "WHERE other_binding.broker_account_id = a.id) = 1 " +
                     "ORDER BY a.id";
        return jdbc.query(sql, this::mapRow);
    }

    public Optional<BrokerAccountDto> findActiveBoundTastytradeAccountForSync(
            Long userId, String accountNo) {
            String sql = "SELECT a.id, a.company_id, c.name AS company_name, a.broker_id, " +
                     "b.broker_code, b.broker_name, a.account_no, a.account_type, a.status, " +
                     "a.dev_account_id, a.api_environment, u_bind.user_name AS current_binding_user, " +
                     "u_bind.id AS current_binding_user_id " +
                     "FROM t_broker_account a " +
                     "JOIN t_user_broker_account_binding binding ON a.id = binding.broker_account_id " +
                     "JOIN users u_bind ON binding.user_id = u_bind.id " +
                         "JOIN t_company c ON c.id = a.company_id AND c.is_active = 1 " +
                     "JOIN t_broker b ON a.broker_id = b.id " +
                     "WHERE u_bind.id = ? AND a.account_no = ? " +
                     "AND b.broker_code = 'TASTYTRADE' AND a.status = 'ACTIVE' " +
                         "AND u_bind.enabled = 1 AND a.company_id = u_bind.company_id " +
                     "AND (SELECT COUNT(1) FROM t_user_broker_account_binding other_binding " +
                     "WHERE other_binding.broker_account_id = a.id) = 1";
        List<BrokerAccountDto> list = jdbc.query(sql, this::mapRow, userId, accountNo);
        return list.stream().findFirst();
    }

    public BrokerMode getTastytradeModeForAccount(String accountNo) {
        List<String> environments = jdbc.query(
                "SELECT a.api_environment FROM t_broker_account a " +
                        "JOIN t_broker b ON a.broker_id = b.id " +
                        "WHERE b.broker_code = 'TASTYTRADE' AND a.account_no = ?",
                (rs, rowNum) -> rs.getString("api_environment"),
                accountNo);
        if (environments.size() != 1) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade 账户环境配置缺失或不唯一");
        }
        return toTastytradeMode(environments.get(0));
    }

    public BrokerMode getTradierModeForAccount(String accountNo) {
        List<String> environments = jdbc.query(
                "SELECT a.api_environment FROM t_broker_account a " +
                        "JOIN t_broker b ON a.broker_id = b.id " +
                        "WHERE b.broker_code = 'TRADIER' AND a.account_no = ?",
                (rs, rowNum) -> rs.getString("api_environment"),
                accountNo);
        if (environments.size() != 1) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tradier 账户环境配置缺失或不唯一");
        }
        return toTastytradeMode(environments.get(0));
    }

    public BrokerMode getEtradeModeForAccount(String accountNo) {
        List<String> environments = jdbc.query(
                "SELECT a.api_environment FROM t_broker_account a " +
                        "JOIN t_broker b ON a.broker_id = b.id " +
                        "WHERE b.broker_code = 'ETRADE' AND a.account_no = ?",
                (rs, rowNum) -> rs.getString("api_environment"),
                accountNo);
        if (environments.size() != 1) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "E*TRADE 账户环境配置缺失或不唯一");
        }
        return toEtradeMode(environments.get(0));
    }

    public BrokerMode getBinanceStocksModeForAccount(String accountNo) {
        List<String> environments = jdbc.query(
                "SELECT a.api_environment FROM t_broker_account a " +
                        "JOIN t_broker b ON a.broker_id = b.id " +
                        "WHERE b.broker_code = 'BINANCE_STOCKS' AND a.account_no = ?",
                (rs, rowNum) -> rs.getString("api_environment"),
                accountNo);
        if (environments.size() != 1) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Binance Stocks 账户环境配置缺失或不唯一");
        }
        return toBinanceStocksMode(environments.get(0));
    }

    public String getTradierAccessTokenForAccount(String accountNo, BrokerMode mode) {
        if (mode != BrokerMode.SANDBOX && mode != BrokerMode.PRODUCTION) {
            throw new BusinessException(
                    ErrorCode.BROKER_UNAVAILABLE,
                    "Tradier 账户 API 环境不支持外部凭证");
        }
        if (brokerAccountCredentialStore == null) {
            throw new BusinessException(
                    ErrorCode.BROKER_UNAVAILABLE,
                    "Tradier 账户凭证存储不可用");
        }
        String environment = mode == BrokerMode.SANDBOX ? "SANDBOX" : "LIVE";
        return brokerAccountCredentialStore.getAccessTokenForBrokerAccount(
                "TRADIER",
                accountNo,
                environment,
                "ACCESS_TOKEN");
    }

    /**
     * 为用户切换或设置当前绑定的券商账户
     * 同一个账户只能被一个用户绑定，已被其他用户绑定时拒绝切换
     */
    @Transactional
    public BrokerAccountDto setCurrentAccountForUser(@NotNull Long userId, @NotNull Long accountId) {
        tenantScopeService.requirePlatformAdmin();
        validateBindableUserId(userId);
        BrokerAccountDto account = getAccount(accountId);
        requireTastytradeMode(account.getBrokerCode(), account.getApiEnvironment());
        requireTradierMode(account.getBrokerCode(), account.getApiEnvironment());
        requireEtradeMode(account.getBrokerCode(), account.getApiEnvironment());
        requireBinanceStocksMode(account.getBrokerCode(), account.getApiEnvironment());

        // 验证账户必须为 ACTIVE 状态
        if (account.getStatus() != null && !account.getStatus().equals("ACTIVE")) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "券商账户非活跃状态，无法绑定: " + account.getStatus());
        }

        Integer sameCompanyAccount = jdbc.queryForObject(
                "SELECT COUNT(1) FROM t_broker_account a " +
                        "JOIN users u_target ON u_target.id = ? " +
                        "JOIN t_company c ON c.id = a.company_id AND c.is_active = 1 " +
                        "WHERE a.id = ? AND a.company_id = u_target.company_id " +
                        "AND u_target.enabled = 1",
                Integer.class, userId, accountId);
        if (sameCompanyAccount == null || sameCompanyAccount == 0) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "券商账户与目标用户不属于同一公司");
        }

        // Check the account's unique current binding before replacing the target user's binding.
        List<Map<String, Object>> boundUsers = jdbc.queryForList(
                "SELECT user_id FROM t_user_broker_account_binding " +
                        "WHERE broker_account_id = ? AND user_id != ?",
                accountId, userId);
        if (!boundUsers.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "该券商账户已被其他用户绑定");
        }

        Long currentAccountId = currentBrokerAccountId(userId);
        if (accountId.equals(currentAccountId)) {
            return getAccount(accountId);
        }

        jdbc.update("DELETE FROM t_user_broker_account_binding WHERE user_id = ?", userId);
        try {
            jdbc.update(
                    "INSERT INTO t_user_broker_account_binding (user_id, broker_account_id) VALUES (?, ?)",
                    userId,
                    accountId);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "绑定关系已变化，请刷新后重试");
        }

        return getAccount(accountId);
    }

    @Transactional
    public void unbindCurrentAccountForUser(@NotNull Long userId, @NotNull Long accountId) {
        tenantScopeService.requirePlatformAdmin();

        List<Map<String, Object>> users = jdbc.queryForList(
                "SELECT id FROM users WHERE id = ?",
                userId);
        if (users.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在: " + userId);
        }

        Long currentAccountId = currentBrokerAccountId(userId);
        if (currentAccountId == null) {
            return;
        }
        if (!currentAccountId.equals(accountId)) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "用户当前绑定已变化，请刷新后重试");
        }

        int updated = jdbc.update(
                "DELETE FROM t_user_broker_account_binding WHERE user_id = ? AND broker_account_id = ?",
                userId, accountId);
        if (updated != 1) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "用户当前绑定已变化，请刷新后重试");
        }
    }

    private Long currentBrokerAccountId(Long userId) {
        List<Map<String, Object>> bindings = jdbc.queryForList(
                "SELECT broker_account_id FROM t_user_broker_account_binding WHERE user_id = ?",
                userId);
        if (bindings.isEmpty()) {
            return null;
        }
        Object accountId = bindings.get(0).get("broker_account_id");
        if (!(accountId instanceof Number number)) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "当前绑定记录无效");
        }
        return number.longValue();
    }

    private void validateBrokerAccountRequest(BrokerAccountRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "请求不能为空");
        }
        String brokerName = request.getBrokerName() == null
                ? "" : request.getBrokerName().trim().toUpperCase(Locale.ROOT);
        boolean tastytrade = "TASTYTRADE".equals(brokerName);
        boolean tradier = "TRADIER".equals(brokerName);
        boolean etrade = "ETRADE".equals(brokerName);
        boolean binanceStocks = "BINANCE_STOCKS".equals(brokerName);
        if (tastytrade
                && (request.getApiEnvironment() == null || request.getApiEnvironment().isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade 账户必须明确指定 API 环境");
        }
        if (tradier
                && (request.getApiEnvironment() == null || request.getApiEnvironment().isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tradier 账户必须明确指定 API 环境");
        }
        if (etrade
                && (request.getApiEnvironment() == null || request.getApiEnvironment().isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "E*TRADE 账户必须明确指定 API 环境");
        }
        if (binanceStocks
                && (request.getApiEnvironment() == null || request.getApiEnvironment().isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Binance Stocks 账户必须明确指定 API 环境");
        }
        String requestedEnvironment = request.getApiEnvironment();
        if (!tastytrade && !tradier && !binanceStocks
                && (requestedEnvironment == null || requestedEnvironment.isBlank())) {
            requestedEnvironment = "MOCK";
        }
        String env = normalizeEnvironment(requestedEnvironment);
        if (!VALID_ENVIRONMENTS.contains(env)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "无效的 API 环境：" + request.getApiEnvironment());
        }
        if (tastytrade) {
            requireTastytradeMode(brokerName, env);
        } else if (tradier) {
            requireTradierMode(brokerName, env);
        } else if (etrade) {
            requireEtradeMode(brokerName, env);
        } else if (binanceStocks) {
            requireBinanceStocksMode(brokerName, env);
        } else if (!"MOCK".equals(env)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "当前仅 Tastytrade/Tradier 支持 LIVE；E*TRADE 当前仅支持 Sandbox；Binance Stocks 当前仅支持 LIVE；其他券商尚未接入");
        }
        request.setApiEnvironment(env);

        String type = normalizeAccountType(request.getAccountType());
        if (!VALID_ACCOUNT_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "无效的账户类型：" + request.getAccountType());
        }
        request.setAccountType(type);

        String status = normalizeStatus(request.getStatus());
        if (!VALID_STATUSES.contains(status)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "无效的账户状态：" + request.getStatus());
        }
        request.setStatus(status);
    }

    private String normalizeEnvironment(String environment) {
        if (environment == null || environment.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "API 环境不能为空");
        }
        return environment.trim().toUpperCase(Locale.ROOT);
    }

    private void requireTastytradeMode(String brokerName, String environment) {
        if (!"TASTYTRADE".equalsIgnoreCase(brokerName) || brokerConfigService == null) {
            return;
        }
        brokerConfigService.requireAccountMode(brokerName, toTastytradeMode(environment));
    }

    private void requireTradierMode(String brokerName, String environment) {
        if (!"TRADIER".equalsIgnoreCase(brokerName) || brokerConfigService == null) {
            return;
        }
        brokerConfigService.requireAccountMode(brokerName, toTastytradeMode(environment));
    }

    private void requireEtradeMode(String brokerName, String environment) {
        if (!"ETRADE".equalsIgnoreCase(brokerName) || brokerConfigService == null) {
            return;
        }
        brokerConfigService.requireAccountMode(brokerName, toEtradeMode(environment));
    }

    private void requireBinanceStocksMode(String brokerName, String environment) {
        if (!"BINANCE_STOCKS".equalsIgnoreCase(brokerName)
                || brokerConfigService == null) {
            return;
        }
        brokerConfigService.requireAccountMode(
                brokerName,
                toBinanceStocksMode(environment));
    }

    private void validateTradierAccessToken(BrokerAccountRequest request) {
        if (!"TRADIER".equalsIgnoreCase(request.getBrokerName())) {
            return;
        }
        if ("MOCK".equals(request.getApiEnvironment())) {
            return;
        }
        if (request.getTradierAccessToken() == null
                || request.getTradierAccessToken().isBlank()) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "Tradier " + request.getApiEnvironment() + " 账户必须填写 Access Token");
        }
    }

    private void validateEtradeCredentials(
            BrokerAccountRequest request,
            boolean allowPreserveExisting) {
        if (!"ETRADE".equalsIgnoreCase(request.getBrokerName())) {
            return;
        }
        if ("MOCK".equals(request.getApiEnvironment())) {
            if (hasText(request.getEtradeAccessToken())
                    || hasText(request.getEtradeTokenSecret())) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                        "MOCK 环境不接受 E*TRADE OAuth 凭证");
            }
            return;
        }
        boolean hasAccessToken = hasText(request.getEtradeAccessToken());
        boolean hasTokenSecret = hasText(request.getEtradeTokenSecret());
        if (allowPreserveExisting && !hasAccessToken && !hasTokenSecret) {
            return;
        }
        if (hasAccessToken != hasTokenSecret) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "E*TRADE " + request.getApiEnvironment()
                            + " 账户必须同时填写 Access Token 和 Token Secret");
        }
        if (!hasAccessToken) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "E*TRADE " + request.getApiEnvironment()
                            + " 账户必须填写 Access Token 和 Token Secret");
        }
    }

    private void validateBinanceStocksCredentials(
            BrokerAccountRequest request,
            boolean allowPreserveExisting) {
        if (!"BINANCE_STOCKS".equalsIgnoreCase(request.getBrokerName())) {
            return;
        }
        if ("MOCK".equals(request.getApiEnvironment())) {
            if (hasText(request.getBinanceStocksApiKey())
                    || hasText(request.getBinanceStocksSecretKey())) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                        "MOCK 环境不接受 Binance Stocks API 凭证");
            }
            return;
        }
        boolean hasApiKey = hasText(request.getBinanceStocksApiKey());
        boolean hasSecretKey = hasText(request.getBinanceStocksSecretKey());
        if (allowPreserveExisting && !hasApiKey && !hasSecretKey) {
            return;
        }
        if (hasApiKey != hasSecretKey) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Binance Stocks " + request.getApiEnvironment()
                            + " 账户必须同时填写 API Key 和 Secret Key");
        }
        if (!hasApiKey) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Binance Stocks " + request.getApiEnvironment()
                            + " 账户必须填写 API Key 和 Secret Key");
        }
    }

    private void saveTradierAccessToken(
            BrokerAccountDto account,
            BrokerAccountRequest request) {
        if (brokerAccountCredentialStore == null
                || !"TRADIER".equalsIgnoreCase(request.getBrokerName())
                || "MOCK".equals(request.getApiEnvironment())
                || request.getTradierAccessToken() == null
                || request.getTradierAccessToken().isBlank()) {
            return;
        }

        brokerAccountCredentialStore.saveAccessToken(
                account.getId(),
                "TRADIER",
                request.getApiEnvironment(),
                "ACCESS_TOKEN",
                request.getTradierAccessToken().trim(),
                currentOperatorUsername());
    }

    private void saveEtradeCredentials(
            BrokerAccountDto account,
            BrokerAccountRequest request) {
        if (brokerAccountCredentialStore == null
                || !"ETRADE".equalsIgnoreCase(request.getBrokerName())
                || "MOCK".equals(request.getApiEnvironment())
                || !hasText(request.getEtradeAccessToken())
                || !hasText(request.getEtradeTokenSecret())) {
            return;
        }
        brokerAccountCredentialStore.saveAccessToken(
                account.getId(),
                "ETRADE",
                request.getApiEnvironment(),
                "ACCESS_TOKEN",
                request.getEtradeAccessToken().trim(),
                currentOperatorUsername());
        brokerAccountCredentialStore.saveAccessToken(
                account.getId(),
                "ETRADE",
                request.getApiEnvironment(),
                "TOKEN_SECRET",
                request.getEtradeTokenSecret().trim(),
                currentOperatorUsername());
    }

    private void saveBinanceStocksCredentials(
            BrokerAccountDto account,
            BrokerAccountRequest request) {
        if (brokerAccountCredentialStore == null
                || !"BINANCE_STOCKS".equalsIgnoreCase(request.getBrokerName())
                || "MOCK".equals(request.getApiEnvironment())
                || !hasText(request.getBinanceStocksApiKey())
                || !hasText(request.getBinanceStocksSecretKey())) {
            return;
        }
        brokerAccountCredentialStore.saveAccessToken(
                account.getId(),
                "BINANCE_STOCKS",
                request.getApiEnvironment(),
                "API_KEY",
                request.getBinanceStocksApiKey().trim(),
                currentOperatorUsername());
        brokerAccountCredentialStore.saveAccessToken(
                account.getId(),
                "BINANCE_STOCKS",
                request.getApiEnvironment(),
                "API_SECRET",
                request.getBinanceStocksSecretKey().trim(),
                currentOperatorUsername());
    }

    private String currentOperatorUsername() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || authentication.getName() == null
                ? "system"
                : authentication.getName();
    }

    private BrokerMode toTastytradeMode(String environment) {
        if (environment == null) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "Tastytrade 账户缺少 API 环境配置");
        }
        return switch (environment.trim().toUpperCase(Locale.ROOT)) {
            case "MOCK" -> BrokerMode.MOCK;
            case "SANDBOX" -> BrokerMode.SANDBOX;
            case "LIVE" -> BrokerMode.PRODUCTION;
            default -> throw new BusinessException(ErrorCode.INVALID_STATE,
                    "Tastytrade 账户 API 环境无效");
        };
    }

    private BrokerMode toEtradeMode(String environment) {
        if (environment == null) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "E*TRADE 账户缺少 API 环境配置");
        }
        return switch (environment.trim().toUpperCase(Locale.ROOT)) {
            case "MOCK" -> BrokerMode.MOCK;
            case "SANDBOX" -> BrokerMode.SANDBOX;
            case "LIVE" -> BrokerMode.PRODUCTION;
            default -> throw new BusinessException(ErrorCode.INVALID_STATE,
                    "E*TRADE 账户 API 环境无效");
        };
    }

    private BrokerMode toBinanceStocksMode(String environment) {
        if (environment == null) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "Binance Stocks 账户缺少 API 环境配置");
        }
        return switch (environment.trim().toUpperCase(Locale.ROOT)) {
            case "MOCK" -> BrokerMode.MOCK;
            case "LIVE" -> BrokerMode.PRODUCTION;
            default -> throw new BusinessException(ErrorCode.INVALID_STATE,
                    "Binance Stocks 账户 API 环境无效");
        };
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private PendingTastytradeCredentials validateTastytradeCredentials(
            BrokerAccountRequest request,
            String accountNumber,
            BrokerAccountDto existing) {
        String clientSecret = trimToNull(request.getTastytradeClientSecret());
        String refreshToken = trimToNull(request.getTastytradeRefreshToken());
        boolean hasClientSecret = clientSecret != null;
        boolean hasRefreshToken = refreshToken != null;
        boolean isTastytrade = "TASTYTRADE".equalsIgnoreCase(request.getBrokerName());
        BrokerMode mode = toTastytradeMode(request.getApiEnvironment());

        if (!isTastytrade || mode == BrokerMode.MOCK) {
            if (hasClientSecret || hasRefreshToken) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                        "仅 Tastytrade 的 SANDBOX 或 LIVE 账户可提交 OAuth 凭证");
            }
            return null;
        }
        if ("CLOSED".equals(request.getStatus())) {
            if (hasClientSecret || hasRefreshToken) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                        "关闭状态的券商账户不能设置 Tastytrade OAuth 凭证");
            }
            return null;
        }
        if (!hasClientSecret && !hasRefreshToken) {
            boolean sameExistingEnvironment = existing != null
                    && "TASTYTRADE".equalsIgnoreCase(existing.getBrokerCode())
                    && mode == toTastytradeMode(existing.getApiEnvironment());
            if (sameExistingEnvironment
                    && tastytradeCredentialStore != null
                    && tastytradeCredentialStore.hasCredentials(accountNumber, mode)) {
                return null;
            }
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade " + request.getApiEnvironment()
                            + " 账户必须填写 Client Secret 和 personal Grant Refresh Token");
        }
        if (!hasClientSecret || !hasRefreshToken) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Client Secret 和 personal Grant Refresh Token 必须同时填写");
        }
        if (tastytradeTokenService == null
                || tastytradeRestClient == null
                || tastytradeCredentialStore == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade 账户凭证配置服务不可用");
        }

        tastytradeCredentialStore.assertEncryptionAvailable();
        TastytradeTokenService.CredentialValidation validation =
                tastytradeTokenService.validateCredentials(mode, clientSecret, refreshToken);
        boolean accountAuthorized = tastytradeRestClient.getCustomerAccounts(mode, validation.accessToken())
                .stream()
                .map(item -> item == null || item.getAccount() == null
                        ? null : item.getAccount().getAccountNumber())
                .anyMatch(accountNumber::equals);
        if (!accountAuthorized) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "此 Tastytrade 授权未包含所填写的券商账户");
        }
        return new PendingTastytradeCredentials(mode, clientSecret, validation.refreshToken());
    }

    private void saveTastytradeCredentials(
            Long accountId,
            PendingTastytradeCredentials pendingCredentials,
            String action,
            String method) {
        if (pendingCredentials == null) {
            return;
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED,
                    "无法确认更新 Tastytrade 凭证的管理员身份");
        }
        tastytradeCredentialStore.saveValidatedCredentials(
                accountId,
                pendingCredentials.mode(),
                pendingCredentials.clientSecret(),
                pendingCredentials.refreshToken(),
                authentication.getName());
        if (auditLogger != null) {
            auditLogger.logOperation(
                    null,
                    authentication.getName(),
                    action + "_TASTYTRADE_OAUTH_CREDENTIALS",
                    "BROKER_ACCOUNT",
                    accountId,
                    "Tastytrade " + pendingCredentials.mode().name(),
                    null,
                    null,
                    "更新券商账户 OAuth 凭证（不记录凭证内容）",
                    null,
                    "/admin/broker-accounts/" + accountId,
                    method,
                    200,
                    null);
        }
    }

    private void deleteTastytradeCredentials(Long accountId, String accountNumber, String action) {
        if (tastytradeCredentialStore == null) {
            return;
        }
        int deleted = tastytradeCredentialStore.deleteCredentials(accountId);
        if (deleted > 0 && auditLogger != null) {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            auditLogger.logOperation(
                    null,
                    authentication == null ? null : authentication.getName(),
                    action + "_TASTYTRADE_OAUTH_CREDENTIALS",
                    "BROKER_ACCOUNT",
                    accountId,
                    "Tastytrade " + BrokerAccountDto.maskAccountNo(accountNumber),
                    null,
                    null,
                    "删除券商账户 OAuth 凭证",
                    null,
                    "/admin/broker-accounts/" + accountId,
                    action.equals("DELETE") ? "DELETE" : "PUT",
                    200,
                    null);
        }
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private record PendingTastytradeCredentials(
            BrokerMode mode,
            String clientSecret,
            String refreshToken) {
    }

    private String normalizeAccountType(String accountType) {
        if (accountType == null || accountType.isBlank()) {
            return "CASH";
        }
        return accountType.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return "ACTIVE";
        }
        return status.trim().toUpperCase(Locale.ROOT);
    }

    private Long resolveBrokerId(String brokerName) {
        if (brokerName == null || brokerName.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "券商名称不能为空");
        }
        String normalized = brokerName.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> brokers = jdbc.queryForList(
                "SELECT id FROM t_broker WHERE (LOWER(broker_code) = ? OR LOWER(broker_name) = ?) " +
                        "AND is_active = 1 LIMIT 1",
                normalized, normalized);
        if (brokers.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "未知的券商: " + brokerName);
        }
        return ((Number) brokers.get(0).get("id")).longValue();
    }

    private void validateCompanyId(Long companyId) {
        if (companyId == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "公司 ID 不能为空");
        }
        List<Map<String, Object>> companies = jdbc.queryForList(
                "SELECT id FROM t_company WHERE id = ? AND is_active = 1",
                companyId);
        if (companies.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "所属公司不存在或未启用: " + companyId);
        }
    }

    private void validateBindableUserId(Long userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "用户 ID 不能为空");
        }
        List<Map<String, Object>> users = jdbc.queryForList(
                "SELECT c.id AS active_company_id FROM users u " +
                "LEFT JOIN t_company c ON c.id = u.company_id AND c.is_active = 1 " +
                "WHERE u.id = ? AND u.enabled = 1",
                userId);
        if (users.isEmpty()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在或已停用: " + userId);
        }
        if (!(users.get(0).get("active_company_id") instanceof Number)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "用户未归属有效启用公司: " + userId);
        }
    }

    private void validateDevAccountId(Long devAccountId, Long brokerId, Long existingDevAccountId) {
        if (devAccountId == null) {
            return;
        }
        boolean keepExistingInactiveAccount = devAccountId.equals(existingDevAccountId);
        List<Map<String, Object>> accounts = jdbc.queryForList(
                "SELECT is_active FROM t_broker_dev_account WHERE id = ? AND broker_id = ? FOR UPDATE",
                devAccountId,
                brokerId);
        boolean active = !accounts.isEmpty() && isTruthy(accounts.get(0).get("is_active"));
        if (accounts.isEmpty() || (!active && !keepExistingInactiveAccount)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "开发者账号不存在、未启用或不属于指定券商: " + devAccountId);
        }
    }

    private boolean isTruthy(Object value) {
        return value instanceof Boolean booleanValue
                ? booleanValue
                : value instanceof Number number && number.intValue() != 0;
    }

    private boolean existsAccountForBrokerAndNumber(Long brokerId, String accountNo) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM t_broker_account WHERE broker_id = ? AND account_no = ?", Integer.class,
                brokerId, accountNo);
        return count != null && count > 0;
    }

    private BusinessException duplicateAccountException() {
        return new BusinessException(ErrorCode.INVALID_ARGUMENT,
                "该券商账户号已存在");
    }

    private BrokerAccountDto getLatestAccountByBrokerAndNumber(Long brokerId, String accountNo) {
        String sql = "SELECT a.id, a.company_id, c.name AS company_name, a.broker_id, b.broker_code, b.broker_name, " +
                     "a.account_no, a.account_type, a.status, a.dev_account_id, a.api_environment, " +
                     "u_bind.user_name AS current_binding_user, u_bind.id AS current_binding_user_id " +
                     "FROM t_broker_account a " +
                     "LEFT JOIN t_company c ON a.company_id = c.id " +
                     "LEFT JOIN t_broker b ON a.broker_id = b.id " +
                     "LEFT JOIN t_user_broker_account_binding binding ON a.id = binding.broker_account_id " +
                     "LEFT JOIN users u_bind ON binding.user_id = u_bind.id " +
                     "WHERE a.broker_id = ? AND a.account_no = ? ORDER BY a.id DESC LIMIT 1";
        List<BrokerAccountDto> list = jdbc.query(sql, this::mapRow, brokerId, accountNo);
        if (list.isEmpty()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "创建券商账户后未找到记录");
        }
        return list.get(0);
    }

    private String accountSelect(boolean restrictBindingToAccountCompany) {
        return "SELECT a.id, a.company_id, c.name AS company_name, a.broker_id, b.broker_code, b.broker_name, " +
               "a.account_no, a.account_type, a.status, a.dev_account_id, a.api_environment, " +
               "u_bind.user_name AS current_binding_user, u_bind.id AS current_binding_user_id " +
               "FROM t_broker_account a " +
               "LEFT JOIN t_company c ON a.company_id = c.id " +
               "LEFT JOIN t_broker b ON a.broker_id = b.id " +
               "LEFT JOIN t_user_broker_account_binding binding ON a.id = binding.broker_account_id " +
               "LEFT JOIN users u_bind ON binding.user_id = u_bind.id " +
               (restrictBindingToAccountCompany ? "AND u_bind.company_id = a.company_id " : "");
    }

    @SuppressWarnings("unused")
    private BrokerAccountDto mapRow(ResultSet rs, int ignoredRowNum) throws SQLException {
        BrokerAccountDto dto = new BrokerAccountDto();
        dto.setId(rs.getLong("id"));
        dto.setCompanyId(rs.getLong("company_id"));
        dto.setCompanyName(rs.getString("company_name"));
        dto.setBrokerId(rs.getLong("broker_id"));
        dto.setBrokerCode(rs.getString("broker_code"));
        dto.setBrokerName(rs.getString("broker_name"));
        dto.setAccountNo(rs.getString("account_no"));
        dto.setAccountType(rs.getString("account_type"));
        dto.setStatus(rs.getString("status"));
        dto.setDevAccountId(rs.getObject("dev_account_id") != null ? rs.getLong("dev_account_id") : null);
        dto.setApiEnvironment(rs.getString("api_environment"));
        dto.setCurrentBindingUsername(rs.getString("current_binding_user"));
        dto.setCurrentBindingUserId(rs.getObject("current_binding_user_id", Long.class));
        return dto;
    }
}
