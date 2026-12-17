package com.tradex.flashtrade.security;

import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class UserDetailsServiceImpl implements UserDetailsService {

    private static final Logger log = LoggerFactory.getLogger(UserDetailsServiceImpl.class);

    private final UserRepository userRepository;

    public UserDetailsServiceImpl(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        log.debug("Loading trader details for login id={}", username);

        User user = userRepository.findByUserId(username)
                .orElseThrow(() -> {
                    log.warn("Trader not found during authentication");
                    return new UsernameNotFoundException("交易用户不存在");
                });

        if (!user.isEnabled()) {
            log.warn("User account disabled during authentication username={}", username);
        }

        return JwtUserDetails.builder()
                .id(user.getId())
                .username(user.getUserId())
                .displayName(user.getUsername())
                .password(user.getPasswordHash())
                .authVersion(user.getAuthVersion())
                .role(user.getRole().name())
                .identityType("TRADER")
                .authorities(List.of(new SimpleGrantedAuthority(user.getRole().name())))
                .enabled(user.isEnabled())
                .accountNonLocked(user.isEnabled())
                .accountNonExpired(true)
                .credentialsNonExpired(true)
                .build();
    }
}
