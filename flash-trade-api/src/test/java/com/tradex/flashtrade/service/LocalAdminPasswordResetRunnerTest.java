package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.AdminUser;
import com.tradex.flashtrade.entity.OperationLog;
import com.tradex.flashtrade.entity.Role;
import com.tradex.flashtrade.repository.AdminUserRepository;
import com.tradex.flashtrade.repository.OperationLogRepository;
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

class LocalAdminPasswordResetRunnerTest {

    private final AdminUserRepository adminUserRepository = mock(AdminUserRepository.class);
    private final OperationLogRepository operationLogRepository = mock(OperationLogRepository.class);
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @TempDir
    Path tempDir;

    private Path passwordFile;

    @BeforeEach
    void setUp() throws IOException {
        passwordFile = tempDir.resolve("local-admin-password");
        Files.writeString(passwordFile, "a-secure-stable-password-456!\n");
    }

    @Test
    void replacesPasswordWithoutChangingRoleAndRecordsAudit() {
        AdminUser user = adminUser(Role.ROLE_SUPER_ADMIN, true);
        when(adminUserRepository.findByUsername("local-admin")).thenReturn(Optional.of(user));
        when(adminUserRepository.save(user)).thenReturn(user);

        runner("local-admin", passwordFile.toString()).run(null);

        assertThat(passwordEncoder.matches(
                "a-secure-stable-password-456!", user.getPasswordHash())).isTrue();
        assertThat(user.getRole()).isEqualTo(Role.ROLE_SUPER_ADMIN);
        verify(operationLogRepository).save(argThat(log ->
                log.getOperation().equals("RESET_LOCAL_ADMIN_PASSWORD")
                        && log.getTargetType().equals("ADMIN_USER")
                        && log.getTargetId().equals(user.getId())
                        && !log.getChangeSummary().contains("a-secure-stable-password-456!")));
    }

    @Test
    void rejectsShortPasswordBeforeWritingOrAuditing() throws IOException {
        Files.writeString(passwordFile, "too-short\n");
        when(adminUserRepository.findByUsername("local-admin"))
                .thenReturn(Optional.of(adminUser(Role.ROLE_SUPER_ADMIN, true)));

        assertThatThrownBy(() -> runner("local-admin", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 16 characters");

        verify(adminUserRepository, never()).save(any());
        verifyNoInteractions(operationLogRepository);
    }

    @Test
    void rejectsPasswordContainingAdminUsername() throws IOException {
        Files.writeString(passwordFile, "Strong-LOCAL-ADMIN-91!\n");
        when(adminUserRepository.findByUsername("local-admin"))
                .thenReturn(Optional.of(adminUser(Role.ROLE_SUPER_ADMIN, true)));

        assertThatThrownBy(() -> runner("local-admin", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must not contain the username");

        verify(adminUserRepository, never()).save(any());
        verifyNoInteractions(operationLogRepository);
    }

    @Test
    void rejectsMissingOrDisabledAdminWithoutWriting() {
        when(adminUserRepository.findByUsername("local-admin")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> runner("local-admin", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("does not exist");

        when(adminUserRepository.findByUsername("local-admin"))
                .thenReturn(Optional.of(adminUser(Role.ROLE_SUPER_ADMIN, false)));

        assertThatThrownBy(() -> runner("local-admin", passwordFile.toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must be enabled");

        verify(adminUserRepository, never()).save(any());
        verifyNoInteractions(operationLogRepository);
    }

    private LocalAdminPasswordResetRunner runner(String username, String passwordFile) {
        return new LocalAdminPasswordResetRunner(
                adminUserRepository, operationLogRepository, passwordEncoder, username, passwordFile);
    }

    private AdminUser adminUser(Role role, boolean enabled) {
        AdminUser user = new AdminUser();
        user.setId(42L);
        user.setUsername("local-admin");
        user.setRole(role);
        user.setEnabled(enabled);
        return user;
    }
}
