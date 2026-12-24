package com.tradex.flashtrade.broker.tastytrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder;

class TastytradeMapperTest {

    private final TastytradeMapper mapper = new TastytradeMapper();

    @Test
    void toPlaceOrderResult_handlesFilledAndPartialAndRejected() {
        TastytradeOrder o1 = new TastytradeOrder();
        o1.setId("o-1"); o1.setStatus("filled");
        PlaceOrderResult r1 = mapper.toPlaceOrderResult(o1);
        assertTrue(r1.isSuccess());
        assertEquals("o-1", r1.getExternalOrderId());

        TastytradeOrder o2 = new TastytradeOrder();
        o2.setId("o-2"); o2.setStatus("partially_filled");
        PlaceOrderResult r2 = mapper.toPlaceOrderResult(o2);
        assertTrue(r2.isSuccess());

        TastytradeOrder o3 = new TastytradeOrder();
        o3.setId("o-3"); o3.setStatus("rejected");
        PlaceOrderResult r3 = mapper.toPlaceOrderResult(o3);
        assertFalse(r3.isSuccess());
        assertFalse(r3.isOutcomeUnknown());
        assertEquals(com.tradex.flashtrade.entity.OrderStatus.REJECTED, r3.getOrderStatus());
        assertEquals("REJECTED", r3.getMessage());

        TastytradeOrder routed = new TastytradeOrder();
        routed.setId("o-4");
        routed.setStatus("Routed");
        assertTrue(mapper.toPlaceOrderResult(routed).isSuccess());

        TastytradeOrder unknown = new TastytradeOrder();
        unknown.setStatus("unrecognized");
        PlaceOrderResult unknownResult = mapper.toPlaceOrderResult(unknown);
        assertFalse(unknownResult.isSuccess());
        assertTrue(unknownResult.isOutcomeUnknown());
    }

    @Test
    void mapsTastytradeOrderLegsAndFillsFromBrokerFieldNames() throws Exception {
        String json = """
                {
                  "data": {
                    "items": [{
                      "id": "order-1",
                    "external-identifier": "client-order-1",
                      "status": "Filled",
                      "received-at": "2026-11-22T12:00:00Z",
                      "legs": [{
                        "instrument-type": "Equity",
                        "symbol": "AAPL",
                        "action": "Buy to Open",
                        "quantity": "2"
                      }],
                      "fills": [{
                        "fill-id": "fill-1",
                        "quantity": "2",
                        "price": "190.25",
                        "executed-at": "2026-11-22T12:00:01Z"
                      }]
                    }]
                  }
                }
                """;
        var client = new TastytradeRestClient(null, new TastytradeProperties(), null);
        var parseOrders = TastytradeRestClient.class.getDeclaredMethod("parseOrders",
                com.fasterxml.jackson.databind.JsonNode.class);
        parseOrders.setAccessible(true);
        var response = (com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrdersResponse)
                parseOrders.invoke(client, new ObjectMapper().readTree(json));

        var order = mapper.toOrders(response).get(0);
        assertEquals("AAPL", order.getSymbol());
        assertEquals("client-order-1", order.getClientOrderId());
        assertEquals("BUY", order.getSide());
        assertEquals(com.tradex.flashtrade.entity.PositionEffect.OPEN, order.getPositionEffect());
        assertEquals(0, order.getQuantity().compareTo(new java.math.BigDecimal("2")));
        assertEquals(0, order.getFilledQuantity().compareTo(new java.math.BigDecimal("2")));
        assertEquals(0, order.getAverageFillPrice().compareTo(new java.math.BigDecimal("190.25")));
        assertEquals(java.time.LocalDateTime.of(2026, 11, 22, 12, 0, 1), order.getFilledAt());

        var trades = mapper.toTrades(response);
        assertEquals(1, trades.size());
        assertEquals("fill-1", trades.get(0).getExternalTradeId());
        assertEquals("order-1", trades.get(0).getExternalOrderId());
        assertEquals("BUY", trades.get(0).getSide());
        assertEquals(0, trades.get(0).getPrice().compareTo(new java.math.BigDecimal("190.25")));
        assertEquals(null, trades.get(0).getCommission());
    }

