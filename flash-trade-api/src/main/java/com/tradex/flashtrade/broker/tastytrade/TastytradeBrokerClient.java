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

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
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
    private final FlashTradeMockClient mockClient;

    @Autowired
    public TastytradeBrokerClient(TastytradeProperties props, TastytradeRestClient restClient, TastytradeMapper mapper,
                                  BrokerConfigService configService, BrokerAccountService accountService,
                                  FlashTradeMockClient mockClient) {
        this.props = props;
        this.restClient = restClient;
        this.mapper = mapper;
        this.configService = configService;
        this.accountService = accountService;
        this.mockClient = mockClient;
    }

    public TastytradeBrokerClient(
            TastytradeProperties props,
            TastytradeRestClient restClient,
            TastytradeMapper mapper,
            BrokerConfigService configService,
            FlashTradeMockClient mockClient) {
        this(props, restClient, mapper, configService, null, mockClient);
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
                        .build());
            }
            return result;
        }
        return restClient.getBatchMarketData(symbols, mode);
    }

    private BrokerMode modeForAccount(String accountId) {
        BrokerMode mode = accountService == null
                ? configService.getEffectiveMode(getBrokerName())
                : accountService.getTastytradeModeForAccount(accountId);
        configService.requireAccountMode(getBrokerName(), mode);
        return mode;
    }
}

