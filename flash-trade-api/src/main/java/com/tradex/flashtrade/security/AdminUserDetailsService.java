package com.tradex.flashtrade.security;

import java.util.Collection;
import java.util.List;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.entity.AdminUser;
import com.tradex.flashtrade.repository.AdminUserRepository;

@Service("adminUserDetailsService")
public class AdminUserDetailsService implements UserDetailsService {

    private final AdminUserRepository adminUserRepository;

    public AdminUserDetailsService(AdminUserRepository adminUserRepository) {
        this.adminUserRepository = adminUserRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        AdminUser admin = adminUserRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("管理员不存在"));
        Collection<SimpleGrantedAuthority> authorities =
                List.of(new SimpleGrantedAuthority(admin.getRole().name()));
        return JwtUserDetails.builder()
                .id(admin.getId())
                .username(admin.getUsername())
                .password(admin.getPasswordHash())
                .role(admin.getRole().name())
                .identityType("ADMIN")
                .authorities(authorities)
                .enabled(admin.isEnabled())
                .accountNonLocked(admin.isEnabled())
                .accountNonExpired(true)
                .credentialsNonExpired(true)
                .build();
    }
}
