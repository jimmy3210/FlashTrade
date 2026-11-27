package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.dto.portfolio.PositionView;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PositionAggregatorServiceTest {

    @Mock
    private TradeRepository tradeRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private MarketDataService marketDataService;

    private PositionAggregatorService service;

    @BeforeEach
    void setUp() {
        service = new PositionAggregatorService(tradeRepository, orderRepository, marketDataService);
        when(tradeRepository.findByUserIdAndAccountIdOrderByTradedAtAsc(7L, "account-1"))
                .thenReturn(List.of());
        when(marketDataService.getLastPrice("AAPL")).thenReturn(new BigDecimal("125"));
    }

    @Test
    void aggregatesLiveLongPositionAndClosingSellOrder() {
        PositionResponse position = position("10", "100", "1250", "250");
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
        PositionResponse position = position("-3", "100", "-375", "75");
        OrderResponse closeOrder = order(OrderSide.BUY, PositionEffect.CLOSE, "1");

        List<PositionView> views = service.aggregateLive(
                7L, "account-1", List.of(position), List.of(closeOrder));

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.getNetQuantity()).isEqualByComparingTo("-3");
            assertThat(view.getPendingBuy()).isEqualByComparingTo("1");
            assertThat(view.getAvailableQuantity()).isEqualByComparingTo("2");
            assertThat(view.getUnrealizedPnl()).isEqualByComparingTo("75.0000");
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
}
