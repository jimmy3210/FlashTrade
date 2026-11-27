package com.tradex.flashtrade.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tradex.flashtrade.entity.AdminUser;

public interface AdminUserRepository extends JpaRepository<AdminUser, Long> {
    Optional<AdminUser> findByUsername(String username);
    boolean existsByUsername(String username);
    boolean existsByRole(com.tradex.flashtrade.entity.Role role);
}
