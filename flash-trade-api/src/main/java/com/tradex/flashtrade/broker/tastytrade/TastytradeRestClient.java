package com.tradex.flashtrade.broker.tastytrade;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrdersResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradePositionsResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradePlaceOrderRequest;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeWatchlistResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeWatchlist;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeBalances;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeTradingStatus;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeQuoteToken;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeTransaction;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeCustomerAccountItem;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeBalanceSnapshot;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeCurrentEquitiesSession;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.BrokerResponseDetails;
import com.tradex.flashtrade.broker.dto.ComplexOrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerResponseException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.net.URI;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.tradex.flashtrade.broker.dto.MarketData;

/**
 * Tastytrade REST 客户端（最小化实现）。
 */
@Component
public class TastytradeRestClient {

    private static final Logger log = LoggerFactory.getLogger(TastytradeRestClient.class);
    private static final String BROKER = "TASTYTRADE";
    private static final int TRANSACTION_PAGE_SIZE = 250;
    private static final int MAX_TRANSACTION_PAGES = 200;
    private static final int ORDER_PAGE_SIZE = 100;
    private static final int MAX_ORDER_PAGES = 200;
    private static final int MAX_ORDER_HISTORY_LOOKBACK_DAYS = 3650;
    private static final int MAX_MARKET_DATA_SYMBOLS_PER_REQUEST = 100;
    private static final int MAX_PROVIDER_ERROR_BODY_LENGTH = 4096;
    private static final int MAX_PROVIDER_ERROR_MESSAGE_LENGTH = 512;
    private static final int MAX_PROVIDER_ERROR_DETAIL_ENTRIES = 16;
    private static final int MAX_PROVIDER_ERROR_DETAIL_LENGTH = 256;
    private static final int MAX_PROVIDER_REQUEST_ID_LENGTH = 128;
    private static final int MAX_PROVIDER_CORRELATION_HEADERS = 8;
    private static final Pattern PROVIDER_CORRELATION_HEADER_PATTERN = Pattern.compile(
            "(?i).*(?:request|correlation|trace)[_-]?id.*");
    private static final Pattern SAFE_PROVIDER_CORRELATION_VALUE_PATTERN = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern ACCOUNT_PATH_SEGMENT_PATTERN = Pattern.compile(
            "(?i)(/accounts/)[^/]+");
    private static final Pattern UNSAFE_ORDER_SYMBOL_CHARACTERS = Pattern.compile("[^A-Za-z0-9._-]");
    private static final ObjectMapper ERROR_RESPONSE_MAPPER = new ObjectMapper();
    private static final Pattern SENSITIVE_ASSIGNMENT_PATTERN = Pattern.compile(
            "(?i)(access[ _-]?token|refresh[ _-]?token|client[ _-]?secret|password|authorization|api[ _-]?key"
                    + "|account[ _-]?(?:number|id)|(?:client|external)[ _-]?order[ _-]?id)"
                    + "(\\s*[:=]\\s*)(?:\"[^\"]*\"|'[^']*'|[^\\s,;&}]+)");
    private static final Pattern BEARER_TOKEN_PATTERN = Pattern.compile(
            "(?i)\\bBearer\\s+[^\\s,;\"']+");
    private static final Pattern JWT_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9_-])eyJ[A-Za-z0-9_-]{10,}(?:\\.[A-Za-z0-9_-]+){1,2}(?![A-Za-z0-9_-])");
    private static final Pattern LONG_CREDENTIAL_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9])[A-Za-z0-9_./+=-]{24,}(?![A-Za-z0-9])");
    private static final Pattern PROVIDER_SUPPORT_IDENTIFIER_PATTERN = Pattern.compile(
            "(?i)unique\\s+customer\\s+support\\s+identifier\\s*:\\s*"
                    + "([A-Za-z0-9][A-Za-z0-9_-]{0,127})(?![A-Za-z0-9_.-])");
    private static final String PROTECTED_SUPPORT_IDENTIFIER_TOKEN = "TT_SUPPORT_ID";
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]*>");

    private final TastytradeTokenService tokenService;
    private final TastytradeProperties props;
    private final BrokerConfigService brokerConfigService;
    private final TastytradeRequestRateLimiter requestRateLimiter;
    private final Map<BrokerMode, CachedWebClient> webClients = new ConcurrentHashMap<>();

    @Autowired
    public TastytradeRestClient(TastytradeTokenService tokenService,
                                TastytradeProperties props,
                                BrokerConfigService brokerConfigService,
                                TastytradeRequestRateLimiter requestRateLimiter) {
        this.tokenService = tokenService;
        this.props = props;
        this.brokerConfigService = brokerConfigService;
        this.requestRateLimiter = requestRateLimiter;
    }

    TastytradeRestClient(TastytradeTokenService tokenService,
                         TastytradeProperties props,
                         BrokerConfigService brokerConfigService) {
        this(tokenService, props, brokerConfigService, null);
    }

    private WebClient buildWebClient(BrokerMode mode) {
        String apiVersion = props.getApiVersion();
        if (apiVersion == null || !apiVersion.matches("\\d{8}")) {
            throw new IllegalStateException("Tastytrade API version must use YYYYMMDD format");
        }
        String baseUrl = brokerConfigService.getEffectiveBaseUrl(
                "TASTYTRADE", props.getBaseUrl(mode));
        WebClientConfiguration configuration = new WebClientConfiguration(baseUrl, apiVersion);
        return webClients.compute(mode, (ignored, cached) ->
                cached != null && cached.configuration().equals(configuration)
                        ? cached
                        : new CachedWebClient(configuration, createWebClient(baseUrl, apiVersion)))
                .client();
    }

    private WebClient createWebClient(String baseUrl, String apiVersion) {
        WebClient.Builder builder = TastytradeWebClientBuilder.builder()
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, "application/json")
                .defaultHeader("Accept-Version", apiVersion)
                .defaultHeader(HttpHeaders.USER_AGENT, "FlashTrade/1.0");
        if (requestRateLimiter != null) {
            builder.filter(requestRateLimiter.exchangeFilter());
        }
        return builder.build();
    }

    private record WebClientConfiguration(String baseUrl, String apiVersion) {}

    private record CachedWebClient(WebClientConfiguration configuration, WebClient client) {}

    private record SafeOrderRequestTarget(String url, String queryParameterNames) {}

    public TastytradePositionsResponse getPositions(String accountNumber) {
        return getPositions(accountNumber, BrokerMode.MOCK);
    }

    public TastytradePositionsResponse getPositions(String accountNumber, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/positions";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(uriBuilder -> uriBuilder.path(path).queryParam("include-marks", true).build())
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parsePositions(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(uriBuilder -> uriBuilder.path(path).queryParam("include-marks", true).build())
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parsePositions(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public List<TastytradeCustomerAccountItem> getCustomerAccounts(BrokerMode mode, String accessToken) {
        String path = "/customers/me/accounts";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseCustomerAccounts(response);
        } catch (WebClientResponseException ex) {
            throw toBrokerException(ex);
        }
    }

    public TastytradeOrdersResponse getOrders(String accountNumber) {
        return getOrders(accountNumber, BrokerMode.MOCK);
    }

    public TastytradeOrdersResponse getOrders(String accountNumber, BrokerMode mode) {
        int lookbackDays = props.getOrderHistoryLookbackDays();
        if (lookbackDays < 1 || lookbackDays > MAX_ORDER_HISTORY_LOOKBACK_DAYS) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade order history lookback must be between 1 and 3650 days");
        }
        LocalDate startDate = LocalDate.now(ZoneId.of("America/New_York")).minusDays(lookbackDays);
        return getOrdersSince(accountNumber, startDate, mode);
    }

    public TastytradeOrdersResponse getOrdersSince(
            String accountNumber, LocalDate requestedStartDate, BrokerMode mode) {
        if (requestedStartDate == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade order history start date is required");
        }
        LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
        LocalDate earliestSupportedDate = today.minusDays(MAX_ORDER_HISTORY_LOOKBACK_DAYS);
        LocalDate startDate = requestedStartDate.isBefore(earliestSupportedDate)
                ? earliestSupportedDate
                : requestedStartDate.isAfter(today) ? today : requestedStartDate;
        String path = "/accounts/" + accountNumber + "/orders";
        List<TastytradeOrder> orders = new ArrayList<>();
        int pageOffset = 0;
        int totalPages = -1;
        while (true) {
            if (pageOffset >= MAX_ORDER_PAGES) {
                throw new BrokerApiException(BROKER, 502,
                        "Tastytrade order history exceeds the supported pagination limit");
            }
            JsonNode response = requestOrdersPage(accountNumber, path, startDate, pageOffset, mode);
            List<TastytradeOrder> page = parseOrders(response).getData();
            orders.addAll(page);
            totalPages = response.path("pagination").path("total-pages").asInt(-1);
            if (totalPages > MAX_ORDER_PAGES) {
                throw new BrokerApiException(BROKER, 502,
                        "Tastytrade order history exceeds the supported pagination limit");
            }
            if (page.isEmpty()) break;
            if (totalPages >= 0) {
                if (pageOffset + 1 >= totalPages) break;
            } else if (page.size() < ORDER_PAGE_SIZE) {
                break;
            }
            pageOffset++;
        }
        TastytradeOrdersResponse result = new TastytradeOrdersResponse();
        result.setData(orders);
        return result;
    }

    private JsonNode requestOrdersPage(
            String accountNumber, String path, LocalDate startDate, int pageOffset, BrokerMode mode) {
        try {
            return requestOrdersPage(
                    path, startDate, pageOffset, tokenService.getSessionToken(mode, accountNumber), mode);
        } catch (WebClientResponseException exception) {
            if (exception.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(exception);
            }
            tokenService.clearToken(mode, accountNumber);
            try {
                return requestOrdersPage(
                        path, startDate, pageOffset, tokenService.refreshToken(mode, accountNumber), mode);
            } catch (WebClientResponseException retry) {
                throw toBrokerException(retry);
            }
        }
    }

    private JsonNode requestOrdersPage(
            String path, LocalDate startDate, int pageOffset, String token, BrokerMode mode) {
        return buildWebClient(mode).get()
                .uri(uriBuilder -> uriBuilder.path(path)
                        .queryParam("start-date", startDate)
                        .queryParam("per-page", ORDER_PAGE_SIZE)
                        .queryParam("page-offset", pageOffset)
                        .build())
                .header(HttpHeaders.AUTHORIZATION, token)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block();
    }

    public List<TastytradeTransaction> getTransactions(String accountNumber, LocalDate startDate) {
        return getTransactions(
                accountNumber, startDate, BrokerMode.MOCK);
    }

    public List<TastytradeTransaction> getTransactions(
            String accountNumber, LocalDate startDate, BrokerMode mode) {
        List<TastytradeTransaction> transactions = new java.util.ArrayList<>();
        int pageOffset = 0;
        while (true) {
            if (pageOffset >= MAX_TRANSACTION_PAGES) {
                throw new BrokerApiException(BROKER, 502,
                        "Tastytrade transaction history exceeds the supported pagination limit");
            }
            TransactionPage page = parseTransactionPage(
                    requestTransactionsPage(accountNumber, startDate, pageOffset, mode));
            if (page.totalPages() > MAX_TRANSACTION_PAGES) {
                throw new BrokerApiException(BROKER, 502,
                        "Tastytrade transaction history exceeds the supported pagination limit");
            }
            transactions.addAll(page.transactions());
            if (page.transactions().isEmpty()) break;
            if (page.totalPages() >= 0) {
                if (pageOffset + 1 >= page.totalPages()) break;
            } else if (page.transactions().size() < TRANSACTION_PAGE_SIZE) {
                break;
            }
            pageOffset++;
        }
        return transactions;
    }

    private JsonNode requestTransactionsPage(
            String accountNumber, LocalDate startDate, int pageOffset, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/transactions";
        try {
            return requestTransactionsPage(
                    path, startDate, pageOffset, tokenService.getSessionToken(mode, accountNumber), mode);
        } catch (WebClientResponseException exception) {
            if (exception.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(exception);
            }
            tokenService.clearToken(mode, accountNumber);
            try {
                return requestTransactionsPage(
                        path, startDate, pageOffset, tokenService.refreshToken(mode, accountNumber), mode);
            } catch (WebClientResponseException retry) {
                throw toBrokerException(retry);
            }
        }
    }

    private JsonNode requestTransactionsPage(
            String path, LocalDate startDate, int pageOffset, String token, BrokerMode mode) {
        return buildWebClient(mode).get()
                .uri(uriBuilder -> {
                    var builder = uriBuilder.path(path)
                            .queryParam("type", "Trade")
                            .queryParam("sort", "Asc")
                            .queryParam("per-page", TRANSACTION_PAGE_SIZE)
                            .queryParam("page-offset", pageOffset);
                    if (startDate != null) {
                        builder.queryParam("start-date", startDate);
                    }
                    return builder.build();
                })
                .header(HttpHeaders.AUTHORIZATION, token)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block();
    }

    public TastytradeOrder placeOrder(String accountNumber, com.tradex.flashtrade.broker.dto.OrderRequest req) {
        return placeOrder(accountNumber, req, BrokerMode.MOCK);
    }

    public TastytradeOrder placeOrder(
            String accountNumber,
            com.tradex.flashtrade.broker.dto.OrderRequest req,
            BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/orders";
        var payload = buildPlaceOrderPayload(req);

        try {
            var response = buildWebClient(mode).post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .bodyValue(payload)
                    .retrieve()
                    .toEntity(JsonNode.class)
                    .block();
            if (response == null) {
                throw invalidBrokerResponse("order");
            }
            return readOrderAfterSubmission(
                    accountNumber, parseSubmittedOrderResponse(response, "order"), mode);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    var response = buildWebClient(mode).post()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .bodyValue(payload)
                            .retrieve()
                            .toEntity(JsonNode.class)
                            .block();
                    if (response == null) {
                        throw invalidBrokerResponse("order");
                    }
                    return readOrderAfterSubmission(
                            accountNumber, parseSubmittedOrderResponse(response, "order"), mode);
                } catch (WebClientResponseException retry) {
                    logOrderRequestFailure("orders.submit", path, req, payload, mode, retry);
                    throw toBrokerException(retry);
                }
            }
            logOrderRequestFailure("orders.submit", path, req, payload, mode, ex);
            throw toBrokerException(ex);
        } catch (WebClientRequestException ex) {
            logOrderRequestFailure("orders.submit", path, req, payload, mode, ex);
            throw ex;
        }
    }

    public boolean cancelOrder(String accountNumber, String externalOrderId) {
        return cancelOrder(
                accountNumber, externalOrderId, BrokerMode.MOCK);
    }

    public boolean cancelOrder(
            String accountNumber, String externalOrderId, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/orders/" + externalOrderId;
        try {
            JsonNode response = buildWebClient(mode).delete()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return validateCancelOrderResponse(response, externalOrderId);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).delete()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return validateCancelOrderResponse(response, externalOrderId);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeWatchlistResponse getWatchlist(String accountNumber) {
        return getWatchlist(
                accountNumber, BrokerMode.MOCK);
    }

    public TastytradeWatchlistResponse getWatchlist(String accountNumber, BrokerMode mode) {
        String path = "/watchlists";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseWatchlist(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseWatchlist(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                } catch (WebClientRequestException retry) {
                    throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                            "Tastytrade watchlist service is unavailable");
                }
            }
            throw toBrokerException(ex);
        } catch (WebClientRequestException ex) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade watchlist service is unavailable");
        }
    }

    public void createWatchlist(
            String accountNumber, String name, List<String> symbols, BrokerMode mode) {
        writeWatchlist(accountNumber, name, symbols, null, null, mode, HttpMethod.POST);
    }

    public void replaceWatchlist(
            String accountNumber,
            String name,
            List<String> symbols,
            TastytradeWatchlist existing,
            BrokerMode mode) {
        writeWatchlist(
                accountNumber, name, symbols,
                existing.getGroupName(), existing.getOrderIndex(), mode, HttpMethod.PUT);
    }

    private void writeWatchlist(
            String accountNumber,
            String name,
            List<String> symbols,
            String groupName,
            Integer orderIndex,
            BrokerMode mode,
            HttpMethod method) {
        String path = method == HttpMethod.POST
                ? "/watchlists"
                : "/watchlists/{watchlistName}";
        try {
            sendWatchlistWrite(
                    name, symbols, groupName, orderIndex, mode, method, path,
                    tokenService.getSessionToken(mode, accountNumber));
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(ex);
            }
            tokenService.clearToken(mode, accountNumber);
            try {
                sendWatchlistWrite(
                        name, symbols, groupName, orderIndex, mode, method, path,
                        tokenService.refreshToken(mode, accountNumber));
            } catch (WebClientResponseException retry) {
                throw toBrokerException(retry);
            } catch (WebClientRequestException retry) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Tastytrade watchlist service is unavailable");
            }
        } catch (WebClientRequestException ex) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade watchlist service is unavailable");
        }
    }

    private void sendWatchlistWrite(
            String name,
            List<String> symbols,
            String groupName,
            Integer orderIndex,
            BrokerMode mode,
            HttpMethod method,
            String path,
            String token) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", name);
        if (groupName != null) {
            payload.put("group-name", groupName);
        }
        if (orderIndex != null) {
            payload.put("order-index", orderIndex);
        }
        payload.put("watchlist-entries", symbols.stream()
                .map(symbol -> Map.of("symbol", symbol, "instrument-type", "Equity"))
                .toList());
        var uriSpec = buildWebClient(mode).method(method);
        var request = (method == HttpMethod.POST
                ? uriSpec.uri(path)
                : uriSpec.uri(path, name))
                .header(HttpHeaders.AUTHORIZATION, token)
                .bodyValue(payload);
        request.retrieve()
                .toBodilessEntity()
                .block();
    }

    public TastytradeBalances getBalances(String accountNumber) {
        return getBalances(
                accountNumber, BrokerMode.MOCK);
    }

    public TastytradeBalances getBalances(String accountNumber, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/balances";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseBalances(response, accountNumber);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseBalances(response, accountNumber);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeTradingStatus getTradingStatus(String accountNumber) {
        return getTradingStatus(
                accountNumber, BrokerMode.MOCK);
    }

    public TastytradeTradingStatus getTradingStatus(String accountNumber, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/trading-status";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseTradingStatus(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseTradingStatus(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeCurrentEquitiesSession getCurrentEquitiesSession(
            String accountNumber, BrokerMode mode) {
        String path = "/market-time/equities/sessions/current";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseCurrentEquitiesSession(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(ex);
            }
            tokenService.clearToken(mode, accountNumber);
            try {
                JsonNode response = buildWebClient(mode).get()
                        .uri(path)
                        .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                        .retrieve()
                        .bodyToMono(JsonNode.class)
                        .block();
                return parseCurrentEquitiesSession(response);
            } catch (WebClientResponseException retry) {
                throw toBrokerException(retry);
            }
        }
    }

    public List<TastytradeBalanceSnapshot> getBalanceSnapshots(
            String accountNumber, LocalDate snapshotDate, BalanceSnapshotTimeOfDay timeOfDay) {
        return getBalanceSnapshots(accountNumber, snapshotDate, timeOfDay, BrokerMode.MOCK);
    }

    public List<TastytradeBalanceSnapshot> getBalanceSnapshots(
            String accountNumber,
            LocalDate snapshotDate,
            BalanceSnapshotTimeOfDay timeOfDay,
            BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/balance-snapshots";
        try {
            JsonNode response = requestBalanceSnapshots(path, snapshotDate, timeOfDay,
                    tokenService.getSessionToken(mode, accountNumber), mode);
            return parseBalanceSnapshots(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(ex);
            }
            tokenService.clearToken(mode, accountNumber);
            try {
                JsonNode response = requestBalanceSnapshots(path, snapshotDate, timeOfDay,
                        tokenService.refreshToken(mode, accountNumber), mode);
                return parseBalanceSnapshots(response);
            } catch (WebClientResponseException retry) {
                throw toBrokerException(retry);
            }
        }
    }

    private JsonNode requestBalanceSnapshots(
            String path, LocalDate snapshotDate, BalanceSnapshotTimeOfDay timeOfDay,
            String token, BrokerMode mode) {
        return buildWebClient(mode).get()
                .uri(uriBuilder -> uriBuilder.path(path)
                        .queryParam("snapshot-date", snapshotDate)
                        .queryParam("time-of-day", timeOfDay.name())
                        .queryParam("currency", "USD")
                        .queryParam("per-page", 250)
                        .queryParam("page-offset", 0)
                        .build())
                .header(HttpHeaders.AUTHORIZATION, token)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block();
    }

    public TastytradeQuoteToken getQuoteToken(String accountNumber, BrokerMode mode) {
        String path = "/api-quote-tokens";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseQuoteToken(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseQuoteToken(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public BrokerOrderPreview previewOrder(String accountNumber, com.tradex.flashtrade.broker.dto.OrderRequest req) {
        return previewOrder(
                accountNumber, req, BrokerMode.MOCK);
    }

    public BrokerOrderPreview previewOrder(
            String accountNumber,
            com.tradex.flashtrade.broker.dto.OrderRequest req,
            BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/orders/dry-run";
        var payload = buildPlaceOrderPayload(req);
        try {
            JsonNode response = buildWebClient(mode).post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseOrderPreview(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).post()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .bodyValue(payload)
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseOrderPreview(response);
                } catch (WebClientResponseException retry) {
                    logOrderRequestFailure("orders.preview", path, req, payload, mode, retry);
                    throw toBrokerException(retry);
                }
            }
            logOrderRequestFailure("orders.preview", path, req, payload, mode, ex);
            throw toBrokerException(ex);
        } catch (WebClientRequestException ex) {
            logOrderRequestFailure("orders.preview", path, req, payload, mode, ex);
            throw ex;
        }
    }

    public TastytradeOrder replaceOrder(String accountNumber, String externalOrderId,
                                        com.tradex.flashtrade.broker.dto.OrderRequest req) {
        return replaceOrder(accountNumber, externalOrderId, req,
                BrokerMode.MOCK);
    }

    public TastytradeOrder replaceOrder(
            String accountNumber,
            String externalOrderId,
            com.tradex.flashtrade.broker.dto.OrderRequest req,
            BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/orders/" + externalOrderId;
        TastytradeOrder original = getOrder(accountNumber, externalOrderId, mode);
        Map<String, Object> payload = buildReplaceOrderPayload(original, req);
        try {
            JsonNode response = buildWebClient(mode).put()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseOrderEnvelope(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).put()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .bodyValue(payload)
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseOrderEnvelope(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeOrder placeComplexOrder(String accountNumber, ComplexOrderRequest request) {
        return placeComplexOrder(accountNumber, request,
                BrokerMode.MOCK);
    }

    public TastytradeOrder placeComplexOrder(
            String accountNumber, ComplexOrderRequest request, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/complex-orders";
        Map<String, Object> payload = buildComplexOrderPayload(request);
        try {
            ResponseEntity<JsonNode> response = buildWebClient(mode).post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .bodyValue(payload)
                    .retrieve()
                    .toEntity(JsonNode.class)
                    .block();
            return parseSubmittedOrderResponse(response, "complex-order");
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    ResponseEntity<JsonNode> response = buildWebClient(mode).post()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .bodyValue(payload)
                            .retrieve()
                            .toEntity(JsonNode.class)
                            .block();
                    return parseSubmittedOrderResponse(response, "complex-order");
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public BrokerOrderPreview previewComplexOrder(String accountNumber, ComplexOrderRequest request) {
        return previewComplexOrder(accountNumber, request,
                BrokerMode.MOCK);
    }

    public BrokerOrderPreview previewComplexOrder(
            String accountNumber, ComplexOrderRequest request, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/complex-orders/dry-run";
        Map<String, Object> payload = buildComplexOrderPayload(request);
        try {
            JsonNode response = buildWebClient(mode).post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseComplexOrderPreview(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).post()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .bodyValue(payload)
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseComplexOrderPreview(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    private Map<String, Object> buildComplexOrderPayload(ComplexOrderRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", request.getType());
        payload.put("trigger-order", toTastytradeOrderBody(request.getTriggerOrder()));
        payload.put("orders", request.getOrders().stream()
                .map(this::toTastytradeOrderBody)
                .toList());
        return payload;
    }

    public boolean cancelComplexOrder(String accountNumber, String externalComplexOrderId) {
        return cancelComplexOrder(accountNumber, externalComplexOrderId,
                BrokerMode.MOCK);
    }

    public boolean cancelComplexOrder(
            String accountNumber, String externalComplexOrderId, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/complex-orders/" + externalComplexOrderId;
        try {
            JsonNode response = buildWebClient(mode).delete()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return validateCancelComplexOrderResponse(response, externalComplexOrderId);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    JsonNode response = buildWebClient(mode).delete()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return validateCancelComplexOrderResponse(response, externalComplexOrderId);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeOrder getOrder(String accountNumber, String externalOrderId) {
        return getOrder(accountNumber, externalOrderId,
                BrokerMode.MOCK);
    }

    public TastytradeOrder getOrder(
            String accountNumber, String externalOrderId, BrokerMode mode) {
        return getOrder(accountNumber, externalOrderId, mode, false);
    }

    private TastytradeOrder getOrder(
            String accountNumber, String externalOrderId, BrokerMode mode, boolean readAfterSubmit) {
        String path = "/accounts/" + accountNumber + "/orders/" + externalOrderId;
        try {
            var request = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode, accountNumber));
            if (readAfterSubmit) {
                request.attribute(TastytradeRequestRateLimiter.PRIORITY_ORDER_READ_ATTRIBUTE, true);
            }
            JsonNode response = request.retrieve().bodyToMono(JsonNode.class).block();
            return parseOrderEnvelope(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    var retryRequest = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode, accountNumber));
                    if (readAfterSubmit) {
                        retryRequest.attribute(
                                TastytradeRequestRateLimiter.PRIORITY_ORDER_READ_ATTRIBUTE, true);
                    }
                    JsonNode response = retryRequest.retrieve().bodyToMono(JsonNode.class).block();
                    return parseOrderEnvelope(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }

            throw toBrokerException(ex);
        }
    }

    private TastytradeOrder readOrderAfterSubmission(
            String accountNumber, TastytradeOrder submittedOrder, BrokerMode mode) {
        String externalOrderId = submittedOrder.getId();
        try {
            TastytradeOrder currentOrder = getOrder(accountNumber, externalOrderId, mode, true);
            if (!externalOrderId.equals(currentOrder.getId())
                    || currentOrder.getStatus() == null
                    || currentOrder.getStatus().isBlank()) {
                log.warn("Tastytrade order read-after-submit returned an unusable order "
                                + "httpStatus={} requestId={} errorType=InvalidReadback",
                        submittedOrder.getResponseDetails().httpStatus(),
                        submittedOrder.getResponseDetails().requestId());
                return submittedOrder;
            }
            currentOrder.setResponseDetails(submittedOrder.getResponseDetails());
            return currentOrder;
        } catch (BrokerApiException | BusinessException | WebClientRequestException exception) {
            BrokerResponseDetails details = submittedOrder.getResponseDetails();
            log.warn("Tastytrade order read-after-submit failed httpStatus={} requestId={} errorType={}",
                    details.httpStatus(), details.requestId(), exception.getClass().getSimpleName());
            return submittedOrder;
        }
    }

    public Map<String, MarketData> getBatchMarketData(
            String accountNumber, List<String> symbols, BrokerMode mode) {
        if (symbols == null || symbols.isEmpty()) {
            return Map.of();
        }
        List<String> uniqueSymbols = new ArrayList<>(new LinkedHashSet<>(symbols));
        Map<String, MarketData> marketData = new LinkedHashMap<>();
        for (int start = 0; start < uniqueSymbols.size(); start += MAX_MARKET_DATA_SYMBOLS_PER_REQUEST) {
            int end = Math.min(start + MAX_MARKET_DATA_SYMBOLS_PER_REQUEST, uniqueSymbols.size());
            marketData.putAll(requestMarketData(accountNumber, uniqueSymbols.subList(start, end), mode));
        }
        return marketData;
    }

    private Map<String, MarketData> requestMarketData(
            String accountNumber, List<String> symbols, BrokerMode mode) {
        String equitySymbols = String.join(",", symbols);
        try {
            return parseMarketData(
                    requestMarketData(
                            equitySymbols, tokenService.getSessionToken(mode, accountNumber), mode),
                    mode);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode, accountNumber);
                try {
                    return parseMarketData(
                            requestMarketData(
                                    equitySymbols, tokenService.refreshToken(mode, accountNumber), mode),
                            mode);
                } catch (WebClientResponseException retry) {
                    logMarketDataHttpFailure(mode, symbols.size(), retry);
                    throw toBrokerException(retry);
                } catch (WebClientRequestException retry) {
                    logMarketDataTransportFailure(mode, symbols.size(), retry);
                    throw retry;
                }
            }
            logMarketDataHttpFailure(mode, symbols.size(), ex);
            throw toBrokerException(ex);
        } catch (WebClientRequestException ex) {
            logMarketDataTransportFailure(mode, symbols.size(), ex);
            throw ex;
        }
    }

    private JsonNode requestMarketData(String equitySymbols, String token, BrokerMode mode) {
        return buildWebClient(mode).get()
                .uri(uriBuilder -> uriBuilder.path("/market-data/by-type")
                        .queryParam("equity", equitySymbols)
                        .build())
                .header(HttpHeaders.AUTHORIZATION, token)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block();
    }

    private Map<String, MarketData> parseMarketData(JsonNode response, BrokerMode mode) {
        Map<String, MarketData> result = new LinkedHashMap<>();
        JsonNode data = response == null ? null : response.get("data");
        JsonNode items = data == null || data.isNull() ? null : data.get("items");
        if (items == null || !items.isArray()) {
            log.warn("Tastytrade market data response has invalid structure "
                            + "response_node_type={} data_node_type={} items_node_type={}",
                    nodeType(response), nodeType(data), nodeType(items));
            throw invalidBrokerResponse("market data");
        }
        int skippedItemCount = 0;
        int lastCount = 0;
        int bidCount = 0;
        int askCount = 0;
        for (JsonNode item : items) {
            String symbol = text(item, "symbol");
            if (symbol == null || symbol.isBlank()) {
                skippedItemCount++;
                continue;
            }
            BigDecimal lastPrice = decimal(item, "last", "mark", "mid");
            BigDecimal previousClose = decimal(item, "prev-close");
            BigDecimal bidPrice = decimal(item, "bid");
            BigDecimal askPrice = decimal(item, "ask");
            MarketData quote = MarketData.builder()
                    .symbol(symbol.toUpperCase())
                    .lastPrice(lastPrice)
                    .previousClose(previousClose)
                    .bidPrice(bidPrice)
                    .askPrice(askPrice)
                    .timestamp(System.currentTimeMillis())
                    .source("TASTYTRADE_REST")
                    .environment(mode.name())
                    .build();
            result.put(symbol.toUpperCase(), quote);
            if (lastPrice != null) lastCount++;
            if (bidPrice != null) bidCount++;
            if (askPrice != null) askCount++;
        }
        log.debug(
                "Tastytrade market data response parsed item_count={} parsed_symbol_count={} "
                        + "skipped_item_count={} last_count={} bid_count={} ask_count={}",
                items.size(), result.size(), skippedItemCount, lastCount, bidCount, askCount);
        return result;
    }

    private void logMarketDataHttpFailure(
            BrokerMode mode, int requestedCount, WebClientResponseException failure) {
        log.debug("Tastytrade market data request failed operation=market-data.quote-snapshot "
                        + "mode={} requested_count={} status={}",
                mode, requestedCount, failure.getRawStatusCode());
    }

    private void logMarketDataTransportFailure(
            BrokerMode mode, int requestedCount, WebClientRequestException failure) {
        log.debug("Tastytrade market data request failed operation=market-data.quote-snapshot "
                        + "mode={} requested_count={} failure_type={}",
                mode, requestedCount, failure.getClass().getSimpleName());
    }

    private String nodeType(JsonNode node) {
        return node == null ? "missing" : node.getNodeType().name();
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private BigDecimal decimal(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) continue;
            try {
                return new BigDecimal(value.asText());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private com.tradex.flashtrade.broker.tastytrade.dto.TastytradePlaceOrderRequest buildPlaceOrderPayload(
            com.tradex.flashtrade.broker.dto.OrderRequest req) {
        var payload = new com.tradex.flashtrade.broker.tastytrade.dto.TastytradePlaceOrderRequest();
        payload.setTime_in_force(normalizeTimeInForce(req.getTimeInForce()));
        payload.setOrder_type(req.getOrderType().name().equals("LIMIT") ? "Limit" : "Market");
        payload.setExternal_identifier(req.getClientOrderId());
        if (req.getLimitPrice() != null) payload.setPrice(req.getLimitPrice());
        payload.setPrice_effect(req.getLimitPrice() != null
                ? (req.getSide().name().equals("BUY") ? "Debit" : "Credit")
                : null);
        var leg = new com.tradex.flashtrade.broker.tastytrade.dto.TastytradePlaceOrderRequest.TastytradeOrderLeg();
        leg.setSymbol(req.getSymbol().toUpperCase());
        leg.setQuantity(req.getQuantity());
        if (req.getPositionEffect() == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade 下单必须明确指定开仓或平仓");
        }
        leg.setAction(switch (req.getSide()) {
            case BUY -> req.getPositionEffect() == com.tradex.flashtrade.entity.PositionEffect.OPEN
                    ? "Buy to Open" : "Buy to Close";
            case SELL -> req.getPositionEffect() == com.tradex.flashtrade.entity.PositionEffect.OPEN
                    ? "Sell to Open" : "Sell to Close";
        });
        payload.setLegs(java.util.List.of(leg));
        return payload;
    }

    private Map<String, Object> buildReplaceOrderPayload(
            TastytradeOrder original, com.tradex.flashtrade.broker.dto.OrderRequest request) {
        if (original == null || original.getLegs().size() != 1) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade 当前仅支持改单单腿股票订单");
        }
        if (!"Limit".equalsIgnoreCase(original.getOrderType())
                && !"Market".equalsIgnoreCase(original.getOrderType())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade 当前不支持改单非市价或限价订单");
        }
        var originalLeg = original.getLegs().get(0);
        if (originalLeg == null || originalLeg.getSymbol() == null
                || originalLeg.getAction() == null || originalLeg.getQuantity() == null
                || !"Equity".equalsIgnoreCase(originalLeg.getInstrumentType())) {
            throw invalidBrokerResponse("order replacement");
        }
        var requestedLeg = buildPlaceOrderPayload(request).getLegs().get(0);
        if (!requestedLeg.getSymbol().equalsIgnoreCase(originalLeg.getSymbol())
                || !requestedLeg.getAction().equalsIgnoreCase(originalLeg.getAction())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "改单不能更改原订单合约或方向");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("order-type", request.getOrderType().name().equals("LIMIT") ? "Limit" : "Market");
        payload.put("time-in-force", normalizeTimeInForce(request.getTimeInForce()));
        if (request.getLimitPrice() != null) {
            payload.put("price", request.getLimitPrice().toPlainString());
        }
        if (original.getPriceEffect() != null) payload.put("price-effect", original.getPriceEffect());
        payload.put("legs", original.getLegs().stream().map(leg -> {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("instrument-type", leg.getInstrumentType());
            body.put("symbol", leg.getSymbol());
            body.put("action", leg.getAction());
            body.put("quantity", requestedLeg.getQuantity());
            return body;
        }).toList());
        if (original.getSource() != null) payload.put("source", original.getSource());
        if (original.getExternalIdentifier() != null) {
            payload.put("external-identifier", original.getExternalIdentifier());
        }
        return payload;
    }

    private Map<String, Object> toTastytradeOrderBody(ComplexOrderRequest.ComplexOrderLeg leg) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("order-type", leg.getOrderType());
        if (leg.getPrice() != null) body.put("price", leg.getPrice());
        if (leg.getPriceEffect() != null) body.put("price-effect", leg.getPriceEffect());
        body.put("time-in-force", leg.getTimeInForce());
        body.put("legs", leg.getLegs().stream().map(complexLeg -> {
            Map<String, Object> tastyLeg = new LinkedHashMap<>();
            tastyLeg.put("instrument-type", complexLeg.getInstrumentType());
            tastyLeg.put("symbol", complexLeg.getSymbol());
            tastyLeg.put("action", complexLeg.getAction());
            tastyLeg.put("quantity", complexLeg.getQuantity());
            return tastyLeg;
        }).toList());
        return body;
    }

    private BrokerOrderPreview parseOrderPreview(JsonNode response) {
        return parseOrderPreview(response, "order");
    }

    private BrokerOrderPreview parseComplexOrderPreview(JsonNode response) {
        return parseOrderPreview(response, "complex-order");
    }

    private BrokerOrderPreview parseOrderPreview(JsonNode response, String orderField) {
        if (response == null) {
            return new BrokerOrderPreview(false, "UNKNOWN", null, null, List.of(), "empty response");
        }
        JsonNode data = response.path("data");
        JsonNode order = data.path(orderField);
        String status = order.path("status").isMissingNode()
                ? null : order.path("status").asText(null);
        List<String> warnings = new java.util.ArrayList<>();
        JsonNode warningArray = data.path("warnings");
        if (warningArray.isArray()) {
            warningArray.forEach(warning -> warnings.add(warning.isTextual()
                    ? warning.asText() : warning.toString()));
        }
        JsonNode orderWarnings = order.path("warnings");
        if (orderWarnings.isArray()) {
            orderWarnings.forEach(warning -> warnings.add(warning.isTextual()
                    ? warning.asText() : warning.toString()));
        }
        JsonNode errors = data.path("errors");
        boolean hasErrors = errors.isArray()
                ? !errors.isEmpty()
                : !errors.isMissingNode() && !errors.isNull();
        JsonNode buyingPower = data.path("buying-power-effect");
        BigDecimal impact = decimal(buyingPower, "impact");
        String effect = text(buyingPower, "effect");
        boolean valid = !hasErrors && warnings.isEmpty()
                && status != null && !"Rejected".equalsIgnoreCase(status);
        String message = valid
                ? "Preview accepted"
                : preflightRejectionMessage(extractPreviewErrorDetails(response, order));
        return new BrokerOrderPreview(valid, status, impact, effect, warnings, message);
    }

    private ProviderErrorDetails extractPreviewErrorDetails(JsonNode response, JsonNode order) {
        JsonNode data = response.path("data");
        return new ProviderErrorDetails(
                "unavailable",
                "unavailable",
                providerErrorEntries(
                        response.path("errors"),
                        data.path("errors"),
                        order.path("errors")),
                providerErrorEntries(
                        response.path("warnings"),
                        data.path("warnings"),
                        order.path("warnings")));
    }

    private String normalizeTimeInForce(String timeInForce) {
        if (timeInForce == null) return "Day";
        return switch (timeInForce.trim().toUpperCase(Locale.ROOT)) {
            case "DAY" -> "Day";
            case "GTC" -> "GTC";
            case "IOC" -> "IOC";
            case "EXT" -> "Ext";
            case "EXT OVERNIGHT" -> "Ext Overnight";
            case "GTC EXT" -> "GTC Ext";
            case "GTC EXT OVERNIGHT" -> "GTC Ext Overnight";
            case "GTD" -> throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade GTD 下单必须提供 gtc-date；当前订单请求不支持该字段");
            default -> throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade 不支持指定的 time-in-force");
        };
    }

    private TastytradePositionsResponse parsePositions(JsonNode response) {
        TastytradePositionsResponse result = new TastytradePositionsResponse();
        if (response == null) throw invalidBrokerResponse("positions");
        JsonNode data = response.path("data");
        JsonNode items = data.isArray() ? data : data.path("items");
        if (!items.isArray()) throw invalidBrokerResponse("positions");
        try {
            result.setData(new ObjectMapper().convertValue(items,
                    new com.fasterxml.jackson.core.type.TypeReference<java.util.List<com.tradex.flashtrade.broker.tastytrade.dto.TastytradePosition>>() {}));
        } catch (IllegalArgumentException ignored) {
            throw invalidBrokerResponse("positions");
        }
        return result;
    }

    private TastytradeOrdersResponse parseOrders(JsonNode response) {
        TastytradeOrdersResponse result = new TastytradeOrdersResponse();
        if (response == null) throw invalidBrokerResponse("orders");
        JsonNode data = response.path("data");
        JsonNode items = data.isArray() ? data : data.path("items");
        if (!items.isArray()) throw invalidBrokerResponse("orders");
        try {
            result.setData(new ObjectMapper().convertValue(items,
                    new com.fasterxml.jackson.core.type.TypeReference<java.util.List<TastytradeOrder>>() {}));
        } catch (IllegalArgumentException ignored) {
            throw invalidBrokerResponse("orders");
        }
        return result;
    }

    private TransactionPage parseTransactionPage(JsonNode response) {
        if (response == null || !response.path("data").path("items").isArray()) {
            throw invalidBrokerResponse("transactions");
        }
        try {
            List<TastytradeTransaction> items = new ObjectMapper().convertValue(
                    response.path("data").path("items"),
                    new com.fasterxml.jackson.core.type.TypeReference<List<TastytradeTransaction>>() {});
            int totalPages = response.path("pagination").path("total-pages").asInt(-1);
            return new TransactionPage(items, totalPages);
        } catch (IllegalArgumentException exception) {
            throw invalidBrokerResponse("transactions");
        }
    }

    private List<TastytradeCustomerAccountItem> parseCustomerAccounts(JsonNode response) {
        JsonNode items = response == null ? null : response.path("data").path("items");
        if (items == null || !items.isArray()) {
            throw invalidBrokerResponse("customer accounts");
        }
        try {
            List<TastytradeCustomerAccountItem> accounts = new ObjectMapper().convertValue(
                    items,
                    new com.fasterxml.jackson.core.type.TypeReference<List<TastytradeCustomerAccountItem>>() {});
            if (accounts.stream().anyMatch(item -> item == null || item.getAccount() == null
                    || item.getAccount().getAccountNumber() == null
                    || item.getAccount().getAccountNumber().isBlank())) {
                throw invalidBrokerResponse("customer accounts");
            }
            return accounts;
        } catch (IllegalArgumentException exception) {
            throw invalidBrokerResponse("customer accounts");
        }
    }

    private List<TastytradeBalanceSnapshot> parseBalanceSnapshots(JsonNode response) {
        JsonNode snapshots = response;
        if (response != null && response.isObject()) {
            JsonNode data = response.path("data");
            snapshots = data.isArray() ? data : data.path("items");
        }
        if (snapshots == null || !snapshots.isArray()) {
            throw invalidBrokerResponse("balance snapshots");
        }
        try {
            List<TastytradeBalanceSnapshot> result = new ObjectMapper().convertValue(
                    snapshots,
                    new com.fasterxml.jackson.core.type.TypeReference<List<TastytradeBalanceSnapshot>>() {});
            for (TastytradeBalanceSnapshot snapshot : result) {
                if (snapshot == null
                        || snapshot.getSnapshotDate() == null
                        || snapshot.getSnapshotDate().isBlank()
                        || snapshot.getTimeOfDay() == null
                        || snapshot.getTimeOfDay().isBlank()) {
                    throw invalidBrokerResponse("balance snapshots");
                }
                try {
                    LocalDate.parse(snapshot.getSnapshotDate());
                } catch (java.time.format.DateTimeParseException exception) {
                    throw invalidBrokerResponse("balance snapshots");
                }
            }
            return result;
        } catch (IllegalArgumentException exception) {
            throw invalidBrokerResponse("balance snapshots");
        }
    }

    private TastytradeOrder parseOrderEnvelope(JsonNode response) {
        return parseOrderEnvelope(response, "order");
    }

    private TastytradeOrder parseComplexOrderEnvelope(JsonNode response) {
        return parseOrderEnvelope(response, "complex-order");
    }

    private boolean validateCancelOrderResponse(JsonNode response, String expectedOrderId) {
        TastytradeOrder order = parseOrderEnvelope(response);
        if (!expectedOrderId.equals(order.getId())
                || order.getStatus() == null || order.getStatus().isBlank()) {
            throw invalidBrokerResponse("order cancellation");
        }
        return true;
    }

    private boolean validateCancelComplexOrderResponse(
            JsonNode response, String expectedComplexOrderId) {
        JsonNode data = response == null ? null : response.path("data");
        JsonNode id = data == null ? null : data.path("id");
        if (data == null || !data.isObject() || id == null || !id.isTextual()
                || !expectedComplexOrderId.equals(id.asText())) {
            throw invalidBrokerResponse("complex order cancellation");
        }
        return true;
    }

    private TastytradeOrder parseOrderEnvelope(JsonNode response, String orderField) {
        if (response == null) throw invalidBrokerResponse("order");
        JsonNode data = response.path("data");
        JsonNode order = data.path(orderField);
        if (order.isMissingNode() || order.isNull()) {
            order = data.isObject() ? data : response;
        }
        TastytradeOrder parsed;
        try {
            parsed = new ObjectMapper().treeToValue(order, TastytradeOrder.class);
        } catch (JsonProcessingException exception) {
            log.error("Tastytrade order response deserialization failed resource={} errorType={}",
                    orderField, exception.getClass().getSimpleName());
            throw invalidBrokerResponse("order", exception);
        }
        if (parsed.getId() == null || parsed.getId().isBlank()) {
            throw invalidBrokerResponse("order");
        }
        return parsed;
    }

    private TastytradeOrder parseSubmittedOrderResponse(
            ResponseEntity<JsonNode> response, String orderField) {
        if (response == null) throw invalidBrokerResponse("order");
        int status = response.getStatusCode().value();
        String requestId = providerRequestId(response.getHeaders());
        String responseBody = response.getBody() == null ? "" : response.getBody().toString();
        String supportIdentifier = providerSupportIdentifier(responseBody);
        try {
            TastytradeOrder order = parseOrderEnvelope(response.getBody(), orderField);
            order.setResponseDetails(new BrokerResponseDetails(
                    status, "unavailable", null, List.of(), List.of(),
                    requestId, supportIdentifier));
            return order;
        } catch (BrokerApiException exception) {
            log.error("Tastytrade order response parsing failed resource={} httpStatus={} "
                            + "requestId={} errorType={}",
                    orderField, status, requestId, exception.getClass().getSimpleName());
            BrokerResponseDetails details = new BrokerResponseDetails(
                    status, "invalid_order_response",
                    "Tastytrade returned a response that could not be parsed",
                    List.of(), List.of(), requestId, supportIdentifier);
            throw new BrokerApiException(
                    BROKER, 502, "Tastytrade returned an invalid order response", details);
        }
    }

    private TastytradeWatchlistResponse parseWatchlist(JsonNode response) {
        TastytradeWatchlistResponse result = new TastytradeWatchlistResponse();
        if (response == null) throw invalidBrokerResponse("watchlist");
        JsonNode data = response.path("data");
        JsonNode items = data.isArray() ? data : data.path("items");
        if (items.isArray()) {
            List<TastytradeWatchlist> watchlists = new ArrayList<>();
            for (JsonNode item : items) {
                watchlists.add(parseWatchlistItem(item));
            }
            result.setData(watchlists);
            return result;
        }
        if (data.isObject() && data.hasNonNull("name")) {
            result.setData(List.of(parseWatchlistItem(data)));
            return result;
        }
        throw invalidBrokerResponse("watchlist");
    }

    private TastytradeWatchlist parseWatchlistItem(JsonNode item) {
        if (!item.isObject() || !item.hasNonNull("name")) {
            throw invalidBrokerResponse("watchlist");
        }
        TastytradeWatchlist watchlist = new TastytradeWatchlist();
        watchlist.setName(item.path("name").asText());
        JsonNode groupName = item.path("group-name");
        if (!groupName.isMissingNode() && !groupName.isNull()) {
            if (!groupName.isTextual()) {
                throw invalidBrokerResponse("watchlist");
            }
            watchlist.setGroupName(groupName.asText());
        }
        JsonNode orderIndex = item.path("order-index");
        if (!orderIndex.isMissingNode() && !orderIndex.isNull()) {
            if (!orderIndex.isIntegralNumber() || !orderIndex.canConvertToInt()) {
                throw invalidBrokerResponse("watchlist");
            }
            watchlist.setOrderIndex(orderIndex.intValue());
        }
        List<String> symbols = new ArrayList<>();
        JsonNode entries = item.path("watchlist-entries");
        if (entries.isArray()) {
            for (JsonNode entry : entries) {
                addWatchlistSymbol(symbols, entry.path("symbol").asText(null));
            }
        } else if (entries.isObject()) {
            JsonNode listedEntries = entries.path("items");
            if (listedEntries.isArray()) {
                for (JsonNode entry : listedEntries) {
                    addWatchlistSymbol(symbols, entry.path("symbol").asText(null));
                }
            } else {
                entries.fields().forEachRemaining(field -> {
                    JsonNode entry = field.getValue();
                    String symbol = entry.isObject()
                            ? entry.path("symbol").asText(field.getKey())
                            : entry.isTextual() ? entry.asText() : field.getKey();
                    addWatchlistSymbol(symbols, symbol);
                });
            }
        } else if (!entries.isMissingNode() && !entries.isNull()) {
            throw invalidBrokerResponse("watchlist");
        }
        watchlist.setSymbols(symbols);
        return watchlist;
    }

    private void addWatchlistSymbol(List<String> symbols, String symbol) {
        if (symbol != null && !symbol.isBlank()) {
            symbols.add(symbol.trim().toUpperCase(java.util.Locale.ROOT));
        }
    }

    private TastytradeBalances parseBalances(JsonNode response, String accountNumber) {
        if (response == null) throw invalidBrokerResponse("balances");
        JsonNode data = response.path("data");
        JsonNode balanceData = data;
        JsonNode items = data.path("items");
        boolean itemsEnvelope = !items.isMissingNode();
        if (itemsEnvelope) {
            if (!items.isArray() || items.size() != 1) {
                throw invalidBrokerResponse("balances");
            }
            balanceData = items.get(0);
        }
        try {
            TastytradeBalances balances =
                    new ObjectMapper().treeToValue(balanceData, TastytradeBalances.class);
            if (balances.getAccountNumber() != null
                    && !accountNumber.equals(balances.getAccountNumber())) {
                throw invalidBrokerResponse("balances");
            }
            if (itemsEnvelope
                    && !accountNumber.equals(balances.getAccountNumber())) {
                throw invalidBrokerResponse("balances");
            }
            if (balances.getCashBalance() == null || balances.getEquityBuyingPower() == null) {
                log.warn("Tastytrade balances response missing required values "
                                + "cash_balance_present={} equity_buying_power_present={} data_fields={}",
                        balances.getCashBalance() != null,
                        balances.getEquityBuyingPower() != null,
                        jsonObjectFieldNames(balanceData));
            }
            if (balances.getCashBalance() == null
                    && balances.getNetLiquidatingValue() == null
                    && balances.getEquityBuyingPower() == null) {
                throw invalidBrokerResponse("balances");
            }
            return balances;
        } catch (JsonProcessingException exception) {
            log.error("Tastytrade response parsing failed resource=balances errorType={}",
                    exception.getClass().getSimpleName());
            throw invalidBrokerResponse("balances");
        }
    }

    private String jsonObjectFieldNames(JsonNode data) {
        if (data == null) {
            return "missing";
        }
        if (!data.isObject()) {
            return "non_object";
        }
        List<String> fieldNames = new ArrayList<>();
        data.fieldNames().forEachRemaining(fieldNames::add);
        return String.join(",", fieldNames.subList(0, Math.min(fieldNames.size(), 20)));
    }

    private TastytradeTradingStatus parseTradingStatus(JsonNode response) {
        if (response == null || !response.path("data").isObject()) {
            throw invalidBrokerResponse("trading-status");
        }
        JsonNode data = response.path("data");
        if (!data.has("is-closed") || !data.has("is-frozen") || !data.has("is-closing-only")) {
            throw invalidBrokerResponse("trading-status");
        }
        try {
            return new ObjectMapper().treeToValue(response.path("data"), TastytradeTradingStatus.class);
        } catch (JsonProcessingException exception) {
            log.error("Tastytrade response parsing failed resource=trading-status errorType={}",
                    exception.getClass().getSimpleName());
            throw invalidBrokerResponse("trading-status");
        }
    }

    private TastytradeCurrentEquitiesSession parseCurrentEquitiesSession(JsonNode response) {
        JsonNode data = response == null ? null : response.path("data");
        if (data == null || !data.isObject()
                || !"Equity".equals(data.path("instrument-collection").asText(null))) {
            log.warn("Tastytrade equities session response has invalid envelope "
                            + "data_type={} instrument_collection_present={} data_fields={}",
                    nodeType(data),
                    data != null && data.has("instrument-collection"),
                    jsonObjectFieldNames(data));
            throw invalidBrokerResponse("equities-session");
        }

        TastytradeCurrentEquitiesSession.Session current =
                parseEquitiesSession(data, "equities-session");
        TastytradeCurrentEquitiesSession.Session previous =
                parseOptionalEquitiesSession(data.path("previous-session"), "previous-equities-session");
        TastytradeCurrentEquitiesSession.Session next =
                parseOptionalEquitiesSession(data.path("next-session"), "next-equities-session");

        log.debug("Parsed Tastytrade equities session instrument={} current_present={} "
                        + "previous_present={} next_present={} "
                        + "current_start={} current_open={} current_close={} current_close_ext={} "
                        + "next_start={}",
                data.path("instrument-collection").asText(),
                true,
                previous != null,
                next != null,
                current.startAt(),
                current.openAt(),
                current.closeAt(),
                current.closeAtExt(),
                next == null ? null : next.startAt());
        return new TastytradeCurrentEquitiesSession("Equity", current, previous, next);
    }

    private TastytradeCurrentEquitiesSession.Session parseOptionalEquitiesSession(
            JsonNode session, String resource) {
        if (session == null || session.isMissingNode() || session.isNull()) {
            return null;
        }
        return parseEquitiesSession(session, resource);
    }

    private TastytradeCurrentEquitiesSession.Session parseEquitiesSession(
            JsonNode session, String resource) {
        if (!session.isObject()) {
            log.warn("Tastytrade equities session has invalid object resource={} node_type={}",
                    resource, nodeType(session));
            throw invalidBrokerResponse(resource);
        }

        Instant startAt = parseMarketDateTime(session, "start-at", resource);
        Instant openAt = parseMarketDateTime(session, "open-at", resource);
        Instant closeAt = parseMarketDateTime(session, "close-at", resource);
        Instant closeAtExt = parseMarketDateTime(session, "close-at-ext", resource);
        if (!startAt.isBefore(openAt) || !openAt.isBefore(closeAt) || closeAt.isAfter(closeAtExt)) {
            log.warn("Tastytrade equities session has invalid time ordering resource={}", resource);
            throw invalidBrokerResponse(resource);
        }
        return new TastytradeCurrentEquitiesSession.Session(startAt, openAt, closeAt, closeAtExt);
    }

    private Instant parseMarketDateTime(JsonNode session, String field, String resource) {
        JsonNode value = session.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            log.warn("Tastytrade equities session is missing timestamp resource={} field={} "
                            + "session_fields={}",
                    resource, field, jsonObjectFieldNames(session));
            throw invalidBrokerResponse(resource);
        }
        try {
            return OffsetDateTime.parse(value.asText()).toInstant();
        } catch (DateTimeParseException exception) {
            log.error("Tastytrade response parsing failed resource={} field={} errorType={}",
                    resource, field, exception.getClass().getSimpleName());
            throw invalidBrokerResponse(resource);
        }
    }

    private TastytradeQuoteToken parseQuoteToken(JsonNode response) {
        if (response == null || !response.path("data").isObject()) {
            throw invalidBrokerResponse("quote-token");
        }
        try {
            TastytradeQuoteToken quoteToken = new ObjectMapper()
                    .treeToValue(response.path("data"), TastytradeQuoteToken.class);
            if (quoteToken.getToken() == null || quoteToken.getToken().isBlank()
                    || quoteToken.getDxlinkUrl() == null || quoteToken.getDxlinkUrl().isBlank()) {
                throw invalidBrokerResponse("quote-token");
            }
            return quoteToken;
        } catch (JsonProcessingException exception) {
            log.error("Tastytrade response parsing failed resource=quote-token errorType={}",
                    exception.getClass().getSimpleName());
            throw invalidBrokerResponse("quote-token");
        }
    }

    private BrokerApiException invalidBrokerResponse(String resource) {
        return new BrokerApiException(BROKER, 502,
                "Tastytrade returned an invalid " + resource + " response");
    }

    private BrokerApiException invalidBrokerResponse(String resource, Throwable cause) {
        return new BrokerApiException(BROKER, 502,
                "Tastytrade returned an invalid " + resource + " response", cause);
    }

    private record TransactionPage(List<TastytradeTransaction> transactions, int totalPages) {}

    private RuntimeException toBrokerException(WebClientResponseException ex) {
        int status = ex.getRawStatusCode();
        String responseBody = ex.getResponseBodyAsString();
        ProviderErrorDetails details = extractProviderErrorDetails(responseBody);
        String requestId = providerRequestId(ex.getHeaders());
        String supportIdentifier = providerSupportIdentifier(responseBody);
        if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            log.warn("Tastytrade API rate limit response status={} providerCode={} providerMessage={} "
                            + "providerErrors={} providerWarnings={} providerRequestId={} "
                            + "providerSupportIdentifier={}",
                    status, details.code(), details.message(), details.errors(),
                    details.warnings(), requestId, supportIdentifier);
            return new BrokerResponseException(
                    ErrorCode.TOO_MANY_REQUESTS,
                    BROKER,
                    status,
                    "Tastytrade 请求频率过高，已停止自动重试",
                    responseDetails(status, requestId, supportIdentifier, details));
        }
        if (status >= 500 && status < 600) {
            log.error("Tastytrade API error status={} providerCode={} providerMessage={} "
                            + "providerErrors={} providerWarnings={} providerRequestId={} "
                            + "providerSupportIdentifier={}",
                    status, details.code(), details.message(), details.errors(),
                    details.warnings(), requestId, supportIdentifier);
            return new BrokerResponseException(
                    ErrorCode.BROKER_UNAVAILABLE,
                    BROKER,
                    status,
                    "Tastytrade 服务暂时不可用",
                    responseDetails(status, requestId, supportIdentifier, details));
        }
        log.warn("Tastytrade API rejected request status={} providerCode={} providerMessage={} "
                        + "providerErrors={} providerWarnings={} providerRequestId={} "
                        + "providerSupportIdentifier={}",
                status, details.code(), details.message(), details.errors(),
                details.warnings(), requestId, supportIdentifier);
        String message = status == HttpStatus.UNPROCESSABLE_ENTITY.value()
                ? preflightRejectionMessage(details)
                : "Tastytrade API 拒绝请求，HTTP status=" + status;
        return new BrokerApiException(
                BROKER,
                status,
                message,
                responseDetails(status, requestId, supportIdentifier, details));
    }

    private BrokerResponseDetails responseDetails(
            int status,
            String requestId,
            String supportIdentifier,
            ProviderErrorDetails details) {
        return new BrokerResponseDetails(
                status,
                details.code(),
                details.message(),
                details.errors(),
                details.warnings(),
                requestId,
                supportIdentifier);
    }

    private void logOrderRequestFailure(
            String operation,
            String path,
            com.tradex.flashtrade.broker.dto.OrderRequest request,
            TastytradePlaceOrderRequest payload,
            BrokerMode mode,
            Throwable failure) {
        String status = "unavailable";
        String providerCode = "unavailable";
        String requestId = "unavailable";
        String supportIdentifier = "unavailable";
        HttpHeaders responseHeaders = HttpHeaders.EMPTY;
        String responseBody = null;
        if (failure instanceof WebClientResponseException responseException) {
            status = Integer.toString(responseException.getRawStatusCode());
            responseBody = responseException.getResponseBodyAsString();
            ProviderErrorDetails details = extractProviderErrorDetails(responseBody);
            providerCode = details.code();
            responseHeaders = responseException.getHeaders();
            requestId = providerRequestId(responseHeaders);
            supportIdentifier = providerSupportIdentifier(responseBody);
        }

        log.warn("Tastytrade order request diagnostics operation={} mode={} apiHost={} apiVersion={} "
                        + "status={} providerCode={} responseContentType={} responseServer={} "
                        + "payloadFieldTypes={} payloadSemantics={} providerRequestId={} providerCorrelationHeaders={} "
                        + "providerSupportIdentifier={}",
                operation, mode, effectiveApiHost(mode), props.getApiVersion(), status, providerCode,
                safeResponseHeader(responseHeaders, HttpHeaders.CONTENT_TYPE),
                safeResponseHeader(responseHeaders, "Server"),
                orderPayloadFieldTypes(payload), orderPayloadSemantics(payload), requestId,
                providerCorrelationHeaders(responseHeaders), supportIdentifier);

        if (!log.isDebugEnabled()) {
            return;
        }

        if (failure instanceof WebClientResponseException responseException
                && responseException.getRawStatusCode() >= 500) {
            SafeOrderRequestTarget target = safeOrderRequestTarget(mode, path);
            log.debug("Tastytrade 5xx order request debug operation={} mode={} requestMethod=POST "
                            + "requestUrl={} queryParameterNames={} requestBodyJson={} "
                            + "providerResponseJson={}",
                    operation, mode, target.url(), target.queryParameterNames(),
                    safeOrderRequestBodyJson(payload),
                    safeProviderResponseJson(responseBody));
        }

        String symbol = request.getSymbol() == null
                ? "unknown"
                : UNSAFE_ORDER_SYMBOL_CHARACTERS.matcher(request.getSymbol()).replaceAll("_");
        if (symbol.length() > 32) {
            symbol = symbol.substring(0, 32);
        }
        String limitPrice = request.getLimitPrice() == null
                ? "unset"
                : request.getLimitPrice().toString();
        if (limitPrice.length() > 32) {
            limitPrice = limitPrice.substring(0, 32);
        }

        log.debug("Tastytrade order request failed operation={} mode={} status={} failureType={} "
                        + "symbol={} side={} positionEffect={} orderType={} quantity={} "
                        + "timeInForce={} limitPrice={} providerCode={} providerRequestId={} "
                        + "providerSupportIdentifier={}",
                operation, mode, status, failure.getClass().getSimpleName(), symbol,
                request.getSide(), request.getPositionEffect(), request.getOrderType(),
                request.getQuantity(), normalizeTimeInForce(request.getTimeInForce()),
                limitPrice, providerCode, requestId, supportIdentifier);
    }

    private SafeOrderRequestTarget safeOrderRequestTarget(BrokerMode mode, String path) {
        CachedWebClient cached = webClients.get(mode);
        if (cached == null) {
            return new SafeOrderRequestTarget("unavailable", "unavailable");
        }
        try {
            URI baseUri = URI.create(cached.configuration().baseUrl());
            URI requestUri = baseUri.resolve(path);
            String scheme = requestUri.getScheme();
            String host = requestUri.getHost();
            if (scheme == null || host == null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                return new SafeOrderRequestTarget("invalid", "unavailable");
            }
            String authority = host + (requestUri.getPort() < 0 ? "" : ":" + requestUri.getPort());
            String requestPath = ACCOUNT_PATH_SEGMENT_PATTERN.matcher(
                    requestUri.getRawPath() == null ? "" : requestUri.getRawPath())
                    .replaceFirst("$1[REDACTED]");
            return new SafeOrderRequestTarget(
                    scheme.toLowerCase(Locale.ROOT) + "://" + authority + requestPath,
                    safeQueryParameterNames(requestUri.getRawQuery()));
        } catch (IllegalArgumentException exception) {
            return new SafeOrderRequestTarget("invalid", "unavailable");
        }
    }

    private String safeQueryParameterNames(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return "none";
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (String parameter : rawQuery.split("&")) {
            if (names.size() >= 8) {
                names.add("additional_omitted");
                break;
            }
            String name = parameter.split("=", 2)[0];
            names.add(name.matches("[A-Za-z0-9_.-]{1,64}") ? name : "redacted");
        }
        return names.isEmpty() ? "none" : String.join(",", names);
    }

    private String safeOrderRequestBodyJson(TastytradePlaceOrderRequest payload) {
        ObjectNode safePayload = ERROR_RESPONSE_MAPPER.valueToTree(payload);
        if (safePayload.has("external-identifier")) {
            safePayload.put("external-identifier", "[REDACTED]");
        }
        return safePayload.toString();
    }

    private String safeProviderResponseJson(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return "unavailable";
        }
        String boundedBody = responseBody.substring(
                0, Math.min(responseBody.length(), MAX_PROVIDER_ERROR_BODY_LENGTH));
        JsonNode root;
        try {
            root = ERROR_RESPONSE_MAPPER.readTree(boundedBody);
        } catch (JsonProcessingException exception) {
            return "{\"response\":\"non_json_or_invalid_json_omitted\"}";
        }
        if (root == null || !root.isObject()) {
            return "{\"response\":\"non_object_json_omitted\"}";
        }

        ObjectNode safeRoot = ERROR_RESPONSE_MAPPER.createObjectNode();
        copySafeProviderEnvelopeFields(root, safeRoot);
        JsonNode error = root.get("error");
        if (error != null) {
            if (error.isObject()) {
                ObjectNode safeError = ERROR_RESPONSE_MAPPER.createObjectNode();
                copySafeProviderEnvelopeFields(error, safeError);
                safeRoot.set("error", safeError);
            } else if (error.isTextual()) {
                safeRoot.put("error", sanitizeProviderCode(error.asText()));
            }
        }
        JsonNode data = root.get("data");
        if (data != null && data.isObject()) {
            ObjectNode safeData = ERROR_RESPONSE_MAPPER.createObjectNode();
            copySafeProviderEnvelopeFields(data, safeData);
            if (!safeData.isEmpty()) {
                safeRoot.set("data", safeData);
            }
        }
        return safeRoot.isEmpty() ? "{}" : safeRoot.toString();
    }

    private void copySafeProviderEnvelopeFields(JsonNode source, ObjectNode target) {
        for (String field : List.of("code", "message", "error_description")) {
            JsonNode value = source.get(field);
            if (value != null && value.isValueNode() && !value.isNull()) {
                String text = value.asText();
                target.put(field, "code".equals(field)
                        ? sanitizeProviderCode(text) : sanitizeProviderDebugMessage(text));
            }
        }
        for (String field : List.of("errors", "warnings")) {
            JsonNode entries = source.get(field);
            if (entries != null && entries.isArray()) {
                target.set(field, safeProviderErrorEntriesJson(entries));
            }
        }
    }

    private ArrayNode safeProviderErrorEntriesJson(JsonNode entries) {
        ArrayNode safeEntries = ERROR_RESPONSE_MAPPER.createArrayNode();
        int count = 0;
        for (JsonNode entry : entries) {
            if (count++ >= MAX_PROVIDER_ERROR_DETAIL_ENTRIES) {
                safeEntries.add("additional provider details omitted");
                break;
            }
            if (!entry.isObject()) {
                if (entry.isValueNode() && !entry.isNull()) {
                    safeEntries.add(sanitizeProviderDebugMessage(
                            entry.asText(), MAX_PROVIDER_ERROR_DETAIL_LENGTH));
                }
                continue;
            }
            ObjectNode safeEntry = safeEntries.addObject();
            for (String field : List.of("code", "path", "field", "domain",
                    "message", "detail", "description")) {
                JsonNode value = entry.get(field);
                if (value == null || !value.isValueNode() || value.isNull()) {
                    continue;
                }
                String text = value.asText();
                String sanitized = switch (field) {
                    case "code", "domain" -> sanitizeProviderCode(text);
                    case "path", "field" -> sanitizeProviderPath(text);
                    default -> sanitizeProviderDebugMessage(
                            text, MAX_PROVIDER_ERROR_DETAIL_LENGTH);
                };
                safeEntry.put(field, sanitized);
            }
        }
        return safeEntries;
    }

    private String orderPayloadFieldTypes(TastytradePlaceOrderRequest payload) {
        List<String> fieldTypes = new ArrayList<>();
        fieldTypes.add("time-in-force=string");
        fieldTypes.add("order-type=string");
        fieldTypes.add(payload.getPrice() == null ? "price=omitted" : "price=string");
        fieldTypes.add(payload.getPrice_effect() == null
                ? "price-effect=omitted" : "price-effect=string");
        fieldTypes.add(payload.getExternal_identifier() == null
                ? "external-identifier=omitted" : "external-identifier=string");
        fieldTypes.add(payload.getSource() == null ? "source=omitted" : "source=string");

        if (payload.getLegs() == null || payload.getLegs().isEmpty()) {
            fieldTypes.add("legs=missing");
        } else {
            var leg = payload.getLegs().get(0);
            fieldTypes.add("legs[0].instrument-type=string");
            fieldTypes.add(leg.getSymbol() == null
                    ? "legs[0].symbol=omitted" : "legs[0].symbol=string");
            fieldTypes.add(leg.getQuantity() == null
                    ? "legs[0].quantity=omitted" : "legs[0].quantity=string");
            fieldTypes.add(leg.getAction() == null
                    ? "legs[0].action=omitted" : "legs[0].action=string");
            if (payload.getLegs().size() > 1) {
                fieldTypes.add("legCount=" + payload.getLegs().size());
            }
        }
        return String.join(";", fieldTypes);
    }

    private String orderPayloadSemantics(TastytradePlaceOrderRequest payload) {
        List<String> fields = new ArrayList<>();
        fields.add("orderType=" + safeOrderDiagnosticValue(payload.getOrder_type()));
        fields.add("timeInForce=" + safeOrderDiagnosticValue(payload.getTime_in_force()));
        fields.add("priceEffect=" + safeOrderDiagnosticValue(payload.getPrice_effect()));
        if (payload.getLegs() == null || payload.getLegs().isEmpty()) {
            fields.add("legCount=0");
        } else {
            fields.add("legCount=" + payload.getLegs().size());
            var leg = payload.getLegs().get(0);
            fields.add("instrumentType=" + safeOrderDiagnosticValue(leg.getInstrument_type()));
            fields.add("action=" + safeOrderDiagnosticValue(leg.getAction()));
        }
        return String.join(";", fields);
    }

    private String safeOrderDiagnosticValue(String value) {
        if (value == null || value.isBlank()) {
            return "omitted";
        }
        String normalized = value.trim();
        return normalized.length() <= 64 && normalized.matches("[A-Za-z0-9 _-]+")
                ? normalized.replace(' ', '_')
                : "redacted";
    }

    private String providerCorrelationHeaders(HttpHeaders headers) {
        List<String> correlationHeaders = new ArrayList<>();
        for (Map.Entry<String, List<String>> header : headers.entrySet()) {
            String name = header.getKey();
            if (!PROVIDER_CORRELATION_HEADER_PATTERN.matcher(name).matches()
                    || !name.matches("[A-Za-z0-9-]{1,64}")
                    || header.getValue() == null) {
                continue;
            }
            for (String value : header.getValue()) {
                if (correlationHeaders.size() >= MAX_PROVIDER_CORRELATION_HEADERS) {
                    return String.join(";", correlationHeaders);
                }
                String normalizedValue = value == null ? "" : value.trim();
                if (!SAFE_PROVIDER_CORRELATION_VALUE_PATTERN.matcher(normalizedValue).matches()) {
                    normalizedValue = "redacted";
                }
                correlationHeaders.add(
                        name.toLowerCase(Locale.ROOT) + "=" + normalizedValue);
            }
        }
        return correlationHeaders.isEmpty()
                ? "unavailable"
                : String.join(";", correlationHeaders);
    }

    private String effectiveApiHost(BrokerMode mode) {
        CachedWebClient cached = webClients.get(mode);
        if (cached == null) {
            return "unavailable";
        }
        try {
            String host = URI.create(cached.configuration().baseUrl()).getHost();
            return host == null ? "invalid" : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException exception) {
            return "invalid";
        }
    }

    private String safeResponseHeader(HttpHeaders headers, String name) {
        String value = headers.getFirst(name);
        if (value == null || value.isBlank()) {
            return "unavailable";
        }
        String normalized = value.trim();
        return normalized.length() <= 128
                && normalized.matches("[A-Za-z0-9._/;= -]+")
                ? normalized
                : "redacted";
    }

    private String preflightRejectionMessage(ProviderErrorDetails details) {
        List<String> rejectionDetails = new ArrayList<>(details.errors());
        rejectionDetails.addAll(details.warnings());
        for (String detail : rejectionDetails) {
            if (detail.contains("code=tif_no_after_hours_opening_market_orders")) {
                return "美股开盘期间才能提交开仓市价单";
            }
            if (detail.contains("code=insufficient_buying_power")) {
                return "账户购买力不足，请减少订单数量或检查账户资金";
            }
            if (detail.contains("code=illegal_buy_and_sell_on_same_symbol")) {
                return "同一标的存在方向相反的未完成订单，请先处理后再提交";
            }
            if (detail.contains("code=invalid_price")) {
                return "订单价格不符合要求，请检查价格精度和报价";
            }
        }
        return "订单预检未通过，请检查订单参数、账户交易权限和购买力";
    }

    ProviderErrorDetails extractProviderErrorDetails(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return new ProviderErrorDetails(
                    "unavailable", "Provider response body was empty", List.of(), List.of());
        }

        String boundedBody = responseBody.substring(
                0, Math.min(responseBody.length(), MAX_PROVIDER_ERROR_BODY_LENGTH));
        JsonNode root = null;
        try {
            root = ERROR_RESPONSE_MAPPER.readTree(boundedBody);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
            // Non-JSON provider responses are reduced to bounded, sanitized text below.
        }

        if (root == null) {
            return new ProviderErrorDetails(
                    "unavailable",
                    sanitizeProviderMessage(HTML_TAG_PATTERN.matcher(boundedBody).replaceAll(" ")),
                    List.of(),
                    List.of());
        }

        String code = providerErrorCode(root);
        JsonNode error = root.path("error");
        JsonNode data = root.path("data");
        List<String> errors = providerErrorEntries(
                error.path("errors"), root.path("errors"), data.path("errors"));
        List<String> warnings = providerErrorEntries(
                error.path("warnings"), root.path("warnings"), data.path("warnings"));
        String message = providerErrorMessage(root);
        if (message == null || message.isBlank()) {
            if (!errors.isEmpty()) {
                message = errors.get(0);
            } else if (!warnings.isEmpty()) {
                message = warnings.get(0);
            } else {
                message = "Provider response did not include an error message";
            }
        }
        return new ProviderErrorDetails(
                sanitizeProviderCode(code),
                sanitizeProviderMessage(message),
                errors,
                warnings);
    }

    private String providerErrorCode(JsonNode root) {
        JsonNode error = root.path("error");
        String code = firstText(
                error.isObject() ? error.path("code") : error,
                root.path("code"),
                root.path("data").path("code"));
        if (code == null) {
            code = firstProviderErrorCode(error.path("errors"));
        }
        if (code == null) {
            code = firstProviderErrorCode(root.path("errors"));
        }
        if (code == null) {
            code = firstProviderErrorCode(root.path("data").path("errors"));
        }
        return code;
    }

    private String providerErrorMessage(JsonNode root) {
        JsonNode error = root.path("error");
        return firstText(
                error.isObject() ? error.path("message") : null,
                root.path("error_description"),
                root.path("message"),
                root.path("data").path("message"));
    }

    private String firstProviderErrorCode(JsonNode entries) {
        if (!entries.isArray()) {
            return null;
        }
        for (JsonNode entry : entries) {
            if (entry.isObject()) {
                String code = firstText(entry.path("code"));
                if (code != null) {
                    return code;
                }
            }
        }
        return null;
    }

    private List<String> providerErrorEntries(JsonNode... sources) {
        List<String> entries = new ArrayList<>();
        for (JsonNode source : sources) {
            if (!source.isArray()) {
                continue;
            }
            for (JsonNode entry : source) {
                if (entries.size() >= MAX_PROVIDER_ERROR_DETAIL_ENTRIES) {
                    entries.add("additional provider details omitted");
                    return List.copyOf(entries);
                }

                String code = entry.isObject() ? firstText(entry.path("code")) : null;
                String field = entry.isObject()
                        ? firstText(entry.path("path"), entry.path("field"))
                        : null;
                String message = entry.isObject()
                        ? firstText(entry.path("message"), entry.path("detail"), entry.path("description"))
                        : firstText(entry);
                List<String> parts = new ArrayList<>(3);
                if (code != null) {
                    parts.add("code=" + sanitizeProviderCode(code));
                }
                if (field != null) {
                    parts.add("field=" + sanitizeProviderPath(field));
                }
                if (message != null) {
                    parts.add("message=" + sanitizeProviderMessage(
                            message, MAX_PROVIDER_ERROR_DETAIL_LENGTH));
                }
                if (!parts.isEmpty()) {
                    entries.add(String.join(", ", parts));
                }
            }
        }
        return List.copyOf(entries);
    }

    String providerRequestId(HttpHeaders headers) {
        boolean found = false;
        for (Map.Entry<String, List<String>> header : headers.entrySet()) {
            if (!PROVIDER_CORRELATION_HEADER_PATTERN.matcher(header.getKey()).matches()
                    || header.getValue() == null
                    || header.getValue().isEmpty()) {
                continue;
            }
            found = true;
            String normalized = header.getValue().get(0) == null
                    ? "" : header.getValue().get(0).trim();
            if (normalized.length() <= MAX_PROVIDER_REQUEST_ID_LENGTH
                    && SAFE_PROVIDER_CORRELATION_VALUE_PATTERN.matcher(normalized).matches()) {
                return normalized;
            }
        }
        return found ? "redacted" : "unavailable";
    }

    String providerSupportIdentifier(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return "unavailable";
        }
        String boundedBody = responseBody.substring(
                0, Math.min(responseBody.length(), MAX_PROVIDER_ERROR_BODY_LENGTH));
        Matcher matcher = PROVIDER_SUPPORT_IDENTIFIER_PATTERN.matcher(boundedBody);
        if (!matcher.find()) {
            return "unavailable";
        }
        String identifier = matcher.group(1);
        if (identifier.length() > MAX_PROVIDER_REQUEST_ID_LENGTH
                || "bearer".equalsIgnoreCase(identifier)
                || JWT_PATTERN.matcher(identifier).find()) {
            return "redacted";
        }
        return identifier;
    }

    private String firstText(JsonNode... nodes) {
        for (JsonNode node : nodes) {
            if (node != null && node.isValueNode() && !node.isNull()) {
                String value = node.asText();
                if (!value.isBlank()) {
                    return value;
                }
            }
        }
        return null;
    }

    private String sanitizeProviderCode(String code) {
        if (code == null || code.isBlank()) {
            return "unavailable";
        }
        String normalized = code.trim();
        if (normalized.length() > 64
                || JWT_PATTERN.matcher(normalized).find()
                || normalized.matches("[A-Za-z0-9]{24,}")
                || !normalized.matches("[A-Za-z0-9_.-]+")) {
            return "redacted";
        }
        return normalized;
    }

    private String sanitizeProviderPath(String path) {
        String normalized = ACCOUNT_PATH_SEGMENT_PATTERN.matcher(path.trim())
                .replaceAll("$1[REDACTED]");
        if (normalized.isEmpty()) {
            return "unavailable";
        }
        if (normalized.length() > MAX_PROVIDER_REQUEST_ID_LENGTH
                || !normalized.matches("[A-Za-z0-9_.$/\\[\\]-]+")) {
            return "redacted";
        }
        return normalized;
    }

    private String sanitizeProviderMessage(String message) {
        return sanitizeProviderMessage(message, MAX_PROVIDER_ERROR_MESSAGE_LENGTH);
    }

    private String sanitizeProviderMessage(String message, int maxLength) {
        String sanitized = message
                .replaceAll("[\\p{Cntrl}&&[^\\t]]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        sanitized = ACCOUNT_PATH_SEGMENT_PATTERN.matcher(sanitized)
                .replaceAll("$1[REDACTED]");
        sanitized = SENSITIVE_ASSIGNMENT_PATTERN.matcher(sanitized)
                .replaceAll("$1$2[REDACTED]");
        sanitized = BEARER_TOKEN_PATTERN.matcher(sanitized)
                .replaceAll("Bearer [REDACTED]");
        sanitized = JWT_PATTERN.matcher(sanitized).replaceAll("[REDACTED]");
        sanitized = LONG_CREDENTIAL_PATTERN.matcher(sanitized).replaceAll("[REDACTED]");
        if (sanitized.length() > maxLength) {
            sanitized = sanitized.substring(0, maxLength) + "...";
        }
        return sanitized;
    }

    private String sanitizeProviderDebugMessage(String message) {
        return sanitizeProviderDebugMessage(message, MAX_PROVIDER_ERROR_MESSAGE_LENGTH);
    }

    private String sanitizeProviderDebugMessage(String message, int maxLength) {
        String supportIdentifier = providerSupportIdentifier(message);
        boolean preserveSupportIdentifier = !supportIdentifier.equals("unavailable")
                && !supportIdentifier.equals("redacted");
        String protectedMessage = preserveSupportIdentifier
                ? message.replace(supportIdentifier, PROTECTED_SUPPORT_IDENTIFIER_TOKEN)
                : message;
        String sanitized = sanitizeProviderMessage(protectedMessage, maxLength);
        return preserveSupportIdentifier
                ? sanitized.replace(PROTECTED_SUPPORT_IDENTIFIER_TOKEN, supportIdentifier)
                : sanitized;
    }

    record ProviderErrorDetails(String code, String message, List<String> errors, List<String> warnings) {}
}
