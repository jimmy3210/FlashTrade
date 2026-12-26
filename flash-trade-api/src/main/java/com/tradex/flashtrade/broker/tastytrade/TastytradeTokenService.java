package com.tradex.flashtrade.broker.tastytrade;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerResponseException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.TastytradeAccountOAuthCredentialStore;
import com.tradex.flashtrade.service.TastytradeAccountOAuthCredentialStore.AccountCredentials;

@Component
public class TastytradeTokenService {

    private static final Logger log = LoggerFactory.getLogger(TastytradeTokenService.class);
    private static final String BROKER = "TASTYTRADE";

    private final TastytradeProperties props;
    private final TastytradeAccountOAuthCredentialStore credentialStore;
    private final RedisTemplate<String, String> redisTemplate;
    private final TastytradeRequestRateLimiter requestRateLimiter;
    private final ObjectMapper objectMapper;

    public TastytradeTokenService(
            TastytradeProperties props,
            TastytradeAccountOAuthCredentialStore credentialStore,
            RedisTemplate<String, String> redisTemplate,
            TastytradeRequestRateLimiter requestRateLimiter,
            ObjectMapper objectMapper) {
        this.props = props;
        this.credentialStore = credentialStore;
        this.redisTemplate = redisTemplate;
        this.requestRateLimiter = requestRateLimiter;
        this.objectMapper = objectMapper;
    }

    public String getSessionToken(BrokerMode mode, String accountNumber) {
        long lookupStartedAt = System.nanoTime();
        AccountCredentials credentials = getCredentials(mode, accountNumber);
        String cached = redisTemplate.opsForValue().get(tokenKey(mode, accountNumber, credentials));
        if (cached != null && !cached.isBlank()) {
            log.debug("Tastytrade token lookup result=cache_hit mode={} duration_ms={}",
                    mode, elapsedMillis(lookupStartedAt));
            return cached;
        }
        log.debug("Tastytrade token lookup result=cache_miss mode={} duration_ms={}",
                mode, elapsedMillis(lookupStartedAt));
        long refreshStartedAt = System.nanoTime();
        try {
            String token = refreshToken(mode, accountNumber, credentials);
            log.debug("Tastytrade token refresh result=success mode={} duration_ms={}",
                    mode, elapsedMillis(refreshStartedAt));
            return token;
        } catch (RuntimeException exception) {
            log.debug("Tastytrade token refresh result=failure mode={} duration_ms={} failure_type={}",
                    mode, elapsedMillis(refreshStartedAt), exception.getClass().getSimpleName());
            throw exception;
        }
    }

    public String refreshToken(BrokerMode mode, String accountNumber) {
        return refreshToken(mode, accountNumber, getCredentials(mode, accountNumber));
    }

    public void clearToken(BrokerMode mode, String accountNumber) {
        AccountCredentials credentials = getCredentials(mode, accountNumber);
        redisTemplate.delete(tokenKey(mode, accountNumber, credentials));
        log.debug("Tastytrade account token cleared");
    }

