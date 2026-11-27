package com.tradex.flashtrade.broker.tastytrade;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.dto.admin.BrokerAccountCandidateDto;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.BrokerAccountService;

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
    private final Map<String, Map<String, BrokerOrder>> mockOrders = new ConcurrentHashMap<>();

    @Autowired
    public TastytradeBrokerClient(TastytradeProperties props, TastytradeRestClient restClient, TastytradeMapper mapper,
                                  BrokerConfigService configService, BrokerAccountService accountService) {
        this.props = props;
        this.restClient = restClient;
        this.mapper = mapper;
        this.configService = configService;
        this.accountService = accountService;
    }

    public TastytradeBrokerClient(
            TastytradeProperties props,
            TastytradeRestClient restClient,
            TastytradeMapper mapper,
            BrokerConfigService configService) {
        this(props, restClient, mapper, configService, null);
    }

    @Override
    public String getBrokerName() { return "TASTYTRADE"; }

    public List<BrokerAccountCandidateDto> getCustomerAccounts() {
        return getCustomerAccounts(configService.getEffectiveMode(getBrokerName()));
    }

    public List<BrokerAccountCandidateDto> getCustomerAccounts(BrokerMode mode) {
        configService.requireAccountMode(getBrokerName(), mode);
        if (mode == BrokerMode.MOCK) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade 账户发现仅在真实授权连接中可用");
        }
        return mapper.toAccountCandidates(restClient.getCustomerAccounts(mode));
    }

    @Override
    public BrokerPortfolio getPortfolio(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return BrokerPortfolio.builder().accountId(accountId).brokerName("TASTYTRADE").positions(Collections.emptyList()).build();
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
            Map<String, BrokerOrder> orders = mockOrders.get(accountId);
            if (orders == null) {
                return Collections.emptyList();
            }
            return orders.values().stream()
                    .sorted(Comparator.comparing(BrokerOrder::getCreatedAt).reversed())
                    .toList();
        }
        var resp = restClient.getOrders(accountId, mode);
        return mapper.toOrders(resp);
    }

    @Override
    public java.util.List<com.tradex.flashtrade.broker.dto.BrokerTrade> getTrades(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) return Collections.emptyList();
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
        if (mode == BrokerMode.MOCK) return Collections.emptyList();
        return mapper.toTrades(accountId, restClient.getTransactions(accountId, startDate, mode));
    }

    @Override
    public java.util.List<com.tradex.flashtrade.broker.dto.BrokerWatchlistItem> getWatchlist(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) return Collections.emptyList();
        var resp = restClient.getWatchlist(accountId, mode);
        if (resp == null || resp.getData() == null) {
            return Collections.emptyList();
        }
        return resp.getData().stream()
                .map(item -> new com.tradex.flashtrade.broker.dto.BrokerWatchlistItem(
                        getBrokerName(), item.getName(), item.getSymbol()))
                .toList();
    }

    @Override
    public PlaceOrderResult placeOrder(String accountId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            String externalOrderId = "TT-MOCK-" + UUID.randomUUID();
            BrokerOrder order = BrokerOrder.builder()
                    .externalOrderId(externalOrderId)
                    .symbol(request.getSymbol())
                    .side(request.getSide().name())
                    .positionEffect(request.getPositionEffect())
                    .quantity(BigDecimal.valueOf(request.getQuantity()))
                    .price(request.getLimitPrice())
                    .status("PENDING")
                    .createdAt(LocalDateTime.now())
                    .build();
            mockOrdersFor(accountId).put(externalOrderId, order);
            return PlaceOrderResult.builder()
                    .success(true)
                    .externalOrderId(externalOrderId)
                    .message("Mock 下单已接受")
                    .build();
        }
        var preview = restClient.previewOrder(accountId, request, mode);
        if (!preview.isValid()) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .message(preview.getMessage())
                    .build();
        }
        var resp = restClient.placeOrder(accountId, request, mode);
        return mapper.toPlaceOrderResult(resp);
    }

    @Override
    public boolean supportsOrderAction(OrderSide side, PositionEffect positionEffect) {
        return side != null && positionEffect != null;
    }

    @Override
    public com.tradex.flashtrade.broker.dto.BrokerOrderPreview previewOrder(String accountId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return new com.tradex.flashtrade.broker.dto.BrokerOrderPreview(
                    true, "Received", BigDecimal.valueOf(request.getQuantity()).multiply(
                            request.getLimitPrice() == null ? BigDecimal.ONE : request.getLimitPrice()),
                    request.getSide() == com.tradex.flashtrade.entity.OrderSide.BUY ? "Debit" : "Credit",
                    List.of(), "Mock preview accepted");
        }
        return restClient.previewOrder(accountId, request, mode);
    }

    @Override
    public PlaceOrderResult replaceOrder(String accountId, String externalOrderId, OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            BrokerOrder replacement = mockOrdersFor(accountId).get(externalOrderId);
            if (replacement == null) {
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Mock 订单不存在");
            }
            BrokerOrder modified = BrokerOrder.builder()
                    .externalOrderId(externalOrderId)
                    .symbol(request.getSymbol())
                    .side(request.getSide().name())
                    .positionEffect(request.getPositionEffect())
                    .quantity(BigDecimal.valueOf(request.getQuantity()))
                    .price(request.getLimitPrice())
                    .status("PENDING")
                    .createdAt(LocalDateTime.now())
                    .build();
            mockOrdersFor(accountId).put(externalOrderId, modified);
            return PlaceOrderResult.builder().success(true).externalOrderId(externalOrderId)
                    .message("Mock 订单已改单").build();
        }
        var resp = restClient.replaceOrder(accountId, externalOrderId, request, mode);
        return mapper.toPlaceOrderResult(resp);
    }

    @Override
    public PlaceOrderResult placeComplexOrder(String accountId,
                                               com.tradex.flashtrade.broker.dto.ComplexOrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            String externalOrderId = "TT-COMPLEX-" + UUID.randomUUID();
            return PlaceOrderResult.builder().success(true).externalOrderId(externalOrderId)
                    .message("Mock 复杂订单已接受").build();
        }
        var preview = restClient.previewComplexOrder(accountId, request, mode);
        if (!preview.isValid()) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .message(preview.getMessage())
                    .build();
        }
        var resp = restClient.placeComplexOrder(accountId, request, mode);
        return mapper.toPlaceOrderResult(resp);
    }

    @Override
    public void cancelComplexOrder(String accountId, String externalComplexOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) return;
        if (!restClient.cancelComplexOrder(accountId, externalComplexOrderId, mode)) {
            throw new RuntimeException("Tastytrade cancelComplexOrder failed");
        }
    }

    @Override
    public void cancelOrder(String accountId, String externalOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            Map<String, BrokerOrder> orders = mockOrders.get(accountId);
            BrokerOrder order = orders == null ? null : orders.computeIfPresent(
                    externalOrderId, (id, current) -> copyWithStatus(current, "CANCELLED"));
            if (order == null) {
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Mock 订单不存在");
            }
            return;
        }
        boolean ok = restClient.cancelOrder(accountId, externalOrderId, mode);
        if (!ok) throw new RuntimeException("Tastytrade cancelOrder failed for " + externalOrderId);
    }

    @Override
    public BrokerOrder getOrderStatus(String accountId, String externalOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            Map<String, BrokerOrder> orders = mockOrders.get(accountId);
            BrokerOrder order = orders == null ? null : orders.get(externalOrderId);
            if (order == null) {
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Mock 订单不存在");
            }
            return order;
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
                        .build());
            }
            return result;
        }
        return restClient.getBatchMarketData(symbols, mode);
    }

    private Map<String, BrokerOrder> mockOrdersFor(String accountId) {
        return mockOrders.computeIfAbsent(accountId, ignored -> new ConcurrentHashMap<>());
    }

    private BrokerOrder copyWithStatus(BrokerOrder order, String status) {
        return BrokerOrder.builder()
                .externalOrderId(order.getExternalOrderId())
                .symbol(order.getSymbol())
                .side(order.getSide())
                .quantity(order.getQuantity())
                .price(order.getPrice())
                .status(status)
                .createdAt(order.getCreatedAt())
                .filledAt(order.getFilledAt())
                .build();
    }

    private BrokerMode modeForAccount(String accountId) {
        BrokerMode mode = accountService == null
                ? configService.getEffectiveMode(getBrokerName())
                : accountService.getTastytradeModeForAccount(accountId);
        configService.requireAccountMode(getBrokerName(), mode);
        return mode;
    }
}

