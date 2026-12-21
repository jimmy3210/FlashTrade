package com.tradex.flashtrade.broker.tastytrade;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.broker.tastytrade.TastytradeTokenService;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerResponseException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeWatchlist;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeCurrentEquitiesSession;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;
import com.fasterxml.jackson.databind.ObjectMapper;

class TastytradeRestClientTest {

    private BrokerConfigService brokerConfigService() {
        return new BrokerConfigService(
                new TastytradeProperties(), new StandardEnvironment(),
                "MOCK,SANDBOX,PRODUCTION", "TASTYTRADE");
    }

    @Test
    void toBrokerException_mapsUnauthorizedResponseWithoutRetryingIt() throws Exception {
        String body = "{\"message\":\"invalid api key\"}";
        WebClientResponseException ex = WebClientResponseException.create(401, "Unauthorized", HttpHeaders.EMPTY, body.getBytes(), null);

        TastytradeRestClient client = new TastytradeRestClient(null, new TastytradeProperties(), brokerConfigService());
        Method m = TastytradeRestClient.class.getDeclaredMethod("toBrokerException", WebClientResponseException.class);
        m.setAccessible(true);
        BrokerApiException brokerException = (BrokerApiException) m.invoke(client, ex);
        assertEquals(401, brokerException.getStatusCode());
        assertTrue(brokerException.getMessage().contains("401"));
    }

    @Test
    void toBrokerException_mapsClientErrorWithoutLeakingProviderBody() throws Exception {
        String body = "{\"errors\":[\"bad request\", \"other\"]}";
        WebClientResponseException ex = WebClientResponseException.create(400, "Bad Request", HttpHeaders.EMPTY, body.getBytes(), null);

        TastytradeRestClient client = new TastytradeRestClient(null, new TastytradeProperties(), brokerConfigService());
        Method m = TastytradeRestClient.class.getDeclaredMethod("toBrokerException", WebClientResponseException.class);
        m.setAccessible(true);
        BrokerApiException brokerException = (BrokerApiException) m.invoke(client, ex);
        assertEquals(400, brokerException.getStatusCode());
        assertTrue(brokerException.getMessage().contains("400"));
        assertFalse(brokerException.getMessage().contains("bad request"));
    }

    @Test
    void toBrokerExceptionKeepsPreflightDetailsOutOfClientException() throws Exception {
        String body = """
                {
                  "error": {
                    "code": "preflight_check_failure",
                    "message": "One or more preflight checks failed",
                    "errors": [{
                      "code": "tif_no_after_hours_opening_market_orders",
                      "message": "Opening market orders not allowed when market closed.",
                      "path": "order.time-in-force"
                    }]
                  }
                }
                """;
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Request-Id", "sandbox-request-123");
        WebClientResponseException ex = WebClientResponseException.create(
                422, "Unprocessable Entity", headers, body.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method method = TastytradeRestClient.class.getDeclaredMethod(
                "toBrokerException", WebClientResponseException.class);
        method.setAccessible(true);

        BrokerApiException brokerException = (BrokerApiException) method.invoke(client, ex);

        assertEquals(422, brokerException.getStatusCode());
        assertTrue(brokerException.getMessage().contains("美股开盘期间"));
        assertTrue(brokerException.getMessage().contains("开仓市价单"));
        assertFalse(brokerException.getMessage().contains("422"));
        assertFalse(brokerException.getMessage().contains("preflight_check_failure"));
        assertFalse(brokerException.getMessage().contains("tif_no_after_hours_opening_market_orders"));
        assertFalse(brokerException.getMessage().contains("Opening market orders not allowed"));
        assertEquals("sandbox-request-123", client.providerRequestId(ex.getHeaders()));
        assertEquals(422, brokerException.getResponseDetails().httpStatus());
        assertEquals("preflight_check_failure", brokerException.getResponseDetails().providerCode());
        assertEquals("sandbox-request-123", brokerException.getResponseDetails().requestId());
    }

    @Test
    void toBrokerExceptionMapsOpposingOrdersToASafeActionableMessage() throws Exception {
        String body = """
                {
                  "error": {
                    "code": "preflight_check_failure",
                    "message": "One or more preflight checks failed",
                    "errors": [{
                      "code": "illegal_buy_and_sell_on_same_symbol",
                      "message": "Cannot buy and sell against the same symbol."
                    }]
                  }
                }
                """;
        WebClientResponseException ex = WebClientResponseException.create(
                422, "Unprocessable Entity", HttpHeaders.EMPTY,
                body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method method = TastytradeRestClient.class.getDeclaredMethod(
                "toBrokerException", WebClientResponseException.class);
        method.setAccessible(true);

        BrokerApiException brokerException = (BrokerApiException) method.invoke(client, ex);

        assertEquals(
                "同一标的存在方向相反的未完成订单，请先处理后再提交",
                brokerException.getMessage());
        assertFalse(brokerException.getMessage().contains("Tastytrade"));
        assertEquals("preflight_check_failure",
                brokerException.getResponseDetails().providerCode());
    }

    @Test
    void toBrokerException_keepsServerErrorsAsUnavailable() throws Exception {
        String providerMessage = "upstream service unavailable";
        WebClientResponseException ex = WebClientResponseException.create(
                502,
                "Bad Gateway",
                HttpHeaders.EMPTY,
                ("{\"error\":{\"code\":\"upstream_error\",\"message\":\""
                        + providerMessage + "\"}}").getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method m = TastytradeRestClient.class.getDeclaredMethod(
                "toBrokerException", WebClientResponseException.class);
        m.setAccessible(true);

        BusinessException exception = (BusinessException) m.invoke(client, ex);

        assertEquals(ErrorCode.BROKER_UNAVAILABLE, exception.getErrorCode());
        assertFalse(exception.getMessage().contains(providerMessage));
        assertTrue(exception instanceof BrokerResponseException);
        BrokerResponseException responseException = (BrokerResponseException) exception;
        assertEquals(502, responseException.getResponseDetails().httpStatus());
        assertEquals("upstream_error", responseException.getResponseDetails().providerCode());
        assertEquals(providerMessage, responseException.getResponseDetails().providerMessage());
    }

    @Test
    void extractsProviderErrorDetailsForLogsWithoutCredentialValues() {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        String jwt = "eyJhbGciOiJub25lIn0.eyJzdWIiOiIxMjM0NTYifQ.signature";
        String clientSecret = "a1b2c3d4e5f6a7b8c9d0a1b2c3d4e5f6";
        String responseBody = """
                {"error":{"code":"upstream_error","message":"Account service rejected token %s; client_secret=%s"}}
                """.formatted(jwt, clientSecret);

        TastytradeRestClient.ProviderErrorDetails details =
                client.extractProviderErrorDetails(responseBody);

        assertEquals("upstream_error", details.code());
        assertTrue(details.message().contains("Account service rejected token"));
        assertFalse(details.message().contains(jwt));
        assertFalse(details.message().contains(clientSecret));
        assertTrue(details.message().contains("[REDACTED]"));
    }

    @Test
    void extractsNestedPreflightErrorsAndWarningsForLogs() {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        String responseBody = """
                {
                  "error": {
                    "code": "preflight_check_failure",
                    "message": "One or more preflight checks failed",
                    "errors": [
                      {
                        "code": "insufficient_buying_power",
                        "message": "Buying power is insufficient; account_number=12345678",
                        "path": "order.quantity"
                      },
                      {
                        "code": "invalid_price",
                        "message": "Price tick is invalid",
                        "field": "order.limit_price"
                      }
                    ]
                  },
                  "warnings": [{"message": "Market data is delayed"}]
                }
                """;

        TastytradeRestClient.ProviderErrorDetails details =
                client.extractProviderErrorDetails(responseBody);

        assertEquals("preflight_check_failure", details.code());
        assertEquals("One or more preflight checks failed", details.message());
        assertEquals(2, details.errors().size());
        assertTrue(details.errors().get(0).contains("code=insufficient_buying_power"));
        assertTrue(details.errors().get(0).contains("field=order.quantity"));
        assertTrue(details.errors().get(0).contains("Buying power is insufficient"));
        assertFalse(details.errors().get(0).contains("12345678"));
        assertTrue(details.errors().get(0).contains("[REDACTED]"));
        assertTrue(details.errors().get(1).contains("field=order.limit_price"));
        assertEquals(List.of("message=Market data is delayed"), details.warnings());
    }

    @Test
    void providerRequestIdOnlyAcceptsBoundedSafeHeaderValues() {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Request-Id", "request-1234");

        assertEquals("request-1234", client.providerRequestId(headers));

        headers.set("X-Request-Id", "Bearer sensitive-value");
        assertEquals("redacted", client.providerRequestId(headers));

        headers.remove("X-Request-Id");
        headers.set("Request-Id", "fallback-request-1");
        assertEquals("fallback-request-1", client.providerRequestId(headers));
    }

    @Test
    void providerSupportIdentifierIsLoggedSeparatelyFromSanitizedMessage() {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        String supportIdentifier = "TT-20261210-abcdef0123456789abcdef";
        String responseBody = """
                {"error":{"code":"internal_server_error","message":"Internal server error. Unique customer support identifier: %s"}}
                """.formatted(supportIdentifier);

        assertEquals(supportIdentifier, client.providerSupportIdentifier(responseBody));
        assertFalse(client.extractProviderErrorDetails(responseBody).message()
                .contains(supportIdentifier));
    }

    @Test
    void providerSupportIdentifierDoesNotExposeBearerOrJwtValues() {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());

        assertEquals("redacted", client.providerSupportIdentifier(
                "{\"error\":{\"message\":\"Unique customer support identifier: Bearer abc\"}}"));
        assertEquals("unavailable", client.providerSupportIdentifier(
                "{\"error\":{\"message\":\"Unique customer support identifier: "
                        + "eyJhbGciOiJub25lIn0.eyJzdWIiOiIxMjM0NTYifQ.signature\"}}"));
    }

    @Test
    void extractsSanitizedMessageFromNonJsonProviderErrors() {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());

        TastytradeRestClient.ProviderErrorDetails details =
                client.extractProviderErrorDetails(
                        "<html><body>upstream unavailable Bearer secret-value</body></html>");

        assertEquals("unavailable", details.code());
        assertTrue(details.message().contains("upstream unavailable"));
        assertFalse(details.message().contains("secret-value"));
    }

    @Test
    void orderPayloadUsesTastytradeFieldNamesAndLegShape() throws Exception {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(2);
        request.setLimitPrice(new java.math.BigDecimal("190.25"));
        request.setClientOrderId("client-order-1");

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method builder = TastytradeRestClient.class.getDeclaredMethod(
                "buildPlaceOrderPayload", OrderRequest.class);
        builder.setAccessible(true);
        Object payload = builder.invoke(client, request);
        var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(payload));

        assertEquals("Day", json.path("time-in-force").asText());
        assertEquals("Limit", json.path("order-type").asText());
        assertTrue(json.path("price").isTextual());
        assertEquals("190.25", json.path("price").asText());
        assertTrue(json.path("legs").get(0).path("quantity").isTextual());
        assertEquals("2", json.path("legs").get(0).path("quantity").asText());
        assertEquals("Debit", json.path("price-effect").asText());
        assertEquals("client-order-1", json.path("external-identifier").asText());
        assertEquals("Equity", json.path("legs").get(0).path("instrument-type").asText());
        assertEquals("Buy to Open", json.path("legs").get(0).path("action").asText());
    }

