package com.tradex.flashtrade.mock.service;

import java.io.IOException;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.mock.dto.MockComplexOrderRequest;
import com.tradex.flashtrade.mock.dto.MockComplexOrderResponse;
import com.tradex.flashtrade.mock.dto.MockOrderRequest;
import com.tradex.flashtrade.mock.dto.MockOrderResponse;
import com.tradex.flashtrade.mock.dto.MockOrderPreview;
import com.tradex.flashtrade.mock.dto.MockPosition;
import com.tradex.flashtrade.mock.dto.MockTrade;

abstract class AbstractBrokerMockStrategy implements BrokerMockStrategy {

    private final String brokerName;
    private final String orderIdPrefix;
    private final MockAccountStateStore stateStore;
    private final ObjectMapper objectMapper;
    private final Map<String, DemoAccountState> demoAccountsByAccount = new ConcurrentHashMap<>();
    private final Map<String, Map<String, MockOrderResponse>> orderStatesByAccount =
            new ConcurrentHashMap<>();
    private final Map<String, Map<String, MockComplexOrderResponse>> complexOrderStatesByAccount =
            new ConcurrentHashMap<>();

    protected AbstractBrokerMockStrategy(String brokerName, String orderIdPrefix) {
        this(brokerName, orderIdPrefix, new InMemoryMockAccountStateStore(),
                new ObjectMapper().findAndRegisterModules());
    }

    protected AbstractBrokerMockStrategy(
            String brokerName,
            String orderIdPrefix,
            MockAccountStateStore stateStore,
            ObjectMapper objectMapper) {
        this.brokerName = brokerName;
        this.orderIdPrefix = orderIdPrefix;
        this.stateStore = stateStore;
        this.objectMapper = objectMapper;
    }

    @Override
    public final MockOrderResponse placeOrder(String accountId, MockOrderRequest request) {
        DemoAccountState state = demoAccountState(accountId);
        synchronized (state) {
            MockOrderResponse existingOrder = findByClientOrderId(accountId, request);
            if (existingOrder != null) {
                return existingOrder;
            }
            String status = state.nextPlacementStatus(request.quantity());
            int filledQuantity = switch (status) {
                case "FILLED" -> request.quantity();
                case "PARTIALLY_FILLED" -> state.random.nextInt(
                        1, Math.min(request.quantity(), 21));
                default -> 0;
            };
            LocalDateTime filledAt = filledQuantity == 0 ? null : LocalDateTime.now();
            String symbol = request.symbol().trim().toUpperCase(Locale.ROOT);
            BigDecimal executionPrice = filledQuantity == 0
                    ? null
                    : executionPrice(request);
            MockOrderResponse order = orderFromRequest(
                    orderIdPrefix + UUID.randomUUID().toString().substring(0, 8),
                    request, status, filledQuantity, filledAt, executionPrice, request.clientOrderId());

            if (filledQuantity > 0) {
                PositionAccumulator position = state.positions.computeIfAbsent(
                        symbol, ignored -> new PositionAccumulator(symbol, executionPrice));
                position.applyFill(request.side(), filledQuantity, executionPrice);
                state.trades.add(new MockTrade(
                        order.id().replace(orderIdPrefix, orderIdPrefix.replace("-ord-", "-trd-")),
                        symbol, request.side(), filledQuantity, executionPrice.doubleValue(),
                        filledAt.toString()));
            }

            orderStates(accountId).put(order.id(), order);
            persistAccountState(accountId, state);
            return order;
        }
    }

    @Override
    public final Map<String, Object> cancelOrder(String accountId, String orderId) {
        DemoAccountState state = demoAccountState(accountId);
        synchronized (state) {
            MockOrderResponse current = getOrderStatus(accountId, orderId);
            if (!"PENDING".equals(current.status()) && !"PARTIALLY_FILLED".equals(current.status())) {
                throw new MockOrderStateException("Only open mock orders can be cancelled");
            }
            MockOrderResponse cancelled = copyWithStatus(current, "CANCELLED");
            orderStates(accountId).put(orderId, cancelled);
            persistAccountState(accountId, state);
            return Map.of("broker", brokerName, "status", cancelled.status(), "orderId", orderId);
        }
    }

    @Override
    public final MockOrderResponse getOrderStatus(String accountId, String orderId) {
        demoAccountState(accountId);
        MockOrderResponse stored = orderStates(accountId).get(orderId);
        if (stored != null) {
            return stored;
        }
        throw new MockResourceNotFoundException("Mock order not found");
    }

