package com.tradex.flashtrade.broker.binancestocks;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksOrder;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksQuoteResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksAssetBalance;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTokenizedAsset;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksWalletBalance;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.MarketData;

class BinanceStocksMapperTest {

    private final BinanceStocksMapper mapper = new BinanceStocksMapper();

    @Test
    void mapsQuoteResponseToMarketData() {
        BinanceStocksQuoteResponse response = new BinanceStocksQuoteResponse();
        set(response, "symbol", "AAPL");
        set(response, "bidPrice", "180.50");
        set(response, "askPrice", "180.52");
        set(response, "timestamp", 1700000000000L);

        MarketData result = mapper.toMarketData(response);

        assertThat(result.getSymbol()).isEqualTo("AAPL");
        assertThat(result.getBidPrice()).isEqualByComparingTo("180.50");
        assertThat(result.getAskPrice()).isEqualByComparingTo("180.52");
        assertThat(result.getLastPrice()).isEqualByComparingTo("180.51");
        assertThat(result.getSource()).isEqualTo("BINANCE_STOCKS");
    }

    @Test
    void mapsBinanceStatusToUnifiedStatus() {
        BinanceStocksOrder order = new BinanceStocksOrder();
        set(order, "orderId", "order-1");
        set(order, "symbol", "AAPL");
        set(order, "side", "BUY");
        set(order, "orderType", "LIMIT");
        set(order, "qty", "2");
        set(order, "filledQty", "1");
        set(order, "status", "PARTIALLY_FILLED");

        BrokerOrder result = mapper.toOrder(order);

        assertThat(result.getExternalOrderId()).isEqualTo("order-1");
        assertThat(result.getStatus()).isEqualTo("PARTIALLY_FILLED");
        assertThat(result.getFilledQuantity()).isEqualByComparingTo("1");
    }

    @Test
    void mapsWalletBalancesAndTokenizedAssetsToPortfolio() {
        BinanceStocksAssetBalance asset = new BinanceStocksAssetBalance();
        set(asset, "asset", "AAPLB");
        set(asset, "free", "2");
        set(asset, "locked", "1");
        BinanceStocksWalletBalance wallet = new BinanceStocksWalletBalance();
        set(wallet, "balance", "100");
        set(wallet, "walletName", "Spot");
        set(wallet, "assetBalances", java.util.List.of(asset));
        BinanceStocksTokenizedAsset tokenized = new BinanceStocksTokenizedAsset();
        set(tokenized, "assetCode", "AAPLB");
        set(tokenized, "underlyingEquitySymbol", "AAPL");
        set(tokenized, "multiplier", "1");
        set(tokenized, "multiplierValid", true);
        MarketData quote = MarketData.builder()
                .symbol("AAPL")
                .lastPrice(java.math.BigDecimal.valueOf(180))
                .build();

        BrokerPortfolio result = mapper.toPortfolio(
                "account-001",
                new BinanceStocksWalletBalance[] {wallet},
                new BinanceStocksTokenizedAsset[] {tokenized},
                Map.of("AAPL", quote));

        assertThat(result.getPositions()).hasSize(1);
        assertThat(result.getPositions().get(0).getSymbol()).isEqualTo("AAPL");
        assertThat(result.getPositions().get(0).getQuantity())
                .isEqualByComparingTo("3");
        assertThat(result.getPositions().get(0).getMarketValue())
                .isEqualByComparingTo("540");
    }

    @Test
    void mapsWalletBalanceToAccountSummary() {
        BinanceStocksWalletBalance wallet = new BinanceStocksWalletBalance();
        set(wallet, "balance", "1000");
        set(wallet, "walletName", "Funding");

        BrokerAccountSummary result = mapper.toAccountSummary(
                "account-001",
                new BinanceStocksWalletBalance[] {wallet});

        assertThat(result.getCashBalance()).isEqualByComparingTo("1000");
        assertThat(result.getBuyingPower()).isEqualByComparingTo("1000");
        assertThat(result.getNetLiquidatingValue()).isEqualByComparingTo("1000");
    }

    private void set(Object target, String fieldName, Object value) {
        try {
            var field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
