package com.tradex.flashtrade.broker.tastytrade;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

/**
 * Tastytrade OAuth2 token management.
 */
@Component
public class TastytradeTokenService {

    private static final Logger log = LoggerFactory.getLogger(TastytradeTokenService.class);
    private static final String BROKER = "TASTYTRADE";

    private final TastytradeProperties props;
    private final RedisTemplate<String, String> redisTemplate;
    private final TastytradeRequestRateLimiter requestRateLimiter;

    public TastytradeTokenService(
            TastytradeProperties props,
            RedisTemplate<String, String> redisTemplate,
            TastytradeRequestRateLimiter requestRateLimiter) {
        this.props = props;
        this.redisTemplate = redisTemplate;
        this.requestRateLimiter = requestRateLimiter;
    }

    public String getSessionToken() {
        return getSessionToken(BrokerMode.PRODUCTION);
    }

    public String getSessionToken(BrokerMode mode) {
        // 优先从缓存读取
        String key = tokenKey(mode);
        String cached = redisTemplate.opsForValue().get(key);
        if (cached != null && !cached.isBlank()) {
            return cached;
        }
        return refreshToken(mode);
    }

    public String refreshToken() {
        return refreshToken(BrokerMode.PRODUCTION);
    }

    public String refreshToken(BrokerMode mode) {
        if (hasOAuthCredentials(mode)) {
            return refreshOAuthToken(mode);
        }
        log.error("Tastytrade: 未配置 {} OAuth2 凭证", mode);
        throw new BrokerApiException(BROKER, 401, "Tastytrade " + mode + " OAuth2 凭证未配置");
    }

    public void clearToken() {
        clearToken(BrokerMode.PRODUCTION);
    }

    public void clearToken(BrokerMode mode) {
        redisTemplate.delete(tokenKey(mode));
        log.debug("Tastytrade: Token 已清除");
    }

    private String tokenKey(BrokerMode mode) {
        String credentialType = hasOAuthCredentials(mode) ? "oauth" : "default";
        String credential = String.valueOf(props.getClientSecret(mode)) + '\0'
                + String.valueOf(props.getRefreshToken(mode));
        String keyMaterial = props.getBaseUrl(mode).trim().toLowerCase(Locale.ROOT)
                + '\0' + mode.name() + '\0' + credentialType + '\0' + credential;
        return "tastytrade:token:" + mode.name().toLowerCase(Locale.ROOT)
                + ":" + credentialType + ":" + sha256(keyMaterial);
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private boolean hasOAuthCredentials(BrokerMode mode) {
        return isNotBlank(props.getClientSecret(mode)) && isNotBlank(props.getRefreshToken(mode));
    }

    private String refreshOAuthToken(BrokerMode mode) {
        try {
            String baseUrl = props.getBaseUrl(mode);
            TastytradeOAuthTokenResponse response = WebClient.builder()
                    .baseUrl(baseUrl)
                    .defaultHeader("User-Agent", "FlashTrade/1.0")
                    .filter(requestRateLimiter.exchangeFilter())
                    .build()
                    .post()
                    .uri("/oauth/token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(java.util.Map.of(
                            "grant_type", "refresh_token",
                            "refresh_token", props.getRefreshToken(mode),
                            "client_secret", props.getClientSecret(mode)))
                    .retrieve()
                    .bodyToMono(TastytradeOAuthTokenResponse.class)
                    .block();
            if (response == null || isNotBlank(response.accessToken()) == false) {
                throw new BrokerApiException(BROKER, 401, "Tastytrade 未返回 access_token");
            }
            long ttlSeconds = response.expiresIn() != null ? response.expiresIn() : 900;
            String bearer = "Bearer " + response.accessToken();
            redisTemplate.opsForValue().set(
                    tokenKey(mode), bearer, Duration.ofSeconds(Math.max(60, ttlSeconds - 60)));
            if (isNotBlank(response.refreshToken())) {
                props.setRefreshToken(mode, response.refreshToken());
            }
            return bearer;
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == 429) {
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                        "Tastytrade OAuth 请求频率过高，已停止自动重试");
            }
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade OAuth 刷新失败，HTTP status=" + ex.getRawStatusCode());
        }
    }

    private boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static class TastytradeOAuthTokenResponse {
        @com.fasterxml.jackson.annotation.JsonProperty("access_token")
        private String accessToken;
        @com.fasterxml.jackson.annotation.JsonProperty("refresh_token")
        private String refreshToken;
        @com.fasterxml.jackson.annotation.JsonProperty("expires_in")
        private Long expiresIn;

        public String accessToken() { return accessToken; }
        public String refreshToken() { return refreshToken; }
        public Long expiresIn() { return expiresIn; }
    }
}
