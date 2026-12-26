package com.tradex.flashtrade.broker.binancestocks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.tradex.flashtrade.broker.binancestocks.config.BinanceStocksProperties;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksPlaceOrderResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksDisclaimerResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksCancelAllResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksWalletBalance;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerConfigService;

@ExtendWith(MockitoExtension.class)
class BinanceStocksBrokerClientTest {

    @Mock
    private BinanceStocksRestClient restClient;

    @Mock
    private BinanceStocksMapper mapper;

    @Mock
    private BrokerConfigService configService;

    @Mock
    private BrokerAccountService accountService;

    @Mock
    private FlashTradeMockClient mockClient;

    @Test
    void livePlaceOrderReturnsAcceptedExternalOrderId() {
        BinanceStocksProperties properties = new BinanceStocksProperties();
        properties.setTradingEnabled(true);
        BinanceStocksBrokerClient client = new BinanceStocksBrokerClient(
                properties,
                restClient,
                mapper,
                configService,
                accountService,
                mockClient);
        when(accountService.getBinanceStocksModeForAccount("account-001"))
                .thenReturn(BrokerMode.PRODUCTION);
        BinanceStocksDisclaimerResponse disclaimer =
                new BinanceStocksDisclaimerResponse();
        set(disclaimer, "success", true);
        when(restClient.signDisclaimer(
                "account-001",
                BrokerMode.PRODUCTION))
                .thenReturn(disclaimer);
        BinanceStocksPlaceOrderResponse response =
                new BinanceStocksPlaceOrderResponse();
        set(response, "status", "S");
        set(response, "orderId", "order-001");
        when(restClient.placeOrder(
                anyString(),
                any(OrderRequest.class),
                any(BrokerMode.class)))
                .thenReturn(response);
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);

        PlaceOrderResult result = client.placeOrder("account-001", request);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getExternalOrderId()).isEqualTo("order-001");
        verify(configService).requireAccountMode(
                "BINANCE_STOCKS",
                BrokerMode.PRODUCTION);
        verify(restClient).signDisclaimer(
                "account-001",
                BrokerMode.PRODUCTION);
    }

    @Test
    void livePlaceOrderStopsWhenDisclaimerIsNotAccepted() {
        BinanceStocksProperties properties = new BinanceStocksProperties();
        properties.setTradingEnabled(true);
        BinanceStocksBrokerClient client = new BinanceStocksBrokerClient(
                properties,
                restClient,
                mapper,
                configService,
                accountService,
                mockClient);
        when(accountService.getBinanceStocksModeForAccount("account-001"))
                .thenReturn(BrokerMode.PRODUCTION);
        BinanceStocksDisclaimerResponse disclaimer =
                new BinanceStocksDisclaimerResponse();
        set(disclaimer, "success", false);
        when(restClient.signDisclaimer(
                "account-001",
                BrokerMode.PRODUCTION))
                .thenReturn(disclaimer);
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);

        PlaceOrderResult result = client.placeOrder("account-001", request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).contains("免责声明");
    }

    @Test
    void liveCancelAllOrdersUsesOfficialResponse() {
        BinanceStocksProperties properties = new BinanceStocksProperties();
        properties.setTradingEnabled(true);
        BinanceStocksBrokerClient client = new BinanceStocksBrokerClient(
                properties,
                restClient,
                mapper,
                configService,
                accountService,
                mockClient);
        when(accountService.getBinanceStocksModeForAccount("account-001"))
                .thenReturn(BrokerMode.PRODUCTION);
        BinanceStocksCancelAllResponse response =
                new BinanceStocksCancelAllResponse();
        set(response, "success", true);
        when(restClient.cancelAllOrders(
                "account-001",
                BrokerMode.PRODUCTION))
                .thenReturn(response);

        client.cancelAllOrders("account-001");

        verify(restClient).cancelAllOrders(
                "account-001",
                BrokerMode.PRODUCTION);
    }

    @Test
    void liveAccountSummaryUsesWalletBalance() {
        BinanceStocksProperties properties = new BinanceStocksProperties();
        BinanceStocksBrokerClient client = new BinanceStocksBrokerClient(
                properties,
                restClient,
                mapper,
                configService,
                accountService,
                mockClient);
        when(accountService.getBinanceStocksModeForAccount("account-001"))
                .thenReturn(BrokerMode.PRODUCTION);
        BinanceStocksWalletBalance[] balances =
                new BinanceStocksWalletBalance[] {new BinanceStocksWalletBalance()};
        when(restClient.getWalletBalances(
                "account-001",
                BrokerMode.PRODUCTION,
                "USDC",
                false))
                .thenReturn(balances);
        when(mapper.toAccountSummary("account-001", balances))
                .thenReturn(new BrokerAccountSummary(
                        "account-001",
                        "BINANCE_STOCKS",
                        java.math.BigDecimal.valueOf(1000),
                        java.math.BigDecimal.valueOf(1000),
                        java.math.BigDecimal.valueOf(1000)));
        when(restClient.getWalletBalances(
                "account-001",
                BrokerMode.PRODUCTION,
                "USDC",
                true))
                .thenReturn(balances);
        when(restClient.getTokenizedAssets(
                "account-001",
                BrokerMode.PRODUCTION))
                .thenReturn(new com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTokenizedAsset[0]);
        when(mapper.toPortfolio(
                eq("account-001"),
                eq(balances),
                any(com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTokenizedAsset[].class),
                any(java.util.Map.class)))
                .thenReturn(com.tradex.flashtrade.broker.dto.BrokerPortfolio.builder()
                        .accountId("account-001")
                        .brokerName("BINANCE_STOCKS")
                        .totalMarketValue(java.math.BigDecimal.ZERO)
                        .positions(java.util.List.of())
                        .build());

        BrokerAccountSummary result =
                client.getAccountSummary("account-001");

        assertThat(result.getCashBalance()).isEqualByComparingTo("1000");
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
