package com.tradex.flashtrade.broker.tastytrade;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.BrokerResponseDetails;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerWatchlistItem;
import com.tradex.flashtrade.broker.dto.BrokerWatchlist;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeBalances;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeWatchlist;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeWatchlistResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeCurrentEquitiesSession;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.UsEquityMarketHoursService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

@ExtendWith(MockitoExtension.class)
class TastytradeBrokerClientTest {

    @Mock
    private TastytradeProperties properties;
    @Mock
    private TastytradeRestClient restClient;
    @Mock
    private TastytradeMapper mapper;
    @Mock
    private BrokerConfigService configService;
    @Mock
    private BrokerAccountService accountService;
    @Mock
    private FlashTradeMockClient mockClient;
    @Mock
    private UsEquityMarketHoursService marketHours;

    private TastytradeBrokerClient client;

    @BeforeEach
    void setUp() {
        client = new TastytradeBrokerClient(
                properties, restClient, mapper, configService, accountService, mockClient,
                marketHours);
        lenient().when(accountService.getTastytradeModeForAccount(anyString())).thenReturn(BrokerMode.MOCK);
        lenient().when(properties.isOrderDryRunEnabled()).thenReturn(true);
    }

    @Test
    void mapsTastytradeCashBalanceAndEquityBuyingPowerToAccountSummary() {
        when(accountService.getTastytradeModeForAccount("account-1"))
                .thenReturn(BrokerMode.SANDBOX);
        TastytradeBalances balances = new TastytradeBalances();
        balances.setCashBalance(new BigDecimal("7218.997"));
        balances.setEquityBuyingPower(new BigDecimal("45657.048"));
        balances.setNetLiquidatingValue(new BigDecimal("32520.734"));
        when(restClient.getBalances("account-1", BrokerMode.SANDBOX))
                .thenReturn(balances);

        var summary = client.getAccountSummary("account-1");

        assertThat(summary.getCashBalance()).isEqualByComparingTo("7218.997");
        assertThat(summary.getBuyingPower()).isEqualByComparingTo("45657.048");
        assertThat(summary.getNetLiquidatingValue()).isEqualByComparingTo("32520.734");
    }

    @Test
    void mockOrderCanBeListedQueriedAndCancelledWithoutExternalCalls() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(3);
        request.setLimitPrice(new BigDecimal("185.50"));

        var result = PlaceOrderResult.builder()
                .success(true).externalOrderId("mock-order-1").message("accepted").build();
        BrokerOrder pending = BrokerOrder.builder()
                .externalOrderId("mock-order-1").symbol("AAPL").side("BUY")
                .quantity(BigDecimal.valueOf(3)).status("PENDING").build();
        BrokerOrder cancelled = BrokerOrder.builder()
                .externalOrderId("mock-order-1").symbol("AAPL").side("BUY")
                .quantity(BigDecimal.valueOf(3)).status("CANCELLED").build();
        when(mockClient.placeOrder("TASTYTRADE", "account-1", request)).thenReturn(result);
        when(mockClient.getOrders("TASTYTRADE", "account-1")).thenReturn(List.of(pending));
        when(mockClient.getOrders("TASTYTRADE", "account-2")).thenReturn(List.of());
        when(mockClient.getOrderStatus("TASTYTRADE", "account-1", "mock-order-1"))
                .thenReturn(pending, cancelled);

        var actualResult = client.placeOrder("account-1", request);

        assertThat(actualResult).isSameAs(result);
        List<BrokerOrder> listedOrders = client.getOrders("account-1");
        assertThat(listedOrders).hasSize(1);
        assertThat(listedOrders.get(0).getExternalOrderId()).isEqualTo(result.getExternalOrderId());
        assertThat(listedOrders.get(0).getStatus()).isEqualTo("PENDING");
        assertThat(listedOrders.get(0).getQuantity()).isEqualByComparingTo("3");
        assertThat(client.getOrderStatus("account-1", result.getExternalOrderId()).getStatus())
                .isEqualTo("PENDING");

        client.cancelOrder("account-1", result.getExternalOrderId());

