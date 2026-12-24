package com.tradex.flashtrade.broker.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;

import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.MarketDataService;

import java.math.BigDecimal;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlashTradeMockClientTest {

    private static final String MOCK_BASE_URL = "http://mock.test";

    private MockRestServiceServer server;
    private RestClient.Builder builder;
    private FlashTradeMockClient client;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new FlashTradeMockClient(builder, MOCK_BASE_URL);
    }

    @Test
    void mapsPortfolioAndWatchlistResponses() {
        server.expect(requestTo(MOCK_BASE_URL + "/mock/SCHWAB/accounts/account-1/positions"))
                .andRespond(withSuccess("""
                        [{"symbol":"AAPL","quantity":2,"price":100.0,"marketValue":200.0}]
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(MOCK_BASE_URL + "/mock/SCHWAB/watchlist"))
                .andRespond(withSuccess("""
                        [{"symbol":"MSFT","name":"Microsoft","price":400.0,"changePercent":1.2}]
                        """, MediaType.APPLICATION_JSON));

        var portfolio = client.getPortfolio("SCHWAB", "account-1");
        var watchlist = client.getWatchlist("SCHWAB");

        assertThat(portfolio.getAccountId()).isEqualTo("account-1");
        assertThat(portfolio.getTotalMarketValue()).isEqualByComparingTo("200.0");
        assertThat(portfolio.getPositions()).singleElement()
                .satisfies(position -> assertThat(position.getSymbol()).isEqualTo("AAPL"));
        assertThat(watchlist).singleElement()
                .satisfies(item -> assertThat(item.getSymbol()).isEqualTo("MSFT"));
        server.verify();
    }

    @Test
    void preservesNegativePositionQuantitiesFromTheMockBroker() {
        server.expect(requestTo(MOCK_BASE_URL + "/mock/TASTYTRADE/accounts/account-1/positions"))
                .andRespond(withSuccess("""
                        [{"symbol":"SPY","quantity":-13,"price":428.95,"marketValue":-5576.35}]
                        """, MediaType.APPLICATION_JSON));

        var portfolio = client.getPortfolio("TASTYTRADE", "account-1");

        assertThat(portfolio.getPositions()).singleElement()
                .satisfies(position -> {
                    assertThat(position.getSymbol()).isEqualTo("SPY");
                    assertThat(position.getQuantity()).isEqualByComparingTo("-13");
                });
        server.verify();
    }

    @Test
    void submitsOrderAndMapsOrderResponse() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(2);
        request.setLimitPrice(new java.math.BigDecimal("100.25"));
        request.setTimeInForce("DAY");
        request.setClientOrderId("api-order-1");

        server.expect(requestTo(MOCK_BASE_URL + "/mock/TASTYTRADE/accounts/account-1/orders"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {
                          "symbol":"AAPL",
                          "side":"BUY",
                          "orderType":"LIMIT",
                          "quantity":2,
                          "limitPrice":100.25,
                          "positionEffect":"OPEN",
                          "timeInForce":"DAY",
                          "stopPrice":null,
                          "clientOrderId":"api-order-1",
                          "marketExecutionPrice":null
                        }
                        """))
                .andRespond(withSuccess("""
                        {
                          "id":"order-1",
                          "symbol":"AAPL",
                          "side":"BUY",
                          "orderType":"LIMIT",
                          "quantity":2,
                          "limitPrice":100.25,
                          "status":"PENDING",
                          "filledQuantity":0,
                          "positionEffect":"OPEN",
                          "timeInForce":"DAY",
                          "clientOrderId":"api-order-1"
                        }
                        """, MediaType.APPLICATION_JSON));

        PlaceOrderResult result = client.placeOrder("TASTYTRADE", "account-1", request);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getExternalOrderId()).isEqualTo("order-1");
        assertThat(result.getOrderStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(result.getFilledQuantity()).isEqualByComparingTo("0");
        server.verify();
    }

    @Test
    void mapsMockPartialFillStateAndExecutionQuantity() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("SPY");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(10);
        request.setTimeInForce("DAY");
        request.setClientOrderId("partial-order-1");
        server.expect(requestTo(MOCK_BASE_URL + "/mock/TASTYTRADE/accounts/account-1/orders"))
                .andExpect(content().json("""
                        {
                          "clientOrderId":"partial-order-1",
                          "marketExecutionPrice":585.26
                        }
                        """))
                .andRespond(withSuccess("""
                        {
                          "id":"order-partial",
                          "symbol":"SPY",
                          "side":"BUY",
                          "orderType":"MARKET",
                          "quantity":10,
                          "filledQuantity":4,
                          "averageFillPrice":585.25,
                          "status":"PARTIALLY_FILLED",
                          "positionEffect":"OPEN",
                          "timeInForce":"DAY",
                          "clientOrderId":"partial-order-1",
                          "filledAt":"2026-11-29T10:00:00"
                        }
                        """, MediaType.APPLICATION_JSON));

        PlaceOrderResult result = client.placeOrder(
                "TASTYTRADE", "account-1", request, new java.math.BigDecimal("585.26"));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getOrderStatus()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(result.getFilledQuantity()).isEqualByComparingTo("4");
        assertThat(result.getAverageFillPrice()).isEqualByComparingTo("585.25");
        assertThat(result.getFilledAt()).isEqualTo(
                java.time.LocalDateTime.parse("2026-11-29T10:00:00"));
        server.verify();
    }

    @Test
    void preservesRejectedMockOrderIdAndFailureStatus() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("SPY");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);
        request.setClientOrderId("rejected-order-1");
        server.expect(requestTo(MOCK_BASE_URL + "/mock/TASTYTRADE/accounts/account-1/orders"))
                .andRespond(withSuccess("""
                        {
                          "id":"order-rejected",
                          "symbol":"SPY",
                          "side":"BUY",
                          "orderType":"MARKET",
                          "quantity":1,
                          "filledQuantity":0,
                          "status":"REJECTED"
                        }
                        """, MediaType.APPLICATION_JSON));

        PlaceOrderResult result = client.placeOrder(
                "TASTYTRADE", "account-1", request, new java.math.BigDecimal("585.26"));

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getExternalOrderId()).isEqualTo("order-rejected");
        assertThat(result.getOrderStatus()).isEqualTo(OrderStatus.REJECTED);
        server.verify();
    }

    @Test
    void mapsMockFilledQuantityIntoTheBrokerOrder() {
        server.expect(requestTo(MOCK_BASE_URL + "/mock/TASTYTRADE/accounts/account-1/orders"))
                .andRespond(withSuccess("""
                        [{
                          "id":"order-1",
                          "symbol":"SPY",
                          "side":"BUY",
                          "orderType":"LIMIT",
                          "quantity":10,
                          "filledQuantity":4,
                          "limitPrice":500.0,
                          "averageFillPrice":499.75,
                          "status":"PARTIALLY_FILLED",
                          "clientOrderId":"local-123"
                        }]
                        """, MediaType.APPLICATION_JSON));

        var orders = client.getOrders("TASTYTRADE", "account-1");

        assertThat(orders).singleElement().satisfies(order -> {
            assertThat(order.getStatus()).isEqualTo("PARTIALLY_FILLED");
            assertThat(order.getFilledQuantity()).isEqualByComparingTo("4");
            assertThat(order.getAverageFillPrice()).isEqualByComparingTo("499.75");
            assertThat(order.getClientOrderId()).isEqualTo("local-123");
        });
        server.verify();
    }

    @Test
    void obtainsDirectionalQuoteAndCarriesClientOrderIdForMarketOrders() {
        MarketDataService marketDataService = mock(MarketDataService.class);
        when(marketDataService.get("SPY")).thenReturn(Optional.of(
                MarketData.builder()
                        .symbol("SPY")
                        .bidPrice(new BigDecimal("585.25"))
                        .askPrice(new BigDecimal("585.27"))
                        .build()));
        client = new FlashTradeMockClient(builder, MOCK_BASE_URL, marketDataService);

        OrderRequest buy = marketRequest("BUY", "buy-client-id");
        OrderRequest sell = marketRequest("SELL", "sell-client-id");
        server.expect(requestTo(MOCK_BASE_URL + "/mock/TASTYTRADE/accounts/account-1/orders"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {
                          "clientOrderId":"buy-client-id",
                          "marketExecutionPrice":585.27
                        }
                        """))
                .andRespond(withSuccess("""
                        {
                          "id":"buy-order",
                          "symbol":"SPY",
                          "side":"BUY",
                          "orderType":"MARKET",
                          "quantity":1,
                          "filledQuantity":1,
                          "averageFillPrice":585.27,
                          "status":"FILLED",
                          "clientOrderId":"buy-client-id"
                        }
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(MOCK_BASE_URL + "/mock/TASTYTRADE/accounts/account-1/orders"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {
                          "clientOrderId":"sell-client-id",
                          "marketExecutionPrice":585.25
                        }
                        """))
                .andRespond(withSuccess("""
                        {
                          "id":"sell-order",
                          "symbol":"SPY",
                          "side":"SELL",
                          "orderType":"MARKET",
                          "quantity":1,
                          "filledQuantity":1,
                          "averageFillPrice":585.25,
                          "status":"FILLED",
                          "clientOrderId":"sell-client-id"
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.placeOrder("TASTYTRADE", "account-1", buy).getAverageFillPrice())
                .isEqualByComparingTo("585.27");
        assertThat(client.placeOrder("TASTYTRADE", "account-1", sell).getAverageFillPrice())
                .isEqualByComparingTo("585.25");
        server.verify();
    }

    @Test
    void doesNotSendMarketOrderWhenNoValidQuoteIsCached() {
        MarketDataService marketDataService = mock(MarketDataService.class);
        when(marketDataService.get("SPY")).thenReturn(Optional.empty());
        client = new FlashTradeMockClient(builder, MOCK_BASE_URL, marketDataService);

        assertThatThrownBy(() -> client.placeOrder(
                "TASTYTRADE", "account-1", marketRequest("SELL", "sell-client-id")))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_NOT_SENT);
        server.verify();
    }

    @Test
    void mapsHttpErrorsAndTransportFailuresToExplicitBrokerErrors() {
        server.expect(requestTo(MOCK_BASE_URL + "/mock/SCHWAB/accounts/account-1/orders"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"MOCK_VALIDATION_ERROR\"}"));

        assertThatThrownBy(() -> client.getOrders("SCHWAB", "account-1"))
                .isInstanceOf(BrokerApiException.class)
                .satisfies(exception -> {
                    BrokerApiException brokerException = (BrokerApiException) exception;
                    assertThat(brokerException.getStatusCode()).isEqualTo(400);
                    assertThat(brokerException.getMessage())
                            .isEqualTo("Internal mock service rejected the broker request");
                });
        server.verify();

        RestClient.Builder unavailableBuilder = RestClient.builder();
        MockRestServiceServer unavailableServer = MockRestServiceServer.bindTo(unavailableBuilder).build();
        FlashTradeMockClient unavailableClient =
                new FlashTradeMockClient(unavailableBuilder, MOCK_BASE_URL);
        unavailableServer.expect(requestTo(MOCK_BASE_URL + "/mock/SCHWAB/accounts/account-1/orders"))
                .andRespond(request -> {
                    throw new IOException("connection refused");
                });

        assertThatThrownBy(() -> unavailableClient.getOrders("SCHWAB", "account-1"))
                .isInstanceOf(BrokerApiException.class)
                .satisfies(exception -> {
                    BrokerApiException brokerException = (BrokerApiException) exception;
                    assertThat(brokerException.getStatusCode()).isEqualTo(503);
                    assertThat(brokerException.getCause()).isInstanceOf(ResourceAccessException.class);
                });
        unavailableServer.verify();
    }

    private OrderRequest marketRequest(String side, String clientOrderId) {
        OrderRequest request = new OrderRequest();
        request.setSymbol("SPY");
        request.setSide(OrderSide.valueOf(side));
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.MARKET);
        request.setQuantity(1);
        request.setClientOrderId(clientOrderId);
        return request;
    }
}
