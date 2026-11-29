package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PortfolioSyncStatusResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.entity.BrokerSyncState;
import com.tradex.flashtrade.entity.BrokerSyncType;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderSource;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.Position;
import com.tradex.flashtrade.repository.BrokerSyncStateRepository;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.PositionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Transactional(readOnly = true)
public class PortfolioSnapshotService {

    private static final String TASTYTRADE = "TASTYTRADE";

    private final TradeExecutionService tradeExecutionService;
    private final UserLookupService userLookupService;
    private final BrokerAccountService brokerAccountService;
    private final BrokerSyncService brokerSyncService;
    private final PositionRepository positionRepository;
    private final OrderRepository orderRepository;
    private final BrokerSyncStateRepository syncStateRepository;

    public PortfolioSnapshotService(
            TradeExecutionService tradeExecutionService,
            UserLookupService userLookupService,
            BrokerAccountService brokerAccountService,
            BrokerSyncService brokerSyncService,
            PositionRepository positionRepository,
            OrderRepository orderRepository,
            BrokerSyncStateRepository syncStateRepository) {
        this.tradeExecutionService = tradeExecutionService;
        this.userLookupService = userLookupService;
        this.brokerAccountService = brokerAccountService;
        this.brokerSyncService = brokerSyncService;
        this.positionRepository = positionRepository;
        this.orderRepository = orderRepository;
        this.syncStateRepository = syncStateRepository;
    }

    public List<PositionResponse> getPositions(
            String username, String requestedAccountId, String symbol) {
        AccountScope scope = resolveScope(username, requestedAccountId);
        if (!TASTYTRADE.equals(scope.brokerName())) {
            return tradeExecutionService.getLivePositions(username, requestedAccountId, symbol);
        }
        brokerSyncService.requestCurrentTastytradeAccountSync(scope.userId(), scope.accountNo());
        return readPositions(scope, symbol);
    }

    public List<PositionResponse> getPositionsFromSnapshot(String username) {
        AccountScope scope = resolveScope(username, null);
        return TASTYTRADE.equals(scope.brokerName())
                ? readPositions(scope, null)
                : tradeExecutionService.getLivePositions(username, null, null);
    }

