package com.tradex.flashtrade.broker.binancestocks;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.binancestocks.config.BinanceStocksProperties;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksOrderRequest;
import com.tradex.flashtrade.entity.OrderSide;

class BinanceStocksRestClientTest {

    @Test
    void signedQueryMatchesKnownHmacSha256Result() {
        BinanceStocksRestClient client = new BinanceStocksRestClient(
                new BinanceStocksProperties(),
                null,
                null,
                new ObjectMapper());
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("symbol", "AAPL");
        params.put("side", "BUY");
        params.put("orderType", "LIMIT");

        String query = client.buildSignedQuery(
                params,
                "test-secret",
                1700000000L,
                5000);

        assertThat(query).isEqualTo(
                "symbol=AAPL"
                        + "&side=BUY"
                        + "&orderType=LIMIT"
                        + "&timestamp=1700000000"
                        + "&recvWindow=5000"
                        + "&signature=de9c5d0ebdb3fed5eb5a847db828d962db6eec90102f174a5d86f349c0bdaacb");
    }

    @Test
    void specializedOrderParamsIncludeTradingSessionAndTokenization() {
        BinanceStocksRestClient client = new BinanceStocksRestClient(
                new BinanceStocksProperties(),
                null,
                null,
                new ObjectMapper());
        BinanceStocksOrderRequest request = new BinanceStocksOrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setOrderType(com.tradex.flashtrade.broker.dto.OrderRequest.OrderType.LIMIT);
        request.setQuantityDecimal(new BigDecimal("1.25"));
        request.setLimitPrice(new BigDecimal("180.50"));
        request.setTimeInForce("GTC");
        request.setTradingSession("24H");
        request.setWalletType("MAIN");
        request.setTokenize(true);
        request.setTokenizedAssetSettleWalletType("MAIN");
        request.setClientOrderId("web_2c9c92b74f1e4a7c8f3b9e1a2d3c4b5a");

        LinkedHashMap<String, String> params =
                client.buildPlaceOrderParams(request);

        assertThat(params).containsEntry("quantity", "1.25");
        assertThat(params).containsEntry("tradingSession", "24H");
        assertThat(params).containsEntry("timeInForce", "GTC");
        assertThat(params).containsEntry("walletType", "MAIN");
        assertThat(params).containsEntry("tokenize", "true");
        assertThat(params).containsEntry(
                "tokenizedAssetSettleWalletType",
                "MAIN");
    }
}
