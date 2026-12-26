package com.tradex.flashtrade.broker.binancestocks;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.binancestocks.config.BinanceStocksProperties;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerConfigService;

@Service
public class BinanceStocksBrokerClient implements BrokerClient {

    private static final Logger log =
            LoggerFactory.getLogger(BinanceStocksBrokerClient.class);

    public static final String BROKER_NAME = "BINANCE_STOCKS";

    private final BinanceStocksProperties properties;
    private final BinanceStocksRestClient restClient;
    private final BinanceStocksMapper mapper;
    private final BrokerConfigService configService;
    private final BrokerAccountService accountService;
    private final FlashTradeMockClient mockClient;

    public BinanceStocksBrokerClient(
            BinanceStocksProperties properties,
            BinanceStocksRestClient restClient,
            BinanceStocksMapper mapper,
            BrokerConfigService configService,
            BrokerAccountService accountService,
            FlashTradeMockClient mockClient) {
        this.properties = properties;
        this.restClient = restClient;
        this.mapper = mapper;
        this.configService = configService;
        this.accountService = accountService;
        this.mockClient = mockClient;
    }

    @Override
    public String getBrokerName() {
        return BROKER_NAME;
    }

    @Override
    public BrokerPortfolio getPortfolio(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.getPortfolio(BROKER_NAME, accountId);
        }
        var walletBalances = restClient.getWalletBalances(
                accountId,
                mode,
                "USDC",
                true);
        var tokenizedAssets = restClient.getTokenizedAssets(accountId, mode);
        Map<String, MarketData> quotes = new HashMap<>();
        java.util.Set<String> presentAssetCodes = new java.util.HashSet<>();
        if (walletBalances != null) {
            for (var wallet : walletBalances) {
                if (wallet == null || wallet.getAssetBalances() == null) {
                    continue;
                }
                for (var assetBalance : wallet.getAssetBalances()) {
                    if (assetBalance != null && assetBalance.getAsset() != null) {
                        presentAssetCodes.add(assetBalance.getAsset());
                    }
                }
            }
        }
        if (tokenizedAssets != null) {
            for (var asset : tokenizedAssets) {
                if (asset == null
                        || asset.getUnderlyingEquitySymbol() == null
                        || !presentAssetCodes.contains(asset.getAssetCode())
                        || !Boolean.TRUE.equals(asset.getMultiplierValid())) {
                    continue;
                }
                MarketData quote = mapper.toMarketData(
                        restClient.getQuote(
                                accountId,
                                asset.getUnderlyingEquitySymbol(),
                                mode));
                if (quote != null) {
                    quotes.put(asset.getUnderlyingEquitySymbol(), quote);
                }
            }
        }
        return mapper.toPortfolio(
                accountId,
                walletBalances,
                tokenizedAssets,
                quotes);
    }

    @Override
    public BrokerAccountSummary getAccountSummary(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return new BrokerAccountSummary(
                    accountId,
                    BROKER_NAME,
                    BigDecimal.valueOf(100000),
                    BigDecimal.valueOf(100000),
                    BigDecimal.valueOf(100000));
        }
        var walletBalances = restClient.getWalletBalances(
                accountId,
                mode,
                "USDC",
                false);
        BrokerAccountSummary summary =
                mapper.toAccountSummary(accountId, walletBalances);
        BrokerPortfolio portfolio = getPortfolio(accountId);
        BigDecimal netLiquidatingValue = summary.getCashBalance();
        if (portfolio.getTotalMarketValue() != null) {
            netLiquidatingValue = netLiquidatingValue.add(
                    portfolio.getTotalMarketValue());
        }
        return new BrokerAccountSummary(
                accountId,
                BROKER_NAME,
                summary.getCashBalance(),
                summary.getBuyingPower(),
                netLiquidatingValue);
    }

    @Override
    public List<BrokerOrder> getOrders(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.getOrders(BROKER_NAME, accountId);
        }
        return mapper.toOrders(restClient.getOrders(accountId, mode));
    }

    @Override
    public List<BrokerTrade> getTrades(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.getTrades(BROKER_NAME, accountId);
        }
        return mapper.toTrades(restClient.getTrades(accountId, mode));
    }

    @Override
    public Map<String, MarketData> getBatchMarketData(
            String accountId,
            List<String> symbols) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            Map<String, MarketData> result = new HashMap<>();
            for (String symbol : symbols) {
                double base = 100.0 + Math.abs(symbol.hashCode()) % 400;
                double delta = (Math.random() - 0.5) * base * 0.01;
                BigDecimal price = BigDecimal.valueOf(base + delta)
                        .setScale(2, RoundingMode.HALF_UP);
                result.put(symbol, MarketData.builder()
                        .symbol(symbol)
                        .lastPrice(price)
                        .bidPrice(price.subtract(BigDecimal.valueOf(0.01)))
                        .askPrice(price.add(BigDecimal.valueOf(0.01)))
                        .source("MOCK")
                        .environment("MOCK")
                        .build());
            }
            return result;
        }
        Map<String, MarketData> result = new HashMap<>();
        for (String symbol : symbols) {
            MarketData data = mapper.toMarketData(
                    restClient.getQuote(accountId, symbol, mode));
            if (data != null) {
                result.put(symbol, data);
            }
        }
        return result;
    }

    @Override
    public PlaceOrderResult placeOrder(
            String accountId,
            OrderRequest request) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.placeOrder(BROKER_NAME, accountId, request);
        }
        if (!properties.isTradingEnabled()) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    403,
                    "Binance Stocks 真实交易未启用");
        }
        var disclaimer = restClient.signDisclaimer(accountId, mode);
        if (disclaimer == null
                || !Boolean.TRUE.equals(disclaimer.getSuccess())) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .message("Binance Stocks 美股免责声明未确认")
                    .build();
        }
        var response = restClient.placeOrder(accountId, request, mode);
        if (response == null || response.getStatus() == null) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .outcomeUnknown(true)
                    .message("Binance Stocks 下单响应无效")
                    .build();
        }
        if (!"S".equalsIgnoreCase(response.getStatus())) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .externalOrderId(response.getOrderId())
                    .message("Binance Stocks 下单未被接受")
                    .build();
        }
        return PlaceOrderResult.builder()
                .success(true)
                .externalOrderId(response.getOrderId())
                .orderStatus(com.tradex.flashtrade.entity.OrderStatus.PENDING)
                .message("Binance Stocks 订单已受理")
                .build();
    }

    @Override
    public void cancelOrder(String accountId, String externalOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            mockClient.cancelOrder(BROKER_NAME, accountId, externalOrderId);
            return;
        }
        if (!properties.isTradingEnabled()) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    403,
                    "Binance Stocks 真实交易未启用");
        }
        var response = restClient.cancelOrder(accountId, externalOrderId, mode);
        if (response == null
                || response.getStatus() == null
                || !"S".equalsIgnoreCase(response.getStatus())) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    502,
                    "Binance Stocks 撤单未被接受");
        }
    }

    @Override
    public void cancelAllOrders(String accountId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return;
        }
        if (!properties.isTradingEnabled()) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    403,
                    "Binance Stocks 真实交易未启用");
        }
        var response = restClient.cancelAllOrders(accountId, mode);
        if (response == null
                || !Boolean.TRUE.equals(response.getSuccess())) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    502,
                    "Binance Stocks 全部撤单未被接受");
        }
    }

    @Override
    public BrokerOrder getOrderStatus(
            String accountId,
            String externalOrderId) {
        BrokerMode mode = modeForAccount(accountId);
        if (mode == BrokerMode.MOCK) {
            return mockClient.getOrderStatus(
                    BROKER_NAME,
                    accountId,
                    externalOrderId);
        }
        return mapper.toOrder(
                restClient.getOrderDetail(accountId, externalOrderId, mode));
    }

    @Override
    public boolean supportsOrderAction(
            com.tradex.flashtrade.entity.OrderSide side,
            com.tradex.flashtrade.entity.PositionEffect positionEffect) {
        return side != null && positionEffect != null;
    }

    private BrokerMode modeForAccount(String accountId) {
        if (accountService == null) {
            return configService.getEffectiveMode(BROKER_NAME);
        }
        BrokerMode mode =
                accountService.getBinanceStocksModeForAccount(accountId);
        configService.requireAccountMode(BROKER_NAME, mode);
        return mode;
    }
}