    public CredentialValidation validateCredentials(
            BrokerMode mode,
            String clientSecret,
            String refreshToken) {
        if (mode == BrokerMode.MOCK) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "MOCK 环境不接受 Tastytrade OAuth 凭证");
        }
        OAuthTokenResponse response = requestOAuthToken(
                mode, new OAuthCredentials(clientSecret, refreshToken));
        if (response == null || !hasText(response.accessToken())) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade 未返回有效 Access Token；凭证未保存");
        }
        String effectiveRefreshToken = hasText(response.refreshToken())
                ? response.refreshToken()
                : refreshToken;
        return new CredentialValidation(response.accessToken(), effectiveRefreshToken);
    }

    public boolean hasCredentials(String accountNumber, BrokerMode mode) {
        return credentialStore.hasCredentials(accountNumber, mode);
    }

    public boolean credentialsMatch(List<String> accountNumbers, BrokerMode mode) {
        if (accountNumbers == null || accountNumbers.isEmpty()) {
            return false;
        }
        String fingerprint = credentialStore.credentialFingerprint(accountNumbers.get(0), mode);
        return accountNumbers.stream()
                .skip(1)
                .allMatch(accountNumber ->
                        fingerprint.equals(credentialStore.credentialFingerprint(accountNumber, mode)));
    }

    private AccountCredentials getCredentials(BrokerMode mode, String accountNumber) {
        if (mode == BrokerMode.MOCK) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "MOCK 环境不应请求 Tastytrade OAuth Token");
        }
        return credentialStore.getCredentials(accountNumber, mode);
    }

    private String refreshToken(
            BrokerMode mode,
            String accountNumber,
            AccountCredentials credentials) {
        OAuthTokenResponse response = requestOAuthToken(
                mode, new OAuthCredentials(credentials.clientSecret(), credentials.refreshToken()));
        if (response == null || !hasText(response.accessToken())) {
            log.warn("Tastytrade OAuth token refresh response missing access_token "
                            + "mode={} response_present={} refresh_token_present={} expires_in_present={}",
                    mode,
                    response != null,
                    response != null && hasText(response.refreshToken()),
                    response != null && response.expiresIn() != null);
            throw new BrokerApiException(BROKER, 401, "Tastytrade 未返回 access_token");
        }
        long ttlSeconds = response.expiresIn() != null ? response.expiresIn() : 900;
        String bearer = "Bearer " + response.accessToken();
        AccountCredentials tokenCredentials = credentials;
        boolean cacheable = true;
        if (hasText(response.refreshToken())) {
            cacheable = credentialStore.updateRefreshTokenIfCurrent(
                    accountNumber,
                    mode,
                    credentials.clientSecret(),
                    credentials.refreshToken(),
                    response.refreshToken());
            if (cacheable) {
                tokenCredentials = new AccountCredentials(
                        credentials.id(),
                        credentials.clientSecret(),
                        response.refreshToken(),
                        credentials.updatedAt());
            }
        }
        if (cacheable) {
            redisTemplate.opsForValue().set(
                    tokenKey(mode, accountNumber, tokenCredentials),
                    bearer,
                    Duration.ofSeconds(Math.max(60, ttlSeconds - 60)));
        }
        return bearer;
    }

    private OAuthTokenResponse requestOAuthToken(BrokerMode mode, OAuthCredentials credentials) {
        try {
            String baseUrl = props.getBaseUrl(mode);
            validateBaseUrl(mode, baseUrl);
            ResponseEntity<OAuthTokenResponse> entity = TastytradeWebClientBuilder.builder()
                    .baseUrl(baseUrl)
                    .defaultHeader("User-Agent", "FlashTrade/1.0")
                    .filter(requestRateLimiter.exchangeFilter())
                    .build()
                    .post()
                    .uri("/oauth/token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(Map.of(
                            "grant_type", "refresh_token",
                            "refresh_token", credentials.refreshToken(),
                            "client_secret", credentials.clientSecret()))
                    .retrieve()
                    .toEntity(OAuthTokenResponse.class)
                    .block();
            if (entity == null) {
                return null;
            }
            OAuthTokenResponse response = entity.getBody();
            if (response == null) {
                MediaType contentType = entity.getHeaders().getContentType();
                log.warn("Tastytrade OAuth token endpoint returned empty body "
                                + "mode={} http_status={} content_length={} content_type_present={} json_content_type={}",
                        mode,
                        entity.getStatusCode().value(),
                        entity.getHeaders().getContentLength(),
                        contentType != null,
                        contentType != null && MediaType.APPLICATION_JSON.isCompatibleWith(contentType));
            }
            return response;
        } catch (WebClientResponseException ex) {
            String providerErrorCode = extractOAuthErrorCode(ex);
            int status = ex.getStatusCode().value();
            log.warn("Tastytrade OAuth token request rejected mode={} http_status={} provider_error_code={}",
                    mode,
                    status,
                    providerErrorCode == null ? "unavailable" : providerErrorCode);
            if (status >= 500 && status < 600) {
                throw new BrokerResponseException(
                        ErrorCode.BROKER_UNAVAILABLE,
                        BROKER,
                        status,
                        oauthFailureMessage(ex),
                        null);
            }
            if (status == 429) {
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                        oauthFailureMessage(ex));
            }
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    oauthFailureMessage(ex));
        } catch (WebClientRequestException ex) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "无法连接 Tastytrade OAuth 服务；请检查券商服务状态");
        }
    }

    String oauthFailureMessage(WebClientResponseException exception) {
        int status = exception.getStatusCode().value();
        if (status == 429) {
            return "Tastytrade OAuth 请求频率过高，请等待限流窗口后再试；系统未自动重试。";
        }

        String providerError = extractOAuthErrorCode(exception);
        return switch (providerError == null ? "" : providerError) {
            case "invalid_client", "invalid_client_secret" ->
                    "Tastytrade 拒绝了 Client Secret；请确认使用当前环境和 OAuth 应用对应的 Secret。";
            case "invalid_grant", "invalid_refresh_token" ->
                    "Tastytrade 拒绝了 personal Grant Refresh Token；请确认 Grant 未撤销，且与 Client Secret 属于同一环境和应用。";
            case "unauthorized_client" ->
                    "Tastytrade OAuth 应用未授权此 Grant；请在同一环境的应用下重新创建 personal Grant。";
            case "unsupported_grant_type", "invalid_request" ->
                    "Tastytrade 拒绝了 OAuth 请求参数；请确认当前环境和 personal Grant 配置。";
            case "invalid_scope" ->
                    "Tastytrade OAuth Grant 未包含所需权限；请检查应用 scopes 并重新创建 Grant。";
            default -> oauthStatusFailureMessage(status);
        };
    }

    private String extractOAuthErrorCode(WebClientResponseException exception) {
        String responseBody = exception.getResponseBodyAsString();
        if (responseBody.length() > 4096) {
            return null;
        }

        try {
            String providerError = extractOAuthErrorCode(objectMapper.readTree(responseBody));
            return providerError != null && providerError.matches("[a-z0-9_]{1,48}")
                    ? providerError
                    : null;
        } catch (JsonProcessingException ignored) {
            return null;
        }
    }

    private String oauthStatusFailureMessage(int status) {
        return switch (status) {
            case 400 -> "Tastytrade 拒绝了 OAuth 请求；请核对 Sandbox/Live 环境、Client Secret 和 personal Grant。";
            case 401 -> "Tastytrade OAuth 身份验证失败；请确认 Client Secret 与该应用和环境匹配。";
            case 403 -> "Tastytrade OAuth 请求未获授权；请确认应用、Grant 和所需 scopes 已授权。";
            case 404 -> "Tastytrade OAuth 接口未找到；请确认 Sandbox/Live 环境配置正确。";
            case 408 -> "Tastytrade OAuth 请求超时；请稍后检查并重试，系统未自动重放请求。";
            default -> {
                if (status >= 500 && status < 600) {
                    yield "Tastytrade OAuth 服务暂时异常，请稍后再试。";
                }
                if (status >= 400) {
                    yield "Tastytrade 拒绝了 OAuth 请求；请核对环境、应用授权和凭证配置。";
                }
                yield "Tastytrade OAuth 刷新失败；请核对环境和凭证配置。";
            }
        };
    }

    private String extractOAuthErrorCode(JsonNode response) {
        if (response == null || !response.isObject()) {
            return null;
        }
        String code = readOAuthErrorCode(response.get("error_code"));
        if (code == null) {
            code = readOAuthErrorCode(response.get("error"));
        }
        if (code == null) {
            code = readOAuthErrorCode(response.get("code"));
        }
        if (code == null && response.path("errors").isArray()) {
            for (JsonNode error : response.path("errors")) {
                code = readOAuthErrorCode(error);
                if (code != null) {
                    break;
                }
            }
        }
        return code == null ? null : code.trim().toLowerCase(Locale.ROOT)
                .replace('-', '_').replace(' ', '_');
    }

    private String readOAuthErrorCode(JsonNode error) {
        if (error == null) {
            return null;
        }
        if (error.isTextual()) {
            return error.textValue();
        }
        if (error.isObject()) {
            for (String field : List.of("code", "error", "type")) {
                JsonNode code = error.get(field);
                if (code != null && code.isTextual()) {
                    return code.textValue();
                }
            }
        }
        return null;
    }

    private void validateBaseUrl(BrokerMode mode, String baseUrl) {
        String expectedHost = mode == BrokerMode.SANDBOX
                ? "api.cert.tastyworks.com"
                : "api.tastyworks.com";
        try {
            if (baseUrl == null || baseUrl.isBlank()) {
                throw new IllegalArgumentException("Missing API origin");
            }
            URI uri = URI.create(baseUrl);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !expectedHost.equalsIgnoreCase(uri.getHost())
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || uri.getUserInfo() != null
                    || (uri.getPath() != null && !uri.getPath().isEmpty() && !"/".equals(uri.getPath()))
                    || uri.getQuery() != null
                    || uri.getFragment() != null) {
                throw new IllegalArgumentException("Unexpected API origin");
            }
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade API 地址不是所选环境的官方地址");
        }
    }

    private String tokenKey(BrokerMode mode, String accountNumber, AccountCredentials credentials) {
        String keyMaterial = props.getBaseUrl(mode).trim().toLowerCase(Locale.ROOT)
                + '\0' + mode.name() + '\0' + accountNumber
                + '\0' + credentials.clientSecret() + '\0' + credentials.refreshToken();
        return "tastytrade:token:" + mode.name().toLowerCase(Locale.ROOT)
                + ":" + sha256(keyMaterial);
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    private record OAuthCredentials(String clientSecret, String refreshToken) {
    }

    public record CredentialValidation(String accessToken, String refreshToken) {
    }

    private static class OAuthTokenResponse {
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
