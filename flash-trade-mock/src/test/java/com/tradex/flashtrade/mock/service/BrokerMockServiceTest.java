package com.tradex.flashtrade.mock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.tradex.flashtrade.mock.dto.MockOrderRequest;
import com.tradex.flashtrade.mock.dto.MockOrderResponse;

class BrokerMockServiceTest {

    @Test
    void brokerSpecificStrategyWinsWhenFallbackAppearsFirst() {
        BrokerMockService service = new BrokerMockService(
                List.of(new DefaultMockStrategy(), new EtradeMockStrategy()),
                new MockOrderRequestValidator(),
                false);

        var response = placeSuccessfulOrder(service,
                "ETRADE",
                "demo-001",
                new MockOrderRequest("AAPL", "BUY", "LIMIT", 1, 0.01));

        assertTrue(response.id().startsWith("etrade-ord-"));
    }

    @Test
    void unknownBrokerUsesFallbackStrategy() {
        BrokerMockService service = new BrokerMockService(
                List.of(new EtradeMockStrategy(), new DefaultMockStrategy()),
                new MockOrderRequestValidator(),
                false);

        var response = placeSuccessfulOrder(service,
                "UNKNOWN",
                "demo-001",
                new MockOrderRequest("AAPL", "BUY", "LIMIT", 1, 0.01));

        assertTrue(response.id().startsWith("default-ord-"));
    }

    @Test
    void tradierStrategyUsesTradierOrderPrefixAndWatchlist() {
        BrokerMockService service = new BrokerMockService(
                List.of(new DefaultMockStrategy(), new TradierMockStrategy()),
                new MockOrderRequestValidator(),
                false);

        var response = placeSuccessfulOrder(service,
                "TRADIER",
                "tradier-demo-001",
                new MockOrderRequest("AAPL", "BUY", "LIMIT", 10, 195.30));

        assertTrue(response.id().startsWith("tradier-ord-"));
        assertThat(service.getWatchlist("TRADIER"))
                .extracting(item -> item.symbol())
                .containsExactly("AAPL", "SPY", "QQQ");
    }

    @Test
    void mockAccountsStartWithoutPreloadedOrdersPositionsOrTrades() {
        BrokerMockService service = new BrokerMockService(
                List.of(
                        new DefaultMockStrategy(),
                        new EtradeMockStrategy(),
                        new SchwabMockStrategy(),
                        new TastytradeMockStrategy(),
                        new TradierMockStrategy(),
                        new TastyworksMockStrategy()),
                new MockOrderRequestValidator(),
                false);

        for (String broker : List.of("DEFAULT", "ETRADE", "SCHWAB", "TASTYTRADE", "TRADIER", "TASTYWORKS")) {
            String accountId = "empty-" + broker.toLowerCase(Locale.ROOT);
            assertThat(service.getOrders(broker, accountId)).isEmpty();
            assertThat(service.getPositions(broker, accountId)).isEmpty();
            assertThat(service.getTrades(broker, accountId)).isEmpty();
        }
    }

    @Test
    void placedOrdersAlwaysFillFullyOrPartiallyAndKeepFillsInPositionsAndTrades() {
        BrokerMockService service = new BrokerMockService(
                List.of(new TastytradeMockStrategy()),
                new MockOrderRequestValidator(),
                false);
        String accountId = "demo-place-001";
        int startingTradeCount = service.getTrades("TASTYTRADE", accountId).size();

        List<MockOrderResponse> placedOrders =
                java.util.stream.IntStream.range(0, 4)
                        .mapToObj(index -> placeSuccessfulOrder(service,
                                "TASTYTRADE",
                                accountId,
                                marketOrder("AIB", "BUY", 10, "102.35")))
                        .toList();

        assertThat(placedOrders).extracting(order -> order.status())
                .containsOnly("FILLED", "PARTIALLY_FILLED");
        assertThat(placedOrders).allSatisfy(order -> {
            if ("FILLED".equals(order.status())) {
                assertThat(order.filledQuantity()).isEqualTo(order.quantity());
            } else if ("PARTIALLY_FILLED".equals(order.status())) {
                assertThat(order.filledQuantity()).isBetween(1, order.quantity() - 1);
            }
            assertThat(order.filledQuantity()).isPositive();
        });

        int filledQuantity = placedOrders.stream()
                .mapToInt(order -> order.filledQuantity())
                .sum();
        var currentAib = service.getPositions("TASTYTRADE", accountId).stream()
                .filter(position -> "AIB".equals(position.symbol()))
                .findFirst()
                .orElseThrow();
        assertThat(currentAib.quantity()).isEqualTo(filledQuantity);
        assertThat(service.getTrades("TASTYTRADE", accountId))
                .hasSize(startingTradeCount + Math.toIntExact(placedOrders.stream()
                        .filter(order -> order.filledQuantity() > 0)
                        .count()));
        assertThat(service.getOrders("TASTYTRADE", accountId))
                .containsExactlyInAnyOrderElementsOf(placedOrders);
    }

