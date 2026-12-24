package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderSource;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.BrokerSyncStateRepository;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.PositionSnapshotRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PortfolioSnapshotServiceTest {

    @Mock
    private TradeExecutionService tradeExecutionService;
    @Mock
    private UserLookupService userLookupService;
    @Mock
    private BrokerAccountService brokerAccountService;
    @Mock
    private BrokerSyncService brokerSyncService;
    @Mock
    private PositionSnapshotRepository positionRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private BrokerSyncStateRepository syncStateRepository;

    @Test
    void tastytradePositionsAreReadFromTheSnapshotWithoutStartingBrokerSync() {
        when(tradeExecutionService.getAuthorizedAccountId("trader", "account-1"))
                .thenReturn("account-1");
        when(userLookupService.getUserIdByUsername("trader")).thenReturn(7L);
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(11L);
        account.setBrokerCode("TASTYTRADE");
        account.setAccountNo("account-1");
        when(brokerAccountService.findCurrentAccountForUser(7L)).thenReturn(Optional.of(account));
        when(positionRepository.findByUserIdAndAccountIdAndBrokerNameOrderBySymbolAsc(
                7L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of());

        PortfolioSnapshotService service = new PortfolioSnapshotService(
                tradeExecutionService,
                userLookupService,
                brokerAccountService,
                brokerSyncService,
                positionRepository,
                orderRepository,
                syncStateRepository);

        assertThat(service.getPositions("trader", "account-1", null)).isEmpty();

        verifyNoInteractions(brokerSyncService);
    }

    @Test
    void includesLocalRejectedAndUnconfirmedOrdersAlongsideLiveBrokerOrders() {
        var liveOrder = OrderResponse.builder()
                .id(1L)
                .accountId("account-1")
                .symbol("AAPL")
                .side(OrderSide.BUY)
                .quantity(BigDecimal.ONE)
                .status(OrderStatus.PENDING)
                .orderSource(OrderSource.BROKER)
                .externalOrderId("external-order-1")
                .createdAt(LocalDateTime.parse("2026-11-29T10:00:00"))
                .build();
        Order duplicateRejected = localOrder(
                2L,
                "external-order-1",
                OrderStatus.REJECTED,
                "2026-11-29T10:02:00");
        Order rejectedWithoutExternalId = localOrder(
                3L,
                null,
                OrderStatus.REJECTED,
                "2026-11-29T10:01:00");
        rejectedWithoutExternalId.setFailureReason("MARKET_CLOSED_OPENING_MARKET_ORDER");
        Order unknownWithoutExternalId = localOrder(
                4L,
                null,
                OrderStatus.UNKNOWN,
                "2026-11-29T10:00:30");

        when(tradeExecutionService.getAuthorizedAccountId("trader", null))
                .thenReturn("account-1");
        when(userLookupService.getUserIdByUsername("trader")).thenReturn(7L);
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(11L);
        account.setBrokerCode("ETRADE");
        account.setAccountNo("account-1");
        when(brokerAccountService.findCurrentAccountForUser(7L)).thenReturn(Optional.of(account));
        when(tradeExecutionService.getLiveOrders("trader")).thenReturn(List.of(liveOrder));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                7L,
                "account-1",
                "ETRADE",
                List.of(OrderStatus.UNKNOWN, OrderStatus.REJECTED)))
                .thenReturn(List.of(
                        duplicateRejected,
                        rejectedWithoutExternalId,
                        unknownWithoutExternalId));

        PortfolioSnapshotService service = new PortfolioSnapshotService(
                tradeExecutionService,
                userLookupService,
                brokerAccountService,
                brokerSyncService,
                positionRepository,
                orderRepository,
                syncStateRepository);

        List<OrderResponse> orders = service.getOrders("trader");

        assertThat(orders)
                .extracting(OrderResponse::getStatus)
                .containsExactly(
                        OrderStatus.REJECTED,
                        OrderStatus.UNKNOWN,
                        OrderStatus.PENDING);
        assertThat(orders).extracting(OrderResponse::getExternalOrderId)
                .containsExactly(null, null, "external-order-1");
        assertThat(orders.getFirst().getFailureReason())
                .isEqualTo("MARKET_CLOSED_OPENING_MARKET_ORDER");
        assertThat(orders.getFirst().getFailureReasonDetail())
                .isEqualTo("开仓市价单仅支持美股常规交易时段；盘前、盘后和夜盘请使用限价单");
    }

    @Test
    void filtersOnlyLegacyMockSeedOrdersFromSnapshot() {
        Order legacySeedOrder = localOrder(
                1L, "tt-ord-003", OrderStatus.FILLED, "2026-11-29T10:00:00");
        legacySeedOrder.setBrokerName("TASTYTRADE");
        legacySeedOrder.setOrderSource(OrderSource.BROKER);

        Order clientOrder = localOrder(
                2L, "client-order-id", OrderStatus.FILLED, "2026-11-29T10:01:00");
        clientOrder.setBrokerName("TASTYTRADE");
        clientOrder.setAveragePrice(new BigDecimal("585.25"));

        Order brokerOrder = localOrder(
                3L, "external-order-1", OrderStatus.FILLED, "2026-11-29T10:02:00");
        brokerOrder.setBrokerName("TASTYTRADE");
        brokerOrder.setOrderSource(OrderSource.BROKER);

        when(tradeExecutionService.getAuthorizedAccountId("trader", null))
                .thenReturn("account-1");
        when(userLookupService.getUserIdByUsername("trader")).thenReturn(7L);
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(11L);
        account.setBrokerCode("TASTYTRADE");
        account.setAccountNo("account-1");
        when(brokerAccountService.findCurrentAccountForUser(7L)).thenReturn(Optional.of(account));
        when(orderRepository.findByUserIdAndAccountIdAndBrokerNameOrderByCreatedAtDesc(
                7L, "account-1", "TASTYTRADE"))
                .thenReturn(List.of(legacySeedOrder, clientOrder, brokerOrder));

        PortfolioSnapshotService service = new PortfolioSnapshotService(
                tradeExecutionService,
                userLookupService,
                brokerAccountService,
                brokerSyncService,
                positionRepository,
                orderRepository,
                syncStateRepository);

        List<OrderResponse> orders = service.getOrders("trader");
        assertThat(orders)
                .extracting(OrderResponse::getExternalOrderId)
                .containsExactly("client-order-id", "external-order-1");
        assertThat(orders.get(0).getPrice()).isEqualByComparingTo("585.25");
    }

    @Test
    void positionsAreEmptyWhenUserHasNoBoundBrokerAccount() {
        when(userLookupService.getUserIdByUsername("trader")).thenReturn(7L);
        when(brokerAccountService.findCurrentAccountForUser(7L)).thenReturn(Optional.empty());

        PortfolioSnapshotService service = new PortfolioSnapshotService(
                tradeExecutionService,
                userLookupService,
                brokerAccountService,
                brokerSyncService,
                positionRepository,
                orderRepository,
                syncStateRepository);

        assertThat(service.getPositions("trader", null, null)).isEmpty();

        verify(tradeExecutionService, never()).getAuthorizedAccountId("trader", null);
        verifyNoInteractions(brokerSyncService, positionRepository);
    }

    @Test
    void ordersAreEmptyWhenUserHasNoBoundBrokerAccount() {
        when(userLookupService.getUserIdByUsername("trader")).thenReturn(7L);
        when(brokerAccountService.findCurrentAccountForUser(7L)).thenReturn(Optional.empty());

        PortfolioSnapshotService service = new PortfolioSnapshotService(
                tradeExecutionService,
                userLookupService,
                brokerAccountService,
                brokerSyncService,
                positionRepository,
                orderRepository,
                syncStateRepository);

        assertThat(service.getOrders("trader")).isEmpty();

        verify(tradeExecutionService, never()).getAuthorizedAccountId("trader", null);
        verifyNoInteractions(tradeExecutionService, brokerSyncService, orderRepository);
    }

    @Test
    void syncStatusIsNotApplicableWhenUserHasNoBoundBrokerAccount() {
        when(userLookupService.getUserIdByUsername("trader")).thenReturn(7L);
        when(brokerAccountService.findCurrentAccountForUser(7L)).thenReturn(Optional.empty());

        PortfolioSnapshotService service = new PortfolioSnapshotService(
                tradeExecutionService,
                userLookupService,
                brokerAccountService,
                brokerSyncService,
                positionRepository,
                orderRepository,
                syncStateRepository);

        var status = service.getSyncStatus("trader");

        assertThat(status.brokerName()).isEqualTo("NONE");
        assertThat(status.orders().status()).isEqualTo("NOT_APPLICABLE");
        assertThat(status.positions().status()).isEqualTo("NOT_APPLICABLE");
        verifyNoInteractions(tradeExecutionService, brokerSyncService, syncStateRepository);
    }

    @Test
    void snapshotReadsAreEmptyWhenUserHasNoBoundBrokerAccount() {
        when(userLookupService.getUserIdByUsername("trader")).thenReturn(7L);
        when(brokerAccountService.findCurrentAccountForUser(7L)).thenReturn(Optional.empty());

        PortfolioSnapshotService service = new PortfolioSnapshotService(
                tradeExecutionService,
                userLookupService,
                brokerAccountService,
                brokerSyncService,
                positionRepository,
                orderRepository,
                syncStateRepository);

        assertThat(service.getPositionsFromSnapshot("trader")).isEmpty();
        assertThat(service.getOrdersFromSnapshot("trader")).isEmpty();

        verifyNoInteractions(tradeExecutionService, brokerSyncService, positionRepository, orderRepository);
    }

    @Test
    void explicitAccountAuthorizationFailureIsNotConvertedToEmptyPositions() {
        when(userLookupService.getUserIdByUsername("trader")).thenReturn(7L);
        when(brokerAccountService.findCurrentAccountForUser(7L)).thenReturn(Optional.empty());
        when(tradeExecutionService.getAuthorizedAccountId("trader", "other-account"))
                .thenThrow(new BusinessException(ErrorCode.ACCESS_DENIED));

        PortfolioSnapshotService service = new PortfolioSnapshotService(
                tradeExecutionService,
                userLookupService,
                brokerAccountService,
                brokerSyncService,
                positionRepository,
                orderRepository,
                syncStateRepository);

        assertThatThrownBy(() -> service.getPositions("trader", "other-account", null))
                .isInstanceOf(BusinessException.class)
                .hasMessage(ErrorCode.ACCESS_DENIED.getMessage());
    }

    private Order localOrder(
            Long id, String externalOrderId, OrderStatus status, String createdAt) {
        Order order = new Order();
        order.setId(id);
        order.setAccountId("account-1");
        order.setBrokerName("ETRADE");
        order.setSymbol("AAPL");
        order.setSide(OrderSide.BUY);
        order.setQuantity(BigDecimal.ONE);
        order.setOrderType("MARKET");
        order.setStatus(status);
        order.setOrderSource(OrderSource.FLASH_TRADE);
        order.setExternalOrderId(externalOrderId);
        order.setCreatedAt(LocalDateTime.parse(createdAt));
        return order;
    }
}
