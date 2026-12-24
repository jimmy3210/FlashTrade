package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.dto.portfolio.PositionView;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PositionAggregatorServiceTest {

    @Mock
    private TradeRepository tradeRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private MarketDataService marketDataService;
    @Mock
    private BrokerAccountService brokerAccountService;

    private PositionAggregatorService service;

    @BeforeEach
    void setUp() {
        service = new PositionAggregatorService(
                tradeRepository, orderRepository, marketDataService, brokerAccountService,
                "America/New_York");
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(42L);
        account.setAccountNo("account-1");
        account.setBrokerCode("TASTYTRADE");
        account.setCurrentBindingUserId(7L);
        account.setStatus("ACTIVE");
        when(brokerAccountService.findCurrentAccountForUser(7L))
                .thenReturn(Optional.of(account));
        lenient().when(marketDataService.getLastPrice(7L, 42L, "AAPL"))
                .thenReturn(new BigDecimal("125"));
    }

    @Test
    void aggregatesLiveLongPositionAndClosingSellOrder() {
        PositionResponse position = position("10", "100", "1000", "0");
        OrderResponse closeOrder = order(OrderSide.SELL, PositionEffect.CLOSE, "4");

        List<PositionView> views = service.aggregateLive(
                7L, "account-1", List.of(position), List.of(closeOrder));

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.getNetQuantity()).isEqualByComparingTo("10");
            assertThat(view.getPendingSell()).isEqualByComparingTo("4");
            assertThat(view.getAvailableQuantity()).isEqualByComparingTo("6");
            assertThat(view.getUnrealizedPnl()).isEqualByComparingTo("250.0000");
            assertThat(view.getMarketValue()).isEqualByComparingTo("1250.0000");
        });
    }

    @Test
    void aggregatesLiveShortPositionAndClosingBuyOrder() {
        PositionResponse position = position("-3", "100", "-300", "0");
        OrderResponse closeOrder = order(OrderSide.BUY, PositionEffect.CLOSE, "1");

        List<PositionView> views = service.aggregateLive(
                7L, "account-1", List.of(position), List.of(closeOrder));

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.getNetQuantity()).isEqualByComparingTo("-3");
            assertThat(view.getPendingBuy()).isEqualByComparingTo("1");
            assertThat(view.getAvailableQuantity()).isEqualByComparingTo("2");
            assertThat(view.getUnrealizedPnl()).isEqualByComparingTo("-75.0000");
            assertThat(view.getMarketValue()).isEqualByComparingTo("-375.0000");
        });
    }

    @Test
    void preservesFractionalLivePositionAndClosingOrderQuantities() {
        PositionResponse position = position("1.25", "100", "156.25", "31.25");
        OrderResponse closeOrder = order(OrderSide.SELL, PositionEffect.CLOSE, "0.5");

        List<PositionView> views = service.aggregateLive(
                7L, "account-1", List.of(position), List.of(closeOrder));

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.getNetQuantity()).isEqualByComparingTo("1.25");
            assertThat(view.getPendingSell()).isEqualByComparingTo("0.5");
            assertThat(view.getAvailableQuantity()).isEqualByComparingTo("0.75");
            assertThat(view.getMarketValue()).isEqualByComparingTo("156.2500");
        });
    }

    @Test
    void usesFilledOrderQuantityUntilTradeHistoryIsSynchronized() {
        PositionResponse position = position("18", "338.49", "6092.82", "0");
        OrderResponse partiallyFilledOrder = filledOrder("100", "18");

        List<PositionView> views = service.aggregateLive(
                7L, "account-1", List.of(position), List.of(partiallyFilledOrder));

        assertThat(views).singleElement().satisfies(view ->
                assertThat(view.getTotalQuantity()).isEqualByComparingTo("18"));
    }

    @Test
    void dailyTotalQuantityExcludesPriorDateTradesAndOrderFills() {
        LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
        Trade previousTrade = trade("426", today.minusDays(1).atTime(15, 0));
        Trade todayFirstFill = trade("13", today.atTime(9, 45));
        Trade todaySecondFill = trade("12", today.atTime(9, 46));
        when(tradeRepository.findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                7L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(previousTrade, todayFirstFill, todaySecondFill));

        OrderResponse priorDateFill = filledOrder(
                "426", "426", today.minusDays(1).atTime(15, 0));
        List<PositionView> views = service.aggregateLive(
                7L,
                "account-1",
                List.of(position("25", "338.90", "8472.50", "0")),
                List.of(priorDateFill));

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.getNetQuantity()).isEqualByComparingTo("25");
            assertThat(view.getTotalQuantity()).isEqualByComparingTo("25");
        });
    }

    @Test
    void dailyTotalQuantityAddsSameDayBuysAndSells() {
        LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
        when(tradeRepository.findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                7L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(
                        trade("100", today.atTime(10, 0), OrderSide.BUY),
                        trade("100", today.atTime(11, 0), OrderSide.SELL)));

        List<PositionView> views = service.aggregateLive(
                7L,
                "account-1",
                List.of(position("0", "100", "0", "0")),
                List.of());

        assertThat(views).singleElement().satisfies(view ->
                assertThat(view.getTotalQuantity()).isEqualByComparingTo("200"));
    }

    @Test
    void allocatesPlatformFeesBetweenRealizedAndUnrealizedPnlForPartialClose() {
        LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
        Trade opening = trade("10", today.atTime(10, 0), OrderSide.BUY);
        opening.setPrice(new BigDecimal("100"));
        opening.setPlatformFee(new BigDecimal("0.04000000"));
        Trade closing = trade("4", today.atTime(11, 0), OrderSide.SELL);
        closing.setPrice(new BigDecimal("110"));
        closing.setPlatformFee(new BigDecimal("0.01600000"));
        when(tradeRepository.findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                7L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(opening, closing));
        when(marketDataService.getLastPrice(7L, 42L, "AAPL"))
                .thenReturn(new BigDecimal("125"));

        List<PositionView> views = service.aggregateByAccount(7L, "account-1");

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.getRealizedPnl()).isEqualByComparingTo("39.9680");
            assertThat(view.getUnrealizedPnl()).isEqualByComparingTo("149.9760");
            assertThat(view.getTotalPnl()).isEqualByComparingTo("189.9440");
        });
    }

    @Test
    void deductsAllPlatformFeesWhenPositionIsFullyClosed() {
        LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
        Trade opening = trade("10000", today.atTime(10, 0), OrderSide.BUY);
        opening.setPrice(new BigDecimal("100"));
        opening.setPlatformFee(new BigDecimal("40.00000000"));
        Trade closing = trade("10000", today.atTime(11, 0), OrderSide.SELL);
        closing.setPrice(new BigDecimal("101"));
        closing.setPlatformFee(new BigDecimal("40.00000000"));
        when(tradeRepository.findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                7L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(opening, closing));

        List<PositionView> views = service.aggregateByAccount(7L, "account-1");

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.getRealizedPnl()).isEqualByComparingTo("9920.0000");
            assertThat(view.getUnrealizedPnl()).isEqualByComparingTo("0.0000");
        });
    }

    @Test
    void deductsOpenPlatformFeesFromBrokerPositionSnapshots() {
        LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
        Trade opening = trade("10000", today.atTime(10, 0), OrderSide.BUY);
        opening.setPlatformFee(new BigDecimal("40.00000000"));
        when(tradeRepository.findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                7L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(opening));
        PositionResponse brokerPosition = position("10000", "100", "1000000", "10000");

        List<PositionResponse> adjusted =
                service.deductOpenPlatformFees(7L, "account-1", List.of(brokerPosition));

        assertThat(adjusted).singleElement().satisfies(position ->
                assertThat(position.getUnrealizedPnl()).isEqualByComparingTo("9960.0000"));
    }

    @Test
    void doesNotDoubleCountOrderFillsAlreadyIncludedInTradeHistory() {
        Trade trade = new Trade();
        trade.setAccountId("account-1");
        trade.setSymbol("AAPL");
        trade.setSide(OrderSide.BUY);
        trade.setQuantity(new BigDecimal("18"));
        trade.setPrice(new BigDecimal("338.49"));
        trade.setBrokerName("TASTYTRADE");
        trade.setTradedAt(LocalDate.now(ZoneId.of("America/New_York")).atTime(10, 0));
        when(tradeRepository.findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                7L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(trade));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                7L, "account-1", "TASTYTRADE",
                List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED)))
                .thenReturn(List.of());

        List<PositionView> views = service.aggregateLive(
                7L,
                "account-1",
                List.of(position("18", "338.49", "6092.82", "0")),
                List.of(filledOrder("100", "18")));

        assertThat(views).singleElement().satisfies(view ->
                assertThat(view.getTotalQuantity()).isEqualByComparingTo("18"));
    }

    @Test
    void liveAggregationQueriesOnlyTheCurrentBrokerAccountTrades() {
        service.aggregateLive(7L, "account-1", List.of(position("1", "100", "100", "0")), List.of());

        org.mockito.Mockito.verify(tradeRepository)
                .findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                        7L, "account-1", "TASTYTRADE");
        org.mockito.Mockito.verify(tradeRepository, org.mockito.Mockito.never())
                .findByUserIdAndAccountIdOrderByTradedAtAsc(7L, "account-1");
    }

    private PositionResponse position(
            String quantity, String averageCost, String marketValue, String unrealizedPnl) {
        return PositionResponse.builder()
                .accountId("account-1")
                .symbol("AAPL")
                .quantity(new BigDecimal(quantity))
                .averageCost(new BigDecimal(averageCost))
                .marketValue(new BigDecimal(marketValue))
                .unrealizedPnl(new BigDecimal(unrealizedPnl))
                .brokerName("TASTYTRADE")
                .build();
    }

    private OrderResponse order(OrderSide side, PositionEffect effect, String quantity) {
        return OrderResponse.builder()
                .symbol("AAPL")
                .side(side)
                .positionEffect(effect)
                .quantity(new BigDecimal(quantity))
                .status(OrderStatus.PENDING)
                .build();
    }

    private OrderResponse filledOrder(String quantity, String filledQuantity) {
        return filledOrder(
                quantity,
                filledQuantity,
                LocalDate.now(ZoneId.of("America/New_York")).atTime(10, 0));
    }

    private OrderResponse filledOrder(
            String quantity, String filledQuantity, LocalDateTime filledAt) {
        return OrderResponse.builder()
                .symbol("AAPL")
                .side(OrderSide.BUY)
                .positionEffect(PositionEffect.OPEN)
                .quantity(new BigDecimal(quantity))
                .filledQuantity(new BigDecimal(filledQuantity))
                .status(OrderStatus.PARTIALLY_FILLED)
                .createdAt(filledAt.minusMinutes(1))
                .filledAt(filledAt)
                .build();
    }

    private Trade trade(String quantity, LocalDateTime tradedAt) {
        return trade(quantity, tradedAt, OrderSide.BUY);
    }

    private Trade trade(String quantity, LocalDateTime tradedAt, OrderSide side) {
        Trade trade = new Trade();
        trade.setAccountId("account-1");
        trade.setSymbol("AAPL");
        trade.setSide(side);
        trade.setQuantity(new BigDecimal(quantity));
        trade.setPrice(new BigDecimal("338.90"));
        trade.setBrokerName("TASTYTRADE");
        trade.setTradedAt(tradedAt);
        return trade;
    }
}
