package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderSource;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.repository.BrokerSyncStateRepository;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.PositionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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
    private PositionRepository positionRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private BrokerSyncStateRepository syncStateRepository;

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
        when(brokerAccountService.getCurrentAccountForUser(7L)).thenReturn(account);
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