    @Test
    void mapsOfficialNestedFillPriceAndTimestampFields() throws Exception {
        String json = """
                {"data":{"items":[{
                  "id":"order-1",
                  "status":"Filled",
                  "received-at":"2026-12-11T15:09:30Z",
                  "legs":[{
                    "instrument-type":"Equity",
                    "symbol":"AAPL",
                    "action":"Buy to Open",
                    "quantity":"1",
                    "remaining-quantity":"0",
                    "fills":[{
                      "fill-id":"fill-1",
                      "quantity":"1",
                      "fill-price":"341.07",
                      "filled-at":"2026-12-11T15:09:34Z",
                      "destination-venue":"TEST"
                    }]
                  }]
                }]}}
                """;
        var client = new TastytradeRestClient(null, new TastytradeProperties(), null);
        var parseOrders = TastytradeRestClient.class.getDeclaredMethod(
                "parseOrders", com.fasterxml.jackson.databind.JsonNode.class);
        parseOrders.setAccessible(true);
        var response = (com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrdersResponse)
                parseOrders.invoke(client, new ObjectMapper().readTree(json));

        var order = mapper.toOrders(response).get(0);

        assertEquals(0, order.getFilledQuantity().compareTo(new java.math.BigDecimal("1")));
        assertEquals(0, order.getAverageFillPrice().compareTo(new java.math.BigDecimal("341.07")));
        assertEquals(java.time.LocalDateTime.of(2026, 12, 11, 15, 9, 34), order.getFilledAt());
    }

    @Test
    void normalizesProviderOrderStatusForUnifiedSync() {
        TastytradeOrder routed = new TastytradeOrder();
        routed.setStatus("Routed");

        assertEquals("PENDING", mapper.toOrder(routed).getStatus());
    }

    @Test
    void mapsAllOfficialNonterminalOrderLifecycleStatusesToPending() {
        for (String providerStatus : java.util.List.of(
                "Received", "Routed", "In Flight", "Contingent", "Live",
                "Cancel Requested", "Replace Requested")) {
            TastytradeOrder order = new TastytradeOrder();
            order.setId("order-1");
            order.setStatus(providerStatus);

            assertEquals("PENDING", mapper.toOrder(order).getStatus(), providerStatus);
            assertTrue(mapper.toPlaceOrderResult(order).isSuccess(), providerStatus);
        }
    }

    @Test
    void reconcilesSingleLegOrderStatusWithReportedFills() {
        TastytradeOrder fullyFilled = singleLegOrder("Live", "5", "5");
        var fullOrder = mapper.toOrder(fullyFilled);
        assertEquals("FILLED", fullOrder.getStatus());
        assertEquals(0, fullOrder.getFilledQuantity().compareTo(new java.math.BigDecimal("5")));
        assertEquals(com.tradex.flashtrade.entity.OrderStatus.FILLED,
                mapper.toPlaceOrderResult(fullyFilled).getOrderStatus());

        TastytradeOrder partiallyFilled = singleLegOrder("Routed", "5", "2");
        var partialOrder = mapper.toOrder(partiallyFilled);
        assertEquals("PARTIALLY_FILLED", partialOrder.getStatus());
        assertEquals(0, partialOrder.getFilledQuantity().compareTo(new java.math.BigDecimal("2")));
    }

    @Test
    void usesFilledStatusForSingleLegQuantityWhileFillDetailsAreDelayed() {
        TastytradeOrder order = singleLegOrder("Filled", "5", null);

        var mapped = mapper.toOrder(order);

        assertEquals("FILLED", mapped.getStatus());
        assertEquals(0, mapped.getFilledQuantity().compareTo(new java.math.BigDecimal("5")));
    }