        assertThat(client.getOrderStatus("account-1", result.getExternalOrderId()).getStatus())
                .isEqualTo("CANCELLED");
        assertThat(client.getOrders("account-2")).isEmpty();
        verify(mockClient).cancelOrder("TASTYTRADE", "account-1", "mock-order-1");
        verifyNoInteractions(restClient, mapper);
    }

    @Test
    void mockCloseAllReadsPositionsPreviewsAndSubmitsThroughMockClient() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("SPY");
        request.setSide(OrderSide.SELL);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.CLOSE);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(20);
        request.setTimeInForce("DAY");
        request.setClientOrderId("closeall-operation-symbol");
        BrokerPortfolio portfolio = BrokerPortfolio.builder()
                .accountId("account-1")
                .brokerName("TASTYTRADE")
                .positions(List.of(com.tradex.flashtrade.broker.dto.BrokerPosition.builder()
                        .symbol("SPY").quantity(BigDecimal.valueOf(20)).build()))
                .build();
        BrokerOrderPreview preview = new BrokerOrderPreview(
                true, "Received", BigDecimal.valueOf(2000), "CREDIT", List.of(), "accepted");
        PlaceOrderResult accepted = PlaceOrderResult.builder()
                .success(true).externalOrderId("tt-mock-order-1").build();
        when(mockClient.getPortfolio("TASTYTRADE", "account-1")).thenReturn(portfolio);
        when(mockClient.previewOrder("TASTYTRADE", "account-1", request)).thenReturn(preview);
        when(mockClient.placeOrder("TASTYTRADE", "account-1", request)).thenReturn(accepted);

        assertThat(client.getPortfolio("account-1")).isSameAs(portfolio);
        assertThat(client.previewOrder("account-1", request)).isSameAs(preview);
        assertThat(client.placeOrder("account-1", request)).isSameAs(accepted);

        verify(mockClient).getPortfolio("TASTYTRADE", "account-1");
        verify(mockClient).previewOrder("TASTYTRADE", "account-1", request);
        verify(mockClient).placeOrder("TASTYTRADE", "account-1", request);
        verifyNoInteractions(restClient, mapper);
    }

    @Test
    void automaticTimeInForceMapsInternalUsEquityWindows() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(marketHours.resolveCurrentWindowForOrder()).thenReturn(
                OrderValidityWindow.PRE_MARKET,
                OrderValidityWindow.REGULAR,
                OrderValidityWindow.POST_MARKET,
                OrderValidityWindow.OVERNIGHT);

        assertThat(client.resolveAutomaticTimeInForce(
                "account-1", orderRequest("LIMIT")))
                .isEqualTo("EXT");
        assertThat(client.resolveAutomaticTimeInForce(
                "account-1", orderRequest("LIMIT")))
                .isEqualTo("DAY");
        assertThat(client.resolveAutomaticTimeInForce(
                "account-1", orderRequest("LIMIT")))
                .isEqualTo("EXT");
        assertThat(client.resolveAutomaticTimeInForce(
                "account-1", orderRequest("LIMIT")))
                .isEqualTo("EXT OVERNIGHT");
        verifyNoInteractions(restClient);
    }

    @Test
    void orderValidityWindowUsesInternalMarketHours() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        var session = marketSession();
        when(restClient.getCurrentEquitiesSession("account-1", BrokerMode.SANDBOX))
                .thenReturn(session, session, session, session, session);
        when(marketHours.resolve(session)).thenReturn(
                OrderValidityWindow.PRE_MARKET,
                OrderValidityWindow.REGULAR,
                OrderValidityWindow.POST_MARKET,
                OrderValidityWindow.OVERNIGHT,
                OrderValidityWindow.UNAVAILABLE);

        assertThat(client.getOrderValidityWindow("account-1"))
                .isEqualTo(OrderValidityWindow.PRE_MARKET);
        assertThat(client.getOrderValidityWindow("account-1"))
                .isEqualTo(OrderValidityWindow.REGULAR);
        assertThat(client.getOrderValidityWindow("account-1"))
                .isEqualTo(OrderValidityWindow.POST_MARKET);
        assertThat(client.getOrderValidityWindow("account-1"))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(client.getOrderValidityWindow("account-1"))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
    }

    @Test
    void automaticTimeInForceDoesNotRejectWhenMarketWindowIsUnavailable() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(marketHours.resolveCurrentWindowForOrder()).thenReturn(OrderValidityWindow.UNAVAILABLE);

        assertThat(client.resolveAutomaticTimeInForce(
                "account-1", orderRequest("LIMIT")))
                .isEqualTo("DAY");
        verifyNoInteractions(restClient);
    }

    @Test
    void automaticTimeInForceDoesNotLocallyRejectOpeningMarketOrdersOutsideRegularSession() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(marketHours.resolveCurrentWindowForOrder()).thenReturn(OrderValidityWindow.OVERNIGHT);

        assertThat(client.resolveAutomaticTimeInForce(
                "account-1", orderRequest("MARKET")))
                .isEqualTo("EXT OVERNIGHT");
        verifyNoInteractions(restClient);
    }

    @Test
    void automaticTimeInForceDelegatesClosingMarketOrdersOutsideRegularSessionToBroker() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(marketHours.resolveCurrentWindowForOrder()).thenReturn(OrderValidityWindow.OVERNIGHT);
        OrderRequest request = orderRequest("MARKET");
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.CLOSE);

        assertThat(client.resolveAutomaticTimeInForce("account-1", request))
                .isEqualTo("EXT OVERNIGHT");
        verifyNoInteractions(restClient);
    }

    @Test
    void mockMarketWindowUsesLocalMarketHoursWithoutCallingTheBrokerSessionApi() {
        when(marketHours.resolveCurrentWindowForOrder())
                .thenReturn(OrderValidityWindow.UNAVAILABLE);

        assertThat(client.getOrderValidityWindow("account-1"))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);

        verify(marketHours).resolveCurrentWindowForOrder();
        verifyNoInteractions(restClient);
    }

    @Test
    void marketWindowDoesNotFallBackToLocalHoursWhenBrokerApiFails() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(restClient.getCurrentEquitiesSession("account-1", BrokerMode.SANDBOX))
                .thenThrow(new BusinessException(ErrorCode.BROKER_UNAVAILABLE, "market session unavailable"));

        assertThatThrownBy(() -> client.getOrderValidityWindow("account-1"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.BROKER_UNAVAILABLE);
        verifyNoInteractions(marketHours);
    }

    private OrderRequest orderRequest(String orderType) {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.valueOf(orderType));
        request.setQuantity(1);
        return request;
    }

    private TastytradeCurrentEquitiesSession marketSession() {
        return new TastytradeCurrentEquitiesSession(
                "Equity",
                new TastytradeCurrentEquitiesSession.Session(
                        Instant.parse("2026-12-11T09:00:00Z"),
                        Instant.parse("2026-12-11T14:30:00Z"),
                        Instant.parse("2026-12-11T21:00:00Z"),
                        Instant.parse("2026-12-12T01:00:00Z")),
                null,
                null);
    }

    @Test
    void mockIncrementalTradeSyncReadsAndFiltersTradesFromHttpMock() {
        var oldTrade = com.tradex.flashtrade.broker.dto.BrokerTrade.builder()
                .externalTradeId("trade-old")
                .tradedAt(java.time.LocalDateTime.of(2026, 1, 1, 0, 0))
                .build();
        var recentTrade = com.tradex.flashtrade.broker.dto.BrokerTrade.builder()
                .externalTradeId("trade-recent")
                .tradedAt(java.time.LocalDateTime.of(2026, 1, 3, 0, 0))
                .build();
        when(mockClient.getTrades("TASTYTRADE", "account-1"))
                .thenReturn(List.of(oldTrade, recentTrade));

        var result = client.getTradesSince("account-1", java.time.LocalDate.of(2026, 1, 2));

        assertThat(result).containsExactly(recentTrade);
        verify(mockClient).getTrades("TASTYTRADE", "account-1");
        verifyNoInteractions(restClient, mapper);
    }

    @Test
    void mockWatchlistReadsFromInternalMockService() {
        BrokerWatchlistItem item = new BrokerWatchlistItem("TASTYTRADE", "Main", "SPY");
        when(mockClient.getWatchlist("TASTYTRADE")).thenReturn(List.of(item));

        assertThat(client.supportsWatchlist("account-1")).isTrue();
        assertThat(client.getWatchlist("account-1")).containsExactly(item);

        verify(mockClient).getWatchlist("TASTYTRADE");
        verifyNoInteractions(restClient, mapper);
    }

    @Test
    void sandboxWatchlistSyncCreatesOnlyAfterReadAndConfirmsTheWrite() {
        when(accountService.getTastytradeModeForAccount("sandbox-account")).thenReturn(BrokerMode.SANDBOX);
        TastytradeWatchlistResponse empty = new TastytradeWatchlistResponse();
        empty.setData(List.of());
        TastytradeWatchlist remote = new TastytradeWatchlist();
        remote.setName("FlashTrade");
        remote.setSymbols(List.of("AAPL", "MSFT"));
        TastytradeWatchlistResponse verified = new TastytradeWatchlistResponse();
        verified.setData(List.of(remote));
        when(restClient.getWatchlist("sandbox-account", BrokerMode.SANDBOX))
                .thenReturn(empty, verified);

        assertThat(client.supportsWatchlistSync("sandbox-account")).isTrue();
        assertThat(client.upsertWatchlist(
                "sandbox-account", "FlashTrade", List.of("AAPL", "MSFT")))
                .isEqualTo(new BrokerWatchlist("FlashTrade", List.of("AAPL", "MSFT")));

        verify(restClient).createWatchlist(
                "sandbox-account", "FlashTrade", List.of("AAPL", "MSFT"), BrokerMode.SANDBOX);
        verify(restClient, never()).replaceWatchlist(
                anyString(), anyString(), org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void watchlistReplacementPreservesProviderGroupAndOrderingMetadata() {
        when(accountService.getTastytradeModeForAccount("sandbox-account")).thenReturn(BrokerMode.SANDBOX);
        TastytradeWatchlist existing = new TastytradeWatchlist();
        existing.setName("FlashTrade");
        existing.setGroupName("Core");
        existing.setOrderIndex(17);
        existing.setSymbols(List.of("AAPL", "MSFT"));
        TastytradeWatchlistResponse current = new TastytradeWatchlistResponse();
        current.setData(List.of(existing));
        TastytradeWatchlist saved = new TastytradeWatchlist();
        saved.setName("FlashTrade");
        saved.setSymbols(List.of("AAPL", "MSFT"));
        TastytradeWatchlistResponse verified = new TastytradeWatchlistResponse();
        verified.setData(List.of(saved));
        when(restClient.getWatchlist("sandbox-account", BrokerMode.SANDBOX))
                .thenReturn(current, verified);

        assertThat(client.upsertWatchlist(
                "sandbox-account", "FlashTrade", List.of("AAPL", "MSFT")))
                .isEqualTo(new BrokerWatchlist("FlashTrade", List.of("AAPL", "MSFT")));

        verify(restClient).replaceWatchlist(
                "sandbox-account", "FlashTrade", List.of("AAPL", "MSFT"),
                existing, BrokerMode.SANDBOX);
    }

    @Test
    void declaresSupportForAllBuySellOpenCloseActions() {
        for (OrderSide side : OrderSide.values()) {
            for (com.tradex.flashtrade.entity.PositionEffect effect
                    : com.tradex.flashtrade.entity.PositionEffect.values()) {
                assertThat(client.supportsOrderAction(side, effect)).isTrue();
            }
        }
    }

    @Test
    void mockCancelAndStatusRejectUnknownOrders() {
        doThrow(new BrokerApiException("FLASH_TRADE_MOCK", 404, "not found"))
                .when(mockClient).cancelOrder("TASTYTRADE", "account-1", "unknown-order");
        when(mockClient.getOrderStatus("TASTYTRADE", "account-1", "unknown-order"))
                .thenThrow(new BrokerApiException("FLASH_TRADE_MOCK", 404, "not found"));
        assertThatThrownBy(() -> client.cancelOrder("account-1", "unknown-order"))
                .isInstanceOf(BrokerApiException.class);
        assertThatThrownBy(() -> client.getOrderStatus("account-1", "unknown-order"))
                .isInstanceOf(BrokerApiException.class);

        verifyNoInteractions(restClient, mapper);
    }

    @Test
    void historicalBalanceSnapshotsAreUnavailableInMockMode() {
        assertThatThrownBy(() -> client.getBalanceSnapshots(
                "account-1",
                java.time.LocalDate.of(2026, 1, 2),
                com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay.EOD))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.BROKER_UNAVAILABLE);

        verifyNoInteractions(restClient, mapper);
    }

    @Test
    void liveOrderIsNotSubmittedWhenDryRunReturnsWarnings() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(restClient.previewOrder(
                anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new BrokerOrderPreview(
                        false, "Received", null, null, List.of("preflight warning"),
                        "账户购买力不足，请减少订单数量或检查账户资金"));
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);
        request.setLimitPrice(new BigDecimal("185.50"));

        var result = client.placeOrder("account-1", request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).isEqualTo(
                "账户购买力不足，请减少订单数量或检查账户资金");
        verify(restClient).previewOrder("account-1", request, BrokerMode.SANDBOX);
        verify(restClient, never()).placeOrder("account-1", request, BrokerMode.SANDBOX);
    }

    @Test
    void livePreviewReturnsBrokerMarketOrderRestrictionWithoutSubmittingOrder() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        BrokerResponseDetails responseDetails = new BrokerResponseDetails(
                422, "preflight_check_failure", "preflight failed",
                List.of("code=invalid_price, message=invalid limit price"), List.of(),
                "provider-request-422", "unavailable");
        when(restClient.previewOrder(
                anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new BrokerApiException(
                        "TASTYTRADE", 422, "美股开盘期间才能提交开仓市价单", responseDetails));
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);

        PlaceOrderResult result = client.placeOrder("account-1", request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.isOutcomeUnknown()).isFalse();
        assertThat(result.isOrderNotSubmitted()).isTrue();
        assertThat(result.getResponseDetails()).isEqualTo(responseDetails);
        assertThat(result.getMessage())
                .isEqualTo("美股开盘期间才能提交开仓市价单");
        verify(restClient).previewOrder("account-1", request, BrokerMode.SANDBOX);
        verify(restClient, never()).placeOrder(
                "account-1", request, BrokerMode.SANDBOX);
    }

    @Test
    void livePreviewServerFailureSaysOrderWasNotSubmitted() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(restClient.previewOrder(
                anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new BusinessException(
                        ErrorCode.BROKER_UNAVAILABLE, "Tastytrade 服务暂时不可用"));
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);

        PlaceOrderResult result = client.placeOrder("account-1", request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.isOutcomeUnknown()).isFalse();
        assertThat(result.getMessage())
                .isEqualTo("券商预检服务暂时不可用，订单未提交，请稍后重试");
        verify(restClient, never()).placeOrder(
                "account-1", request, BrokerMode.SANDBOX);
    }

    @Test
    void connectionFailureBeforeOrderSendIsDefinitiveButReadTimeoutIsUnknown() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(restClient.previewOrder(
                anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new BrokerOrderPreview(true, "Received", null, null, List.of(), "accepted"));
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);
        when(restClient.placeOrder(
                anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new WebClientRequestException(
                        new ConnectException("Connection refused"),
                        HttpMethod.POST,
                        URI.create("https://broker.example/orders"),
                        HttpHeaders.EMPTY))
                .thenThrow(new WebClientRequestException(
                        new SocketTimeoutException("Read timed out"),
                        HttpMethod.POST,
                        URI.create("https://broker.example/orders"),
                        HttpHeaders.EMPTY));

        PlaceOrderResult result = client.placeOrder("account-1", request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.isOutcomeUnknown()).isFalse();
        assertThat(result.getMessage()).isEqualTo("未能连接到券商，订单未发送，请稍后重试");
        assertThatThrownBy(() -> client.placeOrder("account-1", request))
                .isInstanceOf(WebClientRequestException.class);
    }

    @Test
    void liveOrderRunsDryRunBeforeSubmission() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(restClient.previewOrder(
                anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new BrokerOrderPreview(true, "Received", null, null, List.of(), "Preview accepted"));
        var providerOrder = new com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder();
        providerOrder.setId("provider-order-1");
        providerOrder.setStatus("Routed");
        var expectedResult = PlaceOrderResult.builder()
                .success(true).externalOrderId("provider-order-1").message("accepted").build();
        when(restClient.placeOrder(anyString(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenReturn(providerOrder);
        when(mapper.toPlaceOrderResult(providerOrder)).thenReturn(expectedResult);
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);
        request.setLimitPrice(new BigDecimal("185.50"));

        var result = client.placeOrder("account-1", request);

        assertThat(result).isSameAs(expectedResult);
        var inOrder = inOrder(restClient, mapper);
        inOrder.verify(restClient).previewOrder("account-1", request, BrokerMode.SANDBOX);
        inOrder.verify(restClient).placeOrder("account-1", request, BrokerMode.SANDBOX);
        inOrder.verify(mapper).toPlaceOrderResult(providerOrder);
        verify(properties, never()).isOrderDryRunEnabled();
    }

    @Test
    void sandboxOrderAlwaysRunsDryRun() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(restClient.previewOrder(
                eq("account-1"), org.mockito.ArgumentMatchers.any(), eq(BrokerMode.SANDBOX)))
                .thenReturn(new BrokerOrderPreview(true, "Received", null, null, List.of(), "Preview accepted"));
        var providerOrder = new com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder();
        providerOrder.setId("provider-order-1");
        var expectedResult = PlaceOrderResult.builder()
                .success(true).externalOrderId("provider-order-1").message("accepted").build();
        when(restClient.placeOrder(anyString(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenReturn(providerOrder);
        when(mapper.toPlaceOrderResult(providerOrder)).thenReturn(expectedResult);
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);

        assertThat(client.placeOrder("account-1", request)).isSameAs(expectedResult);

        var inOrder = inOrder(restClient, mapper);
        inOrder.verify(restClient).previewOrder("account-1", request, BrokerMode.SANDBOX);
        inOrder.verify(restClient).placeOrder("account-1", request, BrokerMode.SANDBOX);
        inOrder.verify(mapper).toPlaceOrderResult(providerOrder);
    }

    @Test
    void complexOrderIsNotSubmittedWhenDryRunIsRejected() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        when(restClient.previewComplexOrder(
                anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new BrokerOrderPreview(
                        false, "Rejected", null, null, List.of(), "Preview rejected"));
        var request = new com.tradex.flashtrade.broker.dto.ComplexOrderRequest();

        var result = client.placeComplexOrder("account-1", request);

        assertThat(result.isSuccess()).isFalse();
        verify(restClient).previewComplexOrder("account-1", request, BrokerMode.SANDBOX);
        verify(restClient, never()).placeComplexOrder(
                "account-1", request, BrokerMode.SANDBOX);
    }

    @Test
    void sandboxComplexOrderAlwaysRunsDryRun() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        var request = new com.tradex.flashtrade.broker.dto.ComplexOrderRequest();
        when(restClient.previewComplexOrder(
                "account-1", request, BrokerMode.SANDBOX))
                .thenReturn(new BrokerOrderPreview(true, "Received", null, null, List.of(), "Preview accepted"));
        var providerOrder = new com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder();
        providerOrder.setId("provider-complex-order-1");
        var expectedResult = PlaceOrderResult.builder()
                .success(true).externalOrderId("provider-complex-order-1").message("accepted").build();
        when(restClient.placeComplexOrder(
                "account-1", request, BrokerMode.SANDBOX)).thenReturn(providerOrder);
        when(mapper.toPlaceOrderResult(providerOrder)).thenReturn(expectedResult);

        assertThat(client.placeComplexOrder("account-1", request)).isSameAs(expectedResult);

        var inOrder = inOrder(restClient, mapper);
        inOrder.verify(restClient).previewComplexOrder("account-1", request, BrokerMode.SANDBOX);
        inOrder.verify(restClient).placeComplexOrder("account-1", request, BrokerMode.SANDBOX);
        inOrder.verify(mapper).toPlaceOrderResult(providerOrder);
        verify(properties, never()).isOrderDryRunEnabled();
    }

    @Test
    void riskReducingTradingStatusIsExposedAsRestricted() {
        when(accountService.getTastytradeModeForAccount("account-1")).thenReturn(BrokerMode.SANDBOX);
        var providerStatus = new com.tradex.flashtrade.broker.tastytrade.dto.TastytradeTradingStatus();
        providerStatus.setRiskReducingOnly(true);
        when(restClient.getTradingStatus("account-1", BrokerMode.SANDBOX)).thenReturn(providerStatus);

        var status = client.getTradingStatus("account-1");

        assertThat(status.isClosingOnly()).isTrue();
    }

    @Test
    void mockPreviewReplaceAndComplexOrderAreSupported() {
        OrderRequest original = new OrderRequest();
        original.setSymbol("AAPL");
        original.setSide(com.tradex.flashtrade.entity.OrderSide.BUY);
        original.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        original.setOrderType(OrderRequest.OrderType.LIMIT);
        original.setQuantity(2);
        original.setLimitPrice(new BigDecimal("185.50"));

        var expectedPreview = new BrokerOrderPreview(true, "Received", new BigDecimal("371.00"),
                "DEBIT", List.of(), "Mock order preview accepted");
        when(mockClient.previewOrder("TASTYTRADE", "account-1", original)).thenReturn(expectedPreview);
        var preview = client.previewOrder("account-1", original);
        assertThat(preview.isValid()).isTrue();
        assertThat(preview.getStatus()).isEqualTo("Received");

        var placed = PlaceOrderResult.builder()
                .success(true).externalOrderId("mock-order-1").build();
        when(mockClient.placeOrder("TASTYTRADE", "account-1", original)).thenReturn(placed);
        when(mockClient.replaceOrder("TASTYTRADE", "account-1", "mock-order-1", original))
                .thenReturn(placed);
        var actualPlaced = client.placeOrder("account-1", original);
        var replacement = client.replaceOrder("account-1", actualPlaced.getExternalOrderId(), original);
        assertThat(replacement.isSuccess()).isTrue();
        assertThat(replacement.getExternalOrderId()).isEqualTo(actualPlaced.getExternalOrderId());

        var complexRequest = new com.tradex.flashtrade.broker.dto.ComplexOrderRequest();
        complexRequest.setType("OTOCO");
        var trigger = new com.tradex.flashtrade.broker.dto.ComplexOrderRequest.ComplexOrderLeg();
        var leg = new com.tradex.flashtrade.broker.dto.ComplexOrderRequest.ComplexLeg();
        leg.setInstrumentType("Equity");
        leg.setSymbol("AAPL");
        leg.setAction("Buy to Open");
        leg.setQuantity(1);
        trigger.setLegs(new ArrayList<>(List.of(leg)));
        complexRequest.setTriggerOrder(trigger);

        var exitLeg = new com.tradex.flashtrade.broker.dto.ComplexOrderRequest.ComplexLeg();
        exitLeg.setInstrumentType("Equity");
        exitLeg.setSymbol("AAPL");
        exitLeg.setAction("Sell to Close");
        exitLeg.setQuantity(1);
        var exit = new com.tradex.flashtrade.broker.dto.ComplexOrderRequest.ComplexOrderLeg();
        exit.setLegs(new ArrayList<>(List.of(exitLeg)));
        complexRequest.setOrders(new ArrayList<>(List.of(exit)));

        var expectedComplex = PlaceOrderResult.builder().success(true)
                .externalOrderId("complex-order-1").build();
        when(mockClient.placeComplexOrder("TASTYTRADE", "account-1", complexRequest))
                .thenReturn(expectedComplex);
        var complex = client.placeComplexOrder("account-1", complexRequest);
        assertThat(complex.isSuccess()).isTrue();
        assertThat(complex.getExternalOrderId()).isEqualTo("complex-order-1");
        client.cancelComplexOrder("account-1", complex.getExternalOrderId());
        verifyNoInteractions(restClient, mapper);
    }
}
