package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.entity.*;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.repository.BrokerSyncStateRepository;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.PositionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Optional;

@Service
public class PortfolioSnapshotPersistenceService {

    private final OrderRepository orderRepository;
    private final PositionRepository positionRepository;
    private final BrokerSyncStateRepository syncStateRepository;

    public PortfolioSnapshotPersistenceService(
            OrderRepository orderRepository,
            PositionRepository positionRepository,
            BrokerSyncStateRepository syncStateRepository) {
        this.orderRepository = orderRepository;
        this.positionRepository = positionRepository;
        this.syncStateRepository = syncStateRepository;
    }

    @Transactional
    public void markRunning(Long brokerAccountId, BrokerSyncType type) {
        BrokerSyncState state = getOrCreateState(brokerAccountId, type);
        state.setStatus(BrokerSyncStatus.RUNNING);
        state.setLastAttemptAt(LocalDateTime.now());
        state.setLastErrorCode(null);
        syncStateRepository.save(state);
    }

    @Transactional(readOnly = true)
    public Optional<LocalDateTime> getLastSuccessfulAt(Long brokerAccountId, BrokerSyncType type) {
        return syncStateRepository.findByBrokerAccountIdAndDataType(brokerAccountId, type)
                .map(BrokerSyncState::getLastSuccessAt);
    }

    @Transactional
    public void markFailed(Long brokerAccountId, BrokerSyncType type, Exception exception) {
        BrokerSyncState state = getOrCreateState(brokerAccountId, type);
        state.setStatus(BrokerSyncStatus.FAILED);
        state.setLastAttemptAt(LocalDateTime.now());
        state.setLastErrorCode(exception instanceof BrokerApiException
                ? "BROKER_API_ERROR" : "SYNC_FAILED");
        syncStateRepository.save(state);
    }

