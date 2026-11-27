package com.tradex.flashtrade.broker.tastytrade;

import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.broker.tastytrade.TastytradeTokenService;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;
import com.sun.net.httpserver.HttpExchange;
import com.fasterxml.jackson.databind.ObjectMapper;

class TastytradeRestClientTest {

    private BrokerConfigService brokerConfigService() {
        return new BrokerConfigService(
                null, null, null, null, mock(TastytradeTokenService.class),
                null, new StandardEnvironment(), "MOCK", "");
    }

    @Test
    void toBrokerException_mapsUnauthorizedResponseWithoutRetryingIt() throws Exception {
        String body = "{\"message\":\"invalid api key\"}";
        WebClientResponseException ex = WebClientResponseException.create(401, "Unauthorized", HttpHeaders.EMPTY, body.getBytes(), null);

        TastytradeRestClient client = new TastytradeRestClient(null, new TastytradeProperties(), brokerConfigService());
        Method m = TastytradeRestClient.class.getDeclaredMethod("toBrokerException", WebClientResponseException.class);
        m.setAccessible(true);
        BusinessException be = (BusinessException) m.invoke(client, ex);
        assertEquals(ErrorCode.BROKER_UNAVAILABLE, be.getErrorCode());
        assertTrue(be.getMessage().contains("401"));
    }

    @Test
    void toBrokerException_mapsClientErrorWithoutLeakingProviderBody() throws Exception {
        String body = "{\"errors\":[\"bad request\", \"other\"]}";
        WebClientResponseException ex = WebClientResponseException.create(400, "Bad Request", HttpHeaders.EMPTY, body.getBytes(), null);

        TastytradeRestClient client = new TastytradeRestClient(null, new TastytradeProperties(), brokerConfigService());
        Method m = TastytradeRestClient.class.getDeclaredMethod("toBrokerException", WebClientResponseException.class);
        m.setAccessible(true);
        BusinessException be = (BusinessException) m.invoke(client, ex);
        assertEquals(ErrorCode.BROKER_UNAVAILABLE, be.getErrorCode());
        assertTrue(be.getMessage().contains("400"));
        assertFalse(be.getMessage().contains("bad request"));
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
        assertEquals("Debit", json.path("price-effect").asText());
        assertEquals("client-order-1", json.path("external-identifier").asText());
        assertEquals("Equity", json.path("legs").get(0).path("instrument-type").asText());
        assertEquals("Buy to Open", json.path("legs").get(0).path("action").asText());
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
            when(tokenService.getSessionToken(BrokerMode.PRODUCTION)).thenReturn("Bearer test-token");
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
            when(tokenService.getSessionToken(BrokerMode.PRODUCTION)).thenReturn("Bearer live-token");
            when(tokenService.getSessionToken(BrokerMode.SANDBOX)).thenReturn("Bearer sandbox-token");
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
            when(tokenService.getSessionToken(BrokerMode.PRODUCTION)).thenReturn("Bearer test-token");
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
            when(tokenService.getSessionToken(BrokerMode.PRODUCTION)).thenReturn("Bearer test-token");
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
        var incompletePreview = (com.tradex.flashtrade.broker.dto.BrokerOrderPreview)
                parser.invoke(client, new ObjectMapper().readTree("{\"data\":{\"warnings\":[]}}"));
        assertFalse(incompletePreview.isValid());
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
        request.setQuantity(2);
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
        assertEquals(0, json.path("price").decimalValue()
                .compareTo(new java.math.BigDecimal("195.00")));
        assertEquals("Debit", json.path("price-effect").asText());
        assertEquals("client-order-1", json.path("external-identifier").asText());
        assertEquals("AAPL", json.path("legs").get(0).path("symbol").asText());
        assertEquals("Buy to Open", json.path("legs").get(0).path("action").asText());
        assertEquals(2, json.path("legs").get(0).path("quantity").asInt());
    }

    @Test
    void complexOrderEnvelopeUsesTheOverallComplexOrderId() throws Exception {
        TastytradeRestClient client = new TastytradeRestClient(
                null, new TastytradeProperties(), brokerConfigService());
        Method parser = TastytradeRestClient.class.getDeclaredMethod(
                "parseOrderEnvelope", com.fasterxml.jackson.databind.JsonNode.class);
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
            when(tokenService.getSessionToken(BrokerMode.PRODUCTION)).thenReturn("Bearer test-token");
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
            when(tokenService.getSessionToken(BrokerMode.PRODUCTION)).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, new TastytradeProperties(), configService);
            List<String> symbols = new ArrayList<>(IntStream.range(0, 101)
                    .mapToObj(index -> "SYM" + index)
                    .toList());
            symbols.add("SYM0");

            var result = client.getBatchMarketData(symbols);

            assertTrue(result.isEmpty());
            assertEquals(List.of(100, 1), symbolCounts);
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
            when(tokenService.getSessionToken(BrokerMode.PRODUCTION)).thenReturn("Bearer test-token");
            TastytradeRestClient client = new TastytradeRestClient(
                    tokenService, properties, configService);

            var accounts = client.getCustomerAccounts();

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
            when(tokenService.getSessionToken(BrokerMode.PRODUCTION)).thenReturn("Bearer test-token");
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
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "application/json");
        exchange.sendResponseHeaders(200, body.length);
        try (var output = exchange.getResponseBody()) {
            output.write(body);
        }
    }
}
