package com.tradex.flashtrade.broker.binancestocks;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.binancestocks.config.BinanceStocksProperties;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksCancelAllResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksCancelOrderResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksDisclaimerResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksListenKeyResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksOrder;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksOrderHistoryResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksPlaceOrderResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksQuoteResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTradeHistoryResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksOrderRequest;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTokenizedAsset;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksWalletBalance;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerHttpResponseException;
import com.tradex.flashtrade.service.BrokerConfigService;

@Component
public class BinanceStocksRestClient {

    public static final String BROKER_NAME = "BINANCE_STOCKS";

    private static final Logger log = LoggerFactory.getLogger(BinanceStocksRestClient.class);
    private static final int HISTORY_PAGE_SIZE = 100;
    private static final long HISTORY_WINDOW_MS = 90L * 24 * 60 * 60 * 1000;

    private final BinanceStocksProperties properties;
    private final BinanceStocksCredentialService credentialService;
    private final BrokerConfigService brokerConfigService;
    private final ObjectMapper objectMapper;

    public BinanceStocksRestClient(
            BinanceStocksProperties properties,
            BinanceStocksCredentialService credentialService,
            BrokerConfigService brokerConfigService,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.credentialService = credentialService;
        this.brokerConfigService = brokerConfigService;
        this.objectMapper = objectMapper;
    }

    public BinanceStocksQuoteResponse getQuote(
            String accountId,
            String symbol,
            BrokerMode mode) {
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("symbol", symbol);
        String query = encodeQuery(params);
        return executePublicGet(
                accountId,
                mode,
                "/sapi/v1/equity/market/quote",
                query,
                BinanceStocksQuoteResponse.class);
    }

