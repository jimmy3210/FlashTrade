package com.tradex.flashtrade.broker.tastytrade;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.time.Instant;
import java.time.LocalDate;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.HashMap;

import com.fasterxml.jackson.databind.JsonNode;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.dto.BrokerWatchlist;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.BrokerResponseDetails;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerResponseException;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.UsEquityMarketHoursService;

/**
 * Tastytrade BrokerClient 实现；MOCK 分支仅替代下游券商 API，不实现模拟交易撮合。
 */
@Component
public class TastytradeBrokerClient implements BrokerClient {

    private final TastytradeProperties props;
    private final TastytradeRestClient restClient;
    private final TastytradeMapper mapper;
    private final BrokerConfigService configService;
    private final BrokerAccountService accountService;
    private final FlashTradeMockClient mockClient;
    private final UsEquityMarketHoursService marketHours;

    @Autowired
    public TastytradeBrokerClient(TastytradeProperties props, TastytradeRestClient restClient, TastytradeMapper mapper,
                                  BrokerConfigService configService, BrokerAccountService accountService,
                                  FlashTradeMockClient mockClient,
                                  UsEquityMarketHoursService marketHours) {
        this.props = props;
        this.restClient = restClient;
        this.mapper = mapper;
        this.configService = configService;
        this.accountService = accountService;
        this.mockClient = mockClient;
        this.marketHours = marketHours;
    }

    @Override
    public String getBrokerName() { return "TASTYTRADE"; }

