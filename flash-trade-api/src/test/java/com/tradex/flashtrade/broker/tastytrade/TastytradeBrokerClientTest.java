package com.tradex.flashtrade.broker.tastytrade;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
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

    private TastytradeBrokerClient client;

    @BeforeEach
    void setUp() {
        client = new TastytradeBrokerClient(properties, restClient, mapper, configService);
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

        var result = client.placeOrder("account-1", request);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getExternalOrderId()).startsWith("TT-MOCK-");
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
        assertThatThrownBy(() -> client.cancelOrder("account-1", "unknown-order"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThatThrownBy(() -> client.getOrderStatus("account-1", "unknown-order"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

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

        var preview = client.previewOrder("account-1", original);
        assertThat(preview.isValid()).isTrue();
        assertThat(preview.getStatus()).isEqualTo("Received");

        var placed = client.placeOrder("account-1", original);
        var replacement = client.replaceOrder("account-1", placed.getExternalOrderId(), original);
        assertThat(replacement.isSuccess()).isTrue();
        assertThat(replacement.getExternalOrderId()).isEqualTo(placed.getExternalOrderId());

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

        var complex = client.placeComplexOrder("account-1", complexRequest);
        assertThat(complex.isSuccess()).isTrue();
        assertThat(complex.getExternalOrderId()).startsWith("TT-COMPLEX-");
        client.cancelComplexOrder("account-1", complex.getExternalOrderId());
        verifyNoInteractions(restClient, mapper);
    }
}