    public BinanceStocksTokenizedAsset[] getTokenizedAssets(
            String accountId,
            BrokerMode mode) {
        String apiKey = credentialService.getApiKey(accountId, mode);
        URI uri = URI.create(baseUrl()
                + "/sapi/v1/equity/market/tokenized-assets");
        try {
            return client().get()
                    .uri(uri)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header("X-MBX-APIKEY", apiKey)
                    .retrieve()
                    .body(BinanceStocksTokenizedAsset[].class);
        } catch (RestClientResponseException exception) {
            throw toBrokerException(exception);
        } catch (ResourceAccessException exception) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    504,
                    "Binance Stocks API 请求超时或网络不可用",
                    exception);
        }
    }

    public BinanceStocksWalletBalance[] getWalletBalances(
            String accountId,
            BrokerMode mode,
            String quoteAsset,
            boolean needBalanceDetail) {
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("quoteAsset", quoteAsset);
        params.put("needBalanceDetail", String.valueOf(needBalanceDetail));
        return executeSigned(
                accountId,
                mode,
                "GET",
                "/sapi/v1/asset/wallet/balance",
                params,
                BinanceStocksWalletBalance[].class);
    }

    public List<BinanceStocksOrder> getOrders(
            String accountId,
            BrokerMode mode) {
        List<BinanceStocksOrder> orders = new ArrayList<>();
        orders.addAll(getOpenOrders(accountId, mode));
        orders.addAll(getAllOrderHistory(accountId, mode));
        Map<String, BinanceStocksOrder> deduplicated = new LinkedHashMap<>();
        for (BinanceStocksOrder order : orders) {
            if (order != null && order.getOrderId() != null) {
                deduplicated.put(order.getOrderId(), order);
            }
        }
        return List.copyOf(deduplicated.values());
    }

    public List<BinanceStocksOrder> getOpenOrders(
            String accountId,
            BrokerMode mode) {
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        BinanceStocksOrder[] response = executeSigned(
                accountId,
                mode,
                "GET",
                "/sapi/v1/equity/order/open-orders",
                params,
                BinanceStocksOrder[].class);
        return response == null ? List.of() : List.of(response);
    }

    public List<BinanceStocksOrder> getAllOrderHistory(
            String accountId,
            BrokerMode mode) {
        long endTime = Instant.now().toEpochMilli();
        long startTime = endTime - HISTORY_WINDOW_MS;
        List<BinanceStocksOrder> result = new ArrayList<>();
        int current = 1;
        while (true) {
            BinanceStocksOrderHistoryResponse page =
                    getOrderHistoryPage(accountId, mode, startTime, endTime, current);
            if (page == null || page.getRows() == null || page.getRows().isEmpty()) {
                break;
            }
            result.addAll(page.getRows());
            long loaded = (long) current * page.getSize();
            if (loaded >= page.getTotal() || page.getRows().size() < HISTORY_PAGE_SIZE) {
                break;
            }
            current++;
        }
        return List.copyOf(result);
    }

    public BinanceStocksOrderHistoryResponse getOrderHistoryPage(
            String accountId,
            BrokerMode mode,
            long startTime,
            long endTime,
            int current) {
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("startTime", String.valueOf(startTime));
        params.put("endTime", String.valueOf(endTime));
        params.put("current", String.valueOf(current));
        params.put("size", String.valueOf(HISTORY_PAGE_SIZE));
        return executeSigned(
                accountId,
                mode,
                "GET",
                "/sapi/v1/equity/order/history",
                params,
                BinanceStocksOrderHistoryResponse.class);
    }

    public BinanceStocksOrder getOrderDetail(
            String accountId,
            String orderId,
            BrokerMode mode) {
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("orderId", orderId);
        return executeSigned(
                accountId,
                mode,
                "GET",
                "/sapi/v1/equity/order/detail",
                params,
                BinanceStocksOrder.class);
    }

    public List<com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTrade>
    getTrades(String accountId, BrokerMode mode) {
        long endTime = Instant.now().toEpochMilli();
        long startTime = endTime - HISTORY_WINDOW_MS;
        List<com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTrade> result =
                new ArrayList<>();
        int current = 1;
        while (true) {
            BinanceStocksTradeHistoryResponse page =
                    getTradeHistoryPage(accountId, mode, startTime, endTime, current);
            if (page == null || page.getRows() == null || page.getRows().isEmpty()) {
                break;
            }
            result.addAll(page.getRows());
            long loaded = (long) current * page.getSize();
            if (loaded >= page.getTotal() || page.getRows().size() < HISTORY_PAGE_SIZE) {
                break;
            }
            current++;
        }
        return List.copyOf(result);
    }

    public BinanceStocksTradeHistoryResponse getTradeHistoryPage(
            String accountId,
            BrokerMode mode,
            long startTime,
            long endTime,
            int current) {
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("startTime", String.valueOf(startTime));
        params.put("endTime", String.valueOf(endTime));
        params.put("current", String.valueOf(current));
        params.put("size", String.valueOf(HISTORY_PAGE_SIZE));
        return executeSigned(
                accountId,
                mode,
                "GET",
                "/sapi/v1/equity/trade/history",
                params,
                BinanceStocksTradeHistoryResponse.class);
    }

    public BinanceStocksPlaceOrderResponse placeOrder(
            String accountId,
            OrderRequest request,
            BrokerMode mode) {
        if (request instanceof BinanceStocksOrderRequest binanceRequest) {
            return placeOrder(accountId, binanceRequest, mode);
        }
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("symbol", request.getSymbol());
        params.put("side", request.getSide().name());
        params.put("orderType", request.getOrderType().name());
        params.put("quoteAsset", "USDC");
        if (request.getOrderType() == OrderRequest.OrderType.LIMIT) {
            params.put("price", request.getLimitPrice().toPlainString());
            params.put("quantity", String.valueOf(request.getQuantity()));
            params.put("timeInForce", normalizeTimeInForce(request.getTimeInForce()));
            params.put("tradingSession", "RTH");
        } else if (request.getSide().name().equals("SELL")) {
            params.put("quantity", String.valueOf(request.getQuantity()));
            params.put("timeInForce", "DAY");
        } else {
            if (request.getNotional() == null) {
                throw new BrokerApiException(
                        BROKER_NAME,
                        400,
                        "Binance Stocks BUY MARKET 需要 notional");
            }
            params.put("notional", request.getNotional().toPlainString());
        }
        params.put("walletType", "CARD");
        params.put("clientOrderId", resolveClientOrderId(request.getClientOrderId()));
        params.put("tokenize", "false");
        return executeSigned(
                accountId,
                mode,
                "POST",
                "/sapi/v1/equity/order/place",
                params,
                BinanceStocksPlaceOrderResponse.class);
    }

    public BinanceStocksPlaceOrderResponse placeOrder(
            String accountId,
            BinanceStocksOrderRequest request,
            BrokerMode mode) {
        LinkedHashMap<String, String> params =
                buildPlaceOrderParams(request);
        return executeSigned(
                accountId,
                mode,
                "POST",
                "/sapi/v1/equity/order/place",
                params,
                BinanceStocksPlaceOrderResponse.class);
    }

    LinkedHashMap<String, String> buildPlaceOrderParams(
            BinanceStocksOrderRequest request) {
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("symbol", request.getSymbol());
        params.put("side", request.getSide().name());
        params.put("orderType", request.getOrderType().name());
        params.put("quoteAsset", normalizeQuoteAsset(request.getQuoteAsset()));
        if (request.getOrderType() == OrderRequest.OrderType.LIMIT) {
            params.put("price", request.getLimitPrice().toPlainString());
            params.put("quantity", quantityValue(request));
            params.put("timeInForce", normalizeTimeInForce(request.getTimeInForce()));
            params.put("tradingSession",
                    normalizeTradingSession(request.getTradingSession()));
        } else if (request.getSide().name().equals("SELL")) {
            params.put("quantity", quantityValue(request));
            params.put("timeInForce", "DAY");
        } else {
            if (request.getNotional() == null) {
                throw new BrokerApiException(
                        BROKER_NAME,
                        400,
                        "Binance Stocks BUY MARKET 需要 notional");
            }
            params.put("notional", request.getNotional().toPlainString());
        }
        if (request.getSide().name().equals("BUY")) {
            params.put("walletType", normalizeWalletType(request.getWalletType()));
        }
        params.put("clientOrderId", resolveClientOrderId(request.getClientOrderId()));
        params.put("tokenize", String.valueOf(request.isTokenize()));
        if (request.getSide().name().equals("BUY")
                && request.isTokenize()) {
            params.put(
                    "tokenizedAssetSettleWalletType",
                    normalizeWalletType(
                            request.getTokenizedAssetSettleWalletType()));
        }
        return params;
    }

    public BinanceStocksCancelOrderResponse cancelOrder(
            String accountId,
            String orderId,
            BrokerMode mode) {
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("orderId", orderId);
        return executeSigned(
                accountId,
                mode,
                "POST",
                "/sapi/v1/equity/order/cancel",
                params,
                BinanceStocksCancelOrderResponse.class);
    }

    public BinanceStocksCancelAllResponse cancelAllOrders(
            String accountId,
            BrokerMode mode) {
        return executeSigned(
                accountId,
                mode,
                "POST",
                "/sapi/v1/equity/order/cancel-all",
                new LinkedHashMap<>(),
                BinanceStocksCancelAllResponse.class);
    }

    public BinanceStocksListenKeyResponse createListenKey(
            String accountId,
            BrokerMode mode) {
        return executeSigned(
                accountId,
                mode,
                "POST",
                "/sapi/v1/equity/listenKey",
                new LinkedHashMap<>(),
                BinanceStocksListenKeyResponse.class);
    }

    public BinanceStocksDisclaimerResponse signDisclaimer(
            String accountId,
            BrokerMode mode) {
        return executeSigned(
                accountId,
                mode,
                "POST",
                "/sapi/v1/equity/account/disclaimer",
                new LinkedHashMap<>(),
                BinanceStocksDisclaimerResponse.class);
    }

    String buildSignedQuery(
            LinkedHashMap<String, String> params,
            String secretKey,
            long timestamp,
            int recvWindow) {
        LinkedHashMap<String, String> signedParams = new LinkedHashMap<>(params);
        signedParams.put("timestamp", String.valueOf(timestamp));
        signedParams.put("recvWindow", String.valueOf(recvWindow));
        String query = encodeQuery(signedParams);
        signedParams.put("signature", hmacSha256(secretKey, query));
        return encodeQuery(signedParams);
    }

    private <T> T executeSigned(
            String accountId,
            BrokerMode mode,
            String method,
            String path,
            LinkedHashMap<String, String> params,
            Class<T> responseType) {
        String apiKey = credentialService.getApiKey(accountId, mode);
        String secretKey = credentialService.getSecretKey(accountId, mode);
        String query = buildSignedQuery(
                params,
                secretKey,
                Instant.now().toEpochMilli(),
                properties.getRecvWindowMs());
        URI uri = URI.create(baseUrl() + path
                + (query == null || query.isBlank() ? "" : "?" + query));
        try {
            RestClient.RequestHeadersSpec<?> spec = method.equalsIgnoreCase("POST")
                    ? client().post().uri(uri)
                    : client().get().uri(uri);
            return spec.header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header("X-MBX-APIKEY", apiKey)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException exception) {
            throw toBrokerException(exception);
        } catch (ResourceAccessException exception) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    504,
                    "Binance Stocks API 请求超时或网络不可用",
                    exception);
        }
    }

    private <T> T executePublicGet(
            String accountId,
            BrokerMode mode,
            String path,
            String query,
            Class<T> responseType) {
        String apiKey = credentialService.getApiKey(accountId, mode);
        URI uri = URI.create(baseUrl() + path + "?" + query);
        try {
            return client().get()
                    .uri(uri)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header("X-MBX-APIKEY", apiKey)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException exception) {
            throw toBrokerException(exception);
        } catch (ResourceAccessException exception) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    504,
                    "Binance Stocks API 请求超时或网络不可用",
                    exception);
        }
    }

    private RestClient client() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeoutMs());
        factory.setReadTimeout(properties.getReadTimeoutMs());
        return RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    private String baseUrl() {
        String configured = brokerConfigService.getEffectiveBaseUrl(
                BROKER_NAME,
                properties.getBaseUrl());
        return configured.endsWith("/")
                ? configured.substring(0, configured.length() - 1)
                : configured;
    }

    private String hmacSha256(String secretKey, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    secretKey.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"));
            byte[] digest = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException | InvalidKeyException exception) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    500,
                    "Binance Stocks HMAC-SHA256 签名生成失败");
        }
    }

    private String encodeQuery(Map<String, String> params) {
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            if (result.length() > 0) {
                result.append('&');
            }
            result.append(encode(entry.getKey()))
                    .append('=')
                    .append(encode(entry.getValue()));
        }
        return result.toString();
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~");
    }

    private String normalizeTimeInForce(String value) {
        if (value == null || value.isBlank()) {
            return "DAY";
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return normalized.equals("GTC") ? "GTC" : "DAY";
    }

    private String normalizeTradingSession(String value) {
        if (value == null || value.isBlank()) {
            return "RTH";
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "EXTENDED", "24H" -> value.trim().toUpperCase(Locale.ROOT);
            default -> "RTH";
        };
    }

    private String normalizeWalletType(String value) {
        if (value == null || value.isBlank()) {
            return "CARD";
        }
        return "MAIN".equalsIgnoreCase(value.trim())
                ? "MAIN"
                : "CARD";
    }

    private String normalizeQuoteAsset(String value) {
        if (value == null || value.isBlank()) {
            return "USDC";
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private String quantityValue(BinanceStocksOrderRequest request) {
        if (request.getQuantityDecimal() != null) {
            return request.getQuantityDecimal().stripTrailingZeros().toPlainString();
        }
        return String.valueOf(request.getQuantity());
    }

    private String resolveClientOrderId(String clientOrderId) {
        String value = clientOrderId == null || clientOrderId.isBlank()
                ? UUID.randomUUID().toString().replace("-", "")
                : clientOrderId.trim();
        if (!value.matches("^[a-zA-Z0-9-_]{32,36}$")) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    400,
                    "Binance Stocks clientOrderId 格式无效");
        }
        return value;
    }

    private BrokerApiException toBrokerException(RestClientResponseException exception) {
        int status = exception.getStatusCode().value();
        String body = exception.getResponseBodyAsString();
        String providerCode = null;
        String providerMessage = null;
        try {
            JsonNode error = objectMapper.readTree(body);
            providerCode = error.path("code").isMissingNode()
                    ? null : error.path("code").asText();
            providerMessage = error.path("msg").isMissingNode()
                    ? null : error.path("msg").asText();
        } catch (JsonProcessingException parseException) {
            log.warn("Binance Stocks error response parsing failed status={} errorType={}",
                    status, parseException.getClass().getSimpleName());
        }
        if (status == 429) {
            return new BrokerApiException(
                    BROKER_NAME,
                    status,
                    "Binance Stocks API 速率限制");
        }
        if (status >= 500) {
            return new BrokerHttpResponseException(
                    BROKER_NAME,
                    status,
                    "Binance Stocks API 错误");
        }
        String message = providerMessage == null
                ? "Binance Stocks API 错误"
                : providerMessage;
        return new BrokerApiException(
                BROKER_NAME,
                status,
                message);
    }
}
