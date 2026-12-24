package com.tradex.flashtrade.broker.tastytrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;

import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

import reactor.core.publisher.Mono;

class TastytradeRequestRateLimiterTest {

    @Test
    void classifiesOrderAndPositionReadsSeparately() {
        TastytradeRequestRateLimiter limiter = limiter(mockRedisTemplate(), 3);

        assertEquals(TastytradeRequestRateLimiter.Lane.ORDER_READ,
                limiter.classify(request(HttpMethod.GET, "/accounts/acct/orders")));
        assertEquals(TastytradeRequestRateLimiter.Lane.POSITIONS_READ,
                limiter.classify(request(HttpMethod.GET, "/accounts/acct/positions")));
        assertEquals(TastytradeRequestRateLimiter.Lane.ORDER_WRITE,
                limiter.classify(request(HttpMethod.POST, "/accounts/acct/orders")));
        ClientRequest priorityRead = ClientRequest.create(
                        HttpMethod.GET, URI.create("https://api.tastyworks.com/accounts/acct/orders/123"))
                .attribute(TastytradeRequestRateLimiter.PRIORITY_ORDER_READ_ATTRIBUTE, true)
                .build();
        assertEquals(TastytradeRequestRateLimiter.Lane.ORDER_READ_AFTER_SUBMIT,
                limiter.classify(priorityRead));
    }

    @Test
    void postSubmitOrderReadUsesGlobalBudgetInsteadOfPollingInterval() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(0L);
        TastytradeRequestRateLimiter limiter = limiter(redisTemplate, 0);

        limiter.acquire(TastytradeRequestRateLimiter.Lane.ORDER_READ_AFTER_SUBMIT);

        verify(redisTemplate).execute(
                any(RedisScript.class),
                eq(List.of(
                        "broker:rate-limit:{tastytrade}:global-read",
                        "broker:rate-limit:{tastytrade}:lane:order_read_after_submit")),
                eq("10"), eq("10"), eq("10"), eq("10.0"), eq("120000"));
    }

    @Test
    void orderWriteIsNotLocallyLimitedAndRetriesThreeExplicit429Responses() {
        RedisTemplate<String, String> redisTemplate = mockRedisTemplate();
        TastytradeRequestRateLimiter limiter = limiter(redisTemplate, 0);
        AtomicInteger calls = new AtomicInteger();
        ExchangeFunction exchange = ignored -> {
            int call = calls.incrementAndGet();
            HttpStatus status = call <= 3 ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.OK;
            return Mono.just(ClientResponse.create(status).build());
        };

        ClientResponse response = limiter.exchangeFilter()
                .filter(request(HttpMethod.POST, "/accounts/acct/orders"), exchange)
                .block(Duration.ofSeconds(2));

        assertEquals(4, calls.get());
        assertEquals(HttpStatus.OK, response.statusCode());
        verifyNoInteractions(redisTemplate);
        response.releaseBody().block();
    }

    @Test
    void doesNotRetryAuthenticationRateLimitResponses() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(0L);
        TastytradeRequestRateLimiter limiter = limiter(redisTemplate, 0);
        AtomicInteger calls = new AtomicInteger();
        ExchangeFunction exchange = ignored -> {
            calls.incrementAndGet();
            return Mono.just(ClientResponse.create(HttpStatus.TOO_MANY_REQUESTS).build());
        };

        ClientResponse response = limiter.exchangeFilter()
                .filter(request(HttpMethod.POST, "/oauth/token"), exchange)
                .block(Duration.ofSeconds(2));

        assertEquals(1, calls.get());
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, response.statusCode());
        response.releaseBody().block();
    }

    @Test
    void responseBodyInstrumentationPreservesTokenJson() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(0L);
        TastytradeRequestRateLimiter limiter = limiter(redisTemplate, 0);
        String expectedBody = "{\"access_token\":\"test-token\"}";
        ClientResponse originalResponse = ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", "application/json")
                .body(expectedBody)
                .build();
        assertEquals(expectedBody,
                originalResponse.bodyToMono(String.class).block(Duration.ofSeconds(2)));

        ExchangeFunction exchange = ignored -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", "application/json")
                .body(expectedBody)
                .build());

        ClientResponse response = limiter.exchangeFilter()
                .filter(request(HttpMethod.POST, "/oauth/token"), exchange)
                .block(Duration.ofSeconds(2));

        assertEquals(expectedBody, response.bodyToMono(String.class).block(Duration.ofSeconds(2)));
    }

    @Test
    void retriesTransientServerErrorsForSafeOrderReads() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(0L);
        TastytradeRequestRateLimiter limiter = limiter(redisTemplate, 0);
        AtomicInteger calls = new AtomicInteger();
        ExchangeFunction exchange = ignored -> {
            int call = calls.incrementAndGet();
            HttpStatus status = call <= 3 ? HttpStatus.BAD_GATEWAY : HttpStatus.OK;
            return Mono.just(ClientResponse.create(status).build());
        };

        ClientResponse response = limiter.exchangeFilter()
                .filter(request(HttpMethod.GET, "/accounts/acct/orders"), exchange)
                .block(Duration.ofSeconds(2));

        assertEquals(4, calls.get());
        assertEquals(HttpStatus.OK, response.statusCode());
        response.releaseBody().block();
    }

    @Test
    void doesNotRetryOrderValidationRejections() {
        RedisTemplate<String, String> redisTemplate = mockRedisTemplate();
        TastytradeRequestRateLimiter limiter = limiter(redisTemplate, 0);
        AtomicInteger calls = new AtomicInteger();
        ExchangeFunction exchange = ignored -> {
            calls.incrementAndGet();
            return Mono.just(ClientResponse.create(HttpStatus.UNPROCESSABLE_ENTITY).build());
        };

        ClientResponse response = limiter.exchangeFilter()
                .filter(request(HttpMethod.POST, "/accounts/acct/orders"), exchange)
                .block(Duration.ofSeconds(2));

        assertEquals(1, calls.get());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.statusCode());
        verifyNoInteractions(redisTemplate);
        response.releaseBody().block();
    }

    @Test
    void rejectsReadWhenRedisIndicatesWaitExceedsQueueBound() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(6000L);
        TastytradeRequestRateLimiter limiter = limiter(redisTemplate, 3);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> limiter.acquire(TastytradeRequestRateLimiter.Lane.POSITIONS_READ));

        assertEquals(ErrorCode.TOO_MANY_REQUESTS, exception.getErrorCode());
    }

    @Test
    void failsClosedWhenSharedRateLimitStoreIsUnavailable() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        when(redisTemplate.execute(
                any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("redis unavailable"));
        TastytradeRequestRateLimiter limiter = limiter(redisTemplate, 3);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> limiter.acquire(TastytradeRequestRateLimiter.Lane.ACCOUNT_READ));

        assertEquals(ErrorCode.BROKER_UNAVAILABLE, exception.getErrorCode());
    }

    private TastytradeRequestRateLimiter limiter(RedisTemplate<String, String> redisTemplate, long retryBaseDelayMillis) {
        return new TastytradeRequestRateLimiter(
                redisTemplate, 10, 5, 3, 2, 3, 3, 5000, retryBaseDelayMillis);
    }

    private RedisTemplate<String, String> mockRedisTemplate() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        return redisTemplate;
    }

    private ClientRequest request(HttpMethod method, String path) {
        return ClientRequest.create(method, URI.create("https://api.tastyworks.com" + path)).build();
    }
}
