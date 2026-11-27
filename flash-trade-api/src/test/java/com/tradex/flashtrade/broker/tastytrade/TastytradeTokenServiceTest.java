package com.tradex.flashtrade.broker.tastytrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;

import com.sun.net.httpserver.HttpServer;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.exception.BrokerApiException;

import reactor.core.publisher.Mono;

class TastytradeTokenServiceTest {

    @Test
    void refreshesOAuthTokenUsingProviderJsonContract() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> userAgent = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/oauth/token", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            byte[] response = """
                    {"access_token":"test-access-token","expires_in":900}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            TastytradeProperties properties = new TastytradeProperties();
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            properties.setClientSecret("test-client-secret");
            properties.setRefreshToken("test-refresh-token");

            @SuppressWarnings("unchecked")
            RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
            @SuppressWarnings("unchecked")
            ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get(anyString())).thenReturn(null);
            TastytradeRequestRateLimiter requestRateLimiter = mock(TastytradeRequestRateLimiter.class);
            when(requestRateLimiter.exchangeFilter())
                    .thenReturn(ExchangeFilterFunction.ofRequestProcessor(Mono::just));

            TastytradeTokenService service = new TastytradeTokenService(
                    properties, redisTemplate, requestRateLimiter);

            assertEquals("Bearer test-access-token", service.getSessionToken());
            assertTrue(contentType.get().startsWith(MediaType.APPLICATION_JSON_VALUE));
            assertEquals("FlashTrade/1.0", userAgent.get());
            assertTrue(requestBody.get().contains("\"grant_type\":\"refresh_token\""));
            assertTrue(requestBody.get().contains("\"refresh_token\":\"test-refresh-token\""));
            assertTrue(requestBody.get().contains("\"client_secret\":\"test-client-secret\""));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void isolatesCachedTokensByEnvironmentAndCredentialWithoutExposingSecretsInKeys() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn("Bearer cached-token");

        assertEquals("Bearer cached-token", cachedService(
                redisTemplate, "https://api.tastyworks.com", "prod-refresh-token").getSessionToken());
        assertEquals("Bearer cached-token", cachedService(
                redisTemplate, "https://api.cert.tastyworks.com", "prod-refresh-token").getSessionToken());
        assertEquals("Bearer cached-token", cachedService(
                redisTemplate, "https://api.tastyworks.com", "different-refresh-token").getSessionToken());
        assertEquals("Bearer cached-token", cachedService(
                redisTemplate, "https://api.tastyworks.com", "prod-refresh-token").getSessionToken());

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations, times(4)).get(keyCaptor.capture());
        var keys = keyCaptor.getAllValues();
        assertNotEquals(keys.get(0), keys.get(1));
        assertNotEquals(keys.get(0), keys.get(2));
        assertEquals(keys.get(0), keys.get(3));
        assertTrue(keys.stream().noneMatch(key -> key.contains("prod-refresh-token")));
    }

    @Test
    void requiresOAuthCredentialsInsteadOfTreatingAnApiKeyAsBearerToken() {
        TastytradeTokenService service = new TastytradeTokenService(
                new TastytradeProperties(),
                mock(RedisTemplate.class),
                mock(TastytradeRequestRateLimiter.class));

        assertThrows(BrokerApiException.class, service::refreshToken);
    }

    private TastytradeTokenService cachedService(
            RedisTemplate<String, String> redisTemplate, String baseUrl, String refreshToken) {
        TastytradeProperties properties = new TastytradeProperties();
        properties.setBaseUrl(baseUrl);
        properties.setRefreshToken(refreshToken);
        return new TastytradeTokenService(
                properties, redisTemplate, mock(TastytradeRequestRateLimiter.class));
    }
}
