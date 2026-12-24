package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.entity.*;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.repository.BrokerSyncStateRepository;
import com.tradex.flashtrade.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.Optional;

@Service
public class PortfolioSnapshotPersistenceService {

    private final OrderRepository orderRepository;
    private final BrokerSyncStateRepository syncStateRepository;
    private final PositionLifecycleService positionLifecycleService;

    public PortfolioSnapshotPersistenceService(
            OrderRepository orderRepository,
            BrokerSyncStateRepository syncStateRepository,
            PositionLifecycleService positionLifecycleService) {
        this.orderRepository = orderRepository;
        this.syncStateRepository = syncStateRepository;
        this.positionLifecycleService = positionLifecycleService;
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
    public void markSuccess(Long brokerAccountId, BrokerSyncType type) {
        markSuccessful(brokerAccountId, type);
    }

    @Transactional(readOnly = true)
    public Optional<BrokerSyncState> getSyncState(Long brokerAccountId, BrokerSyncType type) {
        return syncStateRepository.findByBrokerAccountIdAndDataType(brokerAccountId, type);
    }

    @Transactional
    public boolean saveTastytradeOrders(
            User user,
            String accountId,
            Long brokerAccountId,
            List<BrokerOrder> brokerOrders) {
        if (brokerOrders == null) {
            throw invalidBrokerResponse("Tastytrade order response was empty");
        }

        List<BrokerOrder> validatedOrders = validateOrders(brokerOrders);
        boolean snapshotChanged = false;
        for (BrokerOrder brokerOrder : validatedOrders) {
            Optional<Order> existingOrder = orderRepository
                    .findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                            user.getId(), accountId, "TASTYTRADE", brokerOrder.getExternalOrderId());
            boolean matchedByExternalOrderId = existingOrder.isPresent();
            if (existingOrder.isEmpty() && brokerOrder.getClientOrderId() != null
                    && !brokerOrder.getClientOrderId().isBlank()) {
                existingOrder = orderRepository
                        .findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                                user.getId(), accountId, "TASTYTRADE", brokerOrder.getClientOrderId());
            }
            Order order = existingOrder.orElseGet(
                    () -> newBrokerOrder(user, accountId, brokerAccountId, brokerOrder));
            String clientOrderId = brokerOrder.getClientOrderId();
            if (matchedByExternalOrderId
                    && clientOrderId != null
                    && !clientOrderId.isBlank()
                    && !Objects.equals(order.getClientOrderId(), clientOrderId)) {
                Optional<Order> clientOrderOwner = orderRepository
                        .findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                                user.getId(), accountId, "TASTYTRADE", clientOrderId);
                if (clientOrderOwner.isPresent()
                        && !sameOrderRecord(clientOrderOwner.get(), order)) {
                    if (!isReplacementClientOrderIdAlias(
                            order, clientOrderOwner.get(), brokerAccountId)) {
                        throw invalidBrokerResponse(
                                "Tastytrade order client ID is already associated with another order");
                    }
                    clientOrderId = order.getClientOrderId();
                }
            }
            if (order.getBrokerAccountId() != null
                    && !order.getBrokerAccountId().equals(brokerAccountId)) {
                throw invalidBrokerResponse("Tastytrade order is associated with a different account");
            }
            if (order.getClientOrderId() != null && clientOrderId != null
                    && !order.getClientOrderId().equals(clientOrderId)) {
                throw invalidBrokerResponse("Tastytrade order client ID does not match the stored order");
            }

