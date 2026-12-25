package com.tradex.flashtrade.broker.tradier;

import com.fasterxml.jackson.databind.JsonNode;
import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.broker.dto.BrokerTradingStatus;
import com.tradex.flashtrade.broker.dto.BrokerWatchlistItem;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.UsEquityMarketHoursService;
import com.tradex.flashtrade.broker.tradier.config.TradierProperties;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class TradierBrokerClient implements BrokerClient {
    public static final String BROKER_NAME = "TRADIER";

    private final TradierRestClient restClient;
    private final BrokerConfigService brokerConfigService;
    private final BrokerAccountService brokerAccountService;
    private final FlashTradeMockClient mockClient;
    private final TradierProperties tradierProperties;
    private final UsEquityMarketHoursService marketHours;

    public TradierBrokerClient(
            TradierRestClient restClient,
            BrokerConfigService brokerConfigService,
            BrokerAccountService brokerAccountService,
            FlashTradeMockClient mockClient,
            TradierProperties tradierProperties,
            UsEquityMarketHoursService marketHours) {
        this.restClient = restClient;
        this.brokerConfigService = brokerConfigService;
        this.brokerAccountService = brokerAccountService;
        this.mockClient = mockClient;
        this.tradierProperties = tradierProperties;
        this.marketHours = marketHours;
    }

    @Override
    public String getBrokerName() {
        return BROKER_NAME;
    }

    @Override
    public BrokerPortfolio getPortfolio(String accountId) {
        if (modeForAccount(accountId) == BrokerMode.MOCK) {
            return mockClient.getPortfolio(BROKER_NAME, accountId);
        }
        JsonNode response = restClient.getPositions(accountId);
        JsonNode positionsNode = unwrap(response, "positions", "position");
        List<BrokerPosition> positions = new ArrayList<>();
        if (positionsNode != null && positionsNode.isArray()) {
            for (JsonNode item : positionsNode) positions.add(toPosition(item));
        } else if (positionsNode != null && positionsNode.isObject()) {
            positions.add(toPosition(positionsNode));
        }

        BigDecimal totalMarketValue = positions.stream()
                .map(BrokerPosition::getMarketValue)
                .filter(value -> value != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalPnl = positions.stream()
                .map(BrokerPosition::getUnrealizedPnl)
                .filter(value -> value != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return BrokerPortfolio.builder()
                .accountId(accountId)
                .brokerName(BROKER_NAME)
                .totalMarketValue(totalMarketValue)
                .totalUnrealizedPnl(totalPnl)
                .positions(positions)
                .build();
    }

    @Override
    public BrokerAccountSummary getAccountSummary(String accountId) {
        if (modeForAccount(accountId) == BrokerMode.MOCK) {
            return new BrokerAccountSummary(
                    accountId, BROKER_NAME,
                    BigDecimal.valueOf(100000),
                    BigDecimal.valueOf(200000),
                    BigDecimal.valueOf(100000));
        }
        JsonNode response = restClient.getBalances(accountId);
        JsonNode balances = unwrap(response, "balances");
        if (balances == null) {
            return new BrokerAccountSummary(accountId, BROKER_NAME, null, null, null);
        }
        JsonNode margin = balances.get("margin");
        BigDecimal buyingPower = margin == null
                ? decimal(unwrap(balances, "cash"), "cash_available")
                : decimal(margin, "stock_buying_power");
        return new BrokerAccountSummary(
                accountId,
                BROKER_NAME,
                decimal(balances, "total_cash"),
                buyingPower,
                decimal(balances, "total_equity"));
    }

    @Override
    public BrokerTradingStatus getTradingStatus(String accountId) {
        return new BrokerTradingStatus(accountId, BROKER_NAME, false, false, false, true);
    }

    @Override
    public OrderValidityWindow getOrderValidityWindow(String accountId) {
        if (modeForAccount(accountId) == BrokerMode.MOCK) {
            return marketHours.resolveCurrentWindowForOrder();
        }
        JsonNode clock = unwrap(restClient.getMarketClock(accountId), "clock");
        String state = text(clock, "state");
        if (state == null) {
            throw invalidMarketClockResponse();
        }
        return switch (state.toLowerCase(Locale.ROOT)) {
            case "premarket" -> OrderValidityWindow.PRE_MARKET;
            case "open" -> OrderValidityWindow.REGULAR;
            case "postmarket" -> OrderValidityWindow.POST_MARKET;
            case "closed" -> OrderValidityWindow.UNAVAILABLE;
            default -> throw invalidMarketClockResponse();
        };
    }

    private static BrokerApiException invalidMarketClockResponse() {
        return new BrokerApiException(
                BROKER_NAME, 502, "Tradier 市场时钟响应无效");
    }

    @Override
    public boolean supportsWatchlist(String accountId) {
        return modeForAccount(accountId) == BrokerMode.MOCK;
    }

    @Override
    public List<BrokerWatchlistItem> getWatchlist(String accountId) {
        if (modeForAccount(accountId) == BrokerMode.MOCK) {
            return mockClient.getWatchlist(BROKER_NAME);
        }
        throw new UnsupportedOperationException("Tradier watchlist is not implemented");
    }

    @Override
    public List<BrokerOrder> getOrders(String accountId) {
        if (modeForAccount(accountId) == BrokerMode.MOCK) {
            return mockClient.getOrders(BROKER_NAME, accountId);
        }
        JsonNode response = restClient.getOrders(accountId);
        JsonNode orders = unwrap(response, "orders", "order");
        List<BrokerOrder> result = new ArrayList<>();
        if (orders == null || orders.isNull()) return result;
        if (orders.isObject()) result.add(toOrder(orders));
        if (orders.isArray()) {
            for (JsonNode item : orders) result.add(toOrder(item));
        }
        return result;
    }

    @Override
    public BrokerOrder getOrderStatus(String accountId, String externalOrderId) {
        if (modeForAccount(accountId) == BrokerMode.MOCK) {
            return mockClient.getOrderStatus(BROKER_NAME, accountId, externalOrderId);
        }
        JsonNode response = restClient.getOrder(accountId, externalOrderId);
        JsonNode order = unwrap(response, "order");
        return order == null ? null : toOrder(order);
    }

    @Override
    public List<BrokerTrade> getTrades(String accountId) {
        if (modeForAccount(accountId) == BrokerMode.MOCK) {
            return mockClient.getTrades(BROKER_NAME, accountId);
        }
        JsonNode response = restClient.getHistory(accountId);
        JsonNode entries = unwrap(response, "history", "day");
        List<BrokerTrade> trades = new ArrayList<>();
        if (entries == null || entries.isNull()) return trades;
        if (entries.isObject()) {
            JsonNode trade = entries.get("trade");
            if (trade != null) {
                BrokerTrade item = toTrade(trade, entries.get("date"));
                if (item != null) trades.add(item);
            }
            return trades;
        }
        if (entries.isArray()) {
            for (JsonNode entry : entries) {
                JsonNode trade = entry.get("trade");
                if (trade != null) {
                    BrokerTrade item = toTrade(trade, entry.get("date"));
                    if (item != null) trades.add(item);
                }
            }
        }
        return trades;
    }

    @Override
    public Map<String, MarketData> getBatchMarketData(String accountId, List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) return Map.of();
        if (modeForAccount(accountId) == BrokerMode.MOCK) {
            Map<String, MarketData> result = new LinkedHashMap<>();
            for (String symbol : symbols) {
                double base = 100.0 + (Math.abs(symbol.hashCode()) % 400);
                BigDecimal price = BigDecimal.valueOf(base).setScale(2, java.math.RoundingMode.HALF_UP);
                result.put(symbol.toUpperCase(), MarketData.builder()
                        .symbol(symbol.toUpperCase())
                        .lastPrice(price)
                        .previousClose(price)
                        .bidPrice(price.subtract(BigDecimal.valueOf(0.01)))
                        .askPrice(price.add(BigDecimal.valueOf(0.01)))
                        .timestamp(System.currentTimeMillis())
                        .source("TRADIER_MOCK")
                        .environment("MOCK")
                        .build());
            }
            return result;
        }
        JsonNode response = restClient.getQuotes(accountId, String.join(",", symbols));
        JsonNode quoteNode = unwrap(response, "quotes", "quote");
        Map<String, MarketData> result = new LinkedHashMap<>();
        if (quoteNode == null || quoteNode.isNull()) return result;
        if (quoteNode.isObject()) addQuote(result, quoteNode);
        if (quoteNode.isArray()) {
            for (JsonNode quote : quoteNode) addQuote(result, quote);
        }
        return result;
    }

    @Override
    public boolean supportsOrderAction(OrderSide side, PositionEffect positionEffect) {
        return side != null && positionEffect != null;
    }

    @Override
    public PlaceOrderResult placeOrder(String accountId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        requireTradingEnabled(mode);
        if (mode == BrokerMode.MOCK) {
            return mockClient.placeOrder(BROKER_NAME, accountId, request);
        }
        String side = request.getSide().name();
        String duration = normalizedDuration(request.getTimeInForce());
        String orderType = request.getOrderType().name().toLowerCase();
        MultiValueMap<String, String> parameters = restClient.orderParameters(
                side, request.getSymbol(), request.getQuantity(),
                orderType, duration, request.getLimitPrice());
        JsonNode response = restClient.placeOrder(accountId, parameters);
        JsonNode order = unwrap(response, "order");
        String orderId = text(order, "id");
        boolean success = order != null
                && ("ok".equalsIgnoreCase(text(order, "status"))
                || "pending".equalsIgnoreCase(text(order, "status")));
        return PlaceOrderResult.builder()
                .success(success)
                .externalOrderId(orderId)
                .message(success ? "订单已提交" : "Tradier 未确认订单已提交")
                .outcomeUnknown(!success)
                .orderStatus(success ? OrderStatus.PENDING : null)
                .build();
    }

    @Override
    public PlaceOrderResult replaceOrder(
            String accountId, String externalOrderId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        requireTradingEnabled(mode);
        if (mode == BrokerMode.MOCK) {
            return mockClient.replaceOrder(BROKER_NAME, accountId, externalOrderId, request);
        }
        String duration = normalizedDuration(request.getTimeInForce());
        String orderType = request.getOrderType().name().toLowerCase();
        MultiValueMap<String, String> parameters = restClient.orderParameters(
                request.getSide().name(), request.getSymbol(), request.getQuantity(),
                orderType, duration, request.getLimitPrice());
        JsonNode response = restClient.replaceOrder(accountId, externalOrderId, parameters);
        JsonNode order = unwrap(response, "order");
        String orderId = text(order, "id");
        boolean success = order != null
                && "ok".equalsIgnoreCase(text(order, "status"));
        return PlaceOrderResult.builder()
                .success(success)
                .externalOrderId(orderId != null ? orderId : externalOrderId)
                .message(success ? "订单已修改" : "Tradier 未确认订单已修改")
                .outcomeUnknown(!success)
                .orderStatus(success ? OrderStatus.PENDING : null)
                .build();
    }

    @Override
    public void cancelOrder(String accountId, String externalOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        requireTradingEnabled(mode);
        if (mode == BrokerMode.MOCK) {
            mockClient.cancelOrder(BROKER_NAME, accountId, externalOrderId);
            return;
        }
        restClient.cancelOrder(accountId, externalOrderId);
    }

    private BrokerMode modeForAccount(String accountId) {
        if (brokerAccountService != null) {
            try {
                return brokerAccountService.getTradierModeForAccount(accountId);
            } catch (RuntimeException ignored) {
                // Unit/mock contexts without persisted broker accounts use BrokerConfigService.
            }
        }
        if (brokerConfigService != null) {
            return brokerConfigService.getEffectiveMode(BROKER_NAME);
        }
        return BrokerMode.MOCK;
    }

    private void requireTradingEnabled(BrokerMode mode) {
        if (mode == BrokerMode.PRODUCTION
                && (tradierProperties == null || !tradierProperties.isTradingEnabled())) {
            throw new BusinessException(
                    ErrorCode.BROKER_UNAVAILABLE,
                    "Tradier Production 交易尚未启用");
        }
    }

    private BrokerPosition toPosition(JsonNode node) {
        BigDecimal quantity = decimal(node, "quantity");
        BigDecimal averageCost = decimal(node, "cost_basis");
        if (averageCost != null && quantity != null && quantity.compareTo(BigDecimal.ZERO) != 0) {
            averageCost = averageCost.divide(quantity, 4, java.math.RoundingMode.HALF_UP);
        }
        BigDecimal currentPrice = decimal(node, "current_price");
        BigDecimal marketValue = decimal(node, "market_value");
        BigDecimal pnl = decimal(node, "unrealized_profit_loss");
        return BrokerPosition.builder()
                .symbol(text(node, "symbol"))
                .quantity(quantity)
                .averageCost(averageCost)
                .currentPrice(currentPrice)
                .marketValue(marketValue)
                .unrealizedPnl(pnl)
                .build();
    }

    private BrokerOrder toOrder(JsonNode node) {
        String status = normalizeStatus(text(node, "status"));
        String side = text(node, "side");
        PositionEffect positionEffect = side != null
                ? (side.toUpperCase().contains("SHORT") ? PositionEffect.CLOSE : PositionEffect.OPEN)
                : null;
        return BrokerOrder.builder()
                .externalOrderId(text(node, "id"))
                .symbol(text(node, "symbol"))
                .side(side == null ? null : side.toUpperCase())
                .positionEffect(positionEffect)
                .quantity(decimal(node, "quantity"))
                .filledQuantity(decimal(node, "exec_quantity"))
                .price(decimal(node, "price"))
                .averageFillPrice(decimal(node, "avg_fill_price"))
                .orderType(normalizeOrderType(text(node, "type")))
                .timeInForce(normalizeDuration(text(node, "duration")))
                .status(status)
                .createdAt(localDateTime(text(node, "create_date")))
                .filledAt(localDateTime(text(node, "last_fill_date")))
                .build();
    }

    private BrokerTrade toTrade(JsonNode trade, JsonNode date) {
        String symbol = text(trade, "symbol");
        if (symbol == null) return null;
        return BrokerTrade.builder()
                .externalTradeId(text(trade, "id"))
                .externalOrderId(text(trade, "order_id"))
                .symbol(symbol)
                .side(text(trade, "side"))
                .quantity(decimal(trade, "quantity"))
                .price(decimal(trade, "price"))
                .commission(decimal(trade, "commission"))
                .tradedAt(localDateTime(date == null ? null : date.asText()))
                .build();
    }

    private void addQuote(Map<String, MarketData> result, JsonNode quote) {
        String symbol = text(quote, "symbol");
        if (symbol == null) return;
        result.put(symbol.toUpperCase(), MarketData.builder()
                .symbol(symbol.toUpperCase())
                .lastPrice(decimal(quote, "last"))
                .previousClose(decimal(quote, "prevclose"))
                .bidPrice(decimal(quote, "bid"))
                .askPrice(decimal(quote, "ask"))
                .timestamp(System.currentTimeMillis())
                .source("TRADIER_REST")
                .environment("TRADIER")
                .build());
    }

    private static String normalizeStatus(String status) {
        if (status == null) return "UNKNOWN";
        return switch (status.toLowerCase()) {
            case "filled" -> "FILLED";
            case "partially_filled" -> "PARTIALLY_FILLED";
            case "canceled", "cancelled", "expired" -> "CANCELLED";
            case "rejected" -> "REJECTED";
            case "pending", "open" -> "PENDING";
            default -> "UNKNOWN";
        };
    }

    private static String normalizeOrderType(String type) {
        if (type == null) return "MARKET";
        return type.toUpperCase();
    }

    private static String normalizedDuration(String duration) {
        if (duration == null) return "day";
        String value = duration.toLowerCase();
        return switch (value) {
            case "gtc" -> "gtc";
            case "pre", "post", "opg" -> "opg";
            default -> "day";
        };
    }

    private static String normalizeDuration(String duration) {
        if (duration == null) return "DAY";
        return duration.equalsIgnoreCase("gtc") ? "GTC" : "DAY";
    }

    private static LocalDateTime localDateTime(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        } catch (RuntimeException ignored) {
            try {
                return LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            } catch (RuntimeException ignoredAgain) {
                try {
                    return LocalDateTime.parse(value);
                } catch (RuntimeException ignoredThird) {
                    return LocalDateTime.ofInstant(
                            Instant.parse(value), ZoneOffset.UTC);
                }
            }
        }
    }

    private static JsonNode unwrap(JsonNode node, String... fields) {
        JsonNode current = node;
        for (String field : fields) {
            if (current == null) return null;
            current = current.get(field);
        }
        return current;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || node.get(field) == null || node.get(field).isNull()) return null;
        return node.get(field).asText();
    }

    private static BigDecimal decimal(JsonNode node, String... fields) {
        if (node == null) return null;
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) continue;
            try {
                return new BigDecimal(value.asText());
            } catch (RuntimeException ignored) {
            }
        }
        return null;
    }
}
