package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.entity.Position;
import com.tradex.flashtrade.entity.PositionLifecycleStatus;
import com.tradex.flashtrade.entity.PositionLifecycleSyncState;
import com.tradex.flashtrade.entity.PositionSnapshot;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.repository.PositionLifecycleSyncStateRepository;
import com.tradex.flashtrade.repository.PositionRepository;
import com.tradex.flashtrade.repository.PositionSnapshotRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class PositionLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(PositionLifecycleService.class);
    private static final MathContext MATH_CONTEXT = MathContext.DECIMAL128;
    private static final int SCALE = 4;
    private static final List<PositionLifecycleStatus> ACTIVE_STATUSES = List.of(
            PositionLifecycleStatus.OPEN,
            PositionLifecycleStatus.RECONCILIATION_REQUIRED);

    private final PositionRepository positionRepository;
    private final PositionSnapshotRepository snapshotRepository;
    private final PositionLifecycleSyncStateRepository syncStateRepository;
    private final TradeRepository tradeRepository;

    public PositionLifecycleService(
            PositionRepository positionRepository,
            PositionSnapshotRepository snapshotRepository,
            PositionLifecycleSyncStateRepository syncStateRepository,
            TradeRepository tradeRepository) {
        this.positionRepository = positionRepository;
        this.snapshotRepository = snapshotRepository;
        this.syncStateRepository = syncStateRepository;
        this.tradeRepository = tradeRepository;
    }

    @Transactional
    public void initializeTradeCursor(
            Long brokerAccountId, Long userId, String accountId, String brokerName) {
        if (brokerAccountId == null) {
            throw new IllegalArgumentException("Broker account ID is required for position lifecycle");
        }
        if (syncStateRepository.existsById(brokerAccountId)) {
            return;
        }
        PositionLifecycleSyncState state = new PositionLifecycleSyncState();
        state.setBrokerAccountId(brokerAccountId);
        Long lastTradeId = tradeRepository.findMaxIdByAccountScope(userId, accountId, brokerName);
        state.setLastProcessedTradeId(lastTradeId == null ? 0L : lastTradeId);
        syncStateRepository.save(state);
    }

    @Transactional
    public void processNewTrades(
            User user, Long brokerAccountId, String accountId, String brokerName) {
        PositionLifecycleSyncState state = syncStateRepository
                .findByBrokerAccountIdForUpdate(brokerAccountId)
                .orElseThrow(() -> new IllegalStateException(
                        "Position lifecycle trade cursor was not initialized"));
        List<Trade> newTrades = tradeRepository
                .findByBrokerAccountIdAndIdGreaterThanOrderByIdAsc(
                        brokerAccountId, state.getLastProcessedTradeId());
        if (newTrades.isEmpty()) {
            return;
        }

        String errorCode = null;
        long highestTradeId = state.getLastProcessedTradeId();
        for (Trade trade : newTrades) {
            highestTradeId = Math.max(highestTradeId, trade.getId());
            if (trade.getUser() == null
                    || !user.getId().equals(trade.getUser().getId())
                    || !accountId.equals(trade.getAccountId())
                    || !brokerName.equalsIgnoreCase(trade.getBrokerName())) {
                throw new IllegalStateException(
                        "Trade account scope did not match its lifecycle sync cursor");
            }
            if (trade.getSide() == null
                    || trade.getQuantity() == null || trade.getQuantity().signum() <= 0
                    || trade.getPrice() == null || trade.getTradedAt() == null) {
                throw new IllegalStateException("Trade data was incomplete for position lifecycle");
            }

            String symbol = normalizeSymbol(trade.getSymbol());
            Position position = findActivePosition(
                    user.getId(), brokerAccountId, symbol, brokerName, trade.getAccountId())
                    .orElse(null);
            if (trade.getExternalTradeId() == null || trade.getExternalTradeId().isBlank()) {
                if (position != null) {
                    position.setStatus(PositionLifecycleStatus.RECONCILIATION_REQUIRED);
                    position.setHistoryQuality("RECONCILIATION_REQUIRED");
                    positionRepository.save(position);
                }
                errorCode = "TRADE_ID_MISSING";
                continue;
            }
            if (position != null && position.getLastTradeAt() != null
                    && trade.getTradedAt().isBefore(position.getLastTradeAt())) {
                position.setStatus(PositionLifecycleStatus.RECONCILIATION_REQUIRED);
                position.setHistoryQuality("RECONCILIATION_REQUIRED");
                positionRepository.save(position);
                errorCode = "OUT_OF_ORDER_TRADE";
                continue;
            }

            if (position == null) {
                positionRepository.save(newPositionFromTrade(
                        user, brokerAccountId, accountId, brokerName, symbol, trade));
            } else if (position.getStatus() == PositionLifecycleStatus.RECONCILIATION_REQUIRED) {
                applyUnreconciledTrade(position, trade);
                positionRepository.save(position);
            } else {
                applyTrade(position, trade, user, brokerAccountId, accountId, brokerName, symbol);
            }
        }

        state.setLastProcessedTradeId(highestTradeId);
        state.setLastErrorCode(errorCode);
        syncStateRepository.save(state);
        if (errorCode != null) {
            log.warn("Position lifecycle requires reconciliation brokerAccountId={} errorCode={}",
                    brokerAccountId, errorCode);
        }
    }

    @Transactional
    public void reconcileSnapshot(
            User user,
            String accountId,
            Long brokerAccountId,
            String brokerName,
            List<BrokerPosition> brokerPositions) {
        List<PositionSnapshot> existingSnapshots = snapshotRepository
                .findByUserIdAndAccountIdAndBrokerNameOrderBySymbolAsc(
                        user.getId(), accountId, brokerName);
        Map<String, PositionSnapshot> existingBySymbol = new HashMap<>();
        for (PositionSnapshot snapshot : existingSnapshots) {
            existingBySymbol.put(normalizeSymbol(snapshot.getSymbol()), snapshot);
        }

        List<PositionSnapshot> snapshotsToSave = new ArrayList<>();
        List<Position> lifecyclesToSave = new ArrayList<>();
        List<String> symbols = new ArrayList<>();
        for (BrokerPosition brokerPosition : brokerPositions) {
            if (brokerPosition.getQuantity().signum() == 0) {
                continue;
            }
            String symbol = normalizeSymbol(brokerPosition.getSymbol());
            symbols.add(symbol);

            PositionSnapshot snapshot = existingBySymbol.remove(symbol);
            Position lifecycle = snapshot == null ? null : snapshot.getLifecyclePosition();
            if (lifecycle == null
                    || lifecycle.getStatus() == PositionLifecycleStatus.CLOSED
                    || (lifecycle.getStatus() == PositionLifecycleStatus.RECONCILIATION_REQUIRED
                            && lifecycle.getQuantity().signum() == 0)) {
                lifecycle = findActivePosition(
                        user.getId(), brokerAccountId, symbol, brokerName, accountId).orElse(null);
            }
            if (lifecycle == null || lifecycle.getStatus() == PositionLifecycleStatus.CLOSED
                    || (lifecycle.getStatus() == PositionLifecycleStatus.RECONCILIATION_REQUIRED
                            && lifecycle.getQuantity().signum() == 0)) {
                lifecycle = newSnapshotBaseline(
                        user, accountId, brokerAccountId, brokerName, brokerPosition, symbol);
            } else if (lifecycle.getQuantity().compareTo(brokerPosition.getQuantity()) == 0) {
                lifecycle.setStatus(PositionLifecycleStatus.OPEN);
                if ("RECONCILIATION_REQUIRED".equals(lifecycle.getHistoryQuality())) {
                    lifecycle.setHistoryQuality("PARTIAL");
                    if (brokerPosition.getAverageCost() != null) {
                        lifecycle.setAverageCost(brokerPosition.getAverageCost());
                    }
                }
            } else {
                lifecycle.setStatus(PositionLifecycleStatus.RECONCILIATION_REQUIRED);
                lifecycle.setHistoryQuality("RECONCILIATION_REQUIRED");
            }
            lifecycle.setBrokerAccountId(brokerAccountId);
            lifecycle.setAccountId(accountId);
            lifecycle.setSymbol(symbol);
            lifecycle.setBrokerName(brokerName);
            lifecycle.setCurrentPrice(brokerPosition.getCurrentPrice());
            lifecycle.setMarketValue(brokerPosition.getMarketValue());
            lifecycle.setUnrealizedPnl(brokerPosition.getUnrealizedPnl());
            lifecycle = positionRepository.save(lifecycle);

            if (snapshot == null) {
                snapshot = new PositionSnapshot();
            }
            snapshot.setUser(user);
            snapshot.setBrokerAccountId(brokerAccountId);
            snapshot.setAccountId(accountId);
            snapshot.setSymbol(symbol);
            snapshot.setBrokerName(brokerName);
            snapshot.setQuantity(brokerPosition.getQuantity());
            snapshot.setAverageCost(brokerPosition.getAverageCost() == null
                    ? BigDecimal.ZERO : brokerPosition.getAverageCost());
            snapshot.setCurrentPrice(brokerPosition.getCurrentPrice());
            snapshot.setMarketValue(brokerPosition.getMarketValue());
            snapshot.setUnrealizedPnl(brokerPosition.getUnrealizedPnl());
            snapshot.setLifecyclePosition(lifecycle);
            snapshotsToSave.add(snapshot);
        }

        for (Position lifecycle : positionRepository
                .findByUserIdAndBrokerAccountIdAndBrokerNameAndStatusInOrderByIdDesc(
                        user.getId(), brokerAccountId, brokerName, ACTIVE_STATUSES)) {
            if (!symbols.contains(lifecycle.getSymbol())) {
                lifecycle.setStatus(PositionLifecycleStatus.RECONCILIATION_REQUIRED);
                lifecycle.setHistoryQuality("RECONCILIATION_REQUIRED");
                lifecyclesToSave.add(lifecycle);
            }
        }

        positionRepository.saveAll(lifecyclesToSave);
        snapshotRepository.saveAll(snapshotsToSave);
        if (symbols.isEmpty()) {
            snapshotRepository.deleteByUserIdAndAccountIdAndBrokerName(
                    user.getId(), accountId, brokerName);
        } else {
            snapshotRepository.deleteByUserIdAndAccountIdAndBrokerNameAndSymbolNotIn(
                    user.getId(), accountId, brokerName, symbols);
        }
    }

    private Optional<Position> findActivePosition(
            Long userId,
            Long brokerAccountId,
            String symbol,
            String brokerName,
            String accountId) {
        Optional<PositionSnapshot> snapshot = snapshotRepository
                .findByUserIdAndBrokerAccountIdAndSymbolAndBrokerName(
                        userId, brokerAccountId, symbol, brokerName);
        if (snapshot.isPresent()
                && snapshot.get().getLifecyclePosition() != null
                && snapshot.get().getLifecyclePosition().getStatus()
                        != PositionLifecycleStatus.CLOSED) {
            return Optional.of(snapshot.get().getLifecyclePosition());
        }
        return positionRepository
                .findByUserIdAndBrokerAccountIdAndSymbolAndBrokerNameAndStatusInOrderByIdDesc(
                        userId, brokerAccountId, symbol, brokerName, ACTIVE_STATUSES)
                .stream()
                .filter(position -> accountId.equals(position.getAccountId()))
                .findFirst();
    }

    private Position newPositionFromTrade(
            User user,
            Long brokerAccountId,
            String accountId,
            String brokerName,
            String symbol,
            Trade trade) {
        BigDecimal signedQuantity = signedQuantity(trade);
        Position position = new Position();
        position.setUser(user);
        position.setBrokerAccountId(brokerAccountId);
        position.setAccountId(accountId);
        position.setSymbol(symbol);
        position.setBrokerName(brokerName);
        position.setLifecycleKey("trade:" + trade.getId());
        position.setStatus(PositionLifecycleStatus.OPEN);
        position.setQuantity(signedQuantity);
        position.setOpeningQuantity(trade.getQuantity());
        position.setAverageCost(trade.getPrice());
        position.setRemainingOpenCommission(commission(trade));
        position.setRealizedPnl(null);
        position.setOpenedAt(trade.getTradedAt());
        position.setOpeningSource("TRADE");
        position.setHistoryQuality("COMPLETE");
        position.setOpeningTradeId(trade.getId());
        position.setLastTradeAt(trade.getTradedAt());
        return positionRepository.save(position);
    }

    private Position newSnapshotBaseline(
            User user,
            String accountId,
            Long brokerAccountId,
            String brokerName,
            BrokerPosition brokerPosition,
            String symbol) {
        Position position = new Position();
        position.setUser(user);
        position.setBrokerAccountId(brokerAccountId);
        position.setAccountId(accountId);
        position.setSymbol(symbol);
        position.setBrokerName(brokerName);
        position.setLifecycleKey("snapshot:" + UUID.randomUUID());
        position.setStatus(PositionLifecycleStatus.OPEN);
        position.setQuantity(brokerPosition.getQuantity());
        position.setOpeningQuantity(brokerPosition.getQuantity().abs());
        position.setAverageCost(brokerPosition.getAverageCost() == null
                ? BigDecimal.ZERO : brokerPosition.getAverageCost());
        position.setRemainingOpenCommission(BigDecimal.ZERO);
        position.setRealizedPnl(null);
        position.setCurrentPrice(brokerPosition.getCurrentPrice());
        position.setMarketValue(brokerPosition.getMarketValue());
        position.setUnrealizedPnl(brokerPosition.getUnrealizedPnl());
        LocalDateTime observedAt = LocalDateTime.now();
        position.setOpenedAt(observedAt);
        position.setLastTradeAt(observedAt);
        position.setOpeningSource("SNAPSHOT");
        position.setHistoryQuality("PARTIAL");
        return position;
    }

    private void applyTrade(
            Position position,
            Trade trade,
            User user,
            Long brokerAccountId,
            String accountId,
            String brokerName,
            String symbol) {
        BigDecimal currentQuantity = position.getQuantity();
        BigDecimal signedTradeQuantity = signedQuantity(trade);
        if (currentQuantity.signum() == 0
                || currentQuantity.signum() == signedTradeQuantity.signum()) {
            applyOpeningTrade(position, trade, currentQuantity, signedTradeQuantity);
            positionRepository.save(position);
            return;
        }

        BigDecimal closedNow = currentQuantity.abs().min(trade.getQuantity());
        BigDecimal tradeCommission = commission(trade);
        BigDecimal exitCommission = round4(tradeCommission.multiply(closedNow)
                .divide(trade.getQuantity(), MATH_CONTEXT));
        BigDecimal entryCommission = round4(position.getRemainingOpenCommission()
                .multiply(closedNow)
                .divide(currentQuantity.abs(), MATH_CONTEXT));
        BigDecimal cumulativeClosed = position.getClosedQuantity().add(closedNow);
        BigDecimal averageClose = position.getAverageClosePrice() == null
                ? trade.getPrice()
                : position.getAverageClosePrice()
                        .multiply(position.getClosedQuantity())
                        .add(trade.getPrice().multiply(closedNow))
                        .divide(cumulativeClosed, MATH_CONTEXT)
                        .setScale(SCALE, RoundingMode.HALF_UP);
        BigDecimal remainingQuantity = currentQuantity.add(
                signedTradeQuantity.signum() > 0 ? closedNow : closedNow.negate());
        BigDecimal unallocatedTradeQuantity = trade.getQuantity().subtract(closedNow);

        position.setClosedQuantity(cumulativeClosed);
        position.setAverageClosePrice(averageClose);
        position.setRemainingOpenCommission(round4(
                position.getRemainingOpenCommission().subtract(entryCommission)));
        position.setLastTradeAt(trade.getTradedAt());
        if (remainingQuantity.signum() == 0 && unallocatedTradeQuantity.signum() == 0) {
            position.setQuantity(BigDecimal.ZERO);
            position.setStatus(PositionLifecycleStatus.CLOSED);
            position.setClosedAt(trade.getTradedAt());
            position.setClosingSource("TRADE");
            position.setClosingTradeId(trade.getId());
            positionRepository.save(position);
            return;
        }

        position.setQuantity(remainingQuantity);
        if (unallocatedTradeQuantity.signum() > 0) {
            position.setStatus(PositionLifecycleStatus.CLOSED);
            position.setClosedAt(trade.getTradedAt());
            position.setClosingSource("TRADE");
            position.setClosingTradeId(trade.getId());
            positionRepository.save(position);

            Position reversed = new Position();
            reversed.setUser(user);
            reversed.setBrokerAccountId(brokerAccountId);
            reversed.setAccountId(accountId);
            reversed.setSymbol(symbol);
            reversed.setBrokerName(brokerName);
            reversed.setLifecycleKey("trade:" + trade.getId());
            reversed.setStatus(PositionLifecycleStatus.OPEN);
            reversed.setQuantity(signedTradeQuantity.signum() > 0
                    ? unallocatedTradeQuantity
                    : unallocatedTradeQuantity.negate());
            reversed.setOpeningQuantity(unallocatedTradeQuantity);
            reversed.setAverageCost(trade.getPrice());
            reversed.setRemainingOpenCommission(round4(tradeCommission.subtract(exitCommission)));
            reversed.setRealizedPnl(null);
            reversed.setOpenedAt(trade.getTradedAt());
            reversed.setOpeningSource("TRADE");
            reversed.setHistoryQuality("COMPLETE");
            reversed.setOpeningTradeId(trade.getId());
            reversed.setLastTradeAt(trade.getTradedAt());
            positionRepository.save(reversed);
            return;
        }
        positionRepository.save(position);
    }

    private void applyUnreconciledTrade(Position position, Trade trade) {
        BigDecimal currentQuantity = position.getQuantity();
        BigDecimal signedTradeQuantity = signedQuantity(trade);
        if (currentQuantity.signum() == 0
                || currentQuantity.signum() == signedTradeQuantity.signum()) {
            applyOpeningTrade(position, trade, currentQuantity, signedTradeQuantity);
        } else {
            position.setQuantity(currentQuantity.add(signedTradeQuantity));
            position.setLastTradeAt(trade.getTradedAt());
        }
        position.setStatus(PositionLifecycleStatus.RECONCILIATION_REQUIRED);
        position.setHistoryQuality("RECONCILIATION_REQUIRED");
    }

    private void applyOpeningTrade(
            Position position,
            Trade trade,
            BigDecimal currentQuantity,
            BigDecimal signedTradeQuantity) {
        BigDecimal oldOpenQuantity = currentQuantity.abs();
        BigDecimal newOpenQuantity = oldOpenQuantity.add(trade.getQuantity());
        BigDecimal weightedCost = position.getAverageCost().multiply(oldOpenQuantity)
                .add(trade.getPrice().multiply(trade.getQuantity()))
                .divide(newOpenQuantity, MATH_CONTEXT)
                .setScale(SCALE, RoundingMode.HALF_UP);
        position.setQuantity(currentQuantity.add(signedTradeQuantity));
        position.setOpeningQuantity(position.getOpeningQuantity().add(trade.getQuantity()));
        position.setAverageCost(weightedCost);
        position.setRemainingOpenCommission(round4(
                position.getRemainingOpenCommission().add(commission(trade))));
        position.setLastTradeAt(trade.getTradedAt());
    }

    private BigDecimal signedQuantity(Trade trade) {
        return switch (trade.getSide()) {
            case BUY -> trade.getQuantity();
            case SELL -> trade.getQuantity().negate();
        };
    }

    private BigDecimal commission(Trade trade) {
        return trade.getCommission() == null ? BigDecimal.ZERO : trade.getCommission();
    }

    private BigDecimal round4(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    private String normalizeSymbol(String symbol) {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Position symbol was empty");
        }
        return symbol.trim().toUpperCase(Locale.ROOT);
    }
}
