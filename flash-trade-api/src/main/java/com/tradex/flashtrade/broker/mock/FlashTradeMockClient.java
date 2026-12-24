package com.tradex.flashtrade.broker.mock;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.broker.dto.BrokerWatchlistItem;
import com.tradex.flashtrade.broker.dto.ComplexOrderRequest;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.MarketDataService;

@Component
public class FlashTradeMockClient {

    private static final String MOCK_BROKER = "FLASH_TRADE_MOCK";
    private static final ParameterizedTypeReference<List<MockOrderResponse>> ORDER_LIST =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<MockPosition>> POSITION_LIST =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<MockTrade>> TRADE_LIST =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<MockWatchlistItem>> WATCHLIST =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final MarketDataService marketDataService;

    @Autowired
    public FlashTradeMockClient(
            RestClient.Builder builder,
            @Value("${flashtrade.mock.base-url:http://localhost:8090}") String baseUrl,
            MarketDataService marketDataService) {
        this.restClient = builder.baseUrl(baseUrl).build();
        this.marketDataService = marketDataService;
    }

    public FlashTradeMockClient(
            RestClient.Builder builder,
            @Value("${flashtrade.mock.base-url:http://localhost:8090}") String baseUrl) {
        this(builder, baseUrl, null);
    }

    public BrokerPortfolio getPortfolio(String brokerName, String accountId) {
        List<MockPosition> positions = execute(brokerName, () -> restClient.get()
                .uri("/mock/{broker}/accounts/{accountId}/positions", brokerName, accountId)
                .retrieve().body(POSITION_LIST));
        List<BrokerPosition> mappedPositions = positions.stream()
                .map(position -> BrokerPosition.builder()
                        .symbol(position.symbol())
                        .quantity(BigDecimal.valueOf(position.quantity()))
                        .averageCost(BigDecimal.valueOf(position.price()))
                        .currentPrice(BigDecimal.valueOf(position.price()))
                        .marketValue(BigDecimal.valueOf(position.marketValue()))
                        .build())
                .toList();
        BigDecimal marketValue = mappedPositions.stream()
                .map(BrokerPosition::getMarketValue)
                .filter(value -> value != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return BrokerPortfolio.builder()
                .accountId(accountId)
                .brokerName(brokerName)
                .totalMarketValue(marketValue)
                .positions(mappedPositions)
                .build();
    }

    public List<BrokerOrder> getOrders(String brokerName, String accountId) {
        return execute(brokerName, () -> restClient.get()
                .uri("/mock/{broker}/accounts/{accountId}/orders", brokerName, accountId)
                .retrieve().body(ORDER_LIST))
                .stream().map(this::toBrokerOrder).toList();
    }

    public BrokerOrder getOrderStatus(String brokerName, String accountId, String orderId) {
        return toBrokerOrder(execute(brokerName, () -> restClient.get()
                .uri("/mock/{broker}/accounts/{accountId}/orders/{orderId}",
                        brokerName, accountId, orderId)
                .retrieve().body(MockOrderResponse.class)));
    }

    public List<BrokerTrade> getTrades(String brokerName, String accountId) {
        return execute(brokerName, () -> restClient.get()
                .uri("/mock/{broker}/accounts/{accountId}/trades", brokerName, accountId)
                .retrieve().body(TRADE_LIST))
                .stream().map(this::toBrokerTrade).toList();
    }

    public List<BrokerWatchlistItem> getWatchlist(String brokerName) {
        return execute(brokerName, () -> restClient.get()
                .uri("/mock/{broker}/watchlist", brokerName)
                .retrieve().body(WATCHLIST))
                .stream()
                .map(item -> new BrokerWatchlistItem(
                        brokerName, "Main", item.symbol(), item.changePercent()))
                .toList();
    }

    public BrokerOrderPreview previewOrder(String brokerName, String accountId, OrderRequest request) {
        return previewOrder(brokerName, accountId, request, marketExecutionPrice(request));
    }

    public BrokerOrderPreview previewOrder(
            String brokerName, String accountId, OrderRequest request, BigDecimal marketExecutionPrice) {
        MockOrderPreview preview = execute(brokerName, () -> restClient.post()
                .uri("/mock/{broker}/accounts/{accountId}/orders/preview", brokerName, accountId)
                .body(toMockOrderRequest(request, marketExecutionPrice))
                .retrieve().body(MockOrderPreview.class));
        if (preview == null) {
            throw invalidResponse(brokerName, "Mock preview response was empty");
        }
        return new BrokerOrderPreview(preview.valid(), preview.status(),
                preview.estimatedOrderValue(), preview.debitOrCredit(),
                preview.warnings(), preview.message());
    }

    public PlaceOrderResult placeOrder(String brokerName, String accountId, OrderRequest request) {
        return placeOrder(brokerName, accountId, request, marketExecutionPrice(request));
    }

    public PlaceOrderResult placeOrder(
            String brokerName, String accountId, OrderRequest request, BigDecimal marketExecutionPrice) {
        return toPlaceOrderResult(brokerName, execute(brokerName, () -> restClient.post()
                .uri("/mock/{broker}/accounts/{accountId}/orders", brokerName, accountId)
                .body(toMockOrderRequest(request, marketExecutionPrice))
                .retrieve().body(MockOrderResponse.class)));
    }

    public PlaceOrderResult replaceOrder(
            String brokerName, String accountId, String orderId, OrderRequest request) {
        return replaceOrder(
                brokerName, accountId, orderId, request, marketExecutionPrice(request));
    }

    public PlaceOrderResult replaceOrder(
            String brokerName, String accountId, String orderId, OrderRequest request,
            BigDecimal marketExecutionPrice) {
        return toPlaceOrderResult(brokerName, execute(brokerName, () -> restClient.put()
                .uri("/mock/{broker}/accounts/{accountId}/orders/{orderId}",
                        brokerName, accountId, orderId)
                .body(toMockOrderRequest(request, marketExecutionPrice))
                .retrieve().body(MockOrderResponse.class)));
    }

    public void cancelOrder(String brokerName, String accountId, String orderId) {
        Map<String, Object> response = execute(brokerName, () -> restClient.post()
                .uri("/mock/{broker}/accounts/{accountId}/orders/{orderId}/cancel",
                        brokerName, accountId, orderId)
                .retrieve().body(new ParameterizedTypeReference<>() {}));
        if (response == null || !"CANCELLED".equals(response.get("status"))) {
            throw invalidResponse(brokerName, "Mock cancellation response was invalid");
        }
    }

    public PlaceOrderResult placeComplexOrder(
            String brokerName, String accountId, ComplexOrderRequest request) {
        MockComplexOrderResponse response = execute(brokerName, () -> restClient.post()
                .uri("/mock/{broker}/accounts/{accountId}/complex-orders", brokerName, accountId)
                .body(request)
                .retrieve().body(MockComplexOrderResponse.class));
        if (response == null || response.id() == null || response.id().isBlank()) {
            throw invalidResponse(brokerName, "Mock complex order response was invalid");
        }
        return PlaceOrderResult.builder()
                .success("PENDING".equals(response.status()))
                .externalOrderId(response.id())
                .message("Mock complex order " + response.status())
                .build();
    }

    public void cancelComplexOrder(String brokerName, String accountId, String complexOrderId) {
        MockComplexOrderResponse response = execute(brokerName, () -> restClient.post()
                .uri("/mock/{broker}/accounts/{accountId}/complex-orders/{orderId}/cancel",
                        brokerName, accountId, complexOrderId)
                .retrieve().body(MockComplexOrderResponse.class));
        if (response == null || !"CANCELLED".equals(response.status())) {
            throw invalidResponse(brokerName, "Mock complex cancellation response was invalid");
        }
    }

    private <T> T execute(String brokerName, Supplier<T> request) {
        try {
            T response = request.get();
            if (response == null) {
                throw invalidResponse(brokerName, "Mock service returned an empty response");
            }
            return response;
        } catch (RestClientResponseException exception) {
            throw new BrokerApiException(MOCK_BROKER, exception.getStatusCode().value(),
                    "Internal mock service rejected the broker request", exception);
        } catch (ResourceAccessException exception) {
            throw new BrokerApiException(MOCK_BROKER, 503,
                    "Internal mock service is unavailable", exception);
        }
    }

    private MockOrderRequest toMockOrderRequest(
            OrderRequest request, BigDecimal marketExecutionPrice) {
        return new MockOrderRequest(request.getSymbol(), request.getSide().name(),
                request.getOrderType().name(), request.getQuantity(),
                request.getLimitPrice() == null ? null : request.getLimitPrice().doubleValue(),
                request.getPositionEffect() == null ? null : request.getPositionEffect().name(),
                request.getTimeInForce(),
                request.getStopPrice() == null ? null : request.getStopPrice().doubleValue(),
                request.getClientOrderId(),
                marketExecutionPrice == null ? null : marketExecutionPrice.doubleValue());
    }

    private BigDecimal marketExecutionPrice(OrderRequest request) {
        if (request.getOrderType() != OrderRequest.OrderType.MARKET) {
            return null;
        }
        String symbol = request.getSymbol().trim().toUpperCase(Locale.ROOT);
        MarketData quote = marketDataService == null
                ? null : marketDataService.get(symbol).orElse(null);
        if (quote != null && (quote.getSymbol() == null
                || !quote.getSymbol().equalsIgnoreCase(symbol))) {
            quote = null;
        }
        BigDecimal price = quote == null ? null
                : request.getSide() == OrderSide.BUY ? quote.getAskPrice() : quote.getBidPrice();
        if (price == null || price.signum() <= 0) {
            throw new BusinessException(ErrorCode.ORDER_NOT_SENT,
                    "当前没有有效的市价报价，订单未发送；请刷新行情后重试");
        }
        return price;
    }

    private BrokerOrder toBrokerOrder(MockOrderResponse order) {
        if (order == null || order.id() == null || order.symbol() == null
                || order.side() == null || order.status() == null) {
            throw invalidResponse(MOCK_BROKER, "Mock order response was incomplete");
        }
        return BrokerOrder.builder()
                .externalOrderId(order.id())
                .clientOrderId(order.clientOrderId())
                .symbol(order.symbol())
                .side(order.side())
                .positionEffect(parsePositionEffect(order.positionEffect()))
                .quantity(BigDecimal.valueOf(order.quantity()))
                .filledQuantity(order.filledQuantity() == null
                        ? null : BigDecimal.valueOf(order.filledQuantity()))
                .price(order.limitPrice() == null ? null : BigDecimal.valueOf(order.limitPrice()))
                .averageFillPrice(order.averageFillPrice() == null
                        ? null : BigDecimal.valueOf(order.averageFillPrice()))
                .orderType(order.orderType())
                .timeInForce(order.timeInForce())
                .stopPrice(order.stopPrice() == null ? null : BigDecimal.valueOf(order.stopPrice()))
                .status(order.status())
                .createdAt(order.createdAt())
                .filledAt(order.filledAt())
                .build();
    }

    private BrokerTrade toBrokerTrade(MockTrade trade) {
        try {
            return BrokerTrade.builder()
                    .externalTradeId(trade.id())
                    .symbol(trade.symbol())
                    .side(trade.side())
                    .quantity(BigDecimal.valueOf(trade.quantity()))
                    .price(BigDecimal.valueOf(trade.price()))
                    .tradedAt(LocalDateTime.parse(trade.timestamp()))
                    .build();
        } catch (RuntimeException exception) {
            throw new BrokerApiException(MOCK_BROKER, 502,
                    "Internal mock trade response was invalid", exception);
        }
    }

    private PlaceOrderResult toPlaceOrderResult(String brokerName, MockOrderResponse order) {
        if (order == null) {
            throw invalidResponse(brokerName, "Mock order response was empty");
        }
        if (order.id() == null || order.id().isBlank()) {
            throw invalidResponse(brokerName, "Mock order response did not include an order ID");
        }
        OrderStatus status;
        try {
            status = OrderStatus.valueOf(order.status());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw invalidResponse(brokerName, "Mock order response included an invalid status");
        }
        BigDecimal filledQuantity = BigDecimal.valueOf(
                order.filledQuantity() == null ? 0 : order.filledQuantity());
        BigDecimal quantity = BigDecimal.valueOf(order.quantity());
        if (filledQuantity.signum() < 0 || filledQuantity.compareTo(quantity) > 0
                || (status == OrderStatus.FILLED && filledQuantity.compareTo(quantity) != 0)
                || (status == OrderStatus.PARTIALLY_FILLED
                        && (filledQuantity.signum() == 0 || filledQuantity.compareTo(quantity) >= 0))) {
            throw invalidResponse(brokerName, "Mock order response included an invalid filled quantity");
        }
        return PlaceOrderResult.builder()
                .success(status != OrderStatus.REJECTED && status != OrderStatus.EXPIRED
                        && status != OrderStatus.UNKNOWN)
                .outcomeUnknown(status == OrderStatus.UNKNOWN)
                .externalOrderId(order.id())
                .orderStatus(status)
                .filledQuantity(filledQuantity)
                .averageFillPrice(order.averageFillPrice() == null
                        ? null : BigDecimal.valueOf(order.averageFillPrice()))
                .filledAt(order.filledAt())
                .message(status == OrderStatus.REJECTED
                        ? "模拟券商拒绝了该订单"
                        : "Mock order " + status)
                .build();
    }

    private com.tradex.flashtrade.entity.PositionEffect parsePositionEffect(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return com.tradex.flashtrade.entity.PositionEffect.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private BrokerApiException invalidResponse(String brokerName, String message) {
        return new BrokerApiException(MOCK_BROKER, 502, message);
    }

    private record MockPosition(String symbol, int quantity, double price, double marketValue) {}
    private record MockOrderRequest(
            String symbol, String side, String orderType, int quantity, Double limitPrice,
            String positionEffect, String timeInForce, Double stopPrice,
            String clientOrderId, Double marketExecutionPrice) {}
    private record MockOrderResponse(
            String id, String symbol, String side, String orderType, int quantity, Integer filledQuantity,
            Double limitPrice, Double averageFillPrice, String status, String positionEffect,
            String timeInForce, Double stopPrice, LocalDateTime createdAt, LocalDateTime filledAt,
            String clientOrderId) {}
    private record MockTrade(String id, String symbol, String side, int quantity, double price, String timestamp) {}
    private record MockWatchlistItem(String symbol, String name, Double price, Double changePercent) {}
    private record MockOrderPreview(
            boolean valid, String status, BigDecimal estimatedOrderValue,
            String debitOrCredit, List<String> warnings, String message) {}
    private record MockComplexOrderResponse(String id, String type, String status) {}
}
