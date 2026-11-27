package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.ComplexOrderRequest;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BrokerTradingStatus;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 交易执行服务
 * <p>
 * 职责：
 * <ul>
 *   <li>接收下单 / 撤单请求，路由到对应券商 BrokerClient</li>
 *   <li>幂等控制：通过 clientOrderId 防止重复下单（Redis SETNX）</li>
 *   <li>下单成功后将委托记录持久化到 orders 表</li>
 * </ul>
 */
@Service
public class TradeExecutionService {

    private static final Logger log = LoggerFactory.getLogger(TradeExecutionService.class);
    private static final String IDEMPOTENCY_KEY_PREFIX = "order:idempotency:";
    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);

    private final Map<String, BrokerClient>   brokerMap;
    private final BrokerAccountService        brokerAccountService;
    private final OrderRepository             orderRepository;
    private final UserRepository              userRepository;
    private final RedisTemplate<String, String> redisTemplate;
    private final RiskService                 riskService;

    public TradeExecutionService(List<BrokerClient> brokerClients,
                                 BrokerAccountService brokerAccountService,
                                 OrderRepository orderRepository,
                                 UserRepository userRepository,
                                 RedisTemplate<String, String> redisTemplate,
                                 RiskService riskService) {
        this.brokerMap       = brokerClients.stream()
                .collect(Collectors.toMap(BrokerClient::getBrokerName, Function.identity()));
        this.brokerAccountService = brokerAccountService;
        this.orderRepository = orderRepository;
        this.userRepository  = userRepository;
        this.redisTemplate   = redisTemplate;
        this.riskService     = riskService;
    }

    /**
     * 下单。
     *
     * @param username  当前登录用户名
     * @param accountId 可选的本系统账户 ID；仅允许后台绑定账户
     * @param request   下单请求（包含幂等 clientOrderId）
     * @return 下单结果（含券商侧 externalOrderId）
     */
    public PlaceOrderResult placeOrder(String username, Long accountId, OrderRequest request) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = resolveOrderBroker(mapping, request);
        String clientOrderId = request.getClientOrderId();
        if ("TASTYTRADE".equals(mapping.brokerName())
                && (clientOrderId == null || clientOrderId.isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade 下单必须提供 clientOrderId");
        }
        if (clientOrderId != null && (clientOrderId.isBlank() || clientOrderId.length() > 100)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "幂等 ID 必须为 1 到 100 个字符");
        }

        if (clientOrderId != null) {
            Optional<Order> existingOrder = findByClientOrderId(mapping, clientOrderId);
            if (existingOrder.isPresent()) {
                return resultForExistingOrder(existingOrder.get(), request);
            }
        }

        // リスクコントロールチェック
        if (riskService.isAccountBlocked(mapping.accountId())) {
            throw new BusinessException(ErrorCode.ACCOUNT_RISK_BLOCKED);
        }

        // 幂等检查
        if (clientOrderId != null) {
            String idempotencyKey = idempotencyKey(mapping, clientOrderId);
            Boolean isNew = redisTemplate.opsForValue()
                    .setIfAbsent(idempotencyKey, "SUBMITTING", IDEMPOTENCY_TTL);
            if (isNew == null) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "无法确认下单幂等状态；请查询订单状态后再操作");
            }
            if (!isNew) {
                return findByClientOrderId(mapping, clientOrderId)
                        .map(order -> resultForExistingOrder(order, request))
                        .orElseGet(() -> PlaceOrderResult.builder()
                                .success(false)
                                .message("相同下单请求正在处理或结果尚未确认；请先查询订单状态，不要重复提交")
                                .build());
            }
        }

        Order order = null;
        if (clientOrderId != null) {
            User user = userRepository.findById(mapping.userId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
            order = createOrder(mapping, user, request, clientOrderId);
            orderRepository.save(order);
        }

        // The committed UNKNOWN intent fences retries if the broker outcome or process is lost.
        PlaceOrderResult result = broker.placeOrder(mapping.accountId(), request);

        // 持久化委托记录
        if (result.isSuccess()) {
            if (order == null) {
                User user = userRepository.findById(mapping.userId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
                order = createOrder(mapping, user, request, null);
            }
            order.setExternalOrderId(result.getExternalOrderId());
            order.setStatus(OrderStatus.PENDING);
            orderRepository.save(order);
            log.info("下单成功 broker={} account={} symbol={} externalOrderId={}",
                    mapping.brokerName(), mapping.accountId(),
                    request.getSymbol(), result.getExternalOrderId());
        }

        return result;
    }

    private Order createOrder(
            AccountMapping mapping, User user, OrderRequest request, String clientOrderId) {
        Order order = new Order();
        order.setUser(user);
        order.setAccountId(mapping.accountId());
        order.setSymbol(request.getSymbol().toUpperCase(Locale.ROOT));
        order.setSide(request.getSide());
        order.setQuantity(java.math.BigDecimal.valueOf(request.getQuantity()));
        order.setPrice(request.getLimitPrice());
        order.setOrderType(request.getOrderType().name());
        order.setTimeInForce(request.getTimeInForce());
        order.setStopPrice(request.getStopPrice());
        order.setPositionEffect(request.getPositionEffect());
        order.setBrokerName(mapping.brokerName());
        order.setBrokerAccountId(mapping.brokerAccountId());
        order.setClientOrderId(clientOrderId);
        if (clientOrderId != null) {
            order.setStatus(OrderStatus.UNKNOWN);
        }
        return order;
    }

    private Optional<Order> findByClientOrderId(AccountMapping mapping, String clientOrderId) {
        return orderRepository.findByUserIdAndAccountIdAndBrokerNameAndClientOrderId(
                mapping.userId(), mapping.accountId(), mapping.brokerName(), clientOrderId);
    }

    private String idempotencyKey(AccountMapping mapping, String clientOrderId) {
        return IDEMPOTENCY_KEY_PREFIX + mapping.userId()
                + ":" + mapping.accountId().length() + ":" + mapping.accountId()
                + ":" + mapping.brokerName().length() + ":" + mapping.brokerName()
                + ":" + clientOrderId.length() + ":" + clientOrderId;
    }

    private PlaceOrderResult resultForExistingOrder(Order order, OrderRequest request) {
        if (!sameOrderIntent(order, request)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "幂等 ID 已用于不同的订单意图；请使用新的 clientOrderId");
        }
        if (order.getExternalOrderId() == null || order.getExternalOrderId().isBlank()) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .message("已有下单记录尚未确认券商订单号；请查询订单状态，不要重复提交")
                    .build();
        }
        return PlaceOrderResult.builder()
                .success(true)
                .externalOrderId(order.getExternalOrderId())
                .message("重复请求，返回已有委托")
                .build();
    }

    private boolean sameOrderIntent(Order order, OrderRequest request) {
        return Objects.equals(order.getSymbol(), request.getSymbol().toUpperCase(Locale.ROOT))
                && Objects.equals(order.getSide(), request.getSide())
                && Objects.equals(order.getPositionEffect(), request.getPositionEffect())
                && order.getQuantity() != null
                && order.getQuantity().compareTo(java.math.BigDecimal.valueOf(request.getQuantity())) == 0
                && Objects.equals(order.getOrderType(), request.getOrderType().name())
                && samePrice(order.getPrice(), request.getLimitPrice())
                && samePrice(order.getStopPrice(), request.getStopPrice())
                && Objects.equals(order.getTimeInForce(), request.getTimeInForce());
    }

    private boolean samePrice(java.math.BigDecimal first, java.math.BigDecimal second) {
        return first == null ? second == null : second != null && first.compareTo(second) == 0;
    }

    /**
     * 撤单。
     *
     * @param username        当前登录用户名
     * @param accountId       可选的本系统账户 ID；仅允许后台绑定账户
     * @param externalOrderId 券商侧订单 ID
     */
    @Transactional
    public void cancelOrder(String username, Long accountId, String externalOrderId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }

        broker.cancelOrder(mapping.accountId(), externalOrderId);

        // 更新本地委托状态
        orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                        mapping.userId(), mapping.accountId(), mapping.brokerName(), externalOrderId)
                .ifPresent(order -> {
                    order.setStatus(OrderStatus.CANCELLED);
                    orderRepository.save(order);
                });

        log.info("撤单成功 broker={} account={} externalOrderId={}",
                mapping.brokerName(), mapping.accountId(), externalOrderId);
    }

    /**
     * 查询单笔委托状态（直接调用券商 API，不走缓存）。
     */
    public BrokerOrder getOrderStatus(String username, Long accountId, String externalOrderId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        return broker.getOrderStatus(mapping.accountId(), externalOrderId);
    }

    public List<PositionResponse> getLivePositions(
            String username, String requestedAccountId, String symbol) {
        AccountMapping mapping = resolveAuthorizedAccount(username, null);
        validateRequestedAccountId(mapping, requestedAccountId);
        BrokerPortfolio portfolio = brokerMap.get(mapping.brokerName()).getPortfolio(mapping.accountId());
        if (portfolio == null || portfolio.getPositions() == null) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓响应无效");
        }
        for (BrokerPosition position : portfolio.getPositions()) {
            if (position == null || position.getSymbol() == null || position.getSymbol().isBlank()
                    || position.getQuantity() == null) {
                throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓响应缺少标的或数量");
            }
        }

        String normalizedSymbol = symbol == null ? null : symbol.trim().toUpperCase(Locale.ROOT);
        return portfolio.getPositions().stream()
                .filter(position -> normalizedSymbol == null || normalizedSymbol.isEmpty()
                        || normalizedSymbol.equalsIgnoreCase(position.getSymbol()))
                .sorted(Comparator.comparing(BrokerPosition::getSymbol,
                        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .map(position -> PositionResponse.builder()
                        .accountId(mapping.accountId())
                        .symbol(position.getSymbol())
                        .quantity(position.getQuantity())
                        .averageCost(position.getAverageCost())
                        .currentPrice(position.getCurrentPrice())
                        .marketValue(position.getMarketValue())
                        .unrealizedPnl(position.getUnrealizedPnl())
                        .brokerName(mapping.brokerName())
                        .updatedAt(LocalDateTime.now())
                        .build())
                .toList();
    }

    public String getAuthorizedAccountId(String username, String requestedAccountId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, null);
        validateRequestedAccountId(mapping, requestedAccountId);
        return mapping.accountId();
    }

    public List<OrderResponse> getLiveOrders(String username) {
        AccountMapping mapping = resolveAuthorizedAccount(username, null);
        List<BrokerOrder> brokerOrders = brokerMap.get(mapping.brokerName()).getOrders(mapping.accountId());
        if (brokerOrders == null) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商订单响应无效");
        }
        return brokerOrders.stream()
                .map(order -> toLiveOrderResponse(order, mapping))
                .sorted(Comparator.comparing(OrderResponse::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private OrderResponse toLiveOrderResponse(BrokerOrder brokerOrder, AccountMapping mapping) {
        if (brokerOrder == null) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商订单响应包含空订单");
        }
        if (brokerOrder.getSide() == null || brokerOrder.getSymbol() == null
                || brokerOrder.getSymbol().isBlank() || brokerOrder.getQuantity() == null
                || brokerOrder.getExternalOrderId() == null
                || brokerOrder.getExternalOrderId().isBlank()) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商订单响应缺少必要字段");
        }
        OrderSide side;
        try {
            side = OrderSide.valueOf(brokerOrder.getSide().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商订单方向无法识别");
        }
        OrderStatus status;
        try {
            status = brokerOrder.getStatus() == null
                    ? OrderStatus.UNKNOWN
                    : OrderStatus.valueOf(brokerOrder.getStatus().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            status = OrderStatus.UNKNOWN;
        }
        return OrderResponse.builder()
                .accountId(mapping.accountId())
                .symbol(brokerOrder.getSymbol())
                .side(side)
                .positionEffect(brokerOrder.getPositionEffect())
                .quantity(brokerOrder.getQuantity())
                .price(brokerOrder.getPrice())
                .status(status)
                .brokerName(mapping.brokerName())
                .externalOrderId(brokerOrder.getExternalOrderId())
                .createdAt(brokerOrder.getCreatedAt())
                .filledAt(brokerOrder.getFilledAt())
                .build();
    }

    public BrokerOrderPreview previewOrder(String username, Long accountId, OrderRequest request) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = resolveOrderBroker(mapping, request);
        return broker.previewOrder(mapping.accountId(), request);
    }

    @Transactional
    public PlaceOrderResult replaceOrder(String username, Long accountId,
                                         String externalOrderId, OrderRequest request) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = resolveOrderBroker(mapping, request);
        PlaceOrderResult result = broker.replaceOrder(mapping.accountId(), externalOrderId, request);
        if (result.isSuccess()) {
            orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                            mapping.userId(), mapping.accountId(), mapping.brokerName(), externalOrderId)
                    .ifPresent(order -> order.setStatus(OrderStatus.CANCELLED));
        }
        return result;
    }

    public PlaceOrderResult placeComplexOrder(String username, Long accountId,
                                              ComplexOrderRequest request) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        if (riskService.isAccountBlocked(mapping.accountId())) {
            throw new BusinessException(ErrorCode.ACCOUNT_RISK_BLOCKED);
        }
        return broker.placeComplexOrder(mapping.accountId(), request);
    }

    public void cancelComplexOrder(String username, Long accountId,
                                   String externalComplexOrderId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        broker.cancelComplexOrder(mapping.accountId(), externalComplexOrderId);
    }

    public BrokerAccountSummary getAccountSummary(String username, Long accountId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        return brokerMap.get(mapping.brokerName()).getAccountSummary(mapping.accountId());
    }

    public BrokerTradingStatus getTradingStatus(String username, Long accountId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        return brokerMap.get(mapping.brokerName()).getTradingStatus(mapping.accountId());
    }

    public List<BrokerBalanceSnapshot> getBalanceSnapshots(
            String username, Long accountId, LocalDate snapshotDate, BalanceSnapshotTimeOfDay timeOfDay) {
        if (snapshotDate == null || timeOfDay == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "余额快照日期和时点不能为空");
        }
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        if (!"TASTYTRADE".equalsIgnoreCase(mapping.brokerName())) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "当前券商未提供账户余额快照接口");
        }
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        return broker.getBalanceSnapshots(mapping.accountId(), snapshotDate, timeOfDay);
    }

    // -------------------------------------------------------------------------
    // 工具方法
    // -------------------------------------------------------------------------

    private AccountMapping resolveAuthorizedAccount(String username, Long accountId) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
        BrokerAccountDto account = brokerAccountService.getCurrentAccountForUser(user.getId());
        if (!Objects.equals(account.getUserId(), user.getId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        if (accountId != null && !Objects.equals(account.getId(), accountId)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        if (!"ACTIVE".equalsIgnoreCase(account.getStatus())) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "券商账户未启用");
        }
        String brokerName = account.getBrokerCode();
        if (brokerName == null || brokerName.isBlank()) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE, "券商账户未关联有效券商");
        }
        brokerName = brokerName.trim().toUpperCase(Locale.ROOT);
        if (!brokerMap.containsKey(brokerName)) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + brokerName);
        }
        return new AccountMapping(user.getId(), account.getId(), account.getAccountNo(), brokerName);
    }

    private BrokerClient resolveOrderBroker(AccountMapping mapping, OrderRequest request) {
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        if (request.getPositionEffect() == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "必须明确指定开仓或平仓意图；订单未发送");
        }
        if (!broker.supportsOrderAction(request.getSide(), request.getPositionEffect())) {
            String action = request.getSide() == null ? "未知方向"
                    : request.getSide() == com.tradex.flashtrade.entity.OrderSide.BUY
                    ? (request.getPositionEffect() == com.tradex.flashtrade.entity.PositionEffect.OPEN
                    ? "买入开仓" : "买入平仓")
                    : (request.getPositionEffect() == com.tradex.flashtrade.entity.PositionEffect.OPEN
                    ? "卖出开仓" : "卖出平仓");
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "当前券商尚未启用“" + action + "”动作支持；订单未发送");
        }
        return broker;
    }

    private void validateRequestedAccountId(AccountMapping mapping, String requestedAccountId) {
        if (requestedAccountId != null && !requestedAccountId.isBlank()
                && !requestedAccountId.equals(mapping.accountId())
                && !requestedAccountId.equals(String.valueOf(mapping.brokerAccountId()))) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    private record AccountMapping(
            Long userId, Long brokerAccountId, String accountId, String brokerName) {}
}
