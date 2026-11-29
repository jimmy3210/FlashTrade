package com.tradex.flashtrade.broker.tastytrade;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerWatchlistItem;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.mock.FlashTradeMockClient;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.service.BrokerConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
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
    private FlashTradeMockClient mockClient;

    private TastytradeBrokerClient client;

    @BeforeEach
    void setUp() {
        client = new TastytradeBrokerClient(properties, restClient, mapper, configService, mockClient);
        lenient().when(configService.getEffectiveMode(anyString())).thenReturn(BrokerMode.MOCK);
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
    void accountDiscoveryIsDisabledInMockMode() {
        assertThatThrownBy(() -> client.getCustomerAccounts())
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.BROKER_UNAVAILABLE);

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
        when(configService.getEffectiveMode(anyString())).thenReturn(BrokerMode.SANDBOX);
        when(restClient.previewOrder(
                anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new BrokerOrderPreview(
                        false, "Received", null, null, List.of("preflight warning"), "Preview rejected"));
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(com.tradex.flashtrade.entity.PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(1);
        request.setLimitPrice(new BigDecimal("185.50"));

        var result = client.placeOrder("account-1", request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getMessage()).isEqualTo("Preview rejected");
        verify(restClient).previewOrder("account-1", request, BrokerMode.SANDBOX);
        verify(restClient, never()).placeOrder("account-1", request, BrokerMode.SANDBOX);
    }

    @Test
    void liveOrderRunsDryRunBeforeSubmission() {
        when(configService.getEffectiveMode(anyString())).thenReturn(BrokerMode.SANDBOX);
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
    }

    @Test
    void complexOrderIsNotSubmittedWhenDryRunIsRejected() {
        when(configService.getEffectiveMode(anyString())).thenReturn(BrokerMode.SANDBOX);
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
    void riskReducingTradingStatusIsExposedAsRestricted() {
        when(configService.getEffectiveMode(anyString())).thenReturn(BrokerMode.SANDBOX);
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
