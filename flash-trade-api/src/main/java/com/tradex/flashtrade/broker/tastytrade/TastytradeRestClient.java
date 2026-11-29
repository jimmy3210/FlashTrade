package com.tradex.flashtrade.broker.tastytrade;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrdersResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradePositionsResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeWatchlistResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeBalances;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeTradingStatus;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeQuoteToken;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeTransaction;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeCustomerAccountItem;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeBalanceSnapshot;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.ComplexOrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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

    private final TastytradeTokenService tokenService;
    private final TastytradeProperties props;
    private final BrokerConfigService brokerConfigService;
    private final TastytradeRequestRateLimiter requestRateLimiter;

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
        WebClient.Builder builder = WebClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, "application/json")
                .defaultHeader("Accept-Version", apiVersion)
                .defaultHeader(HttpHeaders.USER_AGENT, "FlashTrade/1.0");
        if (requestRateLimiter != null) {
            builder.filter(requestRateLimiter.exchangeFilter());
        }
        return builder.build();
    }

    private BrokerMode defaultMode() {
        BrokerMode mode = brokerConfigService.getEffectiveMode("TASTYTRADE");
        return mode == null ? BrokerMode.PRODUCTION : mode;
    }

    public TastytradePositionsResponse getPositions(String accountNumber) {
        return getPositions(accountNumber, defaultMode());
    }

    public TastytradePositionsResponse getPositions(String accountNumber, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/positions";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(uriBuilder -> uriBuilder.path(path).queryParam("include-marks", true).build())
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parsePositions(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(uriBuilder -> uriBuilder.path(path).queryParam("include-marks", true).build())
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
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

    public List<TastytradeCustomerAccountItem> getCustomerAccounts() {
        return getCustomerAccounts(defaultMode());
    }

    public List<TastytradeCustomerAccountItem> getCustomerAccounts(BrokerMode mode) {
        String path = "/customers/me/accounts";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseCustomerAccounts(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(ex);
            }
            tokenService.clearToken(mode);
            try {
                JsonNode response = buildWebClient(mode).get()
                        .uri(path)
                        .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
                        .retrieve()
                        .bodyToMono(JsonNode.class)
                        .block();
                return parseCustomerAccounts(response);
            } catch (WebClientResponseException retry) {
                throw toBrokerException(retry);
            }
        }
    }

    public TastytradeOrdersResponse getOrders(String accountNumber) {
        return getOrders(accountNumber, defaultMode());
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
            JsonNode response = requestOrdersPage(path, startDate, pageOffset, mode);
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
            String path, LocalDate startDate, int pageOffset, BrokerMode mode) {
        try {
            return requestOrdersPage(path, startDate, pageOffset, tokenService.getSessionToken(mode), mode);
        } catch (WebClientResponseException exception) {
            if (exception.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(exception);
            }
            tokenService.clearToken(mode);
            try {
                return requestOrdersPage(path, startDate, pageOffset, tokenService.refreshToken(mode), mode);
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
                accountNumber, startDate, defaultMode());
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
                    path, startDate, pageOffset, tokenService.getSessionToken(mode), mode);
        } catch (WebClientResponseException exception) {
            if (exception.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(exception);
            }
            tokenService.clearToken(mode);
            try {
                return requestTransactionsPage(
                        path, startDate, pageOffset, tokenService.refreshToken(mode), mode);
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
        return placeOrder(accountNumber, req, defaultMode());
    }

    public TastytradeOrder placeOrder(
            String accountNumber,
            com.tradex.flashtrade.broker.dto.OrderRequest req,
            BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/orders";
        var payload = buildPlaceOrderPayload(req);

        try {
            JsonNode response = buildWebClient(mode).post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseOrderEnvelope(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).post()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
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

    public boolean cancelOrder(String accountNumber, String externalOrderId) {
        return cancelOrder(
                accountNumber, externalOrderId, defaultMode());
    }

    public boolean cancelOrder(
            String accountNumber, String externalOrderId, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/orders/" + externalOrderId;
        try {
            buildWebClient(mode).delete()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .toBodilessEntity()
                    .block();
            return true;
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    buildWebClient(mode).delete()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
                            .retrieve()
                            .toBodilessEntity()
                            .block();
                    return true;
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeWatchlistResponse getWatchlist(String accountNumber) {
        return getWatchlist(
                accountNumber, defaultMode());
    }

    public TastytradeWatchlistResponse getWatchlist(String accountNumber, BrokerMode mode) {
        String path = "/watchlists";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseWatchlist(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseWatchlist(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeBalances getBalances(String accountNumber) {
        return getBalances(
                accountNumber, defaultMode());
    }

    public TastytradeBalances getBalances(String accountNumber, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/balances";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseBalances(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseBalances(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeTradingStatus getTradingStatus(String accountNumber) {
        return getTradingStatus(
                accountNumber, defaultMode());
    }

    public TastytradeTradingStatus getTradingStatus(String accountNumber, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/trading-status";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseTradingStatus(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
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

    public List<TastytradeBalanceSnapshot> getBalanceSnapshots(
            String accountNumber, LocalDate snapshotDate, BalanceSnapshotTimeOfDay timeOfDay) {
        return getBalanceSnapshots(accountNumber, snapshotDate, timeOfDay,
                defaultMode());
    }

    public List<TastytradeBalanceSnapshot> getBalanceSnapshots(
            String accountNumber,
            LocalDate snapshotDate,
            BalanceSnapshotTimeOfDay timeOfDay,
            BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/balance-snapshots";
        try {
            JsonNode response = requestBalanceSnapshots(path, snapshotDate, timeOfDay,
                    tokenService.getSessionToken(mode), mode);
            return parseBalanceSnapshots(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                throw toBrokerException(ex);
            }
            tokenService.clearToken(mode);
            try {
                JsonNode response = requestBalanceSnapshots(path, snapshotDate, timeOfDay,
                        tokenService.refreshToken(mode), mode);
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

    public TastytradeQuoteToken getQuoteToken() {
        return getQuoteToken(defaultMode());
    }

    public TastytradeQuoteToken getQuoteToken(BrokerMode mode) {
        String path = "/api-quote-tokens";
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseQuoteToken(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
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
                accountNumber, req, defaultMode());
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
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseOrderPreview(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).post()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
                            .bodyValue(payload)
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseOrderPreview(response);
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeOrder replaceOrder(String accountNumber, String externalOrderId,
                                        com.tradex.flashtrade.broker.dto.OrderRequest req) {
        return replaceOrder(accountNumber, externalOrderId, req,
                defaultMode());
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
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseOrderEnvelope(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).put()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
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
                defaultMode());
    }

    public TastytradeOrder placeComplexOrder(
            String accountNumber, ComplexOrderRequest request, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/complex-orders";
        Map<String, Object> payload = buildComplexOrderPayload(request);
        try {
            JsonNode response = buildWebClient(mode).post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseOrderEnvelope(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).post()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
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

    public BrokerOrderPreview previewComplexOrder(String accountNumber, ComplexOrderRequest request) {
        return previewComplexOrder(accountNumber, request,
                defaultMode());
    }

    public BrokerOrderPreview previewComplexOrder(
            String accountNumber, ComplexOrderRequest request, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/complex-orders/dry-run";
        Map<String, Object> payload = buildComplexOrderPayload(request);
        try {
            JsonNode response = buildWebClient(mode).post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseOrderPreview(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).post()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
                            .bodyValue(payload)
                            .retrieve()
                            .bodyToMono(JsonNode.class)
                            .block();
                    return parseOrderPreview(response);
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
                defaultMode());
    }

    public boolean cancelComplexOrder(
            String accountNumber, String externalComplexOrderId, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/complex-orders/" + externalComplexOrderId;
        try {
            buildWebClient(mode).delete()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .toBodilessEntity()
                    .block();
            return true;
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    buildWebClient(mode).delete()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
                            .retrieve()
                            .toBodilessEntity()
                            .block();
                    return true;
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
        }
    }

    public TastytradeOrder getOrder(String accountNumber, String externalOrderId) {
        return getOrder(accountNumber, externalOrderId,
                defaultMode());
    }

    public TastytradeOrder getOrder(
            String accountNumber, String externalOrderId, BrokerMode mode) {
        String path = "/accounts/" + accountNumber + "/orders/" + externalOrderId;
        try {
            JsonNode response = buildWebClient(mode).get()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, tokenService.getSessionToken(mode))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            return parseOrderEnvelope(response);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    JsonNode response = buildWebClient(mode).get()
                            .uri(path)
                            .header(HttpHeaders.AUTHORIZATION, tokenService.refreshToken(mode))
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

    public Map<String, MarketData> getBatchMarketData(List<String> symbols) {
        return getBatchMarketData(symbols, defaultMode());
    }

    public Map<String, MarketData> getBatchMarketData(List<String> symbols, BrokerMode mode) {
        if (symbols == null || symbols.isEmpty()) {
            return Map.of();
        }
        List<String> uniqueSymbols = new ArrayList<>(new LinkedHashSet<>(symbols));
        Map<String, MarketData> marketData = new LinkedHashMap<>();
        for (int start = 0; start < uniqueSymbols.size(); start += MAX_MARKET_DATA_SYMBOLS_PER_REQUEST) {
            int end = Math.min(start + MAX_MARKET_DATA_SYMBOLS_PER_REQUEST, uniqueSymbols.size());
            marketData.putAll(requestMarketData(uniqueSymbols.subList(start, end), mode));
        }
        return marketData;
    }

    private Map<String, MarketData> requestMarketData(List<String> symbols, BrokerMode mode) {
        String equitySymbols = String.join(",", symbols);
        try {
            return parseMarketData(
                    requestMarketData(equitySymbols, tokenService.getSessionToken(mode), mode));
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                tokenService.clearToken(mode);
                try {
                    return parseMarketData(
                            requestMarketData(equitySymbols, tokenService.refreshToken(mode), mode));
                } catch (WebClientResponseException retry) {
                    throw toBrokerException(retry);
                }
            }
            throw toBrokerException(ex);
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

    private Map<String, MarketData> parseMarketData(JsonNode response) {
        Map<String, MarketData> result = new LinkedHashMap<>();
        if (response == null) return result;
        JsonNode items = response.path("data").path("items");
        if (!items.isArray()) return result;
        for (JsonNode item : items) {
            String symbol = text(item, "symbol");
            if (symbol == null || symbol.isBlank()) continue;
            MarketData quote = MarketData.builder()
                    .symbol(symbol.toUpperCase())
                    .lastPrice(decimal(item, "last", "mark", "mid"))
                    .bidPrice(decimal(item, "bid"))
                    .askPrice(decimal(item, "ask"))
                    .timestamp(System.currentTimeMillis())
                    .build();
            result.put(symbol.toUpperCase(), quote);
        }
        return result;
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
                || !requestedLeg.getAction().equalsIgnoreCase(originalLeg.getAction())
                || BigDecimal.valueOf(requestedLeg.getQuantity()).compareTo(originalLeg.getQuantity()) != 0) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "改单只能调整价格、订单类型或时效，不能更改原订单合约、方向或数量");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("order-type", request.getOrderType().name().equals("LIMIT") ? "Limit" : "Market");
        payload.put("time-in-force", normalizeTimeInForce(request.getTimeInForce()));
        if (request.getLimitPrice() != null) payload.put("price", request.getLimitPrice());
        if (original.getPriceEffect() != null) payload.put("price-effect", original.getPriceEffect());
        payload.put("legs", original.getLegs().stream().map(leg -> {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("instrument-type", leg.getInstrumentType());
            body.put("symbol", leg.getSymbol());
            body.put("action", leg.getAction());
            body.put("quantity", leg.getQuantity());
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
        if (response == null) {
            return new BrokerOrderPreview(false, "UNKNOWN", null, null, List.of(), "empty response");
        }
        JsonNode data = response.path("data");
        JsonNode order = data.path("complex-order");
        if (order.isMissingNode() || order.isNull()) order = data.path("order");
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
        JsonNode buyingPower = data.path("buying-power-effect");
        BigDecimal impact = decimal(buyingPower, "impact");
        String effect = text(buyingPower, "effect");
        boolean valid = warnings.isEmpty() && status != null && !"Rejected".equalsIgnoreCase(status);
        return new BrokerOrderPreview(valid, status, impact, effect, warnings,
                valid ? "Preview accepted" : "Preview rejected");
    }

    private String normalizeTimeInForce(String timeInForce) {
        if (timeInForce == null) return "Day";
        return switch (timeInForce.trim().toUpperCase()) {
            case "GTC" -> "GTC";
            case "IOC" -> "IOC";
            case "FOK" -> "FOK";
            default -> "Day";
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
        if (response == null) throw invalidBrokerResponse("order");
        JsonNode data = response.path("data");
        JsonNode order = data.path("complex-order");
        if (order.isMissingNode() || order.isNull()) order = data.path("order");
        if (order.isMissingNode() || order.isNull()) {
            order = data.isObject() ? data : response;
        }
        try {
            TastytradeOrder parsed = new ObjectMapper().treeToValue(order, TastytradeOrder.class);
            if (parsed.getId() == null || parsed.getId().isBlank()) {
                throw invalidBrokerResponse("order");
            }
            return parsed;
        } catch (Exception ignored) {
            throw invalidBrokerResponse("order");
        }
    }

    private TastytradeWatchlistResponse parseWatchlist(JsonNode response) {
        TastytradeWatchlistResponse result = new TastytradeWatchlistResponse();
        if (response == null) throw invalidBrokerResponse("watchlist");
        JsonNode data = response.path("data");
        JsonNode items = data.isArray() ? data : data.path("items");
        if (items.isMissingNode() || items.isNull()) items = data;
        if (!items.isArray()) throw invalidBrokerResponse("watchlist");
        try {
            result.setData(new ObjectMapper().convertValue(items,
                    new com.fasterxml.jackson.core.type.TypeReference<java.util.List<com.tradex.flashtrade.broker.tastytrade.dto.TastytradeWatchlist>>() {}));
        } catch (IllegalArgumentException ignored) {
            throw invalidBrokerResponse("watchlist");
        }
        return result;
    }

    private TastytradeBalances parseBalances(JsonNode response) {
        if (response == null) throw invalidBrokerResponse("balances");
        JsonNode data = response.path("data");
        try {
            TastytradeBalances balances = new ObjectMapper().treeToValue(data, TastytradeBalances.class);
            if (balances.getCashBalance() == null
                    && balances.getNetLiquidatingValue() == null
                    && balances.getEquityBuyingPower() == null) {
                throw invalidBrokerResponse("balances");
            }
            return balances;
        } catch (Exception ignored) {
            throw invalidBrokerResponse("balances");
        }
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
        } catch (Exception ignored) {
            throw invalidBrokerResponse("trading-status");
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
        } catch (Exception ignored) {
            throw invalidBrokerResponse("quote-token");
        }
    }

    private BrokerApiException invalidBrokerResponse(String resource) {
        return new BrokerApiException(BROKER, 502,
                "Tastytrade returned an invalid " + resource + " response");
    }

    private record TransactionPage(List<TastytradeTransaction> transactions, int totalPages) {}

    private RuntimeException toBrokerException(WebClientResponseException ex) {
        int status = ex.getRawStatusCode();
        if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            log.warn("Tastytrade API rate limit response status={}", status);
            return new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                    "Tastytrade 请求频率过高，已停止自动重试");
        }
        if (status >= 500) {
            log.error("Tastytrade API error status={}", status);
            return new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade 服务暂时不可用");
        }
        log.warn("Tastytrade API rejected request status={}", status);
        return new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                "Tastytrade API 拒绝请求，HTTP status=" + status);
    }
}
