package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.TradeResponse;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderFailureReason;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class PortfolioService {

    private final OrderRepository    orderRepository;
    private final TradeRepository    tradeRepository;
    private final UserLookupService  userLookupService;
    private final BrokerAccountService brokerAccountService;

    public PortfolioService(OrderRepository orderRepository,
                            TradeRepository tradeRepository,
                            UserLookupService userLookupService,
                            BrokerAccountService brokerAccountService) {
        this.orderRepository    = orderRepository;
        this.tradeRepository    = tradeRepository;
        this.userLookupService  = userLookupService;
        this.brokerAccountService = brokerAccountService;
    }

    /** 带分页的委托列表 */
    public Page<OrderResponse> getOrders(String username, OrderStatus status, Pageable pageable) {
        Long userId = userLookupService.getUserIdByUsername(username);
        Optional<BrokerAccountDto> currentAccount = currentAccount(userId);
        if (currentAccount.isEmpty()) {
            return Page.empty(pageable);
        }
        BrokerAccountDto account = currentAccount.get();
        Page<Order> orders = status == null
                ? orderRepository.findByUserIdAndAccountIdAndBrokerNameOrderByCreatedAtDesc(
                        userId, account.getAccountNo(), account.getBrokerCode(), pageable)
                : orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusOrderByCreatedAtDesc(
                        userId, account.getAccountNo(), account.getBrokerCode(), status, pageable);
        return orders.map(this::toOrderResponse);
    }

    /** 不分页的委托列表（全量） */
    public List<OrderResponse> getAllOrders(String username, OrderStatus status) {
        Long userId = userLookupService.getUserIdByUsername(username);
        Optional<BrokerAccountDto> currentAccount = currentAccount(userId);
        if (currentAccount.isEmpty()) {
            return List.of();
        }
        BrokerAccountDto account = currentAccount.get();
        List<Order> orders = status == null
                ? orderRepository.findByUserIdAndAccountIdAndBrokerNameOrderByCreatedAtDesc(
                        userId, account.getAccountNo(), account.getBrokerCode())
                : orderRepository.findByUserIdAndAccountIdAndBrokerNameAndStatusOrderByCreatedAtDesc(
                        userId, account.getAccountNo(), account.getBrokerCode(), status);
        return orders.stream().map(this::toOrderResponse).toList();
    }

    /** 成約一覧（全件） */
    public List<TradeResponse> getTrades(String username) {
        Long userId = userLookupService.getUserIdByUsername(username);
        return currentAccount(userId)
                .map(account -> tradeRepository
                        .findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtDesc(
                                userId, account.getAccountNo(), account.getBrokerCode()))
                .orElseGet(List::of)
                .stream()
                .map(this::toTradeResponse)
                .toList();
    }

    /** 成交列表（含券商筛选） */
    public List<TradeResponse> getTradesByBroker(String username, String brokerName) {
        Long userId = userLookupService.getUserIdByUsername(username);
        Optional<BrokerAccountDto> account = currentAccount(userId);
        if (account.isEmpty()
                || !account.get().getBrokerCode().equalsIgnoreCase(brokerName)) {
            return List.of();
        }
        return tradeRepository.findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtDesc(
                        userId, account.get().getAccountNo(), account.get().getBrokerCode()).stream()
                .map(this::toTradeResponse)
                .toList();
    }

    private Optional<BrokerAccountDto> currentAccount(Long userId) {
        return brokerAccountService.findCurrentAccountForUser(userId)
                .filter(account -> userId.equals(account.getCurrentBindingUserId()))
                .filter(account -> account.getAccountNo() != null
                        && account.getBrokerCode() != null
                        && !account.getBrokerCode().isBlank());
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
                .failureReason(o.getFailureReason())
                .failureReasonDetail(OrderFailureReason.detailForCode(o.getFailureReason()))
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
                .platformFee(t.getPlatformFee())
                .platformFeeRatePer10000Shares(t.getPlatformFeeRatePer10000Shares())
                .platformFeeRatePerShare(t.getPlatformFeeRatePerShare())
                .brokerName(t.getBrokerName())
                .externalTradeId(t.getExternalTradeId())
                .orderId(t.getOrder() != null ? t.getOrder().getId() : null)
                .tradedAt(t.getTradedAt())
                .build();
    }
}