    private TastytradeOrder singleLegOrder(String status, String quantity, String filledQuantity) {
        TastytradeOrder order = new TastytradeOrder();
        order.setId("order-1");
        order.setStatus(status);
        TastytradeOrder.TastytradeOrderLeg leg = new TastytradeOrder.TastytradeOrderLeg();
        leg.setSymbol("AAPL");
        leg.setQuantity(new java.math.BigDecimal(quantity));
        if (filledQuantity != null) {
            TastytradeOrder.TastytradeFill fill = new TastytradeOrder.TastytradeFill();
            fill.setQuantity(new java.math.BigDecimal(filledQuantity));
            leg.setFills(java.util.List.of(fill));
        }
        order.setLegs(java.util.List.of(leg));
        return order;
    }

    @Test
    void mapsExpiredOrderStatusToUnifiedExpiredState() {
        TastytradeOrder expired = new TastytradeOrder();
        expired.setStatus("Expired");

        assertEquals("EXPIRED", mapper.toOrder(expired).getStatus());
    }

    @Test
    void mapsLongAndShortPositionsUsingOfficialFieldsAndMultiplier() throws Exception {
        String json = """
                {"data":{"items":[
                  {
                    "symbol":"AAPL",
                    "quantity":"2",
                    "quantity-direction":"Long",
                    "average-open-price":"180",
                    "mark":"190",
                    "multiplier":1
                  },
                  {
                    "symbol":"AAPL  261120P00180000",
                    "quantity":"1",
                    "quantity-direction":"Short",
                    "average-open-price":"5",
                    "mark-price":"4",
                    "multiplier":100
                  }
                ]}}
                """;
        var client = new TastytradeRestClient(null, new TastytradeProperties(), null);
        var parser = TastytradeRestClient.class.getDeclaredMethod(
                "parsePositions", com.fasterxml.jackson.databind.JsonNode.class);
        parser.setAccessible(true);
        var response = (com.tradex.flashtrade.broker.tastytrade.dto.TastytradePositionsResponse)
                parser.invoke(client, new ObjectMapper().readTree(json));

        var portfolio = mapper.toPortfolio(response, "account-1");

        assertEquals(2, portfolio.getPositions().size());
        assertEquals(0, portfolio.getPositions().get(0).getQuantity()
                .compareTo(new java.math.BigDecimal("2")));
        assertEquals(0, portfolio.getPositions().get(0).getMarketValue()
                .compareTo(new java.math.BigDecimal("380")));
        assertEquals(0, portfolio.getPositions().get(0).getUnrealizedPnl()
                .compareTo(new java.math.BigDecimal("20")));
        assertEquals(0, portfolio.getPositions().get(1).getQuantity()
                .compareTo(new java.math.BigDecimal("-1")));
        assertEquals(0, portfolio.getPositions().get(1).getMarketValue()
                .compareTo(new java.math.BigDecimal("-400")));
        assertEquals(0, portfolio.getPositions().get(1).getUnrealizedPnl()
                .compareTo(new java.math.BigDecimal("100")));
        assertEquals(0, portfolio.getTotalMarketValue()
                .compareTo(new java.math.BigDecimal("-20")));
    }

    @Test
    void mapsFillsFromEachOrderLegWithoutFlatteningComplexOrders() throws Exception {
        String json = """
                {
                  "data": {
                    "items": [{
                      "id": "complex-order-1",
                      "status": "Filled",
                      "legs": [
                        {
                          "instrument-type": "Equity",
                          "symbol": "AAPL",
                          "action": "Buy to Open",
                          "quantity": "1",
                          "fills": [{
                            "fill-id": "fill-equity",
                            "quantity": "1",
                            "price": "190.25",
                            "executed-at": "2026-11-22T12:00:01Z"
                          }]
                        },
                        {
                          "instrument-type": "Equity Option",
                          "symbol": "AAPL  261120C00200000",
                          "action": "Sell to Open",
                          "quantity": "1",
                          "fills": [{
                            "fill-id": "fill-option",
                            "quantity": "1",
                            "price": "4.50",
                            "executed-at": "2026-11-22T12:00:02Z"
                          }]
                        }
                      ]
                    }]
                  }
                }
                """;
        var client = new TastytradeRestClient(null, new TastytradeProperties(), null);
        var parseOrders = TastytradeRestClient.class.getDeclaredMethod("parseOrders",
                com.fasterxml.jackson.databind.JsonNode.class);
        parseOrders.setAccessible(true);
        var response = (com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrdersResponse)
                parseOrders.invoke(client, new ObjectMapper().readTree(json));

        var trades = mapper.toTrades(response);

        assertEquals(2, trades.size());
        assertEquals("fill-equity", trades.get(0).getExternalTradeId());
        assertEquals("AAPL", trades.get(0).getSymbol());
        assertEquals("BUY", trades.get(0).getSide());
        assertEquals("fill-option", trades.get(1).getExternalTradeId());
        assertEquals("AAPL  261120C00200000", trades.get(1).getSymbol());
        assertEquals("SELL", trades.get(1).getSide());
    }

