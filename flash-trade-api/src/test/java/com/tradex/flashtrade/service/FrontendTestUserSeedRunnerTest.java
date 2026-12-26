package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.OperationLog;
import com.tradex.flashtrade.entity.Role;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.repository.OperationLogRepository;
import com.tradex.flashtrade.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class FrontendTestUserSeedRunnerTest {

    private static final String USERNAME = "ft_frontend_test";
    private static final String COMPANY_NAME = "FlashTrade Local Test Company";
    private static final long COMPANY_ID = 7L;
    private static final long USER_ID = 42L;
    private static final long BROKER_ID = 11L;
    private static final long ACCOUNT_ID = 23L;
    private static final String ACCOUNT_NO = "LOCAL-MOCK-TASTYWORKS-001";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final OperationLogRepository operationLogRepository = mock(OperationLogRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @TempDir
    Path tempDir;

    @Test
    void createsCompanyTraderAndBoundMockAccount() throws IOException {
        String password = randomPassword();
        Path passwordFile = writePassword(password);
        when(userRepository.findByUserIdForUpdate(USERNAME)).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(USER_ID);
            return saved;
        });
        stubNewCompany();
        stubBroker();
        stubNewAccount();
        when(jdbc.queryForList(contains("SELECT broker_account_id FROM t_user_broker_account_binding"),
                eq(USER_ID)))
                .thenReturn(List.of());

        runner(passwordFile.toString()).run(null);

        verify(userRepository).save(argThat(user ->
                user.getRole() == Role.ROLE_TRADER
                        && user.isEnabled()
                        && Long.valueOf(COMPANY_ID).equals(user.getCompanyId())
                        && passwordEncoder.matches(password, user.getPasswordHash())));
        verify(jdbc).update(contains("INSERT INTO t_user_broker_account_binding"),
                eq(USER_ID), eq(ACCOUNT_ID));
        verify(operationLogRepository, times(4)).save(any(OperationLog.class));
        verify(operationLogRepository).save(argThat(log ->
                log.getOperation().equals("SEED_FRONTEND_TEST_USER")
                        && log.getTargetId().equals(USER_ID)
                        && log.getNewValue().contains("\"companyId\":" + COMPANY_ID)));
        verify(operationLogRepository).save(argThat(log ->
                log.getOperation().equals("SEED_LOCAL_MOCK_BROKER_ACCOUNT")
                        && log.getNewValue().contains("\"apiEnvironment\":\"MOCK\"")));
    }

    @Test
    void assignsExistingUnmappedTraderToTestCompanyWithoutChangingPassword() {
        User existing = user(Role.ROLE_TRADER, true);
        when(userRepository.findByUserIdForUpdate(USERNAME)).thenReturn(Optional.of(existing));
        when(userRepository.save(existing)).thenReturn(existing);
        stubExistingCompany();
        stubBroker();
        stubExistingAccount();
        when(jdbc.queryForList(contains("SELECT broker_account_id FROM t_user_broker_account_binding"),
                eq(USER_ID)))
                .thenReturn(List.of(Map.of("broker_account_id", ACCOUNT_ID)));

        runner(tempDir.resolve("missing-secret").toString()).run(null);

        assertThat(existing.getCompanyId()).isEqualTo(COMPANY_ID);
        verify(userRepository).save(existing);
        verify(jdbc, never()).update(contains("INSERT INTO t_broker_account"),
                eq(USER_ID), eq(BROKER_ID), eq(ACCOUNT_NO));
        verify(jdbc, never()).update(contains("INSERT INTO t_user_broker_account_binding"),
                eq(USER_ID), eq(ACCOUNT_ID));
        verify(operationLogRepository).save(argThat(log ->
                log.getOperation().equals("ASSIGN_LOCAL_TEST_USER_COMPANY")));
        verifyNoMoreInteractions(operationLogRepository);
    }

    @Test
    void refusesToMoveExistingTraderFromAnotherCompany() {
        User existing = user(Role.ROLE_TRADER, true);
        existing.setCompanyId(99L);
        when(userRepository.findByUserIdForUpdate(USERNAME)).thenReturn(Optional.of(existing));
        stubExistingCompany();

        assertThatThrownBy(() -> runner("").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("different company");

        verify(userRepository, never()).save(any());
        verifyNoInteractions(operationLogRepository);
    }

    @Test
    void refusesToUseMockAccountAssignedToAnotherCompany() {
        User existing = user(Role.ROLE_TRADER, true);
        existing.setCompanyId(COMPANY_ID);
        when(userRepository.findByUserIdForUpdate(USERNAME)).thenReturn(Optional.of(existing));
        stubExistingCompany();
        stubBroker();
        when(jdbc.queryForList(contains("SELECT id, company_id, status, api_environment FROM t_broker_account"),
                eq(BROKER_ID), eq(ACCOUNT_NO)))
                .thenReturn(List.of(Map.of(
                        "id", ACCOUNT_ID,
                        "company_id", 99L,
                        "status", "ACTIVE",
                        "api_environment", "MOCK")));

        assertThatThrownBy(() -> runner("").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("another company");

        verify(userRepository, never()).save(any());
        verifyNoInteractions(operationLogRepository);
    }

    @Test
    void refusesToReplaceExistingCurrentAccountBinding() {
        User existing = user(Role.ROLE_TRADER, true);
        existing.setCompanyId(COMPANY_ID);
        when(userRepository.findByUserIdForUpdate(USERNAME)).thenReturn(Optional.of(existing));
        stubExistingCompany();
        stubBroker();
        stubExistingAccount();
        when(jdbc.queryForList(contains("SELECT broker_account_id FROM t_user_broker_account_binding"),
                eq(USER_ID)))
                .thenReturn(List.of(Map.of("broker_account_id", ACCOUNT_ID + 1)));

        assertThatThrownBy(() -> runner("").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("refusing to replace it");

        verify(userRepository, never()).save(any());
        verify(jdbc, never()).update(contains("INSERT INTO t_user_broker_account_binding"),
                any(Object.class), any(Object.class));
        verifyNoInteractions(operationLogRepository);
    }

    @Test
    void refusesToChangeAnExistingNonTrader() {
        when(userRepository.findByUserIdForUpdate(USERNAME))
                .thenReturn(Optional.of(user(Role.ROLE_ADMIN, true)));

        assertThatThrownBy(() -> runner("").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("other than ROLE_TRADER");

        verify(userRepository, never()).save(any());
        verifyNoInteractions(jdbc, operationLogRepository);
    }

    @Test
    void refusesToReactivateAnExistingDisabledTrader() {
        when(userRepository.findByUserIdForUpdate(USERNAME))
                .thenReturn(Optional.of(user(Role.ROLE_TRADER, false)));

        assertThatThrownBy(() -> runner("").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");

        verify(userRepository, never()).save(any());
        verifyNoInteractions(jdbc, operationLogRepository);
    }

    @Test
    void rejectsShortPasswordBeforeCreatingCompany() throws IOException {
        Path passwordFile = writePassword(randomPassword().substring(0, 8));
        when(userRepository.findByUserIdForUpdate(USERNAME)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> runner(passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 16 characters");

        verify(userRepository, never()).save(any());
        verifyNoInteractions(jdbc, operationLogRepository);
    }

    @Test
    void rejectsPasswordContainingTestUserId() throws IOException {
        Path passwordFile = writePassword("Strong-ft_frontend_test-91!");
        when(userRepository.findByUserIdForUpdate(USERNAME)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> runner(passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must not contain its username or user ID");

        verify(userRepository, never()).save(any());
        verifyNoInteractions(jdbc, operationLogRepository);
    }

    private FrontendTestUserSeedRunner runner(String passwordFile) {
        return new FrontendTestUserSeedRunner(
                userRepository, operationLogRepository, jdbc, passwordEncoder, USERNAME, passwordFile);
    }

    private void stubNewCompany() {
        when(jdbc.queryForList(contains("SELECT id, is_active FROM t_company"), eq(COMPANY_NAME)))
                .thenReturn(List.of(), List.of(Map.of("id", COMPANY_ID, "is_active", 1)));
        when(jdbc.update(contains("INSERT INTO t_company"), eq(COMPANY_NAME))).thenReturn(1);
    }

    private void stubExistingCompany() {
        when(jdbc.queryForList(contains("SELECT id, is_active FROM t_company"), eq(COMPANY_NAME)))
                .thenReturn(List.of(Map.of("id", COMPANY_ID, "is_active", 1)));
    }

    private void stubBroker() {
        when(jdbc.queryForList(contains("SELECT id FROM t_broker"), eq("tastyworks")))
                .thenReturn(List.of(Map.of("id", BROKER_ID)));
    }

    private void stubNewAccount() {
        when(jdbc.queryForList(contains("SELECT id, company_id, status, api_environment FROM t_broker_account"),
                eq(BROKER_ID), eq(ACCOUNT_NO)))
                .thenReturn(List.of(), List.of(Map.of(
                        "id", ACCOUNT_ID,
                        "company_id", COMPANY_ID,
                        "status", "ACTIVE",
                        "api_environment", "MOCK")));
        when(jdbc.update(contains("INSERT INTO t_broker_account"),
                eq(COMPANY_ID), eq(BROKER_ID), eq(ACCOUNT_NO))).thenReturn(1);
    }

    private void stubExistingAccount() {
        when(jdbc.queryForList(contains("SELECT id, company_id, status, api_environment FROM t_broker_account"),
                eq(BROKER_ID), eq(ACCOUNT_NO)))
                .thenReturn(List.of(Map.of(
                        "id", ACCOUNT_ID,
                        "company_id", COMPANY_ID,
                        "status", "ACTIVE",
                        "api_environment", "MOCK")));
    }

    private Path writePassword(String password) throws IOException {
        Path passwordFile = tempDir.resolve("frontend-test-user-password");
        Files.writeString(passwordFile, password + System.lineSeparator());
        return passwordFile;
    }

    private User user(Role role, boolean enabled) {
        User user = new User();
        user.setId(USER_ID);
        user.setUsername(USERNAME);
        user.setRole(role);
        user.setEnabled(enabled);
        return user;
    }

    private String randomPassword() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