            if (!hasOrderSnapshotChanged(order, brokerOrder, brokerAccountId, clientOrderId)) {
                continue;
            }
            order.setBrokerAccountId(brokerAccountId);
            order.setExternalOrderId(brokerOrder.getExternalOrderId());
            if (clientOrderId != null) {
                order.setClientOrderId(clientOrderId);
            }
            order.setSymbol(brokerOrder.getSymbol());
            order.setSide(parseSide(brokerOrder.getSide()));
            order.setPositionEffect(brokerOrder.getPositionEffect());
            order.setQuantity(brokerOrder.getQuantity());
            order.setPrice(brokerOrder.getPrice());
            order.setLimitPrice(brokerOrder.getPrice());
            order.setAveragePrice(brokerOrder.getAverageFillPrice());
            order.setOrderType(brokerOrder.getOrderType() == null
                    ? "UNKNOWN" : brokerOrder.getOrderType());
            order.setTimeInForce(brokerOrder.getTimeInForce());
            order.setStopPrice(brokerOrder.getStopPrice());
            order.setStatus(parseStatus(brokerOrder.getStatus()));
            if (brokerOrder.getFilledQuantity() != null) {
                order.setFilledQuantity(brokerOrder.getFilledQuantity());
            }
            if (brokerOrder.getCreatedAt() != null && order.getId() == null) {
                order.setCreatedAt(brokerOrder.getCreatedAt());
            }
            if (brokerOrder.getFilledAt() != null) {
                order.setFilledAt(brokerOrder.getFilledAt());
            }
            orderRepository.save(order);
            snapshotChanged = true;
        }
        markSuccessful(brokerAccountId, BrokerSyncType.ORDERS);
        return snapshotChanged;
    }

    private boolean hasOrderSnapshotChanged(
            Order order,
            BrokerOrder brokerOrder,
            Long brokerAccountId,
            String clientOrderId) {
        return order.getId() == null
                || !Objects.equals(order.getBrokerAccountId(), brokerAccountId)
                || !Objects.equals(order.getExternalOrderId(), brokerOrder.getExternalOrderId())
                || (clientOrderId != null && !Objects.equals(order.getClientOrderId(), clientOrderId))
                || !Objects.equals(order.getSymbol(), brokerOrder.getSymbol())
                || !Objects.equals(order.getSide(), parseSide(brokerOrder.getSide()))
                || !Objects.equals(order.getPositionEffect(), brokerOrder.getPositionEffect())
                || !decimalEquals(order.getQuantity(), brokerOrder.getQuantity())
                || !decimalEquals(order.getPrice(), brokerOrder.getPrice())
                || !decimalEquals(order.getLimitPrice(), brokerOrder.getPrice())
                || !decimalEquals(order.getAveragePrice(), brokerOrder.getAverageFillPrice())
                || !Objects.equals(
                        order.getOrderType(),
                        brokerOrder.getOrderType() == null ? "UNKNOWN" : brokerOrder.getOrderType())
                || !Objects.equals(order.getTimeInForce(), brokerOrder.getTimeInForce())
                || !decimalEquals(order.getStopPrice(), brokerOrder.getStopPrice())
                || !Objects.equals(order.getStatus(), parseStatus(brokerOrder.getStatus()))
                || (brokerOrder.getFilledQuantity() != null
                        && !decimalEquals(order.getFilledQuantity(), brokerOrder.getFilledQuantity()))
                || (brokerOrder.getFilledAt() != null
                        && !Objects.equals(order.getFilledAt(), brokerOrder.getFilledAt()));
    }

    private boolean sameOrderRecord(Order first, Order second) {
        return first == second
                || (first.getId() != null && Objects.equals(first.getId(), second.getId()));
    }

    private boolean isReplacementClientOrderIdAlias(
            Order replacement, Order original, Long brokerAccountId) {
        return replacement.getClientOrderId() == null
                && replacement.getOrderSource() != null
                && replacement.getOrderSource() == original.getOrderSource()
                && Objects.equals(replacement.getBrokerAccountId(), brokerAccountId)
                && Objects.equals(original.getBrokerAccountId(), brokerAccountId)
                && replacement.getSymbol() != null
                && original.getSymbol() != null
                && replacement.getSymbol().equalsIgnoreCase(original.getSymbol())
                && replacement.getSide() == original.getSide();
    }

    private boolean decimalEquals(BigDecimal current, BigDecimal incoming) {
        return current == null || incoming == null
                ? current == incoming
                : current.compareTo(incoming) == 0;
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
        positionLifecycleService.reconcileSnapshot(
                user, accountId, brokerAccountId, "TASTYTRADE", positions);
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
        order.setClientOrderId(brokerOrder.getClientOrderId());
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
