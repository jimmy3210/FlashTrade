package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.entity.Position;
import com.tradex.flashtrade.entity.PositionLifecycleStatus;
import com.tradex.flashtrade.entity.PositionLifecycleSyncState;
import com.tradex.flashtrade.entity.PositionSnapshot;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.repository.PositionLifecycleSyncStateRepository;
import com.tradex.flashtrade.repository.PositionRepository;
import com.tradex.flashtrade.repository.PositionSnapshotRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PositionLifecycleServiceTest {

    @Test
    void recordsOpeningPartialCloseAndFullCloseFromUniqueFills() {
        Fixture fixture = new Fixture();
        fixture.setTrades(List.of(
                trade(1L, OrderSide.BUY, "10", "100", "1", "2026-12-01T10:00:00"),
                trade(2L, OrderSide.SELL, "4", "110", "1", "2026-12-01T11:00:00"),
                trade(3L, OrderSide.SELL, "6", "110", "1", "2026-12-01T12:00:00")));

        fixture.service.processNewTrades(fixture.user, 101L, "account-1", "TASTYTRADE");

        assertThat(fixture.positions).hasSize(1);
        Position closed = fixture.positions.getFirst();
        assertThat(closed.getStatus()).isEqualTo(PositionLifecycleStatus.CLOSED);
        assertThat(closed.getQuantity()).isEqualByComparingTo("0");
        assertThat(closed.getOpeningQuantity()).isEqualByComparingTo("10");
        assertThat(closed.getClosedQuantity()).isEqualByComparingTo("10");
        assertThat(closed.getAverageClosePrice()).isEqualByComparingTo("110");
        assertThat(closed.getRealizedPnl()).isNull();
        assertThat(closed.getClosedAt()).isEqualTo(LocalDateTime.parse("2026-12-01T12:00:00"));
    }

    @Test
    void splitsAReversalIntoClosedAndNewShortLifecycles() {
        Fixture fixture = new Fixture();
        fixture.setTrades(List.of(
                trade(1L, OrderSide.BUY, "5", "100", "0", "2026-12-01T10:00:00"),
                trade(2L, OrderSide.SELL, "8", "90", "0", "2026-12-01T11:00:00")));

        fixture.service.processNewTrades(fixture.user, 101L, "account-1", "TASTYTRADE");

        assertThat(fixture.positions).hasSize(2);
        Position closedLong = fixture.positions.get(0);
        Position openShort = fixture.positions.get(1);
        assertThat(closedLong.getStatus()).isEqualTo(PositionLifecycleStatus.CLOSED);
        assertThat(closedLong.getQuantity()).isEqualByComparingTo("0");
        assertThat(closedLong.getRealizedPnl()).isNull();
        assertThat(openShort.getStatus()).isEqualTo(PositionLifecycleStatus.OPEN);
        assertThat(openShort.getQuantity()).isEqualByComparingTo("-3");
        assertThat(openShort.getAverageCost()).isEqualByComparingTo("90");
    }

    @Test
    void missingSnapshotDoesNotInventAClosingFill() {
        Fixture fixture = new Fixture();
        Position open = lifecycle(1L, "AAPL", "5", PositionLifecycleStatus.OPEN);
        PositionSnapshot snapshot = new PositionSnapshot();
        snapshot.setSymbol("AAPL");
        snapshot.setLifecyclePosition(open);
        when(fixture.snapshotRepository.findByUserIdAndAccountIdAndBrokerNameOrderBySymbolAsc(
                12L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(snapshot));
        when(fixture.positionRepository
                .findByUserIdAndBrokerAccountIdAndBrokerNameAndStatusInOrderByIdDesc(
                        any(), any(), any(), any()))
                .thenReturn(List.of(open));

        fixture.service.reconcileSnapshot(
                fixture.user, "account-1", 101L, "TASTYTRADE", List.of());

        assertThat(open.getStatus()).isEqualTo(PositionLifecycleStatus.RECONCILIATION_REQUIRED);
        assertThat(open.getQuantity()).isEqualByComparingTo("5");
        assertThat(open.getClosedAt()).isNull();
        assertThat(open.getClosingTradeId()).isNull();
    }

    @Test
    void snapshotQuantityMismatchIsFlaggedWithoutOverwritingTheTradeLedgerQuantity() {
        Fixture fixture = new Fixture();
        Position open = lifecycle(1L, "AAPL", "5", PositionLifecycleStatus.OPEN);
        PositionSnapshot snapshot = new PositionSnapshot();
        snapshot.setSymbol("AAPL");
        snapshot.setLifecyclePosition(open);
        when(fixture.snapshotRepository.findByUserIdAndAccountIdAndBrokerNameOrderBySymbolAsc(
                12L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(snapshot));
        when(fixture.positionRepository.save(any(Position.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(fixture.positionRepository
                .findByUserIdAndBrokerAccountIdAndBrokerNameAndStatusInOrderByIdDesc(
                        any(), any(), any(), any()))
                .thenReturn(List.of(open));

        fixture.service.reconcileSnapshot(
                fixture.user,
                "account-1",
                101L,
                "TASTYTRADE",
                List.of(BrokerPosition.builder()
                        .symbol("AAPL")
                        .quantity(new BigDecimal("3"))
                        .averageCost(new BigDecimal("100"))
                        .build()));

        assertThat(open.getStatus()).isEqualTo(PositionLifecycleStatus.RECONCILIATION_REQUIRED);
        assertThat(open.getQuantity()).isEqualByComparingTo("5");
        assertThat(snapshot.getQuantity()).isEqualByComparingTo("3");
    }

    @Test
    void reconciledSameSideTradeUpdatesCumulativeOpeningQuantity() {
        Fixture fixture = new Fixture();
        Position position = lifecycle(
                1L, "AAPL", "14", PositionLifecycleStatus.RECONCILIATION_REQUIRED);
        position.setOpeningQuantity(new BigDecimal("14"));
        position.setOpeningSource("SNAPSHOT");
        position.setHistoryQuality("RECONCILIATION_REQUIRED");
        position.setLastTradeAt(LocalDateTime.parse("2026-12-17T10:00:00"));
        position.setRemainingOpenCommission(new BigDecimal("2"));
        fixture.positions.add(position);
        fixture.setTrades(List.of(
                trade(1L, OrderSide.BUY, "16", "110", "3", "2026-12-17T10:01:00")));

        fixture.service.processNewTrades(fixture.user, 101L, "account-1", "TASTYTRADE");

        assertThat(position.getQuantity()).isEqualByComparingTo("30");
        assertThat(position.getOpeningQuantity()).isEqualByComparingTo("30");
        assertThat(position.getAverageCost()).isEqualByComparingTo("105.3333");
        assertThat(position.getRemainingOpenCommission()).isEqualByComparingTo("5");
        assertThat(position.getStatus())
                .isEqualTo(PositionLifecycleStatus.RECONCILIATION_REQUIRED);
        assertThat(position.getHistoryQuality()).isEqualTo("RECONCILIATION_REQUIRED");
    }

    private static Trade trade(
            Long id,
            OrderSide side,
            String quantity,
            String price,
            String commission,
            String tradedAt) {
        Trade trade = new Trade();
        trade.setId(id);
        User user = new User();
        user.setId(12L);
        trade.setUser(user);
        trade.setBrokerAccountId(101L);
        trade.setAccountId("account-1");
        trade.setBrokerName("TASTYTRADE");
        trade.setSymbol("AAPL");
        trade.setExternalTradeId("trade-" + id);
        trade.setSide(side);
        trade.setQuantity(new BigDecimal(quantity));
        trade.setPrice(new BigDecimal(price));
        trade.setCommission(new BigDecimal(commission));
        trade.setTradedAt(LocalDateTime.parse(tradedAt));
        return trade;
    }

    private static Position lifecycle(
            Long id, String symbol, String quantity, PositionLifecycleStatus status) {
        Position position = new Position();
        position.setId(id);
        position.setUser(user());
        position.setBrokerAccountId(101L);
        position.setAccountId("account-1");
        position.setBrokerName("TASTYTRADE");
        position.setSymbol(symbol);
        position.setLifecycleKey("test:" + id);
        position.setStatus(status);
        position.setQuantity(new BigDecimal(quantity));
        position.setOpeningQuantity(new BigDecimal(quantity).abs());
        position.setAverageCost(new BigDecimal("100"));
        position.setRemainingOpenCommission(BigDecimal.ZERO);
        position.setRealizedPnl(null);
        position.setOpenedAt(LocalDateTime.parse("2026-12-01T09:00:00"));
        position.setOpeningSource("TRADE");
        position.setHistoryQuality("COMPLETE");
        return position;
    }

    private static User user() {
        User user = new User();
        user.setId(12L);
        return user;
    }

    private static final class Fixture {
        private final User user = user();
        private final PositionRepository positionRepository = mock(PositionRepository.class);
        private final PositionSnapshotRepository snapshotRepository =
                mock(PositionSnapshotRepository.class);
        private final PositionLifecycleSyncStateRepository stateRepository =
                mock(PositionLifecycleSyncStateRepository.class);
        private final TradeRepository tradeRepository = mock(TradeRepository.class);
        private final PositionLifecycleService service = new PositionLifecycleService(
                positionRepository, snapshotRepository, stateRepository, tradeRepository);
        private final List<Position> positions = new ArrayList<>();
        private final AtomicLong idSequence = new AtomicLong();

        private Fixture() {
            PositionLifecycleSyncState state = new PositionLifecycleSyncState();
            state.setBrokerAccountId(101L);
            state.setLastProcessedTradeId(0L);
            when(stateRepository.findByBrokerAccountIdForUpdate(101L))
                    .thenReturn(Optional.of(state));
            when(stateRepository.save(any(PositionLifecycleSyncState.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(positionRepository.save(any(Position.class))).thenAnswer(invocation -> {
                Position saved = invocation.getArgument(0);
                if (saved.getId() == null) {
                    saved.setId(idSequence.incrementAndGet());
                    positions.add(saved);
                }
                return saved;
            });
            when(positionRepository
                    .findByUserIdAndBrokerAccountIdAndSymbolAndBrokerNameAndStatusInOrderByIdDesc(
                            any(), any(), any(), any(), any()))
                    .thenAnswer(invocation -> {
                        String symbol = invocation.getArgument(2);
                        @SuppressWarnings("unchecked")
                        List<PositionLifecycleStatus> statuses = invocation.getArgument(4);
                        return positions.stream()
                                .filter(position -> symbol.equals(position.getSymbol()))
                                .filter(position -> statuses.contains(position.getStatus()))
                                .sorted((left, right) -> right.getId().compareTo(left.getId()))
                                .toList();
                    });
            when(snapshotRepository
                    .findByUserIdAndBrokerAccountIdAndSymbolAndBrokerName(any(), any(), any(), any()))
                    .thenReturn(Optional.empty());
        }

        private void setTrades(List<Trade> trades) {
            when(tradeRepository
                    .findByBrokerAccountIdAndIdGreaterThanOrderByIdAsc(101L, 0L))
                    .thenReturn(trades);
        }
    }
}