    @Override
    public BrokerPortfolio getPortfolio(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.getPortfolio(getBrokerName(), accountId);
        }
        var resp = restClient.getPositions(accountId, mode);
        return mapper.toPortfolio(resp, accountId);
    }

    @Override
    public com.tradex.flashtrade.broker.dto.BrokerAccountSummary getAccountSummary(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return new com.tradex.flashtrade.broker.dto.BrokerAccountSummary(
                    accountId, "TASTYTRADE",
                    BigDecimal.valueOf(100000), BigDecimal.valueOf(200000), BigDecimal.valueOf(100000));
        }
        var balances = restClient.getBalances(accountId, mode);
        if (balances == null) {
            return new com.tradex.flashtrade.broker.dto.BrokerAccountSummary(
                    accountId, "TASTYTRADE", null, null, null);
        }
        return new com.tradex.flashtrade.broker.dto.BrokerAccountSummary(
                accountId, "TASTYTRADE",
                balances.getCashBalance(), balances.getEquityBuyingPower(), balances.getNetLiquidatingValue());
    }

    @Override
    public com.tradex.flashtrade.broker.dto.BrokerTradingStatus getTradingStatus(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return new com.tradex.flashtrade.broker.dto.BrokerTradingStatus(
                    accountId, getBrokerName(), false, false, false, false);
        }
        var status = restClient.getTradingStatus(accountId, mode);
        if (status == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE, "Tastytrade trading-status 响应为空");
        }
        return new com.tradex.flashtrade.broker.dto.BrokerTradingStatus(
                accountId, getBrokerName(), status.isClosed(), status.isFrozen(),
                status.isClosingOnly() || status.isCryptocurrencyClosingOnly()
                        || status.isFuturesClosingOnly() || status.isRiskReducingOnly(),
                status.isCryptocurrencyEnabled());
    }

    public List<BrokerBalanceSnapshot> getBalanceSnapshots(
            String accountId, LocalDate snapshotDate, BalanceSnapshotTimeOfDay timeOfDay) {
        if (snapshotDate == null || timeOfDay == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "余额快照日期和时点不能为空");
        }
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade 历史余额快照仅在真实授权连接中可用");
        }
        return mapper.toBalanceSnapshots(
                accountId, restClient.getBalanceSnapshots(accountId, snapshotDate, timeOfDay, mode));
    }

    @Override
    public List<BrokerOrder> getOrders(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.getOrders(getBrokerName(), accountId);
        }
        var resp = restClient.getOrders(accountId, mode);
        return mapper.toOrders(resp);
    }

    @Override
    public List<BrokerOrder> getOrdersSince(String accountId, LocalDate startDate) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.getOrders(getBrokerName(), accountId);
        }
        return mapper.toOrders(restClient.getOrdersSince(accountId, startDate, mode));
    }

    @Override
    public java.util.List<com.tradex.flashtrade.broker.dto.BrokerTrade> getTrades(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) return mockClient.getTrades(getBrokerName(), accountId);
        return mapper.toTrades(accountId, restClient.getTransactions(accountId, null, mode));
    }

    @Override
    public boolean supportsIncrementalTradeSync() {
        return true;
    }

    @Override
    public java.util.List<com.tradex.flashtrade.broker.dto.BrokerTrade> getTradesSince(
            String accountId, LocalDate startDate) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            var trades = mockClient.getTrades(getBrokerName(), accountId);
            if (startDate == null) return trades;
            return trades.stream()
                    .filter(trade -> trade.getTradedAt() != null
                            && !trade.getTradedAt().toLocalDate().isBefore(startDate))
                    .toList();
        }
        return mapper.toTrades(accountId, restClient.getTransactions(accountId, startDate, mode));
    }

    @Override
    public java.util.List<com.tradex.flashtrade.broker.dto.BrokerWatchlistItem> getWatchlist(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) return mockClient.getWatchlist(getBrokerName());
        return getWatchlists(accountId).stream()
                .flatMap(watchlist -> watchlist.symbols().stream()
                        .map(symbol -> new com.tradex.flashtrade.broker.dto.BrokerWatchlistItem(
                                getBrokerName(), watchlist.name(), symbol)))
                .toList();
    }

    @Override
    public List<BrokerWatchlist> getWatchlists(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            Map<String, List<String>> mockWatchlists = new java.util.LinkedHashMap<>();
            for (var item : mockClient.getWatchlist(getBrokerName())) {
                mockWatchlists.computeIfAbsent(item.getWatchlistName(), ignored -> new java.util.ArrayList<>())
                        .add(item.getSymbol());
            }
            return mockWatchlists.entrySet().stream()
                    .map(entry -> new BrokerWatchlist(entry.getKey(), entry.getValue()))
                    .toList();
        }
        var response = restClient.getWatchlist(accountId, mode);
        if (response == null || response.getData() == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade watchlist response is unavailable");
        }
        return response.getData().stream()
                .map(item -> new BrokerWatchlist(item.getName(), item.getSymbols()))
                .toList();
    }

    @Override
    public boolean supportsWatchlistSync(String accountId) {
        return modeForAccount(accountId) != BrokerMode.MOCK;
    }

    @Override
    public BrokerWatchlist upsertWatchlist(String accountId, String name, List<String> symbols) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade watchlist synchronization is unavailable in MOCK mode");
        }
        var watchlists = restClient.getWatchlist(accountId, mode).getData();
        var existing = watchlists.stream()
                .filter(item -> item.getName().equalsIgnoreCase(name))
                .findFirst();
        if (existing.isPresent()) {
            restClient.replaceWatchlist(accountId, name, symbols, existing.get(), mode);
        } else {
            restClient.createWatchlist(accountId, name, symbols, mode);
        }
        var saved = restClient.getWatchlist(accountId, mode).getData().stream()
                .filter(item -> item.getName().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Tastytrade watchlist update was not confirmed"));
        List<String> expectedSymbols = symbols.stream()
                .map(symbol -> symbol.trim().toUpperCase(java.util.Locale.ROOT))
                .toList();
        if (!saved.getSymbols().equals(expectedSymbols)) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade watchlist update was not confirmed");
        }
        return new BrokerWatchlist(saved.getName(), saved.getSymbols());
    }

    @Override
    public boolean supportsWatchlist(String accountId) {
        modeForAccount(accountId);
        return true;
    }

    @Override
    public PlaceOrderResult placeOrder(String accountId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.placeOrder(getBrokerName(), accountId, request);
        }
        if (isOrderDryRunEnabled(mode)) {
            BrokerOrderPreview preview;
            try {
                preview = restClient.previewOrder(accountId, request, mode);
            } catch (BrokerApiException exception) {
                String message;
                if (exception.getStatusCode() >= 500) {
                    message = "券商预检服务异常，订单未提交，请稍后重试";
                } else if (exception.getStatusCode() == 422
                        && exception.getMessage() != null
                        && !exception.getMessage().isBlank()) {
                    message = exception.getMessage();
                } else {
                    message = "券商拒绝订单，订单未提交；请检查订单参数和账户交易权限";
                }
                return orderNotSentResult(message, exception.getResponseDetails());
            } catch (BusinessException exception) {
                String message = exception.getErrorCode() == ErrorCode.BROKER_UNAVAILABLE
                        ? "券商预检服务暂时不可用，订单未提交，请稍后重试"
                        : exception.getMessage() + "；订单未提交";
                BrokerResponseDetails responseDetails = exception instanceof BrokerResponseException responseException
                        ? responseException.getResponseDetails()
                        : null;
                return orderNotSentResult(message, responseDetails);
            } catch (WebClientRequestException exception) {
                return orderNotSentResult("券商预检连接失败，订单未提交，请稍后重试");
            }
            if (!preview.isValid()) {
                return PlaceOrderResult.builder()
                        .success(false)
                        .orderNotSubmitted(true)
                        .message(preview.getMessage())
                        .build();
            }
        }
        com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder resp;
        try {
            resp = restClient.placeOrder(accountId, request, mode);
        } catch (WebClientRequestException exception) {
            if (isConnectionEstablishmentFailure(exception)) {
                return orderNotSentResult("未能连接到券商，订单未发送，请稍后重试");
            }
            throw exception;
        }
        return mapper.toPlaceOrderResult(resp);
    }

    @Override
    public String resolveAutomaticTimeInForce(String accountId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return "DAY";
        }

        OrderValidityWindow window = marketHours.resolveCurrentWindowForOrder();
        return switch (window) {
            case PRE_MARKET, POST_MARKET -> "EXT";
            case OVERNIGHT -> "EXT OVERNIGHT";
            case REGULAR -> "DAY";
            case DAY, UNAVAILABLE -> "DAY";
        };
    }

    @Override
    public OrderValidityWindow getOrderValidityWindow(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return marketHours.resolveCurrentWindowForOrder();
        }

        return getCurrentWindow(accountId, mode);
    }

    private OrderValidityWindow getCurrentWindow(String accountId, BrokerMode mode) {
        return marketHours.resolve(restClient.getCurrentEquitiesSession(accountId, mode));
    }

    private BusinessException orderNotSentException(String message) {
        return new BusinessException(ErrorCode.ORDER_NOT_SENT, message);
    }

    private PlaceOrderResult orderNotSentResult(String message) {
        return orderNotSentResult(message, null);
    }

    private PlaceOrderResult orderNotSentResult(
            String message, BrokerResponseDetails responseDetails) {
        return PlaceOrderResult.builder()
                .success(false)
                .orderStatus(com.tradex.flashtrade.entity.OrderStatus.REJECTED)
                .orderNotSubmitted(true)
                .responseDetails(responseDetails)
                .message(message)
                .build();
    }

    private boolean isConnectionEstablishmentFailure(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException
                    || cause instanceof NoRouteToHostException
                    || cause instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean supportsOrderAction(OrderSide side, PositionEffect positionEffect) {
        return side != null && positionEffect != null;
    }

    @Override
    public com.tradex.flashtrade.broker.dto.BrokerOrderPreview previewOrder(String accountId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.previewOrder(getBrokerName(), accountId, request);
        }
        return restClient.previewOrder(accountId, request, mode);
    }

    @Override
    public PlaceOrderResult replaceOrder(String accountId, String externalOrderId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.replaceOrder(getBrokerName(), accountId, externalOrderId, request);
        }
        var resp = restClient.replaceOrder(accountId, externalOrderId, request, mode);
        return mapper.toPlaceOrderResult(resp);
    }

    @Override
    public PlaceOrderResult placeComplexOrder(String accountId,
                                               com.tradex.flashtrade.broker.dto.ComplexOrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.placeComplexOrder(getBrokerName(), accountId, request);
        }
        if (isOrderDryRunEnabled(mode)) {
            var preview = restClient.previewComplexOrder(accountId, request, mode);
            if (!preview.isValid()) {
                return PlaceOrderResult.builder()
                        .success(false)
                        .message(preview.getMessage())
                        .build();
            }
        }
        var resp = restClient.placeComplexOrder(accountId, request, mode);
        return mapper.toPlaceOrderResult(resp);
    }

    private boolean isOrderDryRunEnabled(BrokerMode mode) {
        return mode == BrokerMode.SANDBOX || props.isOrderDryRunEnabled();
    }

    @Override
    public void cancelComplexOrder(String accountId, String externalComplexOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            mockClient.cancelComplexOrder(getBrokerName(), accountId, externalComplexOrderId);
            return;
        }
        if (!restClient.cancelComplexOrder(accountId, externalComplexOrderId, mode)) {
            throw new RuntimeException("Tastytrade cancelComplexOrder failed");
        }
    }

    @Override
    public void cancelOrder(String accountId, String externalOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            mockClient.cancelOrder(getBrokerName(), accountId, externalOrderId);
            return;
        }
        boolean ok = restClient.cancelOrder(accountId, externalOrderId, mode);
        if (!ok) throw new RuntimeException("Tastytrade cancelOrder failed for " + externalOrderId);
    }

    @Override
    public BrokerOrder getOrderStatus(String accountId, String externalOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.getOrderStatus(getBrokerName(), accountId, externalOrderId);
        }
        var response = restClient.getOrder(accountId, externalOrderId, mode);
        if (response == null) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Tastytrade 订单不存在");
        }
        return mapper.toOrder(response);
    }

    @Override
    public java.util.Map<String, com.tradex.flashtrade.broker.dto.MarketData> getBatchMarketData(
            String accountId, java.util.List<String> symbols) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            Map<String, com.tradex.flashtrade.broker.dto.MarketData> result = new HashMap<>();
            for (String symbol : symbols) {
                String normalized = symbol.toUpperCase();
                double base = 100.0 + (Math.abs(normalized.hashCode()) % 400);
                double delta = (Math.random() - 0.5) * base * 0.01;
                BigDecimal price = BigDecimal.valueOf(base + delta).setScale(2, RoundingMode.HALF_UP);
                result.put(normalized, com.tradex.flashtrade.broker.dto.MarketData.builder()
                        .symbol(normalized)
                        .lastPrice(price)
                        .bidPrice(price.subtract(BigDecimal.valueOf(0.01)))
                        .askPrice(price.add(BigDecimal.valueOf(0.01)))
                        .source("MOCK")
                        .environment(mode.name())
                        .build());
            }
            return result;
        }
        return restClient.getBatchMarketData(accountId, symbols, mode);
    }

    private BrokerMode modeForAccount(String accountId) {
        BrokerMode mode = accountService == null
                ? BrokerMode.MOCK
                : accountService.getTastytradeModeForAccount(accountId);
        configService.requireAccountMode(getBrokerName(), mode);
        return mode;
    }
}