    @Transactional
    public void saveTastytradeOrders(
            User user,
            String accountId,
            Long brokerAccountId,
            List<BrokerOrder> brokerOrders) {
        if (brokerOrders == null) {
            throw invalidBrokerResponse("Tastytrade order response was empty");
        }

        List<BrokerOrder> validatedOrders = validateOrders(brokerOrders);
        for (BrokerOrder brokerOrder : validatedOrders) {
            Order order = orderRepository
                    .findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                            user.getId(), accountId, "TASTYTRADE", brokerOrder.getExternalOrderId())
                    .orElseGet(() -> newBrokerOrder(user, accountId, brokerAccountId, brokerOrder));
            if (order.getBrokerAccountId() != null
                    && !order.getBrokerAccountId().equals(brokerAccountId)) {
                throw invalidBrokerResponse("Tastytrade order is associated with a different account");
            }

            order.setBrokerAccountId(brokerAccountId);
            order.setSymbol(brokerOrder.getSymbol());
            order.setSide(parseSide(brokerOrder.getSide()));
            order.setPositionEffect(brokerOrder.getPositionEffect());
            order.setQuantity(brokerOrder.getQuantity());
            order.setPrice(brokerOrder.getPrice());
            order.setLimitPrice(brokerOrder.getPrice());
            order.setOrderType(brokerOrder.getOrderType() == null
                    ? "UNKNOWN" : brokerOrder.getOrderType());
            order.setTimeInForce(brokerOrder.getTimeInForce());
            order.setStopPrice(brokerOrder.getStopPrice());
            order.setStatus(parseStatus(brokerOrder.getStatus()));
            if (brokerOrder.getCreatedAt() != null && order.getId() == null) {
                order.setCreatedAt(brokerOrder.getCreatedAt());
            }
            if (brokerOrder.getFilledAt() != null) {
                order.setFilledAt(brokerOrder.getFilledAt());
            }
            orderRepository.save(order);
        }
        markSuccessful(brokerAccountId, BrokerSyncType.ORDERS);
    }

    @Transactional
    public void saveTastytradePositions(
            User user,
            String accountId,
            Long brokerAccountId,
            BrokerPortfolio portfolio) {
        if (portfolio == null || portfolio.getPositions() == null) {
            throw invalidBrokerResponse("Tastytrade position response was incomplete");
        }

        List<BrokerPosition> positions = validatePositions(portfolio.getPositions());
        Set<String> symbols = new HashSet<>();
        List<Position> snapshots = new ArrayList<>();
        for (BrokerPosition brokerPosition : positions) {
            if (brokerPosition.getQuantity().signum() == 0) {
                continue;
            }
            String symbol = brokerPosition.getSymbol().trim().toUpperCase(Locale.ROOT);
            if (!symbols.add(symbol)) {
                throw invalidBrokerResponse("Tastytrade position response contains duplicate symbols");
            }

            Position position = positionRepository
                    .findByUserIdAndAccountIdAndSymbolAndBrokerName(
                            user.getId(), accountId, symbol, "TASTYTRADE")
                    .orElseGet(Position::new);
            position.setUser(user);
            position.setAccountId(accountId);
            position.setSymbol(symbol);
            position.setBrokerName("TASTYTRADE");
            position.setQuantity(brokerPosition.getQuantity());
            position.setAverageCost(brokerPosition.getAverageCost() == null
                    ? BigDecimal.ZERO : brokerPosition.getAverageCost());
            position.setCurrentPrice(brokerPosition.getCurrentPrice());
            position.setMarketValue(brokerPosition.getMarketValue());
            position.setUnrealizedPnl(brokerPosition.getUnrealizedPnl());
            snapshots.add(position);
        }

        positionRepository.saveAll(snapshots);
        if (symbols.isEmpty()) {
            positionRepository.deleteByUserIdAndAccountIdAndBrokerName(
                    user.getId(), accountId, "TASTYTRADE");
        } else {
            positionRepository.deleteByUserIdAndAccountIdAndBrokerNameAndSymbolNotIn(
                    user.getId(), accountId, "TASTYTRADE", List.copyOf(symbols));
        }
        markSuccessful(brokerAccountId, BrokerSyncType.POSITIONS);
    }

    private List<BrokerOrder> validateOrders(List<BrokerOrder> orders) {
        List<BrokerOrder> validated = new ArrayList<>(orders.size());
        Set<String> externalIds = new HashSet<>();
        for (BrokerOrder order : orders) {
            if (order == null || order.getExternalOrderId() == null
                    || order.getExternalOrderId().isBlank()
                    || order.getSymbol() == null || order.getSymbol().isBlank()
                    || order.getQuantity() == null || order.getQuantity().signum() <= 0
                    || order.getSide() == null || order.getSide().isBlank()) {
                throw invalidBrokerResponse("Tastytrade order response was incomplete");
            }
            parseSide(order.getSide());
            if (!externalIds.add(order.getExternalOrderId())) {
                throw invalidBrokerResponse("Tastytrade order response contains duplicate IDs");
            }
            validated.add(order);
        }
        return validated;
    }

    private List<BrokerPosition> validatePositions(List<BrokerPosition> positions) {
        List<BrokerPosition> validated = new ArrayList<>(positions.size());
        Set<String> symbols = new HashSet<>();
        for (BrokerPosition position : positions) {
            if (position == null || position.getSymbol() == null || position.getSymbol().isBlank()
                    || position.getQuantity() == null) {
                throw invalidBrokerResponse("Tastytrade position response was incomplete");
            }
            String symbol = position.getSymbol().trim().toUpperCase(Locale.ROOT);
            if (!symbols.add(symbol)) {
                throw invalidBrokerResponse("Tastytrade position response contains duplicate symbols");
            }
            validated.add(position);
        }
        return validated;
    }

    private Order newBrokerOrder(
            User user, String accountId, Long brokerAccountId, BrokerOrder brokerOrder) {
        Order order = new Order();
        order.setUser(user);
        order.setAccountId(accountId);
        order.setBrokerName("TASTYTRADE");
        order.setExternalOrderId(brokerOrder.getExternalOrderId());
        order.setBrokerAccountId(brokerAccountId);
        order.setOrderSource(OrderSource.BROKER);
        return order;
    }

    private OrderSide parseSide(String side) {
        try {
            return OrderSide.valueOf(side.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw invalidBrokerResponse("Tastytrade order direction was invalid");
        }
    }

    private OrderStatus parseStatus(String status) {
        if (status == null || status.isBlank()) return OrderStatus.UNKNOWN;
        try {
            return OrderStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return OrderStatus.UNKNOWN;
        }
    }

    private BrokerSyncState getOrCreateState(Long brokerAccountId, BrokerSyncType type) {
        return syncStateRepository.findByBrokerAccountIdAndDataType(brokerAccountId, type)
                .orElseGet(() -> {
                    BrokerSyncState state = new BrokerSyncState();
                    state.setBrokerAccountId(brokerAccountId);
                    state.setDataType(type);
                    state.setStatus(BrokerSyncStatus.RUNNING);
                    return state;
                });
    }

    private void markSuccessful(Long brokerAccountId, BrokerSyncType type) {
        BrokerSyncState state = getOrCreateState(brokerAccountId, type);
        LocalDateTime now = LocalDateTime.now();
        state.setStatus(BrokerSyncStatus.SUCCESS);
        state.setLastAttemptAt(now);
        state.setLastSuccessAt(now);
        state.setLastErrorCode(null);
        syncStateRepository.save(state);
    }

    private BrokerApiException invalidBrokerResponse(String message) {
        return new BrokerApiException("TASTYTRADE", 502, message);
    }
}
