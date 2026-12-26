package com.tradex.flashtrade.broker.tradier;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
import com.tradex.flashtrade.broker.tradier.config.TradierProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.UsEquityMarketHoursService;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TradierBrokerClientTest {

    @Mock
    private TradierRestClient restClient;
    @Mock
    private BrokerConfigService brokerConfigService;
    @Mock
    private BrokerAccountService brokerAccountService;
    @Mock
    private FlashTradeMockClient mockClient;
    @Mock
    private UsEquityMarketHoursService marketHours;

    private TradierBrokerClient client;
    private TradierProperties properties;

    @BeforeEach
    void setUp() {
        properties = new TradierProperties();
        client = new TradierBrokerClient(
                restClient, brokerConfigService, brokerAccountService,
                mockClient, properties, marketHours);
    }

    @Test
    void mapsMarginAccountCashAndStockBuyingPower() throws Exception {
        when(brokerAccountService.getTradierModeForAccount("tradier-sandbox"))
                .thenReturn(BrokerMode.SANDBOX);
        when(restClient.getBalances("tradier-sandbox")).thenReturn(
                new ObjectMapper().readTree("""
                        {
                          "balances": {
                            "total_cash": "1200.00",
                            "total_equity": "5000.00",
                            "cash": {"cash_available": "900.00"},
                            "margin": {
                              "stock_buying_power": "4400.00",
                              "option_buying_power": "2400.00"
                            }
                          }
                        }
                        """));

        BrokerAccountSummary summary = client.getAccountSummary("tradier-sandbox");

        assertThat(summary.getCashBalance()).isEqualByComparingTo("1200.00");
        assertThat(summary.getBuyingPower()).isEqualByComparingTo("4400.00");
        assertThat(summary.getNetLiquidatingValue()).isEqualByComparingTo("5000.00");
    }

    @Test
    void usesAvailableCashAsBuyingPowerOnlyWhenMarginObjectIsAbsent() throws Exception {
        when(brokerAccountService.getTradierModeForAccount("tradier-cash"))
                .thenReturn(BrokerMode.SANDBOX);
        when(restClient.getBalances("tradier-cash")).thenReturn(
                new ObjectMapper().readTree("""
                        {
                          "balances": {
                            "total_cash": "1200.00",
                            "cash": {"cash_available": "900.00"}
                          }
                        }
                        """));

        BrokerAccountSummary summary = client.getAccountSummary("tradier-cash");

        assertThat(summary.getCashBalance()).isEqualByComparingTo("1200.00");
        assertThat(summary.getBuyingPower()).isEqualByComparingTo("900.00");
    }

    @Test
    void doesNotUseCashAvailableWhenMarginBuyingPowerIsMissing() throws Exception {
        when(brokerAccountService.getTradierModeForAccount("tradier-sandbox"))
                .thenReturn(BrokerMode.SANDBOX);
        when(restClient.getBalances("tradier-sandbox")).thenReturn(
                new ObjectMapper().readTree("""
                        {
                          "balances": {
                            "total_cash": "1200.00",
                            "cash": {"cash_available": "900.00"},
                            "margin": {}
                          }
                        }
                        """));

        BrokerAccountSummary summary = client.getAccountSummary("tradier-sandbox");

        assertThat(summary.getCashBalance()).isEqualByComparingTo("1200.00");
        assertThat(summary.getBuyingPower()).isNull();
    }

    @Test
    void mapsTradierMarketClockStates() throws Exception {
        Map<String, OrderValidityWindow> states = Map.of(
                "premarket", OrderValidityWindow.PRE_MARKET,
                "open", OrderValidityWindow.REGULAR,
                "postmarket", OrderValidityWindow.POST_MARKET,
                "closed", OrderValidityWindow.UNAVAILABLE);
        ObjectMapper mapper = new ObjectMapper();
        for (Map.Entry<String, OrderValidityWindow> entry : states.entrySet()) {
            String accountId = "tradier-" + entry.getKey();
            when(brokerAccountService.getTradierModeForAccount(accountId))
                    .thenReturn(BrokerMode.SANDBOX);
            when(restClient.getMarketClock(accountId)).thenReturn(
                    mapper.readTree("""
                            {"clock":{"state":"%s"}}
                            """.formatted(entry.getKey())));

            assertThat(client.getOrderValidityWindow(accountId))
                    .isEqualTo(entry.getValue());
        }
    }

    @Test
    void rejectsUnknownTradierMarketClockState() throws Exception {
        when(brokerAccountService.getTradierModeForAccount("tradier-sandbox"))
                .thenReturn(BrokerMode.SANDBOX);
        when(restClient.getMarketClock("tradier-sandbox")).thenReturn(
                new ObjectMapper().readTree("""
                        {"clock":{"state":"halted"}}
                        """));

        assertThatThrownBy(() -> client.getOrderValidityWindow("tradier-sandbox"))
                .isInstanceOf(BrokerApiException.class);
    }

    @Test
    void mockMarketWindowUsesSharedMarketHoursWithoutBrokerRequest() {
        when(brokerAccountService.getTradierModeForAccount("tradier-mock"))
                .thenReturn(BrokerMode.MOCK);
        when(marketHours.resolveCurrentWindowForOrder())
                .thenReturn(OrderValidityWindow.REGULAR);

        assertThat(client.getOrderValidityWindow("tradier-mock"))
                .isEqualTo(OrderValidityWindow.REGULAR);
        verifyNoInteractions(restClient);
    }

    @Test
    void mockPortfolioDoesNotCallTradierRest() {
        when(brokerAccountService.getTradierModeForAccount("tradier-1"))
                .thenReturn(BrokerMode.MOCK);
        BrokerPortfolio portfolio = BrokerPortfolio.builder()
                .accountId("tradier-1")
                .brokerName("TRADIER")
                .positions(List.of())
                .build();
        when(mockClient.getPortfolio("TRADIER", "tradier-1")).thenReturn(portfolio);

        assertThat(client.getPortfolio("tradier-1")).isSameAs(portfolio);
        verify(mockClient).getPortfolio("TRADIER", "tradier-1");
        verifyNoInteractions(restClient);
    }

    @Test
    void mockOrdersTradesAndWatchlistUseSharedMockClient() {
        when(brokerAccountService.getTradierModeForAccount("tradier-1"))
                .thenReturn(BrokerMode.MOCK);
        when(mockClient.getOrders("TRADIER", "tradier-1"))
                .thenReturn(List.of());
        when(mockClient.getTrades("TRADIER", "tradier-1"))
                .thenReturn(List.of());
        when(mockClient.getWatchlist("TRADIER"))
                .thenReturn(List.of());

        assertThat(client.getOrders("tradier-1")).isEmpty();
        assertThat(client.getTrades("tradier-1")).isEmpty();
        assertThat(client.getWatchlist("tradier-1")).isEmpty();
        verify(mockClient).getOrders("TRADIER", "tradier-1");
        verify(mockClient).getTrades("TRADIER", "tradier-1");
        verify(mockClient).getWatchlist("TRADIER");
        verifyNoInteractions(restClient);
    }

    @Test
    void mockPlaceReplaceAndCancelUseSharedMockClient() {
        when(brokerAccountService.getTradierModeForAccount("tradier-1"))
                .thenReturn(BrokerMode.MOCK);
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(10);
        request.setLimitPrice(java.math.BigDecimal.valueOf(185.25));
        request.setTimeInForce("DAY");
        PlaceOrderResult placed = PlaceOrderResult.builder()
                .success(true)
                .externalOrderId("tradier-ord-1")
                .build();
        when(mockClient.placeOrder("TRADIER", "tradier-1", request)).thenReturn(placed);
        when(mockClient.replaceOrder("TRADIER", "tradier-1", "tradier-ord-1", request))
                .thenReturn(placed);

        assertThat(client.placeOrder("tradier-1", request)).isSameAs(placed);
        assertThat(client.replaceOrder("tradier-1", "tradier-ord-1", request))
                .isSameAs(placed);
        client.cancelOrder("tradier-1", "tradier-ord-1");

        verify(mockClient).placeOrder("TRADIER", "tradier-1", request);
        verify(mockClient).replaceOrder("TRADIER", "tradier-1", "tradier-ord-1", request);
        verify(mockClient).cancelOrder("TRADIER", "tradier-1", "tradier-ord-1");
        verifyNoInteractions(restClient);
    }

    @Test
    void mockBatchMarketDataUsesMockEnvironment() {
        when(brokerAccountService.getTradierModeForAccount("tradier-1"))
                .thenReturn(BrokerMode.MOCK);

        Map<String, MarketData> quotes =
                client.getBatchMarketData("tradier-1", List.of("AAPL"));

        assertThat(quotes).containsKey("AAPL");
        assertThat(quotes.get("AAPL").getSource()).isEqualTo("TRADIER_MOCK");
        assertThat(quotes.get("AAPL").getEnvironment()).isEqualTo("MOCK");
        verifyNoInteractions(restClient);
    }

    @Test
    void productionTradeIsBlockedUntilExplicitlyEnabled() {
        when(brokerAccountService.getTradierModeForAccount("tradier-prod"))
                .thenReturn(BrokerMode.PRODUCTION);
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);
        request.setLimitPrice(java.math.BigDecimal.valueOf(195.30));

        assertThatThrownBy(() -> client.placeOrder("tradier-prod", request))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(
                        ((BusinessException) error).getErrorCode())
                        .isEqualTo(ErrorCode.BROKER_UNAVAILABLE));
        verifyNoInteractions(mockClient, restClient);
    }

    @Test
    void sandboxTradeRemainsAllowedWithoutProductionSwitch() {
        when(brokerAccountService.getTradierModeForAccount("tradier-sandbox"))
                .thenReturn(BrokerMode.SANDBOX);
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);
        request.setLimitPrice(java.math.BigDecimal.valueOf(195.30));

        client.placeOrder("tradier-sandbox", request);

        verify(restClient).placeOrder(
                org.mockito.ArgumentMatchers.eq("tradier-sandbox"),
                org.mockito.ArgumentMatchers.any());
    }
}
