package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.OperationLog;
import com.tradex.flashtrade.entity.Role;
import com.tradex.flashtrade.entity.AdminUser;
import com.tradex.flashtrade.repository.OperationLogRepository;
import com.tradex.flashtrade.repository.AdminUserRepository;
import com.tradex.flashtrade.security.PasswordPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

@Component
public class SuperAdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminBootstrapRunner.class);

    private final AdminUserRepository adminUserRepository;
    private final OperationLogRepository operationLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;
    private final String username;
    private final String passwordFile;

    public SuperAdminBootstrapRunner(
            AdminUserRepository adminUserRepository,
            OperationLogRepository operationLogRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.security.bootstrap-super-admin.enabled:false}") boolean enabled,
            @Value("${app.security.bootstrap-super-admin.username:}") String username,
            @Value("${app.security.bootstrap-super-admin.password-file:}") String passwordFile) {
        this.adminUserRepository = adminUserRepository;
        this.operationLogRepository = operationLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.enabled = enabled;
        this.username = username;
        this.passwordFile = passwordFile;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        if (username == null || username.isBlank()) {
            throw new IllegalStateException(
                    "Super-admin bootstrap is enabled but no bootstrap username was configured");
        }
        String normalizedUsername = username.trim();
        String password = readBootstrapPassword();
        if (password.length() < 16) {
            throw new IllegalStateException(
                    "Super-admin bootstrap password must be at least 16 characters");
        }
        if (PasswordPolicy.containsIdentity(password, normalizedUsername)) {
            throw new IllegalStateException(
                    "Super-admin bootstrap password must not contain the username");
        }

        AdminUser user = adminUserRepository.findByUsername(normalizedUsername).orElse(null);
        Role previousRole = null;
        if (user == null) {
            user = new AdminUser();
            user.setUsername(normalizedUsername);
            user.setRole(Role.ROLE_SUPER_ADMIN);
            user.setEnabled(true);
        } else {
            if (!user.isEnabled()) {
                throw new IllegalStateException(
                        "Configured super-admin bootstrap user must be enabled");
            }
            if (user.getRole() == Role.ROLE_SUPER_ADMIN) {
                throw new IllegalStateException(
                        "Super-admin is already provisioned; disable bootstrap configuration");
            }
            if (user.getRole() != Role.ROLE_ADMIN) {
                throw new IllegalStateException(
                        "Super-admin bootstrap can only promote an existing ROLE_ADMIN user");
            }
            previousRole = user.getRole();
        }

        if (adminUserRepository.existsByRole(Role.ROLE_SUPER_ADMIN)) {
            throw new IllegalStateException(
                    "A super-admin already exists; refusing to bootstrap another account");
        }
        user.setRole(Role.ROLE_SUPER_ADMIN);
        user.setPasswordHash(passwordEncoder.encode(password));
        user = adminUserRepository.save(user);
        operationLogRepository.save(OperationLog.builder()
                .operatorUsername("system-bootstrap")
                .operation("BOOTSTRAP_SUPER_ADMIN")
                .targetType("USER")
                .targetId(user.getId())
                .targetName(user.getUsername())
                .oldValue(previousRole == null ? null : "\"" + previousRole.name() + "\"")
                .newValue("\"ROLE_SUPER_ADMIN\"")
                .changeSummary("Provisioned the initial super-admin through deployment bootstrap")
                .requestPath("application-startup")
                .requestMethod("BOOTSTRAP")
                .httpStatus(200)
                .userAgent("environment-bootstrap")
                .createdAt(LocalDateTime.now())
                .build());

        log.warn("Initial super-admin provisioned; remove bootstrap configuration and secret before restarting");
    }

    private String readBootstrapPassword() {
        if (passwordFile == null || passwordFile.isBlank()) {
            throw new IllegalStateException(
                    "Super-admin bootstrap is enabled but no password secret file was configured");
        }
        try {
            String password = Files.readString(Path.of(passwordFile.trim()), StandardCharsets.UTF_8);
            return password.replaceFirst("[\\r\\n]+$", "");
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read super-admin bootstrap password secret", ex);
        }
    }
}