    @Override
    public final MockOrderPreview previewOrder(MockOrderRequest request) {
        BigDecimal unitPrice = request.limitPrice() == null
                ? BigDecimal.valueOf(request.marketExecutionPrice())
                : BigDecimal.valueOf(request.limitPrice());
        return new MockOrderPreview(true, "Received",
                unitPrice.multiply(BigDecimal.valueOf(request.quantity())),
                "BUY".equals(request.side()) ? "DEBIT" : "CREDIT",
                List.of(), "Mock order preview accepted");
    }

    @Override
    public final MockOrderResponse replaceOrder(
            String accountId, String orderId, MockOrderRequest request) {
        DemoAccountState state = demoAccountState(accountId);
        synchronized (state) {
            MockOrderResponse current = getOrderStatus(accountId, orderId);
            if (!"PENDING".equals(current.status()) && !"PARTIALLY_FILLED".equals(current.status())) {
                throw new MockOrderStateException("Only open mock orders can be replaced");
            }
            if (request.quantity() < current.filledQuantity()) {
                throw new MockOrderStateException("Replacement quantity cannot be below filled quantity");
            }
            String status = request.quantity() == current.filledQuantity()
                    ? "FILLED"
                    : current.filledQuantity() > 0 ? "PARTIALLY_FILLED" : "PENDING";
            MockOrderResponse replacement = orderFromRequest(
                    orderId, request, status, current.filledQuantity(), current.filledAt(),
                    current.averageFillPrice() == null
                            ? null : BigDecimal.valueOf(current.averageFillPrice()),
                    current.clientOrderId());
            orderStates(accountId).put(orderId, replacement);
            persistAccountState(accountId, state);
            return replacement;
        }
    }

    @Override
    public final MockComplexOrderResponse placeComplexOrder(
            String accountId, MockComplexOrderRequest request) {
        DemoAccountState state = demoAccountState(accountId);
        synchronized (state) {
            String id = "mock-complex-" + UUID.randomUUID().toString().substring(0, 8);
            MockComplexOrderResponse response =
                    new MockComplexOrderResponse(id, request.type(), "PENDING");
            complexOrderStates(accountId).put(id, response);
            persistAccountState(accountId, state);
            return response;
        }
    }

    @Override
    public final MockComplexOrderResponse cancelComplexOrder(String accountId, String complexOrderId) {
        DemoAccountState state = demoAccountState(accountId);
        synchronized (state) {
            MockComplexOrderResponse current = complexOrderStates(accountId).get(complexOrderId);
            if (current == null) {
                throw new MockResourceNotFoundException("Mock complex order not found");
            }
            if (!"PENDING".equals(current.status())) {
                throw new MockOrderStateException("Only pending mock complex orders can be cancelled");
            }
            MockComplexOrderResponse cancelled =
                    new MockComplexOrderResponse(current.id(), current.type(), "CANCELLED");
            complexOrderStates(accountId).put(complexOrderId, cancelled);
            persistAccountState(accountId, state);
            return cancelled;
        }
    }

    @Override
    public final List<MockPosition> getPositions(String accountId) {
        DemoAccountState state = demoAccountState(accountId);
        synchronized (state) {
            reconcilePositionsWithFilledOrders(accountId, state);
            return state.positions.values().stream()
                    .filter(position -> position.quantity != 0)
                    .map(PositionAccumulator::toMockPosition)
                    .toList();
        }
    }

    @Override
    public final List<MockOrderResponse> getOrders(String accountId) {
        demoAccountState(accountId);
        return orderStates(accountId).values().stream()
                .sorted((first, second) -> second.createdAt().compareTo(first.createdAt()))
                .toList();
    }

    @Override
    public final List<MockTrade> getTrades(String accountId) {
        DemoAccountState state = demoAccountState(accountId);
        synchronized (state) {
            return List.copyOf(state.trades);
        }
    }

    private MockOrderResponse orderFromRequest(
            String id,
            MockOrderRequest request,
            String status,
            int filledQuantity,
            LocalDateTime filledAt,
            BigDecimal averageFillPrice,
            String clientOrderId) {
        return new MockOrderResponse(id, request.symbol(), request.side(), request.orderType(),
                request.quantity(), filledQuantity, request.limitPrice(),
                averageFillPrice == null ? null : averageFillPrice.doubleValue(),
                status, request.positionEffect(), request.timeInForce(), request.stopPrice(),
                LocalDateTime.now(), filledAt, clientOrderId);
    }

