package com.tradex.flashtrade.broker.schwab;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.schwab.config.SchwabProperties;
import com.tradex.flashtrade.service.BrokerConfigService;

/**
 * 嘉信证券（Charles Schwab）{@link BrokerClient} 实现
 * <p>
 * 通过 {@link SchwabRestClient} 调用 Schwab Trader API v1，
 * 并使用 {@link SchwabMapper} 将响应数据转换为系统内部格式。
 * <br>
 * Mock 数据通过共享 Mock 服务按客户端提交的请求维护；
 * Real 模式则调用 Schwab Trader API v1。
 * </p>
 */
@Service
public class SchwabBrokerClient implements BrokerClient {

    private static final Logger log = LoggerFactory.getLogger(SchwabBrokerClient.class);

    /** 与 Position.broker_name 及 BrokerService 路由 Key 对应 */
    public static final String BROKER_NAME = "SCHWAB";

    private final SchwabProperties    props;
    private final SchwabRestClient    restClient;
    private final SchwabMapper        mapper;
    private final BrokerConfigService configService;
    private final FlashTradeMockClient mockClient;

    public SchwabBrokerClient(SchwabProperties props,
                              SchwabRestClient restClient,
                              SchwabMapper     mapper,
                              BrokerConfigService configService,
                              FlashTradeMockClient mockClient) {
        this.props      = props;
        this.restClient = restClient;
        this.mapper     = mapper;
        this.configService = configService;
        this.mockClient = mockClient;
    }

    @Override
    public String getBrokerName() {
        return BROKER_NAME;
    }

    // -------------------------------------------------------------------------
    // Portfolio
    // -------------------------------------------------------------------------

    @Override
    public BrokerPortfolio getPortfolio(String accountId) {
        if (isMockEnabled()) {
            log.debug("Schwab Mock: getPortfolio accountId={}", accountId);
            return mockClient.getPortfolio(BROKER_NAME, accountId);
        }
        log.info("Schwab: getPortfolio accountId={}", accountId);
        return mapper.toPortfolio(restClient.getPositions(accountId), accountId);
    }

    // -------------------------------------------------------------------------
    // Orders
    // -------------------------------------------------------------------------

    @Override
    public List<BrokerOrder> getOrders(String accountId) {
        if (isMockEnabled()) {
            log.debug("Schwab Mock: getOrders accountId={}", accountId);
            return mockClient.getOrders(BROKER_NAME, accountId);
        }
        log.info("Schwab: getOrders accountId={}", accountId);
        return mapper.toOrders(restClient.getOrders(accountId));
    }

    // -------------------------------------------------------------------------
    // Trades
    // -------------------------------------------------------------------------

    @Override
    public List<BrokerTrade> getTrades(String accountId) {
        if (isMockEnabled()) {
            log.debug("Schwab Mock: getTrades accountId={}", accountId);
            return mockClient.getTrades(BROKER_NAME, accountId);
        }
        log.info("Schwab: getTrades accountId={}", accountId);
        return mapper.toTrades(restClient.getTransactions(accountId));
    }

    // -------------------------------------------------------------------------
    // 行情（Mock）
    // -------------------------------------------------------------------------

    @Override
    public Map<String, MarketData> getBatchMarketData(String accountId, List<String> symbols) {
        if (isMockEnabled()) {
            Map<String, MarketData> result = new HashMap<>();
            for (String symbol : symbols) {
                double base  = 100.0 + (Math.abs(symbol.hashCode()) % 400);
                double delta = (Math.random() - 0.5) * base * 0.01;
                java.math.BigDecimal price = java.math.BigDecimal.valueOf(base + delta)
                        .setScale(2, RoundingMode.HALF_UP);
                result.put(symbol, MarketData.builder()
                        .symbol(symbol)
                        .lastPrice(price)
                        .bidPrice(price.subtract(java.math.BigDecimal.valueOf(0.01)))
                        .askPrice(price.add(java.math.BigDecimal.valueOf(0.01)))
                        .build());
            }
            return result;
        }
        return BrokerClient.super.getBatchMarketData(accountId, symbols);
    }

    private boolean isMockEnabled() {
        return configService.getEffectiveMode(BROKER_NAME) == BrokerMode.MOCK;
    }

    @Override
    public boolean supportsWatchlist(String accountId) {
        return isMockEnabled();
    }

    @Override
    public List<com.tradex.flashtrade.broker.dto.BrokerWatchlistItem> getWatchlist(String accountId) {
        if (isMockEnabled()) return mockClient.getWatchlist(BROKER_NAME);
        return BrokerClient.super.getWatchlist(accountId);
    }

    @Override
    public boolean supportsOrderAction(
            com.tradex.flashtrade.entity.OrderSide side,
            com.tradex.flashtrade.entity.PositionEffect positionEffect) {
        return isMockEnabled() && side != null && positionEffect != null;
    }

    // -------------------------------------------------------------------------
    // 交易操作（Mock）
    // -------------------------------------------------------------------------

    @Override
    public PlaceOrderResult placeOrder(String accountId, OrderRequest request) {
        if (isMockEnabled()) {
            return mockClient.placeOrder(BROKER_NAME, accountId, request);
        }
        return BrokerClient.super.placeOrder(accountId, request);
    }

    @Override
    public com.tradex.flashtrade.broker.dto.BrokerOrderPreview previewOrder(
            String accountId, OrderRequest request) {
        if (isMockEnabled()) return mockClient.previewOrder(BROKER_NAME, accountId, request);
        return BrokerClient.super.previewOrder(accountId, request);
    }

    @Override
    public PlaceOrderResult replaceOrder(String accountId, String externalOrderId, OrderRequest request) {
        if (isMockEnabled()) {
            return mockClient.replaceOrder(BROKER_NAME, accountId, externalOrderId, request);
        }
        return BrokerClient.super.replaceOrder(accountId, externalOrderId, request);
    }

    @Override
    public PlaceOrderResult placeComplexOrder(
            String accountId, com.tradex.flashtrade.broker.dto.ComplexOrderRequest request) {
        if (isMockEnabled()) return mockClient.placeComplexOrder(BROKER_NAME, accountId, request);
        return BrokerClient.super.placeComplexOrder(accountId, request);
    }

    @Override
    public void cancelComplexOrder(String accountId, String externalComplexOrderId) {
        if (isMockEnabled()) {
            mockClient.cancelComplexOrder(BROKER_NAME, accountId, externalComplexOrderId);
            return;
        }
        BrokerClient.super.cancelComplexOrder(accountId, externalComplexOrderId);
    }

    @Override
    public void cancelOrder(String accountId, String externalOrderId) {
        if (isMockEnabled()) {
            mockClient.cancelOrder(BROKER_NAME, accountId, externalOrderId);
            return;
        }
        BrokerClient.super.cancelOrder(accountId, externalOrderId);
    }

    @Override
    public BrokerOrder getOrderStatus(String accountId, String externalOrderId) {
        if (isMockEnabled()) {
            return mockClient.getOrderStatus(BROKER_NAME, accountId, externalOrderId);
        }
        return BrokerClient.super.getOrderStatus(accountId, externalOrderId);
    }
}