    @Test
    void orderPayloadPreservesSupportedExtendedTimeInForceValues() throws Exception {
        assertPayloadTimeInForce("EXT", "Ext");
        assertPayloadTimeInForce("EXT OVERNIGHT", "Ext Overnight");
        assertPayloadTimeInForce("GTC EXT", "GTC Ext");
        assertPayloadTimeInForce("GTC EXT OVERNIGHT", "GTC Ext Overnight");
    }

    @Test
    void orderPayloadRejectsUnsupportedOrIncompleteTimeInForceValues() throws Exception {
        assertPayloadTimeInForceRejected("FOK");
        assertPayloadTimeInForceRejected("GTD");
    }

    private void assertPayloadTimeInForce(String requested, String expected) throws Exception {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);
        request.setLimitPrice(new java.math.BigDecimal("100"));
        request.setTimeInForce(requested);

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method builder = TastytradeRestClient.class.getDeclaredMethod(
                "buildPlaceOrderPayload", OrderRequest.class);
        builder.setAccessible(true);
        Object payload = builder.invoke(client, request);
        var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(payload));

        assertEquals(expected, json.path("time-in-force").asText());
    }

    private void assertPayloadTimeInForceRejected(String requested) throws Exception {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);
        request.setLimitPrice(new java.math.BigDecimal("100"));
        request.setTimeInForce(requested);

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method builder = TastytradeRestClient.class.getDeclaredMethod(
                "buildPlaceOrderPayload", OrderRequest.class);
        builder.setAccessible(true);
        var exception = assertThrows(java.lang.reflect.InvocationTargetException.class,
                () -> builder.invoke(client, request));

        assertTrue(exception.getCause() instanceof BusinessException);
    }

    @Test
    void marketOrderPayloadOmitsUnsetOptionalFields() throws Exception {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method builder = TastytradeRestClient.class.getDeclaredMethod(
                "buildPlaceOrderPayload", OrderRequest.class);
        builder.setAccessible(true);
        Object payload = builder.invoke(client, request);
        var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(payload));

        assertEquals("Market", json.path("order-type").asText());
        assertFalse(json.has("price"));
        assertFalse(json.has("price-effect"));
        assertFalse(json.has("external-identifier"));
    }

    @Test
    void previewFailureLogIncludesRequestTypesAndProviderIdsWithoutSensitiveIdentifiers() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> userAgent = new AtomicReference<>();
        AtomicReference<String> apiVersion = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        server.createContext("/accounts/private-account/orders/dry-run", exchange -> {
            requestBody.set(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            apiVersion.set(exchange.getRequestHeaders().getFirst("Accept-Version"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            exchange.getResponseHeaders().set("X-TT-Request-Id", "tt-request-500");
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            byte[] body = """
                    {"error":{"code":"internal_server_error","message":"Internal server error. Unique customer support identifier: 9e837ce2-cc56-4bd2-8057-a639779d5ae5; account_number=private-account; access_token=secret-value","errors":[{"code":"payload_error","field":"legs[0].quantity","message":"quantity must be a string"}]},"debug":"private-response-data"}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();

        Logger logger = (Logger) LoggerFactory.getLogger(TastytradeRestClient.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.SANDBOX), eq("private-account")))
                    .thenReturn("Bearer fake-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            OrderRequest request = new OrderRequest();
            request.setSymbol("AAPL");
            request.setSide(OrderSide.BUY);
            request.setPositionEffect(PositionEffect.OPEN);
            request.setOrderType(OrderRequest.OrderType.LIMIT);
            request.setQuantity(5);
            request.setLimitPrice(new java.math.BigDecimal("328.29"));
            request.setTimeInForce("EXT");
            request.setClientOrderId("private-client-order-id");

            assertThrows(BusinessException.class,
                    () -> client.previewOrder("private-account", request, BrokerMode.SANDBOX));

            String messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .collect(java.util.stream.Collectors.joining("\n"));
            var detailedEvents = appender.list.stream()
                    .filter(event -> event.getFormattedMessage()
                            .startsWith("Tastytrade 5xx order request debug"))
                    .toList();
            assertEquals(1, detailedEvents.size());
            assertEquals(Level.DEBUG, detailedEvents.get(0).getLevel());
            assertTrue(messages.contains("operation=orders.preview"));
            assertTrue(messages.contains("mode=SANDBOX"));
            assertTrue(messages.contains("status=500"));
            assertTrue(messages.contains("symbol=AAPL"));
            assertTrue(messages.contains("quantity=5"));
            assertTrue(messages.contains("timeInForce=Ext"));
            assertTrue(messages.contains("limitPrice=328.29"));
            assertTrue(messages.contains("apiHost=127.0.0.1"));
            assertTrue(messages.contains("apiVersion=20261012"));
            assertTrue(messages.contains("payloadFieldTypes=time-in-force=string;order-type=string;"
                    + "price=string;price-effect=string;external-identifier=string;source=string;"
                    + "legs[0].instrument-type=string;legs[0].symbol=string;"
                    + "legs[0].quantity=string;legs[0].action=string"));
            assertTrue(messages.contains("payloadSemantics=orderType=Limit;timeInForce=Ext;"
                    + "priceEffect=Debit;legCount=1;instrumentType=Equity;action=Buy_to_Open"));
            assertTrue(messages.contains("providerRequestId=tt-request-500"));
            assertTrue(messages.contains(
                    "providerCorrelationHeaders=x-tt-request-id=tt-request-500"));
            assertTrue(messages.contains("responseContentType=application/json"));
            assertTrue(messages.contains(
                    "providerSupportIdentifier=9e837ce2-cc56-4bd2-8057-a639779d5ae5"));
            assertTrue(messages.contains("requestMethod=POST requestUrl=http://127.0.0.1:"
                    + server.getAddress().getPort()
                    + "/accounts/[REDACTED]/orders/dry-run"));
            assertTrue(messages.contains("queryParameterNames=none"));
            String debugMessage = detailedEvents.get(0).getFormattedMessage();
            int bodyStart = debugMessage.indexOf("requestBodyJson=")
                    + "requestBodyJson=".length();
            int bodyEnd = debugMessage.indexOf(" providerResponseJson=");
            var loggedRequestBody = new ObjectMapper().readTree(
                    debugMessage.substring(bodyStart, bodyEnd));
            assertEquals("Ext", loggedRequestBody.path("time-in-force").asText());
            assertEquals("Limit", loggedRequestBody.path("order-type").asText());
            assertEquals("328.29", loggedRequestBody.path("price").asText());
            assertEquals("Debit", loggedRequestBody.path("price-effect").asText());
            assertEquals("[REDACTED]", loggedRequestBody.path("external-identifier").asText());
            assertEquals("FlashTrade", loggedRequestBody.path("source").asText());
            assertEquals("AAPL", loggedRequestBody.path("legs").get(0).path("symbol").asText());
            assertEquals("5", loggedRequestBody.path("legs").get(0).path("quantity").asText());
            assertEquals("Buy to Open", loggedRequestBody.path("legs").get(0).path("action").asText());
            assertTrue(messages.contains("providerResponseJson={\"error\":{\"code\":\"internal_server_error\""));
            assertTrue(messages.contains(
                    "Unique customer support identifier: 9e837ce2-cc56-4bd2-8057-a639779d5ae5"));
            assertTrue(messages.contains("account_number=[REDACTED]"));
            assertFalse(messages.contains("private-account"));
            assertFalse(messages.contains("private-client-order-id"));
            assertFalse(messages.contains("fake-token"));
            assertFalse(messages.contains("secret-value"));
            assertFalse(messages.contains("private-response-data"));

            var sentBody = new ObjectMapper().readTree(requestBody.get());
            assertTrue(sentBody.path("legs").get(0).path("quantity").isTextual());
            assertEquals("5", sentBody.path("legs").get(0).path("quantity").asText());
            assertEquals("Buy to Open", sentBody.path("legs").get(0).path("action").asText());
            assertTrue(sentBody.path("price").isTextual());
            assertEquals("328.29", sentBody.path("price").asText());
            assertEquals("Debit", sentBody.path("price-effect").asText());
            assertEquals("Ext", sentBody.path("time-in-force").asText());
            assertTrue(sentBody.path("time-in-force").isTextual());
            assertEquals("FlashTrade/1.0", userAgent.get());
            assertEquals("20261012", apiVersion.get());
            assertTrue(contentType.get().startsWith("application/json"));
            assertEquals("Limit", sentBody.path("order-type").asText());
            assertEquals("FlashTrade", sentBody.path("source").asText());
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
            server.stop(0);
        }
    }

    @Test
    void orderPayloadMapsAllBuyAndSellOpenCloseActions() throws Exception {
        assertTastytradeAction(OrderSide.BUY, PositionEffect.OPEN, "Buy to Open");
        assertTastytradeAction(OrderSide.BUY, PositionEffect.CLOSE, "Buy to Close");
        assertTastytradeAction(OrderSide.SELL, PositionEffect.OPEN, "Sell to Open");
        assertTastytradeAction(OrderSide.SELL, PositionEffect.CLOSE, "Sell to Close");
    }

    @Test
    void orderPayloadRejectsMissingPositionEffect() throws Exception {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method builder = TastytradeRestClient.class.getDeclaredMethod(
                "buildPlaceOrderPayload", OrderRequest.class);
        builder.setAccessible(true);

        var exception = assertThrows(java.lang.reflect.InvocationTargetException.class,
                () -> builder.invoke(client, request));
        assertTrue(exception.getCause() instanceof BusinessException);
        assertEquals(ErrorCode.INVALID_ARGUMENT,
                ((BusinessException) exception.getCause()).getErrorCode());
    }

    @Test
    void positionsRequestIncludesMarksAndParsesProviderFieldNames() throws Exception {
        List<String> queries = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/test-account/positions", exchange -> {
            queries.add(exchange.getRequestURI().getRawQuery());
            sendJson(exchange, """
                    {"data":{"items":[{
                      "symbol":"AAPL",
                      "quantity":"2",
                      "quantity-direction":"Long",
                      "average-open-price":"180.00",
                      "mark":"190.00",
                      "mark-price":"189.95",
                      "multiplier":1
                    }]}}
                    """);
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString())).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            var positions = client.getPositions("test-account").getData();

            assertEquals(1, positions.size());
            assertEquals("Long", positions.get(0).getQuantityDirection());
            assertEquals(0, positions.get(0).getAverageOpenPrice()
                    .compareTo(new java.math.BigDecimal("180.00")));
            assertEquals(0, positions.get(0).getMark()
                    .compareTo(new java.math.BigDecimal("190.00")));
            assertTrue(queries.get(0).contains("include-marks=true"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void currentEquitiesSessionUsesAuthorizedBrokerEndpointAndParsesIsoTimestamps() throws Exception {
        List<String> requests = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/market-time/equities/sessions/current", exchange -> {
            requests.add(exchange.getRequestMethod() + " "
                    + exchange.getRequestURI().getPath() + " "
                    + exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            sendJson(exchange, """
                    {
                      "data": {
                        "instrument-collection": "Equity",
                        "start-at": "2026-12-11T04:00:00-05:00",
                        "open-at": "2026-12-11T09:30:00-05:00",
                        "close-at": "2026-12-11T16:00:00-05:00",
                        "close-at-ext": "2026-12-11T20:00:00-05:00",
                        "state": "not-used-for-window-mapping",
                        "next-session": {
                          "instrument-collection": "Equity",
                          "session-date": "2026-12-14",
                          "start-at": "2026-12-14T04:00:00-05:00",
                          "open-at": "2026-12-14T09:30:00-05:00",
                          "close-at": "2026-12-14T16:00:00-05:00",
                          "close-at-ext": "2026-12-14T20:00:00-05:00"
                        },
                        "previous-session": {
                          "instrument-collection": "Equity",
                          "session-date": "2026-12-10",
                          "start-at": "2026-12-10T04:00:00-05:00",
                          "open-at": "2026-12-10T09:30:00-05:00",
                          "close-at": "2026-12-10T16:00:00-05:00",
                          "close-at-ext": "2026-12-10T20:00:00-05:00"
                        }
                      },
                      "context": "/market-time/equities/sessions/current"
                    }
                    """);
        });
        server.start();
        try {
            TastytradeProperties properties = new TastytradeProperties();
            properties.setSandboxBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenAnswer(invocation -> invocation.getArgument(1));
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(BrokerMode.SANDBOX, "test-account"))
                    .thenReturn("Bearer sandbox-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, properties, configService);

            TastytradeCurrentEquitiesSession session =
                    client.getCurrentEquitiesSession("test-account", BrokerMode.SANDBOX);

            assertEquals(List.of(
                    "GET /market-time/equities/sessions/current Bearer sandbox-token"), requests);
            assertEquals("Equity", session.instrumentCollection());
            assertEquals(Instant.parse("2026-12-11T09:00:00Z"),
                    session.currentSession().startAt());
            assertEquals(Instant.parse("2026-12-11T14:30:00Z"),
                    session.currentSession().openAt());
            assertEquals(Instant.parse("2026-12-12T01:00:00Z"),
                    session.currentSession().closeAtExt());
            assertEquals(Instant.parse("2026-12-14T09:00:00Z"),
                    session.nextSession().startAt());
            assertEquals(Instant.parse("2026-12-10T09:00:00Z"),
                    session.previousSession().startAt());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void currentEquitiesSessionRejectsIncompleteProviderSchedule() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/market-time/equities/sessions/current", exchange ->
                sendJson(exchange, """
                        {"data":{
                          "instrument-collection":"Equity",
                          "start-at":"2026-12-11T04:00:00-05:00",
                          "open-at":"2026-12-11T09:30:00-05:00",
                          "close-at":"2026-12-11T16:00:00-05:00"
                        }}
                        """));
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenAnswer(invocation -> invocation.getArgument(1));
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(BrokerMode.SANDBOX, "test-account"))
                    .thenReturn("Bearer sandbox-token");
            TastytradeProperties properties = new TastytradeProperties();
            properties.setSandboxBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, properties, configService);

            BrokerApiException exception = assertThrows(
                    BrokerApiException.class,
                    () -> client.getCurrentEquitiesSession("test-account", BrokerMode.SANDBOX));

            assertEquals(502, exception.getStatusCode());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void placeOrderReadsBackCurrentOrderAndPreservesSubmissionMetadata() throws Exception {
        List<String> requests = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/test-account/orders", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            if ("POST".equals(exchange.getRequestMethod())) {
                exchange.getRequestBody().readAllBytes();
                sendJson(exchange, """
                        {"data":{"order":{"id":"order-123","status":"Routed"}}}
                        """, 201);
            } else {
                sendJson(exchange, """
                        {"data":{
                          "id":"order-123",
                          "status":"Filled",
                          "legs":[{
                            "symbol":"AAPL",
                            "action":"Buy to Open",
                            "quantity":"1",
                            "remaining-quantity":"0",
                            "fills":[{
                              "fill-id":"fill-1",
                              "quantity":"1",
                              "fill-price":"210.50",
                              "filled-at":"2026-12-11T10:00:00Z"
                            }]
                          }]
                        }}
                        """);
            }
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.SANDBOX), anyString()))
                    .thenReturn("Bearer test-token");
            @SuppressWarnings("unchecked")
            RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
            when(redisTemplate.execute(
                    any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                    .thenReturn(0L);
            TastytradeRequestRateLimiter rateLimiter = new TastytradeRequestRateLimiter(
                    redisTemplate, 10, 5, 3, 2, 3, 3, 5000, 0);
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService, rateLimiter);

            OrderRequest request = new OrderRequest();
            request.setSymbol("AAPL");
            request.setSide(OrderSide.BUY);
            request.setPositionEffect(PositionEffect.OPEN);
            request.setOrderType(OrderRequest.OrderType.MARKET);
            request.setQuantity(1);
            request.setTimeInForce("DAY");

            var response = client.placeOrder("test-account", request, BrokerMode.SANDBOX);
            var result = new TastytradeMapper().toPlaceOrderResult(response);

            assertEquals(List.of(
                    "POST /accounts/test-account/orders",
                    "GET /accounts/test-account/orders/order-123"), requests);
            assertEquals("order-123", result.getExternalOrderId());
            assertEquals(com.tradex.flashtrade.entity.OrderStatus.FILLED, result.getOrderStatus());
            assertEquals(0, result.getFilledQuantity().compareTo(new java.math.BigDecimal("1")));
            assertEquals(0, result.getAverageFillPrice().compareTo(new java.math.BigDecimal("210.50")));
            assertEquals(java.time.LocalDateTime.of(2026, 12, 11, 10, 0), result.getFilledAt());
            assertEquals(201, result.getResponseDetails().httpStatus());
            verify(redisTemplate).execute(
                    any(RedisScript.class),
                    eq(List.of(
                            "broker:rate-limit:{tastytrade}:global-read",
                            "broker:rate-limit:{tastytrade}:lane:order_read_after_submit")),
                    eq("10"), eq("10"), eq("10"), eq("10.0"), eq("120000"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void placeSellToCloseMarketOrderSerializesTheDocumentedRequestShape() throws Exception {
        List<String> requests = new ArrayList<>();
        List<String> requestBodies = new ArrayList<>();
        List<String> userAgents = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/test-account/orders", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            if ("POST".equals(exchange.getRequestMethod())) {
                requestBodies.add(new String(
                        exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                userAgents.add(exchange.getRequestHeaders().getFirst(HttpHeaders.USER_AGENT));
                sendJson(exchange, """
                        {"data":{"order":{"id":"order-123","status":"Routed"}}}
                        """, 201);
            } else {
                sendJson(exchange, """
                        {"data":{"id":"order-123","status":"Routed"}}
                        """);
            }
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.SANDBOX), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);
            OrderRequest request = new OrderRequest();
            request.setSymbol("AAPL");
            request.setSide(OrderSide.SELL);
            request.setPositionEffect(PositionEffect.CLOSE);
            request.setOrderType(OrderRequest.OrderType.MARKET);
            request.setQuantity(6);
            request.setTimeInForce("DAY");
            request.setClientOrderId("client-order-sell-close-6");

            client.placeOrder("test-account", request, BrokerMode.SANDBOX);

            assertEquals(List.of(
                    "POST /accounts/test-account/orders",
                    "GET /accounts/test-account/orders/order-123"), requests);
            assertEquals("FlashTrade/1.0", userAgents.get(0));
            var payload = new ObjectMapper().readTree(requestBodies.get(0));
            assertEquals("Day", payload.path("time-in-force").asText());
            assertEquals("Market", payload.path("order-type").asText());
            assertEquals("FlashTrade", payload.path("source").asText());
            assertEquals(
                    "client-order-sell-close-6",
                    payload.path("external-identifier").asText());
            assertFalse(payload.has("ext-client-order-id"));
            assertFalse(payload.has("price"));
            assertFalse(payload.has("price-effect"));
            var leg = payload.path("legs").get(0);
            assertEquals("Equity", leg.path("instrument-type").asText());
            assertEquals("AAPL", leg.path("symbol").asText());
            assertTrue(leg.path("quantity").isTextual());
            assertEquals("6", leg.path("quantity").asText());
            assertEquals("Sell to Close", leg.path("action").asText());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void placeOrderRetainsAcceptedPostResultWhenReadbackFails() throws Exception {
        List<String> methods = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/test-account/orders", exchange -> {
            methods.add(exchange.getRequestMethod());
            if ("POST".equals(exchange.getRequestMethod())) {
                exchange.getRequestBody().readAllBytes();
                sendJson(exchange, """
                        {"data":{"order":{"id":"order-123","status":"Routed"}}}
                        """, 201);
            } else {
                sendJson(exchange, "{\"error\":{\"code\":\"internal_server_error\"}}", 500);
            }
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.SANDBOX), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);
            OrderRequest request = new OrderRequest();
            request.setSymbol("AAPL");
            request.setSide(OrderSide.BUY);
            request.setPositionEffect(PositionEffect.OPEN);
            request.setOrderType(OrderRequest.OrderType.MARKET);
            request.setQuantity(1);
            request.setTimeInForce("DAY");

            var response = client.placeOrder("test-account", request, BrokerMode.SANDBOX);

            assertEquals(List.of("POST", "GET"), methods);
            assertEquals("order-123", response.getId());
            assertEquals("Routed", response.getStatus());
            assertEquals(201, response.getResponseDetails().httpStatus());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void positionsUseTheAccountEnvironmentHostAndToken() throws Exception {
        List<String> productionTokens = new ArrayList<>();
        List<String> sandboxTokens = new ArrayList<>();
        HttpServer productionServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        productionServer.createContext("/accounts/test-account/positions", exchange -> {
            productionTokens.add(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            sendJson(exchange, "{\"data\":{\"items\":[]}}");
        });
        HttpServer sandboxServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        sandboxServer.createContext("/accounts/test-account/positions", exchange -> {
            sandboxTokens.add(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            sendJson(exchange, "{\"data\":{\"items\":[]}}");
        });
        productionServer.start();
        sandboxServer.start();
        try {
            TastytradeProperties properties = new TastytradeProperties();
            properties.setBaseUrl("http://127.0.0.1:" + productionServer.getAddress().getPort());
            properties.setSandboxBaseUrl("http://127.0.0.1:" + sandboxServer.getAddress().getPort());
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenAnswer(invocation -> invocation.getArgument(1));
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString())).thenReturn("Bearer live-token");
            when(tokenService.getSessionToken(eq(BrokerMode.SANDBOX), anyString())).thenReturn("Bearer sandbox-token");
            TastytradeRestClient client = new TastytradeRestClient(tokenService, properties, configService);

            client.getPositions("test-account", BrokerMode.PRODUCTION);
            client.getPositions("test-account", BrokerMode.SANDBOX);

            assertEquals(List.of("Bearer live-token"), productionTokens);
            assertEquals(List.of("Bearer sandbox-token"), sandboxTokens);
        } finally {
            productionServer.stop(0);
            sandboxServer.stop(0);
        }
    }

    private void assertTastytradeAction(
            OrderSide side, PositionEffect positionEffect, String expectedAction) throws Exception {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(side);
        request.setPositionEffect(positionEffect);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method builder = TastytradeRestClient.class.getDeclaredMethod(
                "buildPlaceOrderPayload", OrderRequest.class);
        builder.setAccessible(true);
        Object payload = builder.invoke(client, request);
        var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(payload));

        assertEquals(expectedAction, json.path("legs").get(0).path("action").asText());
    }

    @Test
    void getOrdersUsesRequiredDateAndFetchesEveryPage() throws Exception {
        List<String> queries = new ArrayList<>();
        List<String> apiVersions = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/test-account/orders", exchange -> {
            int offset = queryValue(exchange, "page-offset");
            queries.add(exchange.getRequestURI().getRawQuery());
            apiVersions.add(exchange.getRequestHeaders().getFirst("Accept-Version"));
            String body = orderPage(offset == 0 ? "order-1" : "order-2", 2);
            sendJson(exchange, body);
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString())).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            var orders = client.getOrders("test-account").getData();

            assertEquals(List.of("order-1", "order-2"),
                    orders.stream().map(com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder::getId).toList());
            assertEquals(2, queries.size());
            assertTrue(queries.get(0).contains("start-date="));
            assertTrue(queries.get(0).contains("per-page=100"));
            assertTrue(queries.get(0).contains("page-offset=0"));
            assertTrue(queries.get(1).contains("page-offset=1"));
            assertEquals(List.of("20261012", "20261012"), apiVersions);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void getOrdersRejectsInvalidHistoryLookbackConfiguration() {
        TastytradeProperties properties = new TastytradeProperties();
        properties.setOrderHistoryLookbackDays(0);
        TastytradeRestClient client = new TastytradeRestClient(
                null, properties, brokerConfigService());

        assertThrows(BusinessException.class, () -> client.getOrders("test-account"));
    }

    @Test
    void cancelOrderParsesProviderReceiptAndChecksItsOrderId() throws Exception {
        List<String> methods = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/account-1/orders/12345", exchange -> {
            methods.add(exchange.getRequestMethod());
            sendJson(exchange, """
                    {"data":{"id":"12345","status":"Cancel Requested"},
                     "context":"/accounts/account-1/orders/12345"}
                    """);
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            assertTrue(client.cancelOrder("account-1", "12345", BrokerMode.PRODUCTION));
            assertEquals(List.of("DELETE"), methods);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void cancelOrderRejectsReceiptForAnotherOrder() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/account-1/orders/12345", exchange -> sendJson(exchange, """
                {"data":{"id":"67890","status":"Cancel Requested"},
                 "context":"/accounts/account-1/orders/12345"}
                """));
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            assertThrows(BrokerApiException.class,
                    () -> client.cancelOrder("account-1", "12345", BrokerMode.PRODUCTION));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void cancelComplexOrderValidatesTheComplexOrderReceiptId() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/account-1/complex-orders/2000010530",
                exchange -> sendJson(exchange, """
                        {"data":{"id":"2000010530","type":"OTOCO","orders":[],
                         "trigger-order":{"id":"10001","status":"Cancel Requested"}},
                         "context":"/accounts/account-1/complex-orders/2000010530"}
                        """));
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            assertTrue(client.cancelComplexOrder(
                    "account-1", "2000010530", BrokerMode.PRODUCTION));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void getWatchlistsDoesNotSendUnsupportedAccountParameter() throws Exception {
        List<String> queries = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/watchlists", exchange -> {
            queries.add(exchange.getRequestURI().getRawQuery());
            sendJson(exchange, "{\"data\":{\"items\":[]}}");
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString())).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            client.getWatchlist("account-number-is-not-a-query");

            assertEquals(1, queries.size());
            assertEquals(null, queries.get(0));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void parsesWatchlistNamesAndTheirEntries() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/watchlists", exchange -> sendJson(exchange, """
                {"data":{"items":[
                  {"name":"FlashTrade","group-name":"Core","order-index":17,"watchlist-entries":[
                    {"symbol":"AAPL","instrument-type":"Equity"},
                    {"symbol":"MSFT","instrument-type":"Equity"}]},
                  {"name":"Other","watchlist-entries":[]}
                ]}}
                """));
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            var response = client.getWatchlist("account-1", BrokerMode.PRODUCTION);

            assertEquals(2, response.getData().size());
            assertEquals("FlashTrade", response.getData().get(0).getName());
            assertEquals("Core", response.getData().get(0).getGroupName());
            assertEquals(17, response.getData().get(0).getOrderIndex());
            assertEquals(List.of("AAPL", "MSFT"), response.getData().get(0).getSymbols());
            assertEquals(List.of(), response.getData().get(1).getSymbols());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void createsAndReplacesDedicatedWatchlistWithCompleteEntrySet() throws Exception {
        List<String> methods = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/watchlists", exchange -> {
            methods.add(exchange.getRequestMethod());
            paths.add(exchange.getRequestURI().getPath());
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            sendJson(exchange, """
                    {"data":{"name":"FlashTrade","watchlist-entries":[
                      {"symbol":"AAPL","instrument-type":"Equity"},
                      {"symbol":"MSFT","instrument-type":"Equity"}]}}
                    """);
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            client.createWatchlist("account-1", "FlashTrade", List.of("AAPL", "MSFT"), BrokerMode.PRODUCTION);
            TastytradeWatchlist existing = new TastytradeWatchlist();
            existing.setGroupName("Core");
            existing.setOrderIndex(17);
            client.replaceWatchlist(
                    "account-1", "FlashTrade", List.of("AAPL", "MSFT"),
                    existing, BrokerMode.PRODUCTION);

            assertEquals(List.of("POST", "PUT"), methods);
            assertEquals(List.of("/watchlists", "/watchlists/FlashTrade"), paths);
            assertTrue(bodies.get(0).contains("\"watchlist-entries\":["));
            assertTrue(bodies.get(1).contains("\"instrument-type\":\"Equity\""));
            assertTrue(bodies.get(1).contains("\"group-name\":\"Core\""));
            assertTrue(bodies.get(1).contains("\"order-index\":17"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void previewWarningsAreNeverReportedAsValid() throws Exception {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method parser = TastytradeRestClient.class.getDeclaredMethod(
                "parseOrderPreview", com.fasterxml.jackson.databind.JsonNode.class);
        parser.setAccessible(true);
        var response = new ObjectMapper().readTree("""
                {"data":{
                  "order":{"status":"Received"},
                  "warnings":[{"code":"insufficient_buying_power","message":"Order will be rejected"}]
                }}
                """);

        var preview = (com.tradex.flashtrade.broker.dto.BrokerOrderPreview)
                parser.invoke(client, response);

        assertFalse(preview.isValid());
        assertEquals("账户购买力不足，请减少订单数量或检查账户资金", preview.getMessage());
        var nestedWarningPreview = (com.tradex.flashtrade.broker.dto.BrokerOrderPreview)
                parser.invoke(client, new ObjectMapper().readTree("""
                        {"data":{"order":{
                          "status":"Rejected",
                          "warnings":[{"code":"tif_no_after_hours_opening_market_orders"}]
                        }}}
                        """));
        assertEquals("美股开盘期间才能提交开仓市价单",
                nestedWarningPreview.getMessage());
        var errorPreview = (com.tradex.flashtrade.broker.dto.BrokerOrderPreview)
                parser.invoke(client, new ObjectMapper().readTree("""
                        {"data":{
                          "order":{"status":"Received"},
                          "errors":[{"code":"invalid_price","message":"Price is invalid"}],
                          "warnings":[]
                        }}
                        """));
        assertFalse(errorPreview.isValid());
        assertEquals("订单价格不符合要求，请检查价格精度和报价",
                errorPreview.getMessage());
        var incompletePreview = (com.tradex.flashtrade.broker.dto.BrokerOrderPreview)
                parser.invoke(client, new ObjectMapper().readTree("{\"data\":{\"warnings\":[]}}"));
        assertFalse(incompletePreview.isValid());
        assertEquals("订单预检未通过，请检查订单参数、账户交易权限和购买力",
                incompletePreview.getMessage());
    }

    @Test
    void orderPreviewUsesTheObjectForTheSubmittedOrderType() throws Exception {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        var response = new ObjectMapper().readTree("""
                {"data":{
                  "order":{"status":"Received"},
                  "complex-order":{
                    "status":"Rejected",
                    "warnings":[{"code":"insufficient_buying_power"}]
                  }
                }}
                """);

        Method orderParser = TastytradeRestClient.class.getDeclaredMethod(
                "parseOrderPreview", com.fasterxml.jackson.databind.JsonNode.class);
        Method complexOrderParser = TastytradeRestClient.class.getDeclaredMethod(
                "parseComplexOrderPreview", com.fasterxml.jackson.databind.JsonNode.class);
        orderParser.setAccessible(true);
        complexOrderParser.setAccessible(true);

        var orderPreview = (com.tradex.flashtrade.broker.dto.BrokerOrderPreview)
                orderParser.invoke(client, response);
        var complexOrderPreview = (com.tradex.flashtrade.broker.dto.BrokerOrderPreview)
                complexOrderParser.invoke(client, response);

        assertTrue(orderPreview.isValid());
        assertFalse(complexOrderPreview.isValid());
        assertEquals("Rejected", complexOrderPreview.getStatus());
    }

    @Test
    void replaceOrderPayloadPreservesTheExistingLegAndOnlyUpdatesAllowedFields() throws Exception {
        var original = new com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder();
        original.setOrderType("Limit");
        original.setPriceEffect("Debit");
        original.setSource("FlashTrade");
        original.setExternalIdentifier("client-order-1");
        var originalLeg = new com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder.TastytradeOrderLeg();
        originalLeg.setInstrumentType("Equity");
        originalLeg.setSymbol("AAPL");
        originalLeg.setAction("Buy to Open");
        originalLeg.setQuantity(new java.math.BigDecimal("2"));
        original.setLegs(List.of(originalLeg));

        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(3);
        request.setLimitPrice(new java.math.BigDecimal("195.00"));
        request.setTimeInForce("GTC");
        request.setClientOrderId("a-different-id");

        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method builder = TastytradeRestClient.class.getDeclaredMethod(
                "buildReplaceOrderPayload",
                com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder.class,
                OrderRequest.class);
        builder.setAccessible(true);
        Object payload = builder.invoke(client, original, request);
        com.fasterxml.jackson.databind.JsonNode json = new ObjectMapper().valueToTree(payload);

        assertEquals("GTC", json.path("time-in-force").asText());
        assertEquals("Limit", json.path("order-type").asText());
        assertTrue(json.path("price").isTextual());
        assertEquals("195.00", json.path("price").asText());
        assertEquals("Debit", json.path("price-effect").asText());
        assertEquals("client-order-1", json.path("external-identifier").asText());
        assertEquals("AAPL", json.path("legs").get(0).path("symbol").asText());
        assertEquals("Buy to Open", json.path("legs").get(0).path("action").asText());
        assertTrue(json.path("legs").get(0).path("quantity").isTextual());
        assertEquals("3", json.path("legs").get(0).path("quantity").asText());
    }

    @Test
    void simpleOrderEnvelopeUsesTheOrderIdWhenBothOrderObjectsArePresent() throws Exception {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method parser = TastytradeRestClient.class.getDeclaredMethod(
                "parseOrderEnvelope", com.fasterxml.jackson.databind.JsonNode.class);
        parser.setAccessible(true);
        var response = new ObjectMapper().readTree("""
                {"data":{
                  "complex-order":{"id":"complex-1","status":"Received"},
                  "order":{"id":"order-1","status":"Routed"}
                }}
                """);

        var order = (com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder)
                parser.invoke(client, response);

        assertEquals("order-1", order.getId());
    }

    @Test
    void complexOrderEnvelopeUsesTheOverallComplexOrderId() throws Exception {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method parser = TastytradeRestClient.class.getDeclaredMethod(
                "parseComplexOrderEnvelope", com.fasterxml.jackson.databind.JsonNode.class);
        parser.setAccessible(true);
        var response = new ObjectMapper().readTree("""
                {"data":{
                  "complex-order":{"id":"complex-1","status":"Received"},
                  "order":{"id":"component-1","status":"Received"}
                }}
                """);

        var order = (com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder)
                parser.invoke(client, response);

        assertEquals("complex-1", order.getId());
    }

    @Test
    void orderParserAcceptsOfficialLegAndFillSchemaFields() throws Exception {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        var response = new ObjectMapper().readTree("""
                {"data":{"order":{
                  "id":"order-1",
                  "status":"Filled",
                  "legs":[{
                    "instrument-type":"Equity",
                    "symbol":"AAPL",
                    "action":"Buy to Open",
                    "quantity":"1",
                    "remaining-quantity":"0",
                    "fills":[{
                      "fill-id":"fill-1",
                      "quantity":"1",
                      "fill-price":"341.07",
                      "filled-at":"2026-12-11T15:09:34Z",
                      "destination-venue":"TEST",
                      "ext-exec-id":"execution-1"
                    }]
                  }]
                }}}
                """);
        Method parser = TastytradeRestClient.class.getDeclaredMethod(
                "parseOrderEnvelope", com.fasterxml.jackson.databind.JsonNode.class);
        parser.setAccessible(true);

        var order = (com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder)
                parser.invoke(client, response);
        var leg = order.getLegs().get(0);
        var fill = leg.getFills().get(0);

        assertEquals("order-1", order.getId());
        assertEquals(0, leg.getRemainingQuantity().compareTo(java.math.BigDecimal.ZERO));
        assertEquals(0, fill.getPrice().compareTo(new java.math.BigDecimal("341.07")));
        assertEquals("2026-12-11T15:09:34Z", fill.getFilled_at());
    }

    @Test
    void submittedOrderParseFailureRetainsUpstreamHttpStatus() throws Exception {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        var responseBody = new ObjectMapper().readTree("""
                {"data":{"complex-order":{"id":"complex-1"}}}
                """);
        var response = org.springframework.http.ResponseEntity.status(201).body(responseBody);
        Method parser = TastytradeRestClient.class.getDeclaredMethod(
                "parseSubmittedOrderResponse",
                org.springframework.http.ResponseEntity.class,
                String.class);
        parser.setAccessible(true);

        var invocation = assertThrows(java.lang.reflect.InvocationTargetException.class,
                () -> parser.invoke(client, response, "order"));
        var exception = (BrokerApiException) invocation.getCause();

        assertEquals(502, exception.getStatusCode());
        assertEquals(201, exception.getResponseDetails().httpStatus());
    }

    @Test
    void quoteTokenParserReadsDxLinkEndpointAndToken() throws Exception {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method parser = TastytradeRestClient.class.getDeclaredMethod("parseQuoteToken",
                com.fasterxml.jackson.databind.JsonNode.class);
        parser.setAccessible(true);

        var response = new ObjectMapper().readTree("""
                {"data":{"token":"stream-token","dxlink-url":"wss://tastyworks.dxfeed.com/dxlink"}}
                """);
        var quoteToken = (com.tradex.flashtrade.broker.tastytrade.dto.TastytradeQuoteToken)
                parser.invoke(client, response);

        assertEquals("stream-token", quoteToken.getToken());
        assertEquals("wss://tastyworks.dxfeed.com/dxlink", quoteToken.getDxlinkUrl());
    }

    @Test
    void getTransactionsFetchesEveryPageUsingTradeFiltersAndDateWindow() throws Exception {
        List<String> queries = new ArrayList<>();
        List<String> userAgents = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/test-account/transactions", exchange -> {
            queries.add(exchange.getRequestURI().getRawQuery());
            userAgents.add(exchange.getRequestHeaders().getFirst(HttpHeaders.USER_AGENT));
            int offset = queryValue(exchange, "page-offset");
            String body = offset == 0
                    ? transactionPage(1001, "AAPL", 2)
                    : transactionPage(1002, "MSFT", 2);
            sendJson(exchange, body);
        });
        server.start();
        try {
            TastytradeProperties properties = new TastytradeProperties();
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString())).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, properties, configService);

            var transactions = client.getTransactions("test-account", LocalDate.of(2026, 1, 1));

            assertEquals(2, transactions.size());
            assertEquals(1001L, transactions.get(0).getId());
            assertEquals(1002L, transactions.get(1).getId());
            assertEquals(2, queries.size());
            assertTrue(queries.get(0).contains("type=Trade"));
            assertTrue(queries.get(0).contains("sort=Asc"));
            assertTrue(queries.get(0).contains("per-page=250"));
            assertTrue(queries.get(0).contains("page-offset=0"));
            assertTrue(queries.get(1).contains("page-offset=1"));
            assertTrue(queries.stream().allMatch(query -> query.contains("start-date=2026-01-01")));
            assertTrue(userAgents.stream().allMatch(agent -> "FlashTrade/1.0".equals(agent)));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void getBatchMarketDataSplitsRequestsAtTheProviderSymbolLimit() throws Exception {
        List<Integer> symbolCounts = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/market-data/by-type", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            symbolCounts.add(query.substring("equity=".length()).split(",").length);
            sendJson(exchange, "{\"data\":{\"items\":[]}}");
        });
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString())).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);
            List<String> symbols = new ArrayList<>(IntStream.range(0, 101)
                    .mapToObj(index -> "SYM" + index)
                    .toList());
            symbols.add("SYM0");

            var result = client.getBatchMarketData("test-account", symbols, BrokerMode.PRODUCTION);

            assertTrue(result.isEmpty());
            assertEquals(List.of(100, 1), symbolCounts);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void getBatchMarketDataLogsResponseCountsWithoutSensitiveRequestData() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/market-data/by-type", exchange -> sendJson(exchange, """
                {"data":{"items":[
                  {"symbol":"AAPL","last":"10.00","prev-close":"9.50","bid":"9.99","ask":"10.01"}
                ]}}
                """));
        server.start();

        Logger logger = (Logger) LoggerFactory.getLogger(TastytradeRestClient.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(BrokerMode.SANDBOX, "private-account"))
                    .thenReturn("Bearer private-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            var result = client.getBatchMarketData(
                    "private-account", List.of("AAPL"), BrokerMode.SANDBOX);

            assertEquals(1, result.size());
            assertEquals(new java.math.BigDecimal("9.50"), result.get("AAPL").getPreviousClose());
            String messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .collect(java.util.stream.Collectors.joining("\n"));
            assertTrue(messages.contains("item_count=1"));
            assertTrue(messages.contains("parsed_symbol_count=1"));
            assertTrue(messages.contains("last_count=1"));
            assertTrue(messages.contains("bid_count=1"));
            assertTrue(messages.contains("ask_count=1"));
            assertFalse(messages.contains("private-account"));
            assertFalse(messages.contains("private-token"));
            assertFalse(messages.contains("AAPL"));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
            server.stop(0);
        }
    }

    @Test
    void getBatchMarketDataLogsHttpFailureContextWithoutSensitiveRequestData() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/market-data/by-type", exchange -> {
            byte[] body = "{\"error\":\"upstream unavailable\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(502, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();

        Logger logger = (Logger) LoggerFactory.getLogger(TastytradeRestClient.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(BrokerMode.SANDBOX, "private-account"))
                    .thenReturn("Bearer private-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            assertThrows(BusinessException.class,
                    () -> client.getBatchMarketData(
                            "private-account", List.of("AAPL"), BrokerMode.SANDBOX));

            String messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .collect(java.util.stream.Collectors.joining("\n"));
            assertTrue(messages.contains("operation=market-data.quote-snapshot"));
            assertTrue(messages.contains("mode=SANDBOX"));
            assertTrue(messages.contains("requested_count=1"));
            assertTrue(messages.contains("status=502"));
            assertFalse(messages.contains("private-account"));
            assertFalse(messages.contains("private-token"));
            assertFalse(messages.contains("AAPL"));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
            server.stop(0);
        }
    }

    @Test
    void getBatchMarketDataRejectsMalformedProviderResponse() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/market-data/by-type", exchange -> sendJson(exchange, "{\"data\":{}}"));
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.SANDBOX), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            assertThrows(BrokerApiException.class,
                    () -> client.getBatchMarketData(
                            "test-account", List.of("AAPL"), BrokerMode.SANDBOX));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void getCustomerAccountsParsesOnlyTheAccountDiscoveryFields() throws Exception {
        List<String> userAgents = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/customers/me/accounts", exchange -> {
            userAgents.add(exchange.getRequestHeaders().getFirst(HttpHeaders.USER_AGENT));
            sendJson(exchange, """
                    {
                      "data": {"items": [{
                        "account": {
                          "account-number": "5WT00001",
                          "nickname": "Individual",
                          "margin-or-cash": "Margin",
                          "net-liquidating-value": "999999"
                        },
                        "authority-level": "owner"
                      }]}
                    }
                    """);
        });
        server.start();
        try {
            TastytradeProperties properties = new TastytradeProperties();
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString())).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, properties, configService);

            var accounts = client.getCustomerAccounts(BrokerMode.PRODUCTION, "Bearer test-token");

            assertEquals(1, accounts.size());
            assertEquals("5WT00001", accounts.get(0).getAccount().getAccountNumber());
            assertEquals("Individual", accounts.get(0).getAccount().getNickname());
            assertEquals("Margin", accounts.get(0).getAccount().getMarginOrCash());
            assertEquals("owner", accounts.get(0).getAuthorityLevel());
            assertTrue(userAgents.stream().allMatch(agent -> "FlashTrade/1.0".equals(agent)));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void getBalancesParsesBothDocumentedAndSandboxEnvelopesAndRejectsOtherAccounts()
            throws Exception {
        AtomicReference<String> responseBody = new AtomicReference<>("""
                {
                  "data": {
                    "account-number": "test-account",
                    "cash-balance": "125.50",
                    "net-liquidating-value": "300.00",
                    "equity-buying-power": "250.00"
                  }
                }
                """);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/test-account/balances",
                exchange -> sendJson(exchange, responseBody.get()));
        server.start();
        try {
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.SANDBOX), anyString()))
                    .thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);

            var documentedBalance = client.getBalances("test-account", BrokerMode.SANDBOX);
            assertEquals("test-account", documentedBalance.getAccountNumber());
            assertEquals(0, documentedBalance.getCashBalance()
                    .compareTo(new java.math.BigDecimal("125.50")));
            assertEquals(0, documentedBalance.getEquityBuyingPower()
                    .compareTo(new java.math.BigDecimal("250.00")));

            responseBody.set("""
                    {
                      "data": {"items": [{
                        "account-number": "test-account",
                        "cash-balance": "125.50",
                        "net-liquidating-value": "300.00",
                        "equity-buying-power": "250.00"
                      }]}
                    }
                    """);
            var sandboxBalance = client.getBalances("test-account", BrokerMode.SANDBOX);
            assertEquals("test-account", sandboxBalance.getAccountNumber());
            assertEquals(0, sandboxBalance.getCashBalance()
                    .compareTo(new java.math.BigDecimal("125.50")));
            assertEquals(0, sandboxBalance.getEquityBuyingPower()
                    .compareTo(new java.math.BigDecimal("250.00")));

            responseBody.set("""
                    {
                      "data": {"items": [{
                        "account-number": "another-account",
                        "cash-balance": "125.50",
                        "net-liquidating-value": "300.00",
                        "equity-buying-power": "250.00"
                      }]}
                    }
                    """);
            assertThrows(BrokerApiException.class,
                    () -> client.getBalances("test-account", BrokerMode.SANDBOX));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void getBalanceSnapshotsRequestsTheSelectedDayAndParsesSnapshotList() throws Exception {
        List<String> queries = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/accounts/test-account/balance-snapshots", exchange -> {
            queries.add(exchange.getRequestURI().getRawQuery());
            sendJson(exchange, """
                    [{
                      "account-number": "test-account",
                      "snapshot-date": "2026-01-02",
                      "time-of-day": "EOD",
                      "currency": "USD",
                      "cash-balance": 1000.25,
                      "net-liquidating-value": 1200.75
                    }]
                    """);
        });
        server.start();
        try {
            TastytradeProperties properties = new TastytradeProperties();
            BrokerConfigService configService = mock(BrokerConfigService.class);
            when(configService.getEffectiveBaseUrl(eq("TASTYTRADE"), anyString()))
                    .thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
            TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
            when(tokenService.getSessionToken(eq(BrokerMode.PRODUCTION), anyString())).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, properties, configService);

            var snapshots = client.getBalanceSnapshots(
                    "test-account",
                    LocalDate.of(2026, 1, 2),
                    com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay.EOD);

            assertEquals(1, snapshots.size());
            assertEquals("test-account", snapshots.get(0).getAccountNumber());
            assertEquals("2026-01-02", snapshots.get(0).getSnapshotDate());
            assertEquals(0, snapshots.get(0).getNetLiquidatingValue().compareTo(
                    new java.math.BigDecimal("1200.75")));
            assertEquals(1, queries.size());
            assertTrue(queries.get(0).contains("snapshot-date=2026-01-02"));
            assertTrue(queries.get(0).contains("time-of-day=EOD"));
            assertTrue(queries.get(0).contains("currency=USD"));
        } finally {
            server.stop(0);
        }
    }

    private static String transactionPage(long id, String symbol, int totalPages) {
        return """
                {
                  "data": {"items": [{
                    "id": %d,
                    "transaction-type": "Trade",
                    "action": "Buy to Open",
                    "symbol": "%s",
                    "quantity": "1",
                    "price": "10",
                    "executed-at": "2026-01-02T12:00:00Z"
                  }]},
                  "pagination": {"total-pages": %d}
                }
                """.formatted(id, symbol, totalPages);
    }

    private static String orderPage(String id, int totalPages) {
        return """
                {
                  "data": {"items": [{
                    "id": "%s",
                    "status": "Routed",
                    "received-at": "2026-01-02T12:00:00Z",
                    "legs": [{
                      "instrument-type": "Equity",
                      "symbol": "AAPL",
                      "action": "Buy to Open",
                      "quantity": "1"
                    }]
                  }]},
                  "pagination": {"total-pages": %d}
                }
                """.formatted(id, totalPages);
    }

    private static int queryValue(HttpExchange exchange, String name) {
        for (String item : exchange.getRequestURI().getRawQuery().split("&")) {
            String[] parts = item.split("=", 2);
            if (parts[0].equals(name)) return Integer.parseInt(parts[1]);
        }
        throw new IllegalArgumentException("Missing query parameter " + name);
    }

    private static void sendJson(HttpExchange exchange, String json) throws java.io.IOException {
        sendJson(exchange, json, 200);
    }

    private static void sendJson(HttpExchange exchange, String json, int status) throws java.io.IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (var output = exchange.getResponseBody()) {
            output.write(body);
        }
    }
}