    private MockOrderResponse copyWithStatus(MockOrderResponse order, String status) {
        return new MockOrderResponse(order.id(), order.symbol(), order.side(), order.orderType(),
                order.quantity(), order.filledQuantity(), order.limitPrice(), order.averageFillPrice(),
                status, order.positionEffect(), order.timeInForce(), order.stopPrice(),
                order.createdAt(), order.filledAt(), order.clientOrderId());
    }

    private MockOrderResponse findByClientOrderId(String accountId, MockOrderRequest request) {
        if (request.clientOrderId() == null || request.clientOrderId().isBlank()) {
            return null;
        }
        MockOrderResponse existing = orderStates(accountId).values().stream()
                .filter(order -> request.clientOrderId().equals(order.clientOrderId()))
                .findFirst()
                .orElse(null);
        if (existing != null && !sameOrderIntent(existing, request)) {
            throw new MockOrderStateException(
                    "Client order ID is already associated with a different order intent");
        }
        return existing;
    }

    private boolean sameOrderIntent(MockOrderResponse existing, MockOrderRequest request) {
        return existing.symbol().equalsIgnoreCase(request.symbol().trim())
                && existing.side().equals(request.side())
                && existing.orderType().equals(request.orderType())
                && existing.quantity() == request.quantity()
                && java.util.Objects.equals(existing.limitPrice(), request.limitPrice())
                && java.util.Objects.equals(existing.positionEffect(), request.positionEffect())
                && java.util.Objects.equals(existing.timeInForce(), request.timeInForce())
                && java.util.Objects.equals(existing.stopPrice(), request.stopPrice());
    }

    private DemoAccountState demoAccountState(String accountId) {
        return demoAccountsByAccount.computeIfAbsent(accountId, this::loadAccountState);
    }

    private DemoAccountState loadAccountState(String accountId) {
        Random random = new Random(31L * brokerName.hashCode() + accountId.hashCode());
        Optional<String> serializedState = stateStore.findState(brokerName, accountId);
        if (serializedState.isEmpty()) {
            return new DemoAccountState(new LinkedHashMap<>(), new ArrayList<>(), random);
        }

        AccountStateSnapshot snapshot;
        try {
            snapshot = objectMapper.readValue(serializedState.get(), AccountStateSnapshot.class);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Stored mock broker state could not be read for " + brokerName, exception);
        }

        Map<String, PositionAccumulator> positions = new LinkedHashMap<>();
        snapshot.positions().forEach(position ->
                positions.put(position.symbol(), new PositionAccumulator(position)));
        DemoAccountState state = new DemoAccountState(positions, new ArrayList<>(snapshot.trades()), random);
        snapshot.orders().forEach(order -> orderStates(accountId).put(order.id(), order));
        snapshot.complexOrders().forEach(order -> complexOrderStates(accountId).put(order.id(), order));
        return state;
    }

