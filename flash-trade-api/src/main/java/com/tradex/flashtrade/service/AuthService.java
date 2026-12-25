package com.tradex.flashtrade.service;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.tradex.flashtrade.dto.auth.LoginRequest;
import com.tradex.flashtrade.dto.auth.LoginResponse;
import com.tradex.flashtrade.dto.auth.TraderLoginRequest;
import com.tradex.flashtrade.dto.auth.TraderProfileResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.UserRepository;
import com.tradex.flashtrade.repository.AdminUserRepository;
import com.tradex.flashtrade.security.JwtTokenProvider;
import com.tradex.flashtrade.security.PasswordPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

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
    private final ApplicationEventPublisher eventPublisher;

    public AuthService(AuthenticationManager authenticationManager,
                       JwtTokenProvider jwtTokenProvider,
                       TokenBlacklistService tokenBlacklistService,
                       LoginRateLimiterService loginRateLimiter,
                       UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       RedisTemplate<String, String> redisTemplate,
                       ApplicationEventPublisher eventPublisher) {
        this.authenticationManager = authenticationManager;
        this.jwtTokenProvider      = jwtTokenProvider;
        this.tokenBlacklistService = tokenBlacklistService;
        this.loginRateLimiter      = loginRateLimiter;
        this.userRepository        = userRepository;
        this.passwordEncoder       = passwordEncoder;
        this.redisTemplate         = redisTemplate;
        this.eventPublisher        = eventPublisher;
    }

    public LoginResponse login(TraderLoginRequest request, String clientIp) {
        String userId = request.userId();

        loginRateLimiter.checkLocked(clientIp, userId);
        if (passwordEncoder == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "交易用户认证未配置");
        }
        var user = userRepository.findByUserId(userId).orElse(null);
        if (user == null || !user.isEnabled()
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            loginRateLimiter.recordFailure(clientIp, userId);
            log.warn("Trader login authentication failed");
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        loginRateLimiter.resetOnSuccess(clientIp, userId);

        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getUserId(), JwtTokenProvider.TRADER_AUDIENCE, user.getAuthVersion());
        String refreshToken = jwtTokenProvider.generateRefreshToken(
                user.getUserId(), JwtTokenProvider.TRADER_AUDIENCE, user.getAuthVersion());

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

    @Transactional
    public LoginResponse changePassword(
            String username,
            int expectedAuthVersion,
            String currentPassword,
            String newPassword,
            String clientIp) {
        loginRateLimiter.checkLocked(clientIp, username);
        var user = userRepository.findByUserIdForUpdate(username)
                .filter(candidate -> candidate.isEnabled())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));

        if (user.getAuthVersion() != expectedAuthVersion) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID);
        }
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            loginRateLimiter.recordFailure(clientIp, username);
            throw new BusinessException(ErrorCode.CURRENT_PASSWORD_INVALID);
        }
        PasswordPolicy.validateUserPassword(
                newPassword, user.getUsername(), user.getUserId());
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.PASSWORD_UNCHANGED);
        }

        loginRateLimiter.resetOnSuccess(clientIp, username);
        int newAuthVersion = Math.incrementExact(user.getAuthVersion());
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setAuthVersion(newAuthVersion);
        userRepository.saveAndFlush(user);
        eventPublisher.publishEvent(new TraderPasswordChangedEvent(user.getUserId()));

        log.info("Trader password changed");
        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getUserId(), JwtTokenProvider.TRADER_AUDIENCE, newAuthVersion);
        String refreshToken = jwtTokenProvider.generateRefreshToken(
                user.getUserId(), JwtTokenProvider.TRADER_AUDIENCE, newAuthVersion);
        return LoginResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .expiresIn(jwtTokenProvider.getExpirationMs() / 1000)
                .build();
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
            int authVersion = 0;
            String subject = username;
            if (JwtTokenProvider.ADMIN_AUDIENCE.equals(audience)) {
                adminUserRepository.findByUsername(username)
                        .filter(admin -> admin.isEnabled())
                        .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));
            } else {
                var user = userRepository.findByUserId(username)
                        .filter(candidate -> candidate.isEnabled())
                        .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));
                authVersion = user.getAuthVersion();
                subject = user.getUserId();
                if (jwtTokenProvider.getAuthVersion(refreshToken) != authVersion) {
                    throw new BusinessException(ErrorCode.TOKEN_INVALID);
                }
            }

            // 将旧 Refresh Token 立即列入黑名单废除
            tokenBlacklistService.blacklist(refreshToken, jwtTokenProvider.getRefreshExpirationMs());

            String newAccessToken = jwtTokenProvider.generateAccessToken(subject, audience, authVersion);
            String newRefreshToken = jwtTokenProvider.generateRefreshToken(subject, audience, authVersion);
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

    @Transactional(readOnly = true)
    public TraderProfileResponse getTraderProfile(Long userId) {
        var user = userRepository.findById(userId)
                .filter(candidate -> candidate.isEnabled())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        return new TraderProfileResponse(user.getUserId(), user.getUsername());
    }

    @Transactional
    public TraderProfileResponse updateTraderDisplayName(Long userId, String displayName) {
        var user = userRepository.findById(userId)
                .filter(candidate -> candidate.isEnabled())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        String normalized = displayName == null ? "" : displayName.trim();
        if (normalized.isEmpty() || normalized.length() > 50) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "表示名长度须在 1~50 个字符之间");
        }
        user.setUsername(normalized);
        userRepository.saveAndFlush(user);
        return new TraderProfileResponse(user.getUserId(), user.getUsername());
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