    @Test
    void mapsTradeTransactionsAndIgnoresNonTradeLedgerEntries() throws Exception {
        String json = """
                [
                  {
                    "id": 12345,
                    "transaction-type": "Trade",
                    "transaction-sub-type": "Buy to Open",
                    "symbol": "AAPL  261120C00200000",
                    "action": "Buy to Open",
                    "quantity": "2",
                    "price": "4.50",
                    "commission": "-1.30",
                    "executed-at": "2026-01-02T15:04:05Z",
                    "order-id": 67890
                  },
                  {
                    "id": 12346,
                    "transaction-type": "Money Movement",
                    "symbol": "USD",
                    "quantity": "100",
                    "price": "1"
                  },
                  {
                    "id": 12347,
                    "transaction-type": "Trade",
                    "action": "Unknown",
                    "symbol": "AAPL",
                    "quantity": "1",
                    "price": "1"
                  }
                ]
                """;
        var transactions = new ObjectMapper().readValue(json,
                new com.fasterxml.jackson.core.type.TypeReference<
                        java.util.List<com.tradex.flashtrade.broker.tastytrade.dto.TastytradeTransaction>>() {});

        var trades = mapper.toTrades("account-1", transactions);

        assertEquals(1, trades.size());
        assertEquals("account-1:12345", trades.get(0).getExternalTradeId());
        assertEquals("67890", trades.get(0).getExternalOrderId());
        assertEquals("AAPL  261120C00200000", trades.get(0).getSymbol());
        assertEquals("BUY", trades.get(0).getSide());
        assertEquals(0, trades.get(0).getQuantity().compareTo(new java.math.BigDecimal("2")));
        assertEquals(0, trades.get(0).getCommission().compareTo(new java.math.BigDecimal("-1.30")));
        assertEquals(java.time.LocalDateTime.of(2026, 1, 2, 15, 4, 5), trades.get(0).getTradedAt());
    }

    @Test
    void mapsBalanceSnapshotToTheMinimalBrokerModel() throws Exception {
        String json = """
                [{
                  "account-number": "5WT00001",
                  "snapshot-date": "2026-01-02",
                  "time-of-day": "EOD",
                  "currency": "USD",
                  "cash-balance": "7218.997",
                  "net-liquidating-value": "32520.734",
                  "cash-available-to-withdraw": "22828.53",
                  "equity-buying-power": "45657.048",
                  "derivative-buying-power": "22828.524",
                  "available-trading-funds": "50000"
                }]
                """;
        var snapshots = new ObjectMapper().readValue(json,
                new com.fasterxml.jackson.core.type.TypeReference<
                        java.util.List<com.tradex.flashtrade.broker.tastytrade.dto.TastytradeBalanceSnapshot>>() {});

        var mapped = mapper.toBalanceSnapshots("5WT00001", snapshots);

        assertEquals(1, mapped.size());
        assertEquals("5WT00001", mapped.get(0).accountId());
        assertEquals("TASTYTRADE", mapped.get(0).brokerName());
        assertEquals(java.time.LocalDate.of(2026, 1, 2), mapped.get(0).snapshotDate());
        assertEquals("EOD", mapped.get(0).timeOfDay());
        assertEquals("USD", mapped.get(0).currency());
        assertEquals(0, mapped.get(0).netLiquidatingValue().compareTo(
                new java.math.BigDecimal("32520.734")));
        assertEquals(0, mapped.get(0).cashBalance().compareTo(
                new java.math.BigDecimal("7218.997")));
    }
}
