package com.tradex.flashtrade.service;

import com.tradex.flashtrade.repository.UserRepository;
import org.springframework.stereotype.Service;

@Service
public class UserLookupService {

    private final UserRepository userRepository;

    public UserLookupService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public Long getUserIdByUsername(String userId) {
        return userRepository.findByUserId(userId)
                .orElseThrow(() -> new org.springframework.security.core.userdetails
                        .UsernameNotFoundException("交易用户不存在"))
                .getId();
    }
}
