package com.tradex.flashtrade.broker.tastytrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.service.TastytradeAccountOAuthCredentialStore;
import com.tradex.flashtrade.service.TastytradeAccountOAuthCredentialStore.AccountCredentials;

import reactor.core.publisher.Mono;

class TastytradeTokenServiceTest {

    @Test
    void cachesAreScopedToBrokerAccountEnvironmentAndCredentials() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn("Bearer cached-token");

        TastytradeAccountOAuthCredentialStore credentialStore =
                mock(TastytradeAccountOAuthCredentialStore.class);
        when(credentialStore.getCredentials("account-a", BrokerMode.SANDBOX))
                .thenReturn(credentials("secret-a", "refresh-a"), credentials("secret-b", "refresh-b"));
        when(credentialStore.getCredentials("account-b", BrokerMode.SANDBOX))
                .thenReturn(credentials("secret-a", "refresh-a"));
        when(credentialStore.getCredentials("account-a", BrokerMode.PRODUCTION))
                .thenReturn(credentials("secret-a", "refresh-a"));
        TastytradeTokenService service = service(
                new TastytradeProperties(), credentialStore, redisTemplate);

        assertEquals("Bearer cached-token", service.getSessionToken(BrokerMode.SANDBOX, "account-a"));
        assertEquals("Bearer cached-token", service.getSessionToken(BrokerMode.PRODUCTION, "account-a"));
        assertEquals("Bearer cached-token", service.getSessionToken(BrokerMode.SANDBOX, "account-b"));
        assertEquals("Bearer cached-token", service.getSessionToken(BrokerMode.SANDBOX, "account-a"));

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations, times(4)).get(keyCaptor.capture());
        List<String> keys = keyCaptor.getAllValues();
        assertNotEquals(keys.get(0), keys.get(1));
        assertNotEquals(keys.get(0), keys.get(2));
        assertNotEquals(keys.get(0), keys.get(3));
        assertTrue(keys.stream().noneMatch(key -> key.contains("secret") || key.contains("refresh")
                || key.contains("account-a") || key.contains("account-b")));
        verify(credentialStore, times(2)).getCredentials("account-a", BrokerMode.SANDBOX);
    }

    @Test
    void refusesOAuthValidationForMockOrNonCanonicalOrigins() {
        TastytradeProperties properties = new TastytradeProperties();
        properties.setSandboxBaseUrl("http://127.0.0.1:8081");
        TastytradeTokenService service = service(
                properties,
                mock(TastytradeAccountOAuthCredentialStore.class),
                mock(RedisTemplate.class));

        assertThrows(BusinessException.class,
                () -> service.validateCredentials(BrokerMode.MOCK, "secret", "refresh-token"));
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.validateCredentials(BrokerMode.SANDBOX, "secret", "refresh-token"));
        assertTrue(exception.getMessage().contains("官方地址"));
    }

    @Test
    void mapsOAuthCredentialErrorsWithoutExposingProviderDetails() {
        TastytradeTokenService service = service(
                new TastytradeProperties(),
                mock(TastytradeAccountOAuthCredentialStore.class),
                mock(RedisTemplate.class));
        String sensitiveDescription = "provider detail that must not reach the caller";

        WebClientResponseException invalidClient = oauthException(
                "{\"error\":\"invalid_client\",\"error_description\":\"" + sensitiveDescription + "\"}");
        WebClientResponseException invalidGrant = oauthException(
                "{\"error\":\"invalid_grant\",\"error_description\":\"" + sensitiveDescription + "\"}");
        WebClientResponseException topLevelInvalidGrant = oauthException(
                "{\"error_code\":\"invalid_grant\",\"error_description\":\""
                        + sensitiveDescription + "\"}");
        WebClientResponseException nestedInvalidGrant = oauthException(
                "{\"error\":{\"code\":\"invalid_grant\",\"message\":\"" + sensitiveDescription + "\"}}");

        String clientMessage = service.oauthFailureMessage(invalidClient);
        String grantMessage = service.oauthFailureMessage(invalidGrant);
        String topLevelGrantMessage = service.oauthFailureMessage(topLevelInvalidGrant);
        String nestedGrantMessage = service.oauthFailureMessage(nestedInvalidGrant);

        assertTrue(clientMessage.contains("Client Secret"));
        assertTrue(grantMessage.contains("Refresh Token"));
        assertTrue(topLevelGrantMessage.contains("Refresh Token"));
        assertTrue(nestedGrantMessage.contains("Refresh Token"));
        assertFalse(clientMessage.contains(sensitiveDescription));
        assertFalse(grantMessage.contains(sensitiveDescription));
        assertFalse(topLevelGrantMessage.contains(sensitiveDescription));
        assertFalse(nestedGrantMessage.contains(sensitiveDescription));
    }

    @Test
    void givesSafeFallbackForUnknownOrMalformedOAuthErrors() {
        TastytradeTokenService service = service(
                new TastytradeProperties(),
                mock(TastytradeAccountOAuthCredentialStore.class),
                mock(RedisTemplate.class));
        WebClientResponseException unknownError = oauthException("{\"error\":\"other_error\"}");
        WebClientResponseException malformedBody = oauthException("not-json");

        String unknownMessage = service.oauthFailureMessage(unknownError);
        String malformedMessage = service.oauthFailureMessage(malformedBody);
        assertTrue(unknownMessage.contains("拒绝了 OAuth 请求"));
        assertTrue(malformedMessage.contains("拒绝了 OAuth 请求"));
        assertFalse(unknownMessage.contains("400"));
        assertFalse(malformedMessage.contains("400"));
    }

    @Test
    void givesDifferentMessagesForHttpStatusCategories() {
        TastytradeTokenService service = service(
                new TastytradeProperties(),
                mock(TastytradeAccountOAuthCredentialStore.class),
                mock(RedisTemplate.class));

        assertTrue(service.oauthFailureMessage(oauthException(401, ""))
                .contains("身份验证失败"));
        assertTrue(service.oauthFailureMessage(oauthException(403, ""))
                .contains("未获授权"));
        assertTrue(service.oauthFailureMessage(oauthException(404, ""))
                .contains("接口未找到"));
        assertTrue(service.oauthFailureMessage(oauthException(429, ""))
                .contains("限流窗口"));
        assertTrue(service.oauthFailureMessage(oauthException(503, ""))
                .contains("服务暂时异常"));
    }

    private TastytradeTokenService service(
            TastytradeProperties properties,
            TastytradeAccountOAuthCredentialStore credentialStore,
            RedisTemplate<String, String> redisTemplate) {
        TastytradeRequestRateLimiter requestRateLimiter = mock(TastytradeRequestRateLimiter.class);
        when(requestRateLimiter.exchangeFilter())
                .thenReturn(ExchangeFilterFunction.ofRequestProcessor(Mono::just));
        return new TastytradeTokenService(
                properties, credentialStore, redisTemplate, requestRateLimiter, new ObjectMapper());
    }

    private AccountCredentials credentials(String clientSecret, String refreshToken) {
        return new AccountCredentials(1L, clientSecret, refreshToken, null);
    }

    private WebClientResponseException oauthException(String body) {
        return oauthException(400, body);
    }

    private WebClientResponseException oauthException(int status, String body) {
        return WebClientResponseException.create(
                status,
                "OAuth error",
                HttpHeaders.EMPTY,
                body.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);
    }
}
