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
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.exception.BrokerApiException;

class FlashTradeMockClientTest {

    private static final String MOCK_BASE_URL = "http://mock.test";

    private MockRestServiceServer server;
    private FlashTradeMockClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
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
    void submitsOrderAndMapsOrderResponse() {
        OrderRequest request = new OrderRequest();
        request.setSymbol("AAPL");
        request.setSide(OrderSide.BUY);
        request.setPositionEffect(PositionEffect.OPEN);
        request.setOrderType(OrderRequest.OrderType.LIMIT);
        request.setQuantity(2);
        request.setLimitPrice(new java.math.BigDecimal("100.25"));
        request.setTimeInForce("DAY");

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
                          "stopPrice":null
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
                          "positionEffect":"OPEN",
                          "timeInForce":"DAY"
                        }
                        """, MediaType.APPLICATION_JSON));

        PlaceOrderResult result = client.placeOrder("TASTYTRADE", "account-1", request);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getExternalOrderId()).isEqualTo("order-1");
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
}
