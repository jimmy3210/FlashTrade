package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.AdminUser;
import com.tradex.flashtrade.entity.OperationLog;
import com.tradex.flashtrade.repository.AdminUserRepository;
import com.tradex.flashtrade.repository.OperationLogRepository;
import com.tradex.flashtrade.security.PasswordPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

@Component
@Profile("dev & local-seed")
@ConditionalOnProperty(
        prefix = "app.local-seed.admin-password-reset",
        name = "enabled",
        havingValue = "true")
public class LocalAdminPasswordResetRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalAdminPasswordResetRunner.class);

    private final AdminUserRepository adminUserRepository;
    private final OperationLogRepository operationLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String passwordFile;

    public LocalAdminPasswordResetRunner(
            AdminUserRepository adminUserRepository,
            OperationLogRepository operationLogRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.local-seed.admin-password-reset.username:}") String username,
            @Value("${app.local-seed.admin-password-reset.password-file:}") String passwordFile) {
        this.adminUserRepository = adminUserRepository;
        this.operationLogRepository = operationLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.username = username;
        this.passwordFile = passwordFile;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (username == null || username.isBlank()) {
            throw new IllegalStateException("Local admin password reset requires a username");
        }

        String normalizedUsername = username.trim();
        AdminUser user = adminUserRepository.findByUsername(normalizedUsername)
                .orElseThrow(() -> new IllegalStateException(
                        "Configured local admin password reset user does not exist"));
        if (!user.isEnabled()) {
            throw new IllegalStateException(
                    "Configured local admin password reset user must be enabled");
        }

        String password = readPassword();
        if (password.length() < 16) {
            throw new IllegalStateException(
                    "Local admin password must be at least 16 characters");
        }
        if (PasswordPolicy.containsIdentity(password, normalizedUsername)) {
            throw new IllegalStateException(
                    "Local admin password must not contain the username");
        }

        user.setPasswordHash(passwordEncoder.encode(password));
        adminUserRepository.save(user);
        operationLogRepository.save(OperationLog.builder()
                .operatorUsername("system-local-password-reset")
                .operation("RESET_LOCAL_ADMIN_PASSWORD")
                .targetType("ADMIN_USER")
                .targetId(user.getId())
                .targetName(user.getUsername())
                .changeSummary("Reset local admin password using a one-time secret; credential value omitted")
                .requestPath("application-startup")
                .requestMethod("RESET")
                .httpStatus(200)
                .userAgent("local-seed")
                .createdAt(LocalDateTime.now())
                .build());

        log.info("Local admin password reset completed");
    }

    private String readPassword() {
        if (passwordFile == null || passwordFile.isBlank()) {
            throw new IllegalStateException(
                    "Local admin password reset requires a password secret file");
        }
        try {
            return Files.readString(Path.of(passwordFile.trim()), StandardCharsets.UTF_8)
                    .replaceFirst("[\\r\\n]+$", "");
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Unable to read local admin password reset secret", ex);
        }
    }
}
