package com.tradex.flashtrade.mock.controller;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.math.BigDecimal;
import java.math.RoundingMode;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import com.tradex.flashtrade.mock.dto.MockOrderRequest;
import com.tradex.flashtrade.mock.dto.MockOrderResponse;
import com.tradex.flashtrade.mock.dto.MockPosition;
import com.tradex.flashtrade.mock.dto.MockTrade;
import com.tradex.flashtrade.mock.dto.MockWatchlistItem;
import com.tradex.flashtrade.mock.dto.MockComplexOrderRequest;
import com.tradex.flashtrade.mock.service.BrokerMockService;

@RestController
@RequestMapping("/mock")
public class MockBrokerController {

    private final BrokerMockService brokerMockService;

    public MockBrokerController(BrokerMockService brokerMockService) {
        this.brokerMockService = brokerMockService;
    }

    @GetMapping({"/accounts/{accountId}/positions", "/{brokerName}/accounts/{accountId}/positions"})
    public ResponseEntity<List<MockPosition>> positions(@PathVariable(required = false) String brokerName,
                                                       @PathVariable String accountId) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.getPositions(effectiveBroker, accountId));
    }

    @GetMapping({"/accounts/{accountId}/orders", "/{brokerName}/accounts/{accountId}/orders"})
    public ResponseEntity<List<MockOrderResponse>> orders(@PathVariable(required = false) String brokerName,
                                                         @PathVariable String accountId) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.getOrders(effectiveBroker, accountId));
    }

    @GetMapping({"/accounts/{accountId}/orders/{orderId}", "/{brokerName}/accounts/{accountId}/orders/{orderId}"})
    public ResponseEntity<MockOrderResponse> orderStatus(@PathVariable(required = false) String brokerName,
                                                         @PathVariable String accountId,
                                                         @PathVariable String orderId) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.getOrderStatus(effectiveBroker, accountId, orderId));
    }

    @GetMapping({"/accounts/{accountId}/trades", "/{brokerName}/accounts/{accountId}/trades"})
    public ResponseEntity<List<MockTrade>> trades(@PathVariable(required = false) String brokerName,
                                                  @PathVariable String accountId) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.getTrades(effectiveBroker, accountId));
    }

    @GetMapping({"/accounts/{accountId}/balances", "/{brokerName}/accounts/{accountId}/balances"})
    public ResponseEntity<Map<String, Object>> balances(
            @PathVariable(required = false) String brokerName,
            @PathVariable String accountId) {
        Map<String, Object> balances = new java.util.LinkedHashMap<>();
        balances.put("cash", "100000.00");
        balances.put("buying_power", "200000.00");
        balances.put("total_equity", "100000.00");
        return ResponseEntity.ok(Map.of("balances", balances));
    }

    @GetMapping({"/accounts/{accountId}/profile", "/{brokerName}/accounts/{accountId}/profile",
            "/user/profile"})
    public ResponseEntity<Map<String, Object>> profile(
            @PathVariable(required = false) String brokerName,
            @PathVariable(required = false) String accountId) {
        return ResponseEntity.ok(Map.of("profile", Map.of(
                "account", accountId == null ? "TRADIER-MOCK" : accountId,
                "mode", "MOCK",
                "broker", "TRADIER")));
    }

    @GetMapping({"/watchlist", "/{brokerName}/watchlist"})
    public ResponseEntity<List<MockWatchlistItem>> watchlist(@PathVariable(required = false) String brokerName) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.getWatchlist(effectiveBroker));
    }

    @PostMapping({"/accounts/{accountId}/orders", "/{brokerName}/accounts/{accountId}/orders"})
    public ResponseEntity<?> placeOrder(@PathVariable(required = false) String brokerName,
                                        @PathVariable String accountId,
                                        @RequestHeader(value = "X-Mock-Scenario", required = false) String scenario,
                                        @Valid @RequestBody MockOrderRequest request) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        BrokerMockService.MockScenarioResult result =
                brokerMockService.placeOrder(effectiveBroker, accountId, request, scenario);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping({"/accounts/{accountId}/orders/preview", "/{brokerName}/accounts/{accountId}/orders/preview"})
    public ResponseEntity<?> previewOrder(@PathVariable(required = false) String brokerName,
                                          @PathVariable String accountId,
                                          @Valid @RequestBody com.tradex.flashtrade.mock.dto.MockOrderRequest request) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.previewOrder(effectiveBroker, request));
    }

    @PutMapping({"/accounts/{accountId}/orders/{orderId}", "/{brokerName}/accounts/{accountId}/orders/{orderId}"})
    public ResponseEntity<?> replaceOrder(@PathVariable(required = false) String brokerName,
                                          @PathVariable String accountId,
                                          @PathVariable String orderId,
                                          @Valid @RequestBody com.tradex.flashtrade.mock.dto.MockOrderRequest request) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.replaceOrder(
                effectiveBroker, accountId, orderId, request));
    }

    @PostMapping({"/accounts/{accountId}/complex-orders", "/{brokerName}/accounts/{accountId}/complex-orders"})
    public ResponseEntity<?> placeComplexOrder(@PathVariable(required = false) String brokerName,
                                               @PathVariable String accountId,
                                               @Valid @RequestBody MockComplexOrderRequest request) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.placeComplexOrder(
                effectiveBroker, accountId, request));
    }

    @PostMapping({"/accounts/{accountId}/complex-orders/{complexOrderId}/cancel",
            "/{brokerName}/accounts/{accountId}/complex-orders/{complexOrderId}/cancel"})
    public ResponseEntity<?> cancelComplexOrder(@PathVariable(required = false) String brokerName,
                                                @PathVariable String accountId,
                                                @PathVariable String complexOrderId) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.cancelComplexOrder(
                effectiveBroker, accountId, complexOrderId));
    }

    @PostMapping({"/accounts/{accountId}/orders/{orderId}/cancel", "/{brokerName}/accounts/{accountId}/orders/{orderId}/cancel"})
    public ResponseEntity<Map<String, Object>> cancelOrder(@PathVariable(required = false) String brokerName,
                                                           @PathVariable String accountId,
                                                           @PathVariable String orderId) {
        String effectiveBroker = brokerName == null ? "DEFAULT" : brokerName.toUpperCase();
        return ResponseEntity.ok(brokerMockService.cancelOrder(effectiveBroker, accountId, orderId));
    }

    @GetMapping({"/{brokerName}/market", "/{brokerName}/markets/quotes"})
    public ResponseEntity<Map<String, Object>> market(
            @PathVariable String brokerName,
            @RequestParam(required = false) String symbols) {
        List<String> resultSymbols = new ArrayList<>();
        if (symbols != null) {
            for (String symbol : symbols.split(",")) {
                if (!symbol.isBlank()) resultSymbols.add(symbol.trim().toUpperCase());
            }
        }
        List<Map<String, Object>> quotes = resultSymbols.stream()
                .map(symbol -> {
                    double base = 100.0 + (Math.abs(symbol.hashCode()) % 400);
                    BigDecimal last = BigDecimal.valueOf(base).setScale(2, RoundingMode.HALF_UP);
                    Map<String, Object> quote = new java.util.LinkedHashMap<>();
                    quote.put("symbol", symbol);
                    quote.put("last", last);
                    quote.put("prevclose", last);
                    quote.put("bid", last.subtract(BigDecimal.valueOf(0.01)));
                    quote.put("ask", last.add(BigDecimal.valueOf(0.01)));
                    return quote;
                })
                .toList();

        Map<String, Object> payload = Map.of(
                "quotes", quotes.size() == 1
                        ? Map.of("quote", quotes.get(0))
                        : Map.of("quote", quotes));
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Ratelimit-Allowed", "120");
        headers.set("X-Ratelimit-Used", "1");
        headers.set("X-Ratelimit-Available", "119");
        headers.set("X-Ratelimit-Expiry", "1799200800000");
        return ResponseEntity.ok().headers(headers).body(payload);
    }
}
