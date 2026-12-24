package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PortfolioSyncStatusResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.entity.BrokerSyncState;
import com.tradex.flashtrade.entity.BrokerSyncType;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderFailureReason;
import com.tradex.flashtrade.entity.OrderSource;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.PositionSnapshot;
import com.tradex.flashtrade.repository.BrokerSyncStateRepository;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.PositionSnapshotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Transactional(readOnly = true)
public class PortfolioSnapshotService {

    private static final String TASTYTRADE = "TASTYTRADE";
    private static final Map<String, String> LEGACY_MOCK_ORDER_PREFIXES = Map.of(
            "TASTYTRADE", "tt-ord-",
            "ETRADE", "etrade-ord-",
            "SCHWAB", "schwab-ord-",
            "TASTYWORKS", "tw-ord-",
            "DEFAULT", "default-ord-");

    private final TradeExecutionService tradeExecutionService;
    private final UserLookupService userLookupService;
    private final BrokerAccountService brokerAccountService;
    private final BrokerSyncService brokerSyncService;
    private final PositionSnapshotRepository positionSnapshotRepository;
    private final OrderRepository orderRepository;
    private final BrokerSyncStateRepository syncStateRepository;

    public PortfolioSnapshotService(
            TradeExecutionService tradeExecutionService,
            UserLookupService userLookupService,
            BrokerAccountService brokerAccountService,
            BrokerSyncService brokerSyncService,
            PositionSnapshotRepository positionSnapshotRepository,
            OrderRepository orderRepository,
            BrokerSyncStateRepository syncStateRepository) {
        this.tradeExecutionService = tradeExecutionService;
        this.userLookupService = userLookupService;
        this.brokerAccountService = brokerAccountService;
        this.brokerSyncService = brokerSyncService;
        this.positionSnapshotRepository = positionSnapshotRepository;
        this.orderRepository = orderRepository;
        this.syncStateRepository = syncStateRepository;
    }

    public List<PositionResponse> getPositions(
            String username, String requestedAccountId, String symbol) {
        AccountScope scope = resolveScopeForOptionalRead(username, requestedAccountId);
        if (scope == null) {
            return List.of();
        }
        if (!TASTYTRADE.equals(scope.brokerName())) {
            return tradeExecutionService.getLivePositions(username, requestedAccountId, symbol);
        }
        return readPositions(scope, symbol);
    }

    public List<PositionResponse> getPositionsFromSnapshot(String username) {
        AccountScope scope = resolveScopeForOptionalRead(username, null);
        if (scope == null) {
            return List.of();
        }
        return TASTYTRADE.equals(scope.brokerName())
                ? readPositions(scope, null)
                : tradeExecutionService.getLivePositions(username, null, null);
    }

    public List<OrderResponse> getOrders(String username) {
        AccountScope scope = resolveScopeForOptionalRead(username, null);
        if (scope == null) {
            return List.of();
        }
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
        AccountScope scope = resolveScopeForOptionalRead(username, null);
        if (scope == null) {
            return List.of();
        }
        return TASTYTRADE.equals(scope.brokerName())
                ? readOrders(scope)
                : tradeExecutionService.getLiveOrders(username);
    }

    public PortfolioSyncStatusResponse getSyncStatus(String username) {
        AccountScope scope = resolveScopeForOptionalRead(username, null);
        if (scope == null) {
            return notApplicableSyncStatus("NONE");
        }
        if (!TASTYTRADE.equals(scope.brokerName())) {
            return notApplicableSyncStatus(scope.brokerName());
        }
        brokerSyncService.requestCurrentTastytradeAccountSync(scope.userId(), scope.accountNo());
        return new PortfolioSyncStatusResponse(
                TASTYTRADE,
                toSyncState(scope.brokerAccountId(), BrokerSyncType.ORDERS),
                toSyncState(scope.brokerAccountId(), BrokerSyncType.POSITIONS));
    }

    public boolean hasCurrentBoundAccount(String username) {
        Long userId = userLookupService.getUserIdByUsername(username);
        return brokerAccountService.findCurrentAccountForUser(userId).isPresent();
    }

    private PortfolioSyncStatusResponse notApplicableSyncStatus(String brokerName) {
        PortfolioSyncStatusResponse.SyncState notApplicable =
                new PortfolioSyncStatusResponse.SyncState("NOT_APPLICABLE", null, null, null);
        return new PortfolioSyncStatusResponse(brokerName, notApplicable, notApplicable);
    }

    private List<PositionResponse> readPositions(AccountScope scope, String symbol) {
        String normalizedSymbol = symbol == null ? null : symbol.trim().toUpperCase(Locale.ROOT);
        return positionSnapshotRepository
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
                .filter(order -> !isLegacyMockSeedOrder(order))
                .map(this::toOrderResponse)
                .toList();
    }

    private boolean isLegacyMockSeedOrder(Order order) {
        if (order.getOrderSource() != OrderSource.BROKER
                || order.getBrokerName() == null
                || order.getExternalOrderId() == null) {
            return false;
        }
        String prefix = LEGACY_MOCK_ORDER_PREFIXES.get(
                order.getBrokerName().toUpperCase(Locale.ROOT));
        if (prefix == null) {
            return false;
        }
        String externalOrderId = order.getExternalOrderId();
        return externalOrderId.equals(prefix + "001")
                || externalOrderId.equals(prefix + "002")
                || externalOrderId.equals(prefix + "003")
                || externalOrderId.equals(prefix + "004")
                || externalOrderId.equals(prefix + "005");
    }

    private AccountScope resolveScopeForOptionalRead(
            String username, String requestedAccountId) {
        Long userId = userLookupService.getUserIdByUsername(username);
        var currentAccount = brokerAccountService.findCurrentAccountForUser(userId);
        if (currentAccount.isEmpty()
                && (requestedAccountId == null || requestedAccountId.isBlank())) {
            return null;
        }

        String accountNo = tradeExecutionService.getAuthorizedAccountId(
                username, requestedAccountId);
        BrokerAccountDto account = currentAccount.orElseGet(
                () -> brokerAccountService.getCurrentAccountForUser(userId));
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

    private PositionResponse toPositionResponse(PositionSnapshot position) {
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
                .filledQuantity(order.getFilledQuantity())
                .price(order.getPrice() != null ? order.getPrice()
                        : order.getLimitPrice() != null ? order.getLimitPrice()
                        : order.getAveragePrice())
                .status(order.getStatus())
                .orderSource(order.getOrderSource())
                .orderType(order.getOrderType())
                .timeInForce(order.getTimeInForce())
                .stopPrice(order.getStopPrice())
                .brokerName(order.getBrokerName())
                .externalOrderId(order.getExternalOrderId())
                .createdAt(order.getCreatedAt())
                .filledAt(order.getFilledAt())
                .failureReason(order.getFailureReason())
                .failureReasonDetail(OrderFailureReason.detailForCode(order.getFailureReason()))
                .build();
    }

    private record AccountScope(
            Long userId, Long brokerAccountId, String accountNo, String brokerName) {
    }
}