    @Test
    void failSymbolsRotateThroughDistinctErrorsWithoutChangingMockAccountState() {
        BrokerMockService service = new BrokerMockService(
                List.of(new TastytradeMockStrategy()),
                new MockOrderRequestValidator(),
                false);
        String accountId = "demo-fail-001";
        var ordersBefore = service.getOrders("TASTYTRADE", accountId);
        var positionsBefore = service.getPositions("TASTYTRADE", accountId);
        var tradesBefore = service.getTrades("TASTYTRADE", accountId);

        List<BrokerMockService.MockScenarioResult> results =
                java.util.stream.IntStream.range(0, 4)
                        .mapToObj(index -> service.placeOrder(
                                "TASTYTRADE",
                                accountId,
                                marketOrder("fAiL-test", "BUY", 10, "102.35")))
                        .toList();

        assertThat(results).extracting(BrokerMockService.MockScenarioResult::status)
                .containsExactly(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        HttpStatus.TOO_MANY_REQUESTS,
                        HttpStatus.BAD_REQUEST,
                        HttpStatus.GATEWAY_TIMEOUT);
        assertThat(results.subList(0, 3)).allSatisfy(result -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = (Map<String, Object>) result.body();
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) body.get("data");
            assertThat(data).containsEntry("requestAccepted", false)
                    .containsEntry("outcomeUnknown", false);
        });
        @SuppressWarnings("unchecked")
        Map<String, Object> unknownOutcome = (Map<String, Object>) results.get(3).body();
        @SuppressWarnings("unchecked")
        Map<String, Object> unknownData = (Map<String, Object>) unknownOutcome.get("data");
        assertThat(unknownData).containsEntry("outcomeUnknown", true);
        assertThat(service.getOrders("TASTYTRADE", accountId)).isEqualTo(ordersBefore);
        assertThat(service.getPositions("TASTYTRADE", accountId)).isEqualTo(positionsBefore);
        assertThat(service.getTrades("TASTYTRADE", accountId)).isEqualTo(tradesBefore);
    }

    @Test
    void sellFillsReduceTheMockPosition() {
        BrokerMockService service = new BrokerMockService(
                List.of(new TastytradeMockStrategy()),
                new MockOrderRequestValidator(),
                false);
        String accountId = "demo-sell-001";
        MockOrderResponse openingOrder = placeSuccessfulOrder(
                service, "TASTYTRADE", accountId,
                marketOrder("AIB", "BUY", 10, "102.35"));
        int startingQuantity = openingOrder.filledQuantity();
        MockOrderResponse closingOrder = placeSuccessfulOrder(
                service, "TASTYTRADE", accountId,
                marketOrder("AIB", "SELL", startingQuantity, "102.30"));
        int currentQuantity = service.getPositions("TASTYTRADE", accountId).stream()
                .filter(position -> "AIB".equals(position.symbol()))
                .mapToInt(position -> position.quantity())
                .sum();
        assertThat(currentQuantity).isEqualTo(startingQuantity - closingOrder.filledQuantity());
    }

    @Test
    void partialSellFillsOnAnEmptyAccountCreateTheMatchingShortPosition() {
        BrokerMockService service = new BrokerMockService(
                List.of(new TastytradeMockStrategy()),
                new MockOrderRequestValidator(),
                false);
        String accountId = "demo-short-001";

        List<MockOrderResponse> orders = java.util.stream.IntStream.range(0, 20)
                .mapToObj(index -> placeSuccessfulOrder(
                        service, "TASTYTRADE", accountId,
                        marketOrder("SPY", "SELL", 100, "585.25")))
                .toList();

        assertThat(orders).anySatisfy(order -> {
            assertThat(order.status()).isEqualTo("PARTIALLY_FILLED");
            assertThat(order.filledQuantity()).isBetween(1, order.quantity() - 1);
        });
        assertThat(orders).allSatisfy(order ->
                assertThat(order.averageFillPrice()).isPositive());
        int totalFilled = orders.stream().mapToInt(MockOrderResponse::filledQuantity).sum();
        assertThat(service.getPositions("TASTYTRADE", accountId))
                .singleElement()
                .satisfies(position -> {
                    assertThat(position.symbol()).isEqualTo("SPY");
                    assertThat(position.quantity()).isEqualTo(-totalFilled);
                });
    }

    @Test
    void positionsAreReconciledToTheNetFilledOrderQuantity() throws Exception {
        String accountId = "drifted-position-001";
        MockAccountStateStore stateStore = new InMemoryMockAccountStateStore();
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        stateStore.saveState("TASTYTRADE", accountId, """
                {
                  "positions": [
                    {"symbol": "AIB", "quantity": 200, "referencePrice": 100, "averageCost": 100}
                  ],
                  "trades": [],
                  "orders": [
                    {
                      "id": "tt-ord-001",
                      "symbol": "AIB",
                      "side": "BUY",
                      "orderType": "MARKET",
                      "quantity": 100,
                      "filledQuantity": 100,
                      "averageFillPrice": 100,
                      "status": "FILLED",
                      "createdAt": "2026-11-30T10:00:00",
                      "filledAt": "2026-11-30T10:00:00"
                    }
                  ],
                  "complexOrders": []
                }
                """);
        TastytradeMockStrategy strategy = new TastytradeMockStrategy(stateStore, objectMapper);

        assertThat(strategy.getPositions(accountId))
                .singleElement()
                .satisfies(position -> assertThat(position.quantity()).isEqualTo(100));

        TastytradeMockStrategy restartedStrategy =
                new TastytradeMockStrategy(stateStore, objectMapper);
        assertThat(restartedStrategy.getPositions(accountId))
                .singleElement()
                .satisfies(position -> assertThat(position.quantity()).isEqualTo(100));
    }

    @Test
    void repeatedClientOrderIdReturnsTheOriginalOrderWithoutApplyingAnotherFill() {
        BrokerMockService service = new BrokerMockService(
                List.of(new TastytradeMockStrategy()),
                new MockOrderRequestValidator(),
                false);
        String accountId = "idempotent-order-001";
        MockOrderRequest firstAttempt = withClientOrderId(
                marketOrder("AIB", "BUY", 10, "102.35"), "client-order-1");

        MockOrderResponse first = placeSuccessfulOrder(
                service, "TASTYTRADE", accountId, firstAttempt);
        MockOrderResponse retryWithUpdatedQuote = placeSuccessfulOrder(
                service, "TASTYTRADE", accountId,
                withClientOrderId(
                        marketOrder("AIB", "BUY", 10, "104.10"), "client-order-1"));

        assertThat(retryWithUpdatedQuote).isEqualTo(first);
        assertThat(service.getOrders("TASTYTRADE", accountId)).containsExactly(first);
        assertThat(service.getTrades("TASTYTRADE", accountId)).hasSize(1);
        assertThat(service.getPositions("TASTYTRADE", accountId))
                .singleElement()
                .satisfies(position -> assertThat(position.quantity()).isEqualTo(first.filledQuantity()));
    }

    @Test
    void marketOrderRequiresExecutionPriceAndUsesItForFills() {
        BrokerMockService service = new BrokerMockService(
                List.of(new TastytradeMockStrategy()),
                new MockOrderRequestValidator(),
                false);
        String accountId = "market-price-001";

        MockOrderValidationException exception = assertThrows(
                MockOrderValidationException.class,
                () -> service.placeOrder("TASTYTRADE", accountId,
                        new MockOrderRequest("AIB", "BUY", "MARKET", 10, null)));
        assertThat(exception.getFieldErrors()).containsKey("marketExecutionPrice");

        MockOrderResponse placed = placeSuccessfulOrder(
                service, "TASTYTRADE", accountId, marketOrder("AIB", "BUY", 10, "494.84"));
        assertThat(placed.averageFillPrice()).isEqualTo(494.84);
        assertThat(service.getTrades("TASTYTRADE", accountId))
                .singleElement()
                .satisfies(trade -> assertThat(trade.price()).isEqualTo(494.84));
    }

    @Test
    void nonDefaultScenariosAreDisabledByDefault() {
        BrokerMockService service = new BrokerMockService(
                List.of(new DefaultMockStrategy()),
                new MockOrderRequestValidator(),
                false);

        MockOrderValidationException exception = assertThrows(
                MockOrderValidationException.class,
                () -> service.placeOrder(
                        "DEFAULT",
                        "demo-001",
                        new MockOrderRequest("AAPL", "BUY", "LIMIT", 1, 0.01),
                        "UNKNOWN_OUTCOME"));

        assertTrue(exception.getFieldErrors().containsKey("X-Mock-Scenario"));
    }

    private MockOrderResponse placeSuccessfulOrder(
            BrokerMockService service, String broker, String accountId, MockOrderRequest request) {
        var result = service.placeOrder(broker, accountId, request);
        assertThat(result.status()).isEqualTo(HttpStatus.OK);
        return (MockOrderResponse) result.body();
    }

    private static MockOrderRequest marketOrder(String symbol, String side, int quantity, String price) {
        return new MockOrderRequest(symbol, side, "MARKET", quantity, null,
                null, "DAY", null, null, Double.valueOf(price));
    }

    private static MockOrderRequest withClientOrderId(
            MockOrderRequest request, String clientOrderId) {
        return new MockOrderRequest(request.symbol(), request.side(), request.orderType(),
                request.quantity(), request.limitPrice(), request.positionEffect(),
                request.timeInForce(), request.stopPrice(), clientOrderId,
                request.marketExecutionPrice());
    }
}
