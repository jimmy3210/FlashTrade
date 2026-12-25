package com.tradex.flashtrade.broker.tradier;

import com.fasterxml.jackson.databind.JsonNode;
import com.tradex.flashtrade.broker.tradier.config.TradierProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerHttpResponseException;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerConfigService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Duration;
import java.util.function.Supplier;
import java.time.format.DateTimeFormatter;

@Component
public class TradierRestClient {
    public static final String BROKER_NAME = "TRADIER";

    private final TradierProperties properties;
    private final BrokerAccountService brokerAccountService;
    private final RestClient.Builder restClientBuilder;
    private final TradierRequestRateLimiter rateLimiter;
    private final BrokerConfigService brokerConfigService;

    public TradierRestClient(TradierProperties properties, BrokerAccountService brokerAccountService) {
        this.properties = properties;
        this.brokerAccountService = brokerAccountService;
        this.restClientBuilder = null;
        this.rateLimiter = null;
        this.brokerConfigService = null;
    }

    public TradierRestClient(
            TradierProperties properties,
            BrokerAccountService brokerAccountService,
            RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.brokerAccountService = brokerAccountService;
        this.restClientBuilder = restClientBuilder;
        this.rateLimiter = null;
        this.brokerConfigService = null;
    }

    public TradierRestClient(
            TradierProperties properties,
            BrokerAccountService brokerAccountService,
            RestClient.Builder restClientBuilder,
            TradierRequestRateLimiter rateLimiter) {
        this.properties = properties;
        this.brokerAccountService = brokerAccountService;
        this.restClientBuilder = restClientBuilder;
        this.rateLimiter = rateLimiter;
        this.brokerConfigService = null;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public TradierRestClient(
            TradierProperties properties,
            BrokerAccountService brokerAccountService,
            RestClient.Builder restClientBuilder,
            TradierRequestRateLimiter rateLimiter,
            BrokerConfigService brokerConfigService) {
        this.properties = properties;
        this.brokerAccountService = brokerAccountService;
        this.restClientBuilder = restClientBuilder;
        this.rateLimiter = rateLimiter;
        this.brokerConfigService = brokerConfigService;
    }

    private RestClient client() {
        return client(modeFromProperties());
    }

    private RestClient client(BrokerMode mode) {
        String baseUrl = mode == BrokerMode.SANDBOX
                ? properties.getSandboxBaseUrl()
                : properties.getProductionBaseUrl();
        if (brokerConfigService != null) {
            baseUrl = brokerConfigService.getEffectiveBaseUrl(
                    BROKER_NAME, baseUrl);
        }
        RestClient.Builder builder = restClientBuilder == null
                ? RestClient.builder()
                : restClientBuilder;
        if (restClientBuilder == null) {
            SimpleClientHttpRequestFactory requestFactory =
                    new SimpleClientHttpRequestFactory();
            requestFactory.setConnectTimeout(properties.getConnectTimeoutMs());
            requestFactory.setReadTimeout(properties.getReadTimeoutMs());
            builder.requestFactory(requestFactory);
        }
        return builder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    private String accessToken() {
        return accessToken(modeFromProperties());
    }

    private String accessToken(BrokerMode mode) {
        boolean sandbox = mode == BrokerMode.SANDBOX;
        String token = sandbox
                ? firstConfigured(properties.getSandboxAccessToken(), properties.getAccessToken())
                : firstConfigured(properties.getProductionAccessToken(), properties.getAccessToken());
        if (token == null) {
            throw new BrokerApiException(BROKER_NAME, 401,
                    sandbox ? "TRADIER_SANDBOX_ACCESS_TOKEN 未配置" : "TRADIER_PRODUCTION_ACCESS_TOKEN 未配置");
        }
        return token;
    }

    private String accessToken(String accountId, BrokerMode mode) {
        if (brokerAccountService == null) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    401,
                    "Tradier 账户凭证不可用");
        }
        return brokerAccountService.getTradierAccessTokenForAccount(accountId, mode);
    }