    private void persistAccountState(String accountId, DemoAccountState state) {
        AccountStateSnapshot snapshot = new AccountStateSnapshot(
                state.positions.values().stream()
                        .map(position -> new PositionSnapshot(
                                position.symbol, position.quantity,
                                position.referencePrice, position.averageCost))
                        .toList(),
                List.copyOf(state.trades),
                List.copyOf(orderStates(accountId).values()),
                List.copyOf(complexOrderStates(accountId).values()));
        try {
            stateStore.saveState(
                    brokerName, accountId, objectMapper.writeValueAsString(snapshot));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    "Mock broker state could not be serialized for " + brokerName, exception);
        }
    }

    private void reconcilePositionsWithFilledOrders(String accountId, DemoAccountState state) {
        Map<String, Integer> netQuantities = new LinkedHashMap<>();
        Map<String, MockOrderResponse> firstFilledOrderBySymbol = new LinkedHashMap<>();
        for (MockOrderResponse order : orderStates(accountId).values()) {
            int filledQuantity = order.filledQuantity();
            if (filledQuantity <= 0) {
                continue;
            }
            if (filledQuantity > order.quantity()
                    || order.symbol() == null || order.symbol().isBlank()) {
                throw new IllegalStateException("Stored mock order has invalid filled quantity");
            }
            String symbol = order.symbol().trim().toUpperCase(Locale.ROOT);
            int delta = switch (order.side()) {
                case "BUY" -> filledQuantity;
                case "SELL" -> -filledQuantity;
                default -> throw new IllegalStateException("Stored mock order has invalid side");
            };
            netQuantities.merge(symbol, delta, Math::addExact);
            firstFilledOrderBySymbol.putIfAbsent(symbol, order);
        }

        boolean changed = false;
        for (PositionAccumulator position : state.positions.values()) {
            int expectedQuantity = netQuantities.getOrDefault(position.symbol, 0);
            if (position.quantity != expectedQuantity) {
                position.quantity = expectedQuantity;
                changed = true;
            }
        }
        for (Map.Entry<String, Integer> entry : netQuantities.entrySet()) {
            if (entry.getValue() == 0 || state.positions.containsKey(entry.getKey())) {
                continue;
            }
            MockOrderResponse order = firstFilledOrderBySymbol.get(entry.getKey());
            Double fillPrice = order.averageFillPrice() != null
                    ? order.averageFillPrice() : order.limitPrice();
            if (fillPrice == null) {
                throw new IllegalStateException("Stored filled mock order has no execution price");
            }
            PositionAccumulator position = new PositionAccumulator(
                    entry.getKey(), BigDecimal.valueOf(fillPrice));
            position.quantity = entry.getValue();
            state.positions.put(entry.getKey(), position);
            changed = true;
        }
        if (changed) {
            persistAccountState(accountId, state);
        }
    }

    private BigDecimal executionPrice(MockOrderRequest request) {
        if (request.limitPrice() != null) {
            return BigDecimal.valueOf(request.limitPrice());
        }
        return BigDecimal.valueOf(request.marketExecutionPrice());
    }

    private static final class DemoAccountState {
        private final Map<String, PositionAccumulator> positions;
        private final List<MockTrade> trades;
        private final Random random;

        private DemoAccountState(
                Map<String, PositionAccumulator> positions,
                List<MockTrade> trades,
                Random random) {
            this.positions = positions;
            this.trades = trades;
            this.random = random;
        }

        private String nextPlacementStatus(int quantity) {
            return quantity > 1 && random.nextBoolean() ? "PARTIALLY_FILLED" : "FILLED";
        }
    }

    private static final class PositionAccumulator {
        private final String symbol;
        private final BigDecimal referencePrice;
        private int quantity;
        private BigDecimal averageCost;

        private PositionAccumulator(MockPosition position) {
            symbol = position.symbol();
            quantity = position.quantity();
            averageCost = BigDecimal.valueOf(position.price());
            referencePrice = BigDecimal.valueOf(position.price());
        }

        private PositionAccumulator(PositionSnapshot position) {
            symbol = position.symbol();
            quantity = position.quantity();
            referencePrice = position.referencePrice();
            averageCost = position.averageCost();
        }

        private PositionAccumulator(String symbol, BigDecimal price) {
            this.symbol = symbol;
            quantity = 0;
            averageCost = price;
            referencePrice = price;
        }

        private void applyFill(String side, int filledQuantity, BigDecimal fillPrice) {
            int delta = "BUY".equals(side) ? filledQuantity : -filledQuantity;
            int updatedQuantity = Math.addExact(quantity, delta);
            if (quantity == 0 || (quantity > 0 && updatedQuantity < 0)
                    || (quantity < 0 && updatedQuantity > 0)) {
                averageCost = fillPrice;
            } else if (Integer.signum(quantity) == Integer.signum(delta)) {
                long oldAbsoluteQuantity = Math.abs((long) quantity);
                long updatedAbsoluteQuantity = Math.abs((long) updatedQuantity);
                averageCost = averageCost.multiply(BigDecimal.valueOf(oldAbsoluteQuantity))
                        .add(fillPrice.multiply(BigDecimal.valueOf(filledQuantity)))
                        .divide(BigDecimal.valueOf(updatedAbsoluteQuantity), 2, RoundingMode.HALF_UP);
            }
            quantity = updatedQuantity;
        }

        private MockPosition toMockPosition() {
            double marketValue = averageCost.multiply(BigDecimal.valueOf(quantity))
                    .setScale(2, RoundingMode.HALF_UP)
                    .doubleValue();
            return new MockPosition(symbol, quantity, averageCost.doubleValue(), marketValue);
        }
    }

    private Map<String, MockOrderResponse> orderStates(String accountId) {
        return orderStatesByAccount.computeIfAbsent(accountId, ignored -> new ConcurrentHashMap<>());
    }

    private Map<String, MockComplexOrderResponse> complexOrderStates(String accountId) {
        return complexOrderStatesByAccount.computeIfAbsent(accountId, ignored -> new ConcurrentHashMap<>());
    }

    private record AccountStateSnapshot(
            List<PositionSnapshot> positions,
            List<MockTrade> trades,
            List<MockOrderResponse> orders,
            List<MockComplexOrderResponse> complexOrders) {}

    private record PositionSnapshot(
            String symbol, int quantity, BigDecimal referencePrice, BigDecimal averageCost) {}
}
