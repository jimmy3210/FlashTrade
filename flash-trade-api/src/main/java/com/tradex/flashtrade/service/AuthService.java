package com.tradex.flashtrade.service;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.tradex.flashtrade.dto.auth.LoginRequest;
import com.tradex.flashtrade.dto.auth.LoginResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.UserRepository;
import com.tradex.flashtrade.repository.AdminUserRepository;
import com.tradex.flashtrade.security.JwtTokenProvider;
import org.springframework.security.crypto.password.PasswordEncoder;

@Service("appAuthService")
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** Refresh Token 并发刷新防重放分布式锁的 TTL（秒） */
    private static final long REFRESH_LOCK_TTL_SECONDS = 3;
    private static final String REFRESH_LOCK_PREFIX = "auth:refresh:lock:";

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final TokenBlacklistService tokenBlacklistService;
    private final LoginRateLimiterService loginRateLimiter;
    private final UserRepository userRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AdminUserRepository adminUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final RedisTemplate<String, String> redisTemplate;

    public AuthService(AuthenticationManager authenticationManager,
                       JwtTokenProvider jwtTokenProvider,
                       TokenBlacklistService tokenBlacklistService,
                       LoginRateLimiterService loginRateLimiter,
                       UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       RedisTemplate<String, String> redisTemplate) {
        this.authenticationManager = authenticationManager;
        this.jwtTokenProvider      = jwtTokenProvider;
        this.tokenBlacklistService = tokenBlacklistService;
        this.loginRateLimiter      = loginRateLimiter;
        this.userRepository        = userRepository;
        this.passwordEncoder       = passwordEncoder;
        this.redisTemplate         = redisTemplate;
    }

    public LoginResponse login(LoginRequest request, String clientIp) {
        String username = request.username();

        loginRateLimiter.checkLocked(clientIp, username);
        if (passwordEncoder == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "交易用户认证未配置");
        }
        var user = userRepository.findByUsername(username).orElse(null);
        if (user == null || !user.isEnabled()
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            loginRateLimiter.recordFailure(clientIp, username);
            log.warn("Trader login authentication failed");
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        loginRateLimiter.resetOnSuccess(clientIp, username);

        String accessToken  = jwtTokenProvider.generateAccessToken(request.username(), JwtTokenProvider.TRADER_AUDIENCE);
        String refreshToken = jwtTokenProvider.generateRefreshToken(request.username(), JwtTokenProvider.TRADER_AUDIENCE);

        return LoginResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .expiresIn(jwtTokenProvider.getExpirationMs() / 1000)
                .build();
    }

    public LoginResponse loginAdmin(LoginRequest request, String clientIp) {
        if (adminUserRepository == null || passwordEncoder == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "管理员认证未配置");
        }
        String username = request.username();
        loginRateLimiter.checkLocked(clientIp, username);
        var admin = adminUserRepository.findByUsername(username).orElse(null);
        if (admin == null || !admin.isEnabled()
                || !passwordEncoder.matches(request.password(), admin.getPasswordHash())) {
            loginRateLimiter.recordFailure(clientIp, username);
            log.warn("Admin login authentication failed");
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        loginRateLimiter.resetOnSuccess(clientIp, username);
        String accessToken = jwtTokenProvider.generateAccessToken(username, JwtTokenProvider.ADMIN_AUDIENCE);
        String refreshToken = jwtTokenProvider.generateRefreshToken(username, JwtTokenProvider.ADMIN_AUDIENCE);
        return LoginResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .expiresIn(jwtTokenProvider.getExpirationMs() / 1000)
                .build();
    }

    public LoginResponse refreshToken(String refreshToken) {
        return refreshTokenForAudience(refreshToken, JwtTokenProvider.TRADER_AUDIENCE);
    }

    public LoginResponse refreshAdminToken(String refreshToken) {
        return refreshTokenForAudience(refreshToken, JwtTokenProvider.ADMIN_AUDIENCE);
    }

    private LoginResponse refreshTokenForAudience(String refreshToken, String audience) {
        if (!jwtTokenProvider.validateToken(refreshToken)) {
            throw new BusinessException(ErrorCode.REFRESH_TOKEN_EXPIRED);
        }
        if (!audience.equals(jwtTokenProvider.getAudience(refreshToken))
                || !"refresh".equals(jwtTokenProvider.getTokenType(refreshToken))) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID);
        }
        if (tokenBlacklistService.isBlacklisted(refreshToken)) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID);
        }

        // Redis SETNX 分布式锁 — 防止同一 Refresh Token 被并发刷新
        String lockKey = REFRESH_LOCK_PREFIX + refreshToken.hashCode();
        Boolean locked = redisTemplate.opsForValue()
                .setIfAbsent(lockKey, "1", REFRESH_LOCK_TTL_SECONDS, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(locked)) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "Token 刷新操作正在进行中，请稍后重试");
        }

        try {
            String username = jwtTokenProvider.getUsernameFromToken(refreshToken);
            if (JwtTokenProvider.ADMIN_AUDIENCE.equals(audience)) {
                adminUserRepository.findByUsername(username)
                        .filter(admin -> admin.isEnabled())
                        .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));
            } else {
                userRepository.findByUsername(username)
                        .filter(user -> user.isEnabled())
                        .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));
            }

            // 将旧 Refresh Token 立即列入黑名单废除
            tokenBlacklistService.blacklist(refreshToken, jwtTokenProvider.getRefreshExpirationMs());

            String newAccessToken = jwtTokenProvider.generateAccessToken(username, audience);
            String newRefreshToken = jwtTokenProvider.generateRefreshToken(username, audience);
            return LoginResponse.builder()
                    .accessToken(newAccessToken)
                    .refreshToken(newRefreshToken)
                    .tokenType("Bearer")
                    .expiresIn(jwtTokenProvider.getExpirationMs() / 1000)
                    .build();
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    public void logout(String token) {
        logout(token, null);
    }

    public void logout(String accessToken, String refreshToken) {
        if (!StringUtils.hasText(accessToken) || !jwtTokenProvider.validateToken(accessToken)) {
            return;
        }

        String username = jwtTokenProvider.getUsernameFromToken(accessToken);
        boolean validRefreshToken = StringUtils.hasText(refreshToken)
                && jwtTokenProvider.validateToken(refreshToken);
        tokenBlacklistService.blacklist(accessToken, jwtTokenProvider.getExpirationMs());

        if (validRefreshToken
                && !username.equals(jwtTokenProvider.getUsernameFromToken(refreshToken))) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        if (validRefreshToken) {
            tokenBlacklistService.blacklist(refreshToken, jwtTokenProvider.getRefreshExpirationMs());
        }
    }
}