    private BrokerMode modeFromProperties() {
        return "SANDBOX".equalsIgnoreCase(properties.getEnvironment())
                ? BrokerMode.SANDBOX
                : BrokerMode.PRODUCTION;
    }

    private BrokerMode modeForAccount(String accountId) {
        if (brokerAccountService != null) {
            return brokerAccountService.getTradierModeForAccount(accountId);
        }
        return modeFromProperties();
    }

    private String firstConfigured(String... tokens) {
        for (String token : tokens) {
            if (token != null && !token.isBlank()) return token.trim();
        }
        return null;
    }

    public JsonNode getAccountsProfile() {
        return get("/user/profile");
    }

    public JsonNode getAccountsProfile(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        String token = accessToken(accountId, mode);
        return executeRead(mode, TradierRequestRateLimiter.Lane.STANDARD,
                "account.profile",
                token,
                () -> client(mode).get()
                        .uri("/user/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .retrieve()
                        .body(JsonNode.class));
    }

    public JsonNode getBalances(String accountId) {
        return getForAccount("/accounts/{accountId}/balances", accountId);
    }

    public JsonNode getPositions(String accountId) {
        return getForAccount("/accounts/{accountId}/positions", accountId);
    }

    public JsonNode getOrders(String accountId) {
        return getForAccount("/accounts/{accountId}/orders", accountId);
    }

    public JsonNode getOrder(String accountId, String orderId) {
        return getForAccount("/accounts/{accountId}/orders/{orderId}", accountId, accountId, orderId);
    }

    public JsonNode getHistory(String accountId) {
        return getForAccount("/accounts/{accountId}/history", accountId);
    }

    public JsonNode getQuotes(String accountId, String symbols) {
        BrokerMode mode = modeForAccount(accountId);
        String token = accessToken(accountId, mode);
        return executeRead(mode, TradierRequestRateLimiter.Lane.MARKET,
                "market.quotes",
                token,
                () -> client(mode).get()
                        .uri(uriBuilder -> uriBuilder.path("/markets/quotes")
                                .queryParam("symbols", symbols)
                                .build())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .retrieve()
                        .body(JsonNode.class));
    }

    public JsonNode getMarketClock(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        String token = accessToken(accountId, mode);
        return executeRead(mode, TradierRequestRateLimiter.Lane.MARKET,
                "market.clock",
                token,
                () -> client(mode).get()
                        .uri("/markets/clock")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .retrieve()
                        .body(JsonNode.class));
    }

    public JsonNode placeOrder(String accountId, MultiValueMap<String, String> parameters) {
        BrokerMode mode = modeForAccount(accountId);
        String token = accessToken(accountId, mode);
        acquire(mode, TradierRequestRateLimiter.Lane.TRADING, "trade.place", token);
        try {
            return client(mode).post()
                    .uri("/accounts/{accountId}/orders", accountId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(parameters)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException ex) {
            throw toBrokerException(ex);
        }
    }

    public JsonNode replaceOrder(
            String accountId, String orderId, MultiValueMap<String, String> parameters) {
        BrokerMode mode = modeForAccount(accountId);
        String token = accessToken(accountId, mode);
        acquire(mode, TradierRequestRateLimiter.Lane.TRADING, "trade.replace", token);
        try {
            return client(mode).put()
                    .uri("/accounts/{accountId}/orders/{orderId}", accountId, orderId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(parameters)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException ex) {
            throw toBrokerException(ex);
        }
    }

    public void cancelOrder(String accountId, String orderId) {
        BrokerMode mode = modeForAccount(accountId);
        String token = accessToken(accountId, mode);
        acquire(mode, TradierRequestRateLimiter.Lane.TRADING, "trade.cancel", token);
        try {
            client(mode).delete()
                    .uri("/accounts/{accountId}/orders/{orderId}", accountId, orderId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw toBrokerException(ex);
        }
    }

    private JsonNode get(String path, Object... uriVariables) {
        try {
            return client().get()
                    .uri(path, uriVariables)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken())
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException ex) {
            throw toBrokerException(ex);
        }
    }

    private JsonNode getForAccount(String path, String accountId, Object... uriVariables) {
        BrokerMode mode = modeForAccount(accountId);
        String token = accessToken(accountId, mode);
        Object[] variables = uriVariables.length == 0
                ? new Object[] { accountId }
                : uriVariables;
        return executeRead(mode, TradierRequestRateLimiter.Lane.STANDARD,
                "account.read",
                token,
                () -> client(mode).get()
                        .uri(path, variables)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .retrieve()
                        .body(JsonNode.class));
    }

    public LinkedMultiValueMap<String, String> orderParameters(
            String side, String symbol, int quantity, String orderType,
            String duration, java.math.BigDecimal price) {
        LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("class", "equity");
        parameters.add("symbol", symbol);
        parameters.add("side", side);
        parameters.add("quantity", String.valueOf(quantity));
        parameters.add("type", orderType);
        parameters.add("duration", duration);
        if (price != null) {
            parameters.add("price", price.toPlainString());
        }
        return parameters;
    }

    private void acquire(
            BrokerMode mode,
            TradierRequestRateLimiter.Lane lane,
            String operation,
            String token) {
        if (rateLimiter != null) {
            rateLimiter.acquire(mode, lane, token);
        }
    }

    private JsonNode executeRead(
            BrokerMode mode,
            TradierRequestRateLimiter.Lane lane,
            String operation,
            String token,
            Supplier<JsonNode> request) {
        if (rateLimiter != null) {
            rateLimiter.acquire(mode, lane, token);
        }
        int retries = 0;
        while (true) {
            try {
                return request.get();
            } catch (RestClientResponseException exception) {
                if (exception.getStatusCode().value() == 429
                        && rateLimiter != null
                        && retries < rateLimiter.maxReadRetries()) {
                    retries++;
                    sleepBeforeRetry(exception, retries);
                    if (rateLimiter != null) {
                        rateLimiter.acquire(mode, lane, token);
                    }
                    continue;
                }
                throw toBrokerException(exception);
            } catch (ResourceAccessException exception) {
                if (rateLimiter != null && retries < rateLimiter.maxReadRetries()) {
                    retries++;
                    sleepBeforeRetry(retries);
                    rateLimiter.acquire(mode, lane, token);
                    continue;
                }
                throw new BrokerApiException(
                        BROKER_NAME,
                        503,
                        "Tradier API 网络请求失败");
            }
        }
    }

    private void sleepBeforeRetry(int retry) {
        sleepBeforeRetry(null, retry);
    }

    private void sleepBeforeRetry(
            RestClientResponseException exception,
            int retry) {
        long delayMillis = rateLimiter == null
                ? 1000
                : rateLimiter.retryDelayMillis(retry);
        if (exception != null) {
            var headers = exception.getResponseHeaders();
            String retryAfter = headers == null
                    ? null
                    : headers.getFirst(HttpHeaders.RETRY_AFTER);
            if (retryAfter != null) {
                try {
                    delayMillis = Long.parseLong(retryAfter.trim()) * 1000L;
                } catch (NumberFormatException ignored) {
                    try {
                        delayMillis = Duration.between(
                                java.time.Instant.now(),
                                java.time.ZonedDateTime.parse(
                                        retryAfter,
                                        DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).toMillis();
                    } catch (RuntimeException ignoredDate) {
                    }
                }
            }
        }
        try {
            Thread.sleep(Math.max(0, delayMillis));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BrokerApiException(
                    BROKER_NAME,
                    503,
                    "Tradier 请求重试已中断");
        }
    }

    private BrokerApiException toBrokerException(RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        if (status == 429) {
            return new BrokerApiException(
                    BROKER_NAME,
                    status,
                    "Tradier 请求限流");
        }
        if (status >= 500 && status < 600) {
            return new BrokerHttpResponseException(
                    BROKER_NAME,
                    status,
                    "Tradier API 请求失败");
        }
        String message = status == 401
                ? "Tradier Access Token 无效或没有该账户权限"
                : "Tradier API 请求失败";
        return new BrokerApiException(BROKER_NAME, status, message);
    }
}
