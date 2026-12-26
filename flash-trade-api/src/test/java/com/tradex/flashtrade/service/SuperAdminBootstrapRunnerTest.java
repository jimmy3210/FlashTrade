package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.OperationLog;
import com.tradex.flashtrade.entity.Role;
import com.tradex.flashtrade.entity.AdminUser;
import com.tradex.flashtrade.repository.OperationLogRepository;
import com.tradex.flashtrade.repository.AdminUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SuperAdminBootstrapRunnerTest {

    private final AdminUserRepository adminUserRepository = mock(AdminUserRepository.class);
    private final OperationLogRepository operationLogRepository = mock(OperationLogRepository.class);
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @TempDir
    Path tempDir;

    private Path passwordFile;

    @BeforeEach
    void setUp() throws IOException {
        passwordFile = tempDir.resolve("bootstrap-password");
        Files.writeString(passwordFile, "a-secure-bootstrap-password-123\n");
    }

    @Test
    void createsConfiguredSuperAdminAndRecordsAudit() {
        when(adminUserRepository.findByUsername("bootstrap-user")).thenReturn(Optional.empty());
        when(adminUserRepository.existsByRole(Role.ROLE_SUPER_ADMIN)).thenReturn(false);
        when(adminUserRepository.save(any(AdminUser.class))).thenAnswer(invocation -> {
            AdminUser saved = invocation.getArgument(0);
            saved.setId(42L);
            return saved;
        });

        runner(true, "bootstrap-user", passwordFile.toString()).run(null);

        verify(adminUserRepository).save(argThat(user ->
                user.getRole() == Role.ROLE_SUPER_ADMIN
                        && user.isEnabled()
                        && user.getCompanyId() == null
                        && passwordEncoder.matches(
                                "a-secure-bootstrap-password-123", user.getPasswordHash())));
        verify(operationLogRepository).save(argThat(log ->
                log.getOperation().equals("BOOTSTRAP_SUPER_ADMIN")
                        && log.getTargetId().equals(42L)
                        && log.getOldValue() == null
                        && log.getNewValue().contains("ROLE_SUPER_ADMIN")));
    }

    @Test
    void promotesConfiguredEnabledAdminAndReplacesPassword() {
        AdminUser user = user(Role.ROLE_ADMIN, true);
        when(adminUserRepository.findByUsername("bootstrap-user")).thenReturn(Optional.of(user));
        when(adminUserRepository.existsByRole(Role.ROLE_SUPER_ADMIN)).thenReturn(false);
        when(adminUserRepository.save(user)).thenReturn(user);

        runner(true, "bootstrap-user", passwordFile.toString()).run(null);

        assertThat(user.getRole()).isEqualTo(Role.ROLE_SUPER_ADMIN);
        assertThat(passwordEncoder.matches(
                "a-secure-bootstrap-password-123", user.getPasswordHash())).isTrue();
        verify(adminUserRepository).save(user);
        verify(operationLogRepository).save(argThat(log ->
                log.getOperation().equals("BOOTSTRAP_SUPER_ADMIN")
                        && log.getTargetId().equals(user.getId())
                        && log.getOldValue().contains("ROLE_ADMIN")
                        && log.getNewValue().contains("ROLE_SUPER_ADMIN")));
    }

    @Test
    void doesNothingWhenBootstrapIsDisabled() {
        runner(false, "", "").run(null);

        verifyNoInteractions(adminUserRepository, operationLogRepository);
    }

    @Test
    void requiresPasswordSecretWhenBootstrapIsEnabled() {
        assertThatThrownBy(() -> runner(true, "bootstrap-user", "").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no password secret file");

        verifyNoInteractions(adminUserRepository, operationLogRepository);
    }

    @Test
    void rejectsShortBootstrapPassword() throws IOException {
        Files.writeString(passwordFile, "too-short\n");

        assertThatThrownBy(() ->
                runner(true, "bootstrap-user", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 16 characters");

        verifyNoInteractions(adminUserRepository, operationLogRepository);
    }

    @Test
    void rejectsPasswordContainingBootstrapUsername() throws IOException {
        Files.writeString(passwordFile, "Strong-bootstrap-user-91!\n");

        assertThatThrownBy(() ->
                runner(true, "bootstrap-user", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must not contain the username");

        verifyNoInteractions(adminUserRepository, operationLogRepository);
    }

    @Test
    void requiresUsernameWhenBootstrapIsEnabled() {
        assertThatThrownBy(() -> runner(true, " ", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no bootstrap username");

        verifyNoInteractions(adminUserRepository, operationLogRepository);
    }

    @Test
    void requiresBootstrapToBeDisabledAfterProvisioning() {
        AdminUser user = user(Role.ROLE_SUPER_ADMIN, true);
        when(adminUserRepository.findByUsername("bootstrap-user")).thenReturn(Optional.of(user));

        assertThatThrownBy(() ->
                runner(true, "bootstrap-user", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disable bootstrap configuration");

        verify(adminUserRepository, never()).save(any());
        verifyNoInteractions(operationLogRepository);
    }

    @Test
    void rejectsBootstrapWhenTargetIsNotAnAdmin() {
        AdminUser user = user(Role.ROLE_TRADER, true);
        when(adminUserRepository.findByUsername("bootstrap-user")).thenReturn(Optional.of(user));

        assertThatThrownBy(() ->
                runner(true, "bootstrap-user", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ROLE_ADMIN");

        verify(adminUserRepository, never()).save(any());
        verifyNoInteractions(operationLogRepository);
    }

    @Test
    void refusesToCreateAnotherSuperAdmin() {
        when(adminUserRepository.findByUsername("bootstrap-user")).thenReturn(Optional.empty());
        when(adminUserRepository.existsByRole(Role.ROLE_SUPER_ADMIN)).thenReturn(true);

        assertThatThrownBy(() ->
                runner(true, "bootstrap-user", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already exists");

        verify(adminUserRepository, never()).save(any());
        verifyNoInteractions(operationLogRepository);
    }

    @Test
    void rejectsDisabledTarget() {
        AdminUser user = user(Role.ROLE_ADMIN, false);
        when(adminUserRepository.findByUsername("bootstrap-user")).thenReturn(Optional.of(user));

        assertThatThrownBy(() ->
                runner(true, "bootstrap-user", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must be enabled");

        verify(adminUserRepository, never()).save(any());
    }

    private SuperAdminBootstrapRunner runner(boolean enabled, String username, String passwordFile) {
        return new SuperAdminBootstrapRunner(
                adminUserRepository, operationLogRepository, passwordEncoder, enabled, username, passwordFile);
    }

    private AdminUser user(Role role, boolean enabled) {
        AdminUser user = new AdminUser();
        user.setId(42L);
        user.setUsername("bootstrap-user");
        user.setRole(role);
        user.setEnabled(enabled);
        return user;
    }
}
