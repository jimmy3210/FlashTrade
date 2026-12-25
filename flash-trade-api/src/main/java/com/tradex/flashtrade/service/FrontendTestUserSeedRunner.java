package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.OperationLog;
import com.tradex.flashtrade.entity.Role;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.repository.OperationLogRepository;
import com.tradex.flashtrade.repository.UserRepository;
import com.tradex.flashtrade.security.PasswordPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Component
@Profile("dev & local-seed")
@ConditionalOnProperty(
        prefix = "app.local-seed.frontend-test-user",
        name = "enabled",
        havingValue = "true")
public class FrontendTestUserSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FrontendTestUserSeedRunner.class);
    private static final String COMPANY_NAME = "FlashTrade Local Test Company";
    private static final String BROKER_CODE = "tastyworks";
    private static final String ACCOUNT_NO = "LOCAL-MOCK-TASTYWORKS-001";

    private final UserRepository userRepository;
    private final OperationLogRepository operationLogRepository;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String passwordFile;

    public FrontendTestUserSeedRunner(
            UserRepository userRepository,
            OperationLogRepository operationLogRepository,
            JdbcTemplate jdbc,
            PasswordEncoder passwordEncoder,
            @Value("${app.local-seed.frontend-test-user.username:ft_frontend_test}") String username,
            @Value("${app.local-seed.frontend-test-user.password-file:/run/secrets/frontend_test_user_password}")
                    String passwordFile) {
        this.userRepository = userRepository;
        this.operationLogRepository = operationLogRepository;
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.username = username;
        this.passwordFile = passwordFile;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (username == null || username.isBlank()) {
            throw new IllegalStateException("Frontend test user seed requires a username");
        }

        String normalizedUsername = username.trim();
        User existing = userRepository.findByUserIdForUpdate(normalizedUsername).orElse(null);
        String password = null;
        if (existing == null) {
            password = readPassword();
            if (password.length() < 16) {
                throw new IllegalStateException(
                        "Frontend test user password must be at least 16 characters");
            }
            if (PasswordPolicy.containsIdentity(password, normalizedUsername)) {
                throw new IllegalStateException(
                        "Frontend test user password must not contain its username or user ID");
            }
        } else {
            if (existing.getRole() != Role.ROLE_TRADER) {
                throw new IllegalStateException(
                        "Frontend test user already exists with a role other than ROLE_TRADER");
            }
            if (!existing.isEnabled()) {
                throw new IllegalStateException(
                        "Frontend test user already exists but is disabled; refusing to reactivate it");
            }
        }

        Long companyId = ensureTestCompany();
        User user;
        if (existing == null) {
            user = new User();
            user.setUserId(normalizedUsername);
            user.setUsername(normalizedUsername);
            user.setPasswordHash(passwordEncoder.encode(password));
            user.setRole(Role.ROLE_TRADER);
            user.setEnabled(true);
            user.setCompanyId(companyId);
            user = userRepository.save(user);
            audit("SEED_FRONTEND_TEST_USER", "USER", user.getId(), normalizedUsername,
                    null, "{\"role\":\"ROLE_TRADER\",\"companyId\":" + companyId + "}",
                    "Created local frontend test user and assigned its test company");
        } else {
            if (existing.getCompanyId() == null) {
                existing.setCompanyId(companyId);
                user = userRepository.save(existing);
                audit("ASSIGN_LOCAL_TEST_USER_COMPANY", "USER", existing.getId(), normalizedUsername,
                        "null", "{\"companyId\":" + companyId + "}",
                        "Assigned the local frontend test user to its dedicated company");
            } else if (!companyId.equals(existing.getCompanyId())) {
                throw new IllegalStateException(
                        "Frontend test user is already assigned to a different company; refusing to move it");
            } else {
                user = existing;
            }
        }

        Long brokerId = findTestBrokerId();
        Long accountId = ensureMockAccount(companyId, brokerId);
        ensureCurrentAccountBinding(user.getId(), accountId, normalizedUsername);
        log.info("Local frontend test data is ready: company, trader and MOCK broker account");
    }

    private Long ensureTestCompany() {
        List<Map<String, Object>> companies = jdbc.queryForList(
                "SELECT id, is_active FROM t_company WHERE name = ?",
                COMPANY_NAME);
        if (companies.size() == 1) {
            if (!isActive(companies.get(0).get("is_active"))) {
                throw new IllegalStateException("Local test company exists but is not active");
            }
            return numberValue(companies.get(0).get("id"), "company id");
        }
        if (!companies.isEmpty()) {
            throw new IllegalStateException("Multiple local test companies found");
        }

        jdbc.update("INSERT INTO t_company (name, is_active) VALUES (?, 1)", COMPANY_NAME);
        companies = jdbc.queryForList(
                "SELECT id, is_active FROM t_company WHERE name = ?",
                COMPANY_NAME);
        if (companies.size() != 1 || !isActive(companies.get(0).get("is_active"))) {
            throw new IllegalStateException("Unable to create the local test company");
        }

        Long companyId = numberValue(companies.get(0).get("id"), "company id");
        audit("SEED_LOCAL_TEST_COMPANY", "COMPANY", companyId, COMPANY_NAME,
                null, "{\"name\":\"" + COMPANY_NAME + "\",\"isActive\":true}",
                "Created the dedicated local test company");
        return companyId;
    }

    private Long findTestBrokerId() {
        List<Map<String, Object>> brokers = jdbc.queryForList(
                "SELECT id FROM t_broker WHERE LOWER(broker_code) = ? AND is_active = 1",
                BROKER_CODE);
        if (brokers.size() != 1) {
            throw new IllegalStateException(
                    "Expected exactly one active local test broker: " + BROKER_CODE);
        }
        return numberValue(brokers.get(0).get("id"), "broker id");
    }

    private Long ensureMockAccount(Long companyId, Long brokerId) {
        List<Map<String, Object>> accounts = findTestAccounts(brokerId);
        boolean created = accounts.isEmpty();
        if (created) {
            jdbc.update(
                    "INSERT INTO t_broker_account " +
                    "(company_id, broker_id, account_no, account_type, status, dev_account_id, api_environment, created_at) " +
                    "VALUES (?, ?, ?, 'CASH', 'ACTIVE', NULL, 'MOCK', NOW())",
                    companyId, brokerId, ACCOUNT_NO);
            accounts = findTestAccounts(brokerId);
        }
        if (accounts.size() != 1) {
            throw new IllegalStateException("Unable to uniquely resolve the local MOCK broker account");
        }

        Map<String, Object> account = accounts.get(0);
        Long accountId = numberValue(account.get("id"), "broker account id");
        Long accountCompanyId = numberValue(account.get("company_id"), "broker account company id");
        if (!companyId.equals(accountCompanyId)) {
            throw new IllegalStateException(
                    "Local MOCK broker account is already assigned to another company");
        }
        if (!"ACTIVE".equalsIgnoreCase(String.valueOf(account.get("status")))
                || !"MOCK".equalsIgnoreCase(String.valueOf(account.get("api_environment")))) {
            throw new IllegalStateException(
                    "Local test broker account must remain ACTIVE and use MOCK mode");
        }

        if (created) {
            audit("SEED_LOCAL_MOCK_BROKER_ACCOUNT", "BROKER_ACCOUNT", accountId, ACCOUNT_NO,
                    null, "{\"companyId\":" + companyId + ",\"apiEnvironment\":\"MOCK\"}",
                    "Created a local-only MOCK broker account");
        }
        return accountId;
    }

    private List<Map<String, Object>> findTestAccounts(Long brokerId) {
        return jdbc.queryForList(
                "SELECT id, company_id, status, api_environment FROM t_broker_account " +
                "WHERE broker_id = ? AND account_no = ?",
                brokerId, ACCOUNT_NO);
    }

    private void ensureCurrentAccountBinding(Long userId, Long accountId, String normalizedUsername) {
        List<Map<String, Object>> bindings = jdbc.queryForList(
                "SELECT broker_account_id FROM t_user_broker_account_binding WHERE user_id = ?",
                userId);
        if (bindings.isEmpty()) {
            jdbc.update(
                    "INSERT INTO t_user_broker_account_binding (user_id, broker_account_id) VALUES (?, ?)",
                    userId, accountId);
            audit("BIND_LOCAL_MOCK_BROKER_ACCOUNT", "USER", userId, normalizedUsername,
                    "null", "{\"brokerAccountId\":" + accountId + "}",
                    "Bound the local MOCK broker account to the frontend test user");
        } else if (bindings.size() != 1
                || !accountId.equals(numberValue(bindings.get(0).get("broker_account_id"), "broker account id"))) {
            throw new IllegalStateException(
                    "Frontend test user is already bound to another broker account; refusing to replace it");
        }
    }

    private Long numberValue(Object value, String fieldName) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Invalid " + fieldName + " in local test data");
    }

    private boolean isActive(Object value) {
        return Boolean.TRUE.equals(value) || value instanceof Number number && number.intValue() == 1;
    }

    private void audit(
            String operation,
            String targetType,
            Long targetId,
            String targetName,
            String oldValue,
            String newValue,
            String changeSummary) {
        operationLogRepository.save(OperationLog.builder()
                .identityType("SYSTEM")
                .operatorUsername("system-local-seed")
                .operation(operation)
                .targetType(targetType)
                .targetId(targetId)
                .targetName(targetName)
                .oldValue(oldValue)
                .newValue(newValue)
                .changeSummary(changeSummary)
                .requestPath("application-startup")
                .requestMethod("SEED")
                .httpStatus(200)
                .userAgent("local-seed")
                .createdAt(LocalDateTime.now())
                .build());
    }

    private String readPassword() {
        if (passwordFile == null || passwordFile.isBlank()) {
            throw new IllegalStateException(
                    "Frontend test user seed requires a password secret file");
        }
        try {
            return Files.readString(Path.of(passwordFile.trim()), StandardCharsets.UTF_8)
                    .replaceFirst("[\\r\\n]+$", "");
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Unable to read frontend test user password secret", ex);
        }
    }
}
