package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.TradeResponse;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class PortfolioService {

    private final OrderRepository    orderRepository;
    private final TradeRepository    tradeRepository;
    private final UserLookupService  userLookupService;

    public PortfolioService(OrderRepository orderRepository,
                            TradeRepository tradeRepository,
                            UserLookupService userLookupService) {
        this.orderRepository    = orderRepository;
        this.tradeRepository    = tradeRepository;
        this.userLookupService  = userLookupService;
    }

    /** 带分页的委托列表 */
    public Page<OrderResponse> getOrders(String username, OrderStatus status, Pageable pageable) {
        Long userId = userLookupService.getUserIdByUsername(username);
        Page<Order> orders = (status == null)
                ? orderRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                : orderRepository.findByUserIdAndStatusOrderByCreatedAtDesc(userId, status, pageable);
        return orders.map(this::toOrderResponse);
    }

    /** 不分页的委托列表（全量） */
    public List<OrderResponse> getAllOrders(String username, OrderStatus status) {
        Long userId = userLookupService.getUserIdByUsername(username);
        List<Order> orders = (status == null)
                ? orderRepository.findByUserIdOrderByCreatedAtDesc(userId)
                : orderRepository.findByUserIdAndStatusOrderByCreatedAtDesc(userId, status);
        return orders.stream().map(this::toOrderResponse).toList();
    }

    /** 成約一覧（全件） */
    public List<TradeResponse> getTrades(String username) {
        Long userId = userLookupService.getUserIdByUsername(username);
        return tradeRepository.findByUserIdOrderByTradedAtDesc(userId).stream()
                .map(this::toTradeResponse)
                .toList();
    }

    /** 成交列表（含券商筛选） */
    public List<TradeResponse> getTradesByBroker(String username, String brokerName) {
        Long userId = userLookupService.getUserIdByUsername(username);
        return tradeRepository.findByUserIdAndBrokerNameOrderByTradedAtDesc(userId, brokerName).stream()
                .map(this::toTradeResponse)
                .toList();
    }

    // ---- mapping helpers ----

    private OrderResponse toOrderResponse(Order o) {
        return OrderResponse.builder()
                .id(o.getId())
                .accountId(o.getAccountId())
                .symbol(o.getSymbol())
                .side(o.getSide())
                .positionEffect(o.getPositionEffect())
                .quantity(o.getQuantity())
                .filledQuantity(o.getFilledQuantity())
                .price(o.getPrice())
                .status(o.getStatus())
                .orderSource(o.getOrderSource())
                .orderType(o.getOrderType())
                .timeInForce(o.getTimeInForce())
                .stopPrice(o.getStopPrice())
                .brokerName(o.getBrokerName())
                .externalOrderId(o.getExternalOrderId())
                .createdAt(o.getCreatedAt())
                .filledAt(o.getFilledAt())
                .build();
    }

    private TradeResponse toTradeResponse(Trade t) {
        return TradeResponse.builder()
                .id(t.getId())
                .accountId(t.getAccountId())
                .symbol(t.getSymbol())
                .side(t.getSide())
                .quantity(t.getQuantity())
                .price(t.getPrice())
                .commission(t.getCommission())
                .brokerName(t.getBrokerName())
                .externalTradeId(t.getExternalTradeId())
                .orderId(t.getOrder() != null ? t.getOrder().getId() : null)
                .tradedAt(t.getTradedAt())
                .build();
    }
}