    public List<OrderResponse> getOrders(String username) {
        AccountScope scope = resolveScope(username, null);
        if (!TASTYTRADE.equals(scope.brokerName())) {
            List<OrderResponse> liveOrders = tradeExecutionService.getLiveOrders(username);
            Set<String> liveExternalOrderIds = liveOrders.stream()
                    .map(OrderResponse::getExternalOrderId)
                    .filter(externalOrderId -> externalOrderId != null && !externalOrderId.isBlank())
                    .collect(Collectors.toSet());
            List<OrderResponse> localUnresolvedOrders = orderRepository
                    .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                            scope.userId(),
                            scope.accountNo(),
                            scope.brokerName(),
                            List.of(OrderStatus.UNKNOWN, OrderStatus.REJECTED))
                    .stream()
                    .filter(order -> order.getOrderSource() == OrderSource.FLASH_TRADE)
                    .map(this::toOrderResponse)
                    .filter(order -> order.getExternalOrderId() == null
                            || order.getExternalOrderId().isBlank()
                            || !liveExternalOrderIds.contains(order.getExternalOrderId()))
                    .toList();
            return Stream.concat(liveOrders.stream(), localUnresolvedOrders.stream())
                    .sorted(Comparator.comparing(
                            OrderResponse::getCreatedAt,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
        }
        brokerSyncService.requestCurrentTastytradeAccountSync(scope.userId(), scope.accountNo());
        return readOrders(scope);
    }

    public List<OrderResponse> getOrdersFromSnapshot(String username) {
        AccountScope scope = resolveScope(username, null);
        return TASTYTRADE.equals(scope.brokerName())
                ? readOrders(scope)
                : tradeExecutionService.getLiveOrders(username);
    }

    public PortfolioSyncStatusResponse getSyncStatus(String username) {
        AccountScope scope = resolveScope(username, null);
        if (!TASTYTRADE.equals(scope.brokerName())) {
            PortfolioSyncStatusResponse.SyncState notApplicable =
                    new PortfolioSyncStatusResponse.SyncState("NOT_APPLICABLE", null, null, null);
            return new PortfolioSyncStatusResponse(scope.brokerName(), notApplicable, notApplicable);
        }
        brokerSyncService.requestCurrentTastytradeAccountSync(scope.userId(), scope.accountNo());
        return new PortfolioSyncStatusResponse(
                TASTYTRADE,
                toSyncState(scope.brokerAccountId(), BrokerSyncType.ORDERS),
                toSyncState(scope.brokerAccountId(), BrokerSyncType.POSITIONS));
    }

    private List<PositionResponse> readPositions(AccountScope scope, String symbol) {
        String normalizedSymbol = symbol == null ? null : symbol.trim().toUpperCase(Locale.ROOT);
        return positionRepository
                .findByUserIdAndAccountIdAndBrokerNameOrderBySymbolAsc(
                        scope.userId(), scope.accountNo(), scope.brokerName())
                .stream()
                .filter(position -> normalizedSymbol == null || normalizedSymbol.isEmpty()
                        || normalizedSymbol.equals(position.getSymbol()))
                .map(this::toPositionResponse)
                .toList();
    }

    private List<OrderResponse> readOrders(AccountScope scope) {
        return orderRepository
                .findByUserIdAndAccountIdAndBrokerNameOrderByCreatedAtDesc(
                        scope.userId(), scope.accountNo(), scope.brokerName())
                .stream()
                .map(this::toOrderResponse)
                .toList();
    }

    private AccountScope resolveScope(String username, String requestedAccountId) {
        String accountNo = tradeExecutionService.getAuthorizedAccountId(username, requestedAccountId);
        Long userId = userLookupService.getUserIdByUsername(username);
        BrokerAccountDto account = brokerAccountService.getCurrentAccountForUser(userId);
        return new AccountScope(
                userId,
                account.getId(),
                accountNo,
                account.getBrokerCode().toUpperCase(Locale.ROOT));
    }

    private PortfolioSyncStatusResponse.SyncState toSyncState(
            Long brokerAccountId, BrokerSyncType type) {
        return syncStateRepository.findByBrokerAccountIdAndDataType(brokerAccountId, type)
                .map(state -> new PortfolioSyncStatusResponse.SyncState(
                        state.getStatus().name(),
                        state.getLastAttemptAt(),
                        state.getLastSuccessAt(),
                        state.getLastErrorCode()))
                .orElseGet(() -> new PortfolioSyncStatusResponse.SyncState(
                        "NOT_SYNCED", null, null, null));
    }

    private PositionResponse toPositionResponse(Position position) {
        return PositionResponse.builder()
                .id(position.getId())
                .accountId(position.getAccountId())
                .symbol(position.getSymbol())
                .quantity(position.getQuantity())
                .averageCost(position.getAverageCost())
                .currentPrice(position.getCurrentPrice())
                .marketValue(position.getMarketValue())
                .unrealizedPnl(position.getUnrealizedPnl())
                .brokerName(position.getBrokerName())
                .updatedAt(position.getUpdatedAt())
                .build();
    }

    private OrderResponse toOrderResponse(Order order) {
        return OrderResponse.builder()
                .id(order.getId())
                .accountId(order.getAccountId())
                .symbol(order.getSymbol())
                .side(order.getSide())
                .positionEffect(order.getPositionEffect())
                .quantity(order.getQuantity())
                .price(order.getPrice() == null ? order.getLimitPrice() : order.getPrice())
                .status(order.getStatus())
                .orderSource(order.getOrderSource())
                .orderType(order.getOrderType())
                .timeInForce(order.getTimeInForce())
                .stopPrice(order.getStopPrice())
                .brokerName(order.getBrokerName())
                .externalOrderId(order.getExternalOrderId())
                .createdAt(order.getCreatedAt())
                .filledAt(order.getFilledAt())
                .build();
    }

    private record AccountScope(
            Long userId, Long brokerAccountId, String accountNo, String brokerName) {
    }
}
