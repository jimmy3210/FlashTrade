package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerResponseDetails;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.ComplexOrderRequest;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BrokerTradingStatus;
import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsExecutionResponse;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsPreviewResponse;
import com.tradex.flashtrade.dto.trade.CloseAllConflictCancellationResponse;
import com.tradex.flashtrade.dto.trade.CloseOrderExecutionResult;
import com.tradex.flashtrade.dto.trade.CloseOrderConflict;
import com.tradex.flashtrade.dto.trade.CloseOrderConflictCancellationResult;
import com.tradex.flashtrade.dto.trade.CloseOrderPlan;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderFailureReason;
import com.tradex.flashtrade.entity.OrderSubmissionAttempt;
import com.tradex.flashtrade.entity.OrderSubmissionAttemptOutcome;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderSource;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerResponseException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.OrderSubmissionAttemptRepository;
import com.tradex.flashtrade.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.reactive.function.client.WebClientRequestException;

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
    private static final String ORDER_MUTATION_KEY_PREFIX = "order:mutation:";
    private static final Duration ORDER_MUTATION_TTL = Duration.ofMinutes(2);
    private static final String POSITION_NETTING_MUTATION_KEY_PREFIX = "order:position-netting:";
    private static final String CLOSE_ALL_MUTATION_KEY_PREFIX = "order:close-all:";
    private static final Duration CLOSE_ALL_MUTATION_TTL = Duration.ofMinutes(10);
    private static final long MAX_TASTYTRADE_QUOTE_AGE_MILLIS = 5_000;
    private static final Pattern TASTYTRADE_EQUITY_SYMBOL_PATTERN =
            Pattern.compile("[A-Za-z][A-Za-z0-9.\\-]{0,9}");
    private static final Pattern EXTERNAL_ORDER_ID_PATTERN =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,99}");
    private static final Pattern CLOSE_OPERATION_ID_PATTERN = Pattern.compile("[0-9a-fA-F]{32}");
    private static final Pattern SNAPSHOT_FINGERPRINT_PATTERN = Pattern.compile("[0-9a-fA-F]{64}");
    private static final DefaultRedisScript<Long> RELEASE_MUTATION_LOCK_SCRIPT =
            new DefaultRedisScript<>(
                    "if redis.call('get', KEYS[1]) == ARGV[1] then " +
                            "return redis.call('del', KEYS[1]) else return 0 end",
                    Long.class);

    private final Map<String, BrokerClient>   brokerMap;
    private final BrokerAccountService        brokerAccountService;
    private final BrokerService              brokerService;
    private final OrderRepository             orderRepository;
    private final OrderSubmissionAttemptRepository orderSubmissionAttemptRepository;
    private final UserRepository              userRepository;
    private final RedisTemplate<String, String> redisTemplate;
    private final RiskService                 riskService;
    private final MarketDataService            marketDataService;
    private final BrokerAccountBalanceSyncService balanceSyncService;

    @Autowired
    public TradeExecutionService(List<BrokerClient> brokerClients,
                                 BrokerAccountService brokerAccountService,
                                 BrokerService brokerService,
                                 OrderRepository orderRepository,
                                 OrderSubmissionAttemptRepository orderSubmissionAttemptRepository,
                                 UserRepository userRepository,
                                 RedisTemplate<String, String> redisTemplate,
                                 MarketDataService marketDataService,
                                 RiskService riskService,
                                 BrokerAccountBalanceSyncService balanceSyncService) {
        this.brokerMap       = brokerClients.stream()
                .collect(Collectors.toMap(BrokerClient::getBrokerName, Function.identity()));
        this.brokerAccountService = brokerAccountService;
        this.brokerService = brokerService;
        this.orderRepository = orderRepository;
        this.orderSubmissionAttemptRepository = orderSubmissionAttemptRepository;
        this.userRepository  = userRepository;
        this.redisTemplate   = redisTemplate;
        this.riskService     = riskService;
        this.marketDataService = marketDataService;
        this.balanceSyncService = balanceSyncService;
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
        if (request == null) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "订单参数不能为空");
        }
        try {
            if (request.getPositionEffect() == null) {
                return placeOrderWithAutomaticPositionEffect(username, accountId, request);
            }
            AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
            String lockKey = positionNettingMutationKey(mapping, request.getSymbol());
            String lockToken = acquireOrderMutationLockForSubmission(lockKey);
            try {
                return placeOrder(username, mapping, request, false);
            } finally {
                releaseOrderMutationLock(lockKey, lockToken);
            }
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.ORDER_NOT_SENT
                    || exception.getErrorCode() == ErrorCode.ACCOUNT_RISK_BLOCKED) {
                recordNotSentOrderIfAbsent(
                        username, accountId, request, exception.getMessage());
            }
            throw exception;
        }
    }

    private void recordNotSentOrderIfAbsent(
            String username, Long accountId, OrderRequest request, String failureReason) {
        String clientOrderId = request.getClientOrderId();
        if (clientOrderId == null || clientOrderId.isBlank() || clientOrderId.length() > 100
                || request.getSymbol() == null || request.getSymbol().isBlank()
                || request.getSide() == null || request.getOrderType() == null
                || request.getQuantity() < 1) {
            return;
        }

        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        if (findByClientOrderId(mapping, clientOrderId).isPresent()) {
            return;
        }

        User user = userRepository.findById(mapping.userId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
        Order order = createOrder(mapping, user, request, clientOrderId);
        order.setStatus(OrderStatus.REJECTED);
        setFailureReason(order, failureReason);
        try {
            orderRepository.save(order);
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            if (findByClientOrderId(mapping, clientOrderId).isEmpty()) {
                throw exception;
            }
        }
    }

    private PlaceOrderResult placeOrderWithAutomaticPositionEffect(
            String username, Long accountId, OrderRequest request) {
        if (request == null || request.getSymbol() == null || request.getSymbol().isBlank()
                || request.getSide() == null || request.getOrderType() == null
                || request.getQuantity() < 1) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "订单参数无效；订单未发送");
        }
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        try {
            ensureNoCloseAllOperation(mapping);
        } catch (DataAccessException exception) {
            throw orderNotSentException("下单前检查失败，订单未发送，请稍后重试");
        }
        BrokerClient broker;
        try {
            broker = resolveCloseAllBroker(mapping);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.BROKER_UNAVAILABLE) {
                throw orderNotSentException("券商连接不可用，订单未发送，请稍后重试");
            }
            throw exception;
        }
        validateClientOrderId(mapping, request.getClientOrderId());

        String lockKey = positionNettingMutationKey(mapping, request.getSymbol());
        String lockToken = acquireOrderMutationLockForSubmission(lockKey);
        try {
            try {
                ensureNoCloseAllOperation(mapping);
                ensureAccountNotRiskBlocked(mapping);
            } catch (DataAccessException exception) {
                throw orderNotSentException("下单前账户检查失败，订单未发送，请稍后重试");
            }

            if (request.getClientOrderId() != null) {
                Optional<Order> existing;
                try {
                    existing = findByClientOrderId(mapping, request.getClientOrderId());
                } catch (DataAccessException exception) {
                    throw orderNotSentException("下单前订单检查失败，订单未发送，请稍后重试");
                }
                if (existing.isPresent()) {
                    OrderRequest expected = copyOrderRequest(request);
                    expected.setSymbol(request.getSymbol().trim().toUpperCase(Locale.ROOT));
                    expected.setPositionEffect(existing.get().getPositionEffect());
                    if (!sameOrderIntent(existing.get(), expected)) {
                        throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                                "幂等 ID 已用于不同的订单意图；请使用新的 clientOrderId");
                    }
                    return resultForExistingOrder(existing.get(), expected);
                }
                Optional<Order> existingSplitClose;
                try {
                    existingSplitClose = findByClientOrderId(
                            mapping, splitCloseClientOrderId(request.getClientOrderId()));
                } catch (DataAccessException exception) {
                    throw orderNotSentException("下单前订单检查失败，订单未发送，请稍后重试");
                }
                if (existingSplitClose.isPresent()) {
                    return resumeAutomaticOrder(
                            username, mapping, request, existingSplitClose.get());
                }
            }

            List<OrderRequest> plan;
            try {
                plan = buildAutomaticOrderPlan(mapping, broker, request);
            } catch (BrokerApiException | DataAccessException exception) {
                throw orderNotSentException("下单前无法确认账户状态，订单未发送，请稍后重试");
            } catch (BusinessException exception) {
                if (exception.getErrorCode() == ErrorCode.BROKER_UNAVAILABLE
                        || exception.getErrorCode() == ErrorCode.TOO_MANY_REQUESTS) {
                    throw orderNotSentException("下单前无法确认账户状态，订单未发送，请稍后重试");
                }
                throw exception;
            }
            if (isAutomaticTimeInForce(request)) {
                String resolvedTimeInForce = resolveAutomaticTimeInForce(broker, mapping, request);
                plan.forEach(orderRequest -> orderRequest.setTimeInForce(resolvedTimeInForce));
            }
            if (plan.size() == 1) {
                return placeOrder(username, mapping, plan.getFirst(), false);
            }
            if (request.getClientOrderId() == null) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                        "跨越现有持仓时必须提供 clientOrderId；订单未发送");
            }
            return submitAutomaticSplit(username, mapping, plan);
        } finally {
            releaseOrderMutationLock(lockKey, lockToken);
        }
    }

    private List<OrderRequest> buildAutomaticOrderPlan(
            AccountMapping mapping, BrokerClient broker, OrderRequest request) {
        if (request.getSymbol() == null || request.getSymbol().isBlank()
                || request.getSide() == null || request.getOrderType() == null
                || request.getQuantity() < 1) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "订单参数无效；订单未发送");
        }

        String symbol = request.getSymbol().trim().toUpperCase(Locale.ROOT);
        BrokerPortfolio portfolio = broker.getPortfolio(mapping.accountId());
        if (portfolio == null || portfolio.getPositions() == null) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓响应无效；订单未发送");
        }
        if ((portfolio.getAccountId() != null
                && !mapping.accountId().equals(portfolio.getAccountId()))
                || (portfolio.getBrokerName() != null
                && !mapping.brokerName().equalsIgnoreCase(portfolio.getBrokerName()))) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓账户范围不匹配；订单未发送");
        }

        BigDecimal currentQuantity = BigDecimal.ZERO;
        Set<String> symbols = new HashSet<>();
        for (BrokerPosition position : portfolio.getPositions()) {
            if (position == null || position.getSymbol() == null || position.getSymbol().isBlank()
                    || position.getQuantity() == null) {
                throw new BrokerApiException(mapping.brokerName(), 502,
                        "券商持仓响应缺少标的或数量；订单未发送");
            }
            String positionSymbol = position.getSymbol().trim().toUpperCase(Locale.ROOT);
            if (!symbols.add(positionSymbol)) {
                throw new BrokerApiException(mapping.brokerName(), 502,
                        "券商持仓响应包含重复标的；订单未发送");
            }
            if (symbol.equals(positionSymbol)) {
                currentQuantity = position.getQuantity();
            }
        }

        int requestedQuantity = request.getQuantity();
        boolean closesOpposingPosition = request.getSide() == OrderSide.SELL
                ? currentQuantity.signum() > 0
                : currentQuantity.signum() < 0;
        if (!closesOpposingPosition) {
            request.setSymbol(symbol);
            request.setPositionEffect(PositionEffect.OPEN);
            ensureSupportedOrderAction(broker, request);
            return List.of(request);
        }

        BigDecimal closeQuantity = currentQuantity.abs()
                .min(BigDecimal.valueOf(requestedQuantity));
        if (closeQuantity.compareTo(BigDecimal.valueOf(requestedQuantity)) >= 0) {
            request.setSymbol(symbol);
            request.setPositionEffect(PositionEffect.CLOSE);
            ensureSupportedOrderAction(broker, request);
            return List.of(request);
        }

        final int closeShares;
        try {
            closeShares = closeQuantity.intValueExact();
        } catch (ArithmeticException exception) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "当前持仓含小数股，无法安全拆分订单；订单未发送");
        }
        if (closeShares < 1) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "当前持仓数量无法安全拆分订单；订单未发送");
        }

        OrderRequest closeRequest = copyOrderRequest(request);
        closeRequest.setSymbol(symbol);
        closeRequest.setQuantity(closeShares);
        closeRequest.setPositionEffect(PositionEffect.CLOSE);

        OrderRequest openRequest = copyOrderRequest(request);
        openRequest.setSymbol(symbol);
        openRequest.setQuantity(requestedQuantity - closeShares);
        openRequest.setPositionEffect(PositionEffect.OPEN);
        ensureSupportedOrderAction(broker, closeRequest);
        ensureSupportedOrderAction(broker, openRequest);
        return List.of(closeRequest, openRequest);
    }

    private void ensureNoActiveOrdersForSymbol(
            AccountMapping mapping, BrokerClient broker, String requestedSymbol) {
        ensureNoActiveOrdersForSymbol(mapping, broker, requestedSymbol, null, null);
    }

    private void ensureNoActiveOrdersForSymbol(
            AccountMapping mapping,
            BrokerClient broker,
            String requestedSymbol,
            String allowedClientOrderId,
            String allowedExternalOrderId) {
        String symbol = requestedSymbol.trim().toUpperCase(Locale.ROOT);
        List<Order> localOrders = orderRepository
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        mapping.userId(), mapping.accountId(), mapping.brokerName(),
                        List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED, OrderStatus.UNKNOWN));
        if (localOrders.stream().anyMatch(order ->
                !Objects.equals(order.getClientOrderId(), allowedClientOrderId)
                        && (order.getSymbol() == null
                        || symbol.equalsIgnoreCase(order.getSymbol())))) {
            throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                    "该标的存在未完成或结果未确认的订单；请勿重复提交");
        }

        List<BrokerOrder> brokerOrders = broker.getOrders(mapping.accountId());
        if (brokerOrders == null) {
            throw new BrokerApiException(mapping.brokerName(), 502,
                    "券商订单响应无效；无法确认是否存在冲突委托");
        }
        for (BrokerOrder order : brokerOrders) {
            if (order == null || order.getSymbol() == null || order.getSymbol().isBlank()) {
                throw new BrokerApiException(mapping.brokerName(), 502,
                        "券商订单响应缺少标的；无法确认是否存在冲突委托");
            }
            if (!symbol.equalsIgnoreCase(order.getSymbol().trim())) {
                continue;
            }
            if (allowedExternalOrderId != null
                    && allowedExternalOrderId.equals(order.getExternalOrderId())) {
                continue;
            }
            OrderStatus status = parseOrderStatus(order.getStatus());
            if (status == OrderStatus.PENDING || status == OrderStatus.PARTIALLY_FILLED
                    || status == OrderStatus.UNKNOWN) {
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "该标的存在未完成或结果未确认的券商委托；请勿重复提交");
            }
        }
    }

    private PlaceOrderResult submitAutomaticSplit(
            String username, AccountMapping mapping, List<OrderRequest> plan) {
        OrderRequest closeRequest = plan.getFirst();
        OrderRequest openRequest = plan.getLast();
        String operationId = closeRequest.getClientOrderId();
        closeRequest.setClientOrderId(splitCloseClientOrderId(operationId));
        openRequest.setClientOrderId(splitOpenClientOrderId(operationId));

        PlaceOrderResult closeResult = placeOrder(
                username, mapping, closeRequest, false);
        if (closeResult == null || !closeResult.isSuccess()) {
            return closeResult == null
                    ? unknownOrderResult(null, "平仓订单响应无效；未发送后续开仓订单")
                    : closeResult;
        }
        if (!isValidExternalOrderId(closeResult.getExternalOrderId())) {
            return unknownOrderResult(closeResult.getExternalOrderId(),
                    "平仓部分可能已受理，但订单号未确认；未发送后续开仓订单");
        }

        PlaceOrderResult openResult;
        try {
            openResult = placeOrder(username, mapping, openRequest, false);
        } catch (BrokerApiException | DataAccessException exception) {
            return partialOrderResult(
                    closeResult.getExternalOrderId(),
                    true,
                    "剩余开仓部分结果未确认，请核对订单一览后再操作");
        } catch (BusinessException exception) {
            return partialOrderResult(
                    closeResult.getExternalOrderId(),
                    exception.getErrorCode() == ErrorCode.ORDER_RESULT_UNCONFIRMED
                            || exception.getErrorCode() == ErrorCode.BROKER_UNAVAILABLE,
                    "剩余开仓部分未能确认提交：" + exception.getMessage());
        }
        if (openResult == null || !openResult.isSuccess()) {
            boolean outcomeUnknown = openResult == null || openResult.isOutcomeUnknown();
            return partialOrderResult(
                    closeResult.getExternalOrderId(),
                    outcomeUnknown,
                    "剩余开仓部分" + (outcomeUnknown ? "结果未确认" : "提交失败")
                            + (openResult == null || openResult.getMessage() == null
                                    ? "" : "：" + openResult.getMessage()));
        }
        if (!isValidExternalOrderId(openResult.getExternalOrderId())) {
            return unknownOrderResult(closeResult.getExternalOrderId(),
                    "平仓部分已受理，但剩余开仓部分订单号未确认；请核对订单一览");
        }
        return PlaceOrderResult.builder()
                .success(true)
                .externalOrderId(openResult.getExternalOrderId())
                .message("平仓与剩余开仓订单均已受理；成交状态请在订单一览核对")
                .build();
    }

    private PlaceOrderResult resumeAutomaticOrder(
            String username, AccountMapping mapping, OrderRequest request, Order existingCloseOrder) {
        if (!sameAutomaticOrderIntent(existingCloseOrder, request)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "幂等 ID 已用于不同的订单意图；请使用新的 clientOrderId");
        }

        int existingQuantity;
        try {
            existingQuantity = existingCloseOrder.getQuantity().intValueExact();
        } catch (ArithmeticException | NullPointerException exception) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "已有订单数量无效，无法安全继续；请勿重复提交");
        }
        if (existingCloseOrder.getPositionEffect() != PositionEffect.CLOSE
                || existingQuantity < 1 || existingQuantity >= request.getQuantity()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "幂等 ID 已用于不同的订单意图；请使用新的 clientOrderId");
        }

        OrderRequest closeIntent = copyOrderRequest(request);
        closeIntent.setQuantity(existingQuantity);
        closeIntent.setPositionEffect(PositionEffect.CLOSE);
        if (existingCloseOrder.getStatus() == OrderStatus.REJECTED
                || existingCloseOrder.getStatus() == OrderStatus.CANCELLED
                || existingCloseOrder.getStatus() == OrderStatus.EXPIRED) {
            return resultForExistingOrder(existingCloseOrder, closeIntent);
        }
        OrderRequest openIntent = copyOrderRequest(request);
        openIntent.setQuantity(request.getQuantity() - existingQuantity);
        openIntent.setPositionEffect(PositionEffect.OPEN);
        openIntent.setClientOrderId(splitOpenClientOrderId(request.getClientOrderId()));
        if (isAutomaticTimeInForce(openIntent)) {
            openIntent.setTimeInForce(existingCloseOrder.getTimeInForce());
        }
        Optional<Order> existingOpenOrder = findByClientOrderId(mapping, openIntent.getClientOrderId());
        if (existingOpenOrder.isPresent()) {
            return resultForExistingOrder(existingOpenOrder.get(), openIntent);
        }

        if (existingCloseOrder.getStatus() == OrderStatus.UNKNOWN
                || !isValidExternalOrderId(existingCloseOrder.getExternalOrderId())) {
            return resultForExistingOrder(existingCloseOrder, closeIntent);
        }
        BrokerOrder brokerOrder = getVerifiedBrokerOrder(
                resolveCloseAllBroker(mapping), mapping, existingCloseOrder.getExternalOrderId());
        if (brokerOrder.getSymbol() == null
                || !brokerOrder.getSymbol().equalsIgnoreCase(request.getSymbol().trim())
                || brokerOrder.getSide() == null
                || !brokerOrder.getSide().equalsIgnoreCase(request.getSide().name())
                || brokerOrder.getQuantity() == null
                || brokerOrder.getQuantity().compareTo(
                        BigDecimal.valueOf(existingQuantity)) != 0) {
            throw new BrokerApiException(mapping.brokerName(), 502,
                    "平仓订单状态与本地记录不匹配；未继续提交开仓部分");
        }
        applyBrokerOrderStatus(existingCloseOrder, brokerOrder);
        orderRepository.save(existingCloseOrder);
        if (existingCloseOrder.getStatus() != OrderStatus.PENDING
                && existingCloseOrder.getStatus() != OrderStatus.PARTIALLY_FILLED
                && existingCloseOrder.getStatus() != OrderStatus.FILLED) {
            return existingCloseOrder.getStatus() == OrderStatus.REJECTED
                    || existingCloseOrder.getStatus() == OrderStatus.CANCELLED
                    || existingCloseOrder.getStatus() == OrderStatus.EXPIRED
                    ? resultForExistingOrder(existingCloseOrder, closeIntent)
                    : unknownOrderResult(existingCloseOrder.getExternalOrderId(),
                            "平仓部分状态尚未确认；未继续提交开仓部分");
        }
        ensureNoActiveOrdersForSymbol(
                mapping,
                resolveCloseAllBroker(mapping),
                request.getSymbol(),
                existingCloseOrder.getClientOrderId(),
                existingCloseOrder.getExternalOrderId());
        return placeOrder(username, mapping, openIntent, false);
    }

    private boolean sameAutomaticOrderIntent(Order order, OrderRequest request) {
        return order.getSymbol() != null
                && order.getSymbol().equalsIgnoreCase(request.getSymbol().trim())
                && order.getSide() == request.getSide()
                && order.getOrderType() != null
                && order.getOrderType().equalsIgnoreCase(request.getOrderType().name())
                && samePrice(order.getPrice(), request.getLimitPrice())
                && samePrice(order.getStopPrice(), request.getStopPrice())
                && sameTimeInForce(order, request);
    }

    private boolean isAutomaticTimeInForce(OrderRequest request) {
        return request.getTimeInForce() != null
                && "AUTO".equalsIgnoreCase(request.getTimeInForce().trim());
    }

    private String resolveAutomaticTimeInForce(
            BrokerClient broker, AccountMapping mapping, OrderRequest request) {
        if (!isAutomaticTimeInForce(request)) return request.getTimeInForce();
        String resolved = broker.resolveAutomaticTimeInForce(mapping.accountId(), request);
        if (resolved == null || resolved.isBlank() || "AUTO".equalsIgnoreCase(resolved.trim())) {
            throw orderNotSentException("券商未能确定订单有效期；订单未发送");
        }
        request.setTimeInForce(resolved);
        return resolved;
    }

    private boolean sameTimeInForce(Order order, OrderRequest request) {
        if (!isAutomaticTimeInForce(request)) {
            return Objects.equals(order.getTimeInForce(), request.getTimeInForce());
        }
        String existing = order.getTimeInForce();
        if (existing == null) return false;
        String normalized = existing.trim().toUpperCase(Locale.ROOT);
        if ("TASTYTRADE".equalsIgnoreCase(order.getBrokerName())) {
            return Set.of("AUTO", "DAY", "EXT", "EXT OVERNIGHT").contains(normalized);
        }
        return "DAY".equals(normalized);
    }

    private OrderRequest copyOrderRequest(OrderRequest source) {
        OrderRequest copy = new OrderRequest();
        copy.setSymbol(source.getSymbol());
        copy.setSide(source.getSide());
        copy.setPositionEffect(source.getPositionEffect());
        copy.setOrderType(source.getOrderType());
        copy.setQuantity(source.getQuantity());
        copy.setLimitPrice(source.getLimitPrice());
        copy.setStopPrice(source.getStopPrice());
        copy.setTimeInForce(source.getTimeInForce());
        copy.setClientOrderId(source.getClientOrderId());
        return copy;
    }

    private String positionNettingMutationKey(AccountMapping mapping, String symbol) {
        String normalizedSymbol = symbol == null ? "" : symbol.trim().toUpperCase(Locale.ROOT);
        return POSITION_NETTING_MUTATION_KEY_PREFIX + mapping.brokerAccountId()
                + ":" + normalizedSymbol.length() + ":" + normalizedSymbol;
    }

    private String splitCloseClientOrderId(String clientOrderId) {
        return splitClientOrderId(clientOrderId, "CLOSE");
    }

    private String splitOpenClientOrderId(String clientOrderId) {
        return splitClientOrderId(clientOrderId, "OPEN");
    }

    private String splitClientOrderId(String clientOrderId, String leg) {
        String suffix = ":" + leg;
        if (clientOrderId.length() + suffix.length() <= 100) {
            return clientOrderId + suffix;
        }
        return leg + "-" + sha256(clientOrderId);
    }

    private PlaceOrderResult unknownOrderResult(String externalOrderId, String message) {
        return PlaceOrderResult.builder()
                .success(false)
                .outcomeUnknown(true)
                .externalOrderId(externalOrderId)
                .message(message)
                .build();
    }

    private PlaceOrderResult partialOrderResult(
            String closeExternalOrderId, boolean outcomeUnknown, String openMessage) {
        return PlaceOrderResult.builder()
                .success(false)
                .outcomeUnknown(outcomeUnknown)
                .externalOrderId(closeExternalOrderId)
                .message("平仓部分已受理（订单号 " + closeExternalOrderId + "），但"
                        + openMessage + "；请核对订单一览后再操作")
                .build();
    }

    private void validateClientOrderId(AccountMapping mapping, String clientOrderId) {
        if ("TASTYTRADE".equals(mapping.brokerName())
                && (clientOrderId == null || clientOrderId.isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "Tastytrade 下单必须提供 clientOrderId");
        }
        if (clientOrderId != null && (clientOrderId.isBlank() || clientOrderId.length() > 100)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "幂等 ID 必须为 1 到 100 个字符");
        }
    }

    private void ensureSupportedOrderAction(BrokerClient broker, OrderRequest request) {
        if (!broker.supportsOrderAction(request.getSide(), request.getPositionEffect())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "当前券商不支持" + (request.getSide() == OrderSide.BUY ? "买入" : "卖出")
                            + (request.getPositionEffect() == PositionEffect.OPEN ? "开仓" : "平仓")
                            + "；订单未发送");
        }
    }

    private PlaceOrderResult placeOrder(
            String username, Long accountId, OrderRequest request, boolean closeAllExecution) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        return placeOrder(username, mapping, request, closeAllExecution);
    }

    private PlaceOrderResult placeOrder(
            String username, AccountMapping mapping, OrderRequest request, boolean closeAllExecution) {
        if (!closeAllExecution) {
            try {
                ensureNoCloseAllOperation(mapping);
            } catch (DataAccessException exception) {
                throw orderNotSentException("下单前检查失败，订单未发送，请稍后重试");
            }
        }
        BrokerClient broker;
        try {
            broker = resolveOrderBroker(mapping, request);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.BROKER_UNAVAILABLE) {
                throw orderNotSentException("券商连接不可用，订单未发送，请稍后重试");
            }
            throw exception;
        }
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
            Optional<Order> existingOrder;
            try {
                existingOrder = findByClientOrderId(mapping, clientOrderId);
            } catch (DataAccessException exception) {
                throw orderNotSentException("下单前订单检查失败，订单未发送，请稍后重试");
            }
            if (existingOrder.isPresent()) {
                return resultForExistingOrder(existingOrder.get(), request);
            }
        }

        resolveAutomaticTimeInForce(broker, mapping, request);
        try {
            ensureAccountNotRiskBlocked(mapping);
        } catch (DataAccessException exception) {
            throw orderNotSentException("下单前账户检查失败，订单未发送，请稍后重试");
        }
        ensureFreshTastytradeQuote(mapping, broker, request.getSymbol());

        // 幂等检查
        if (clientOrderId != null) {
            String idempotencyKey = idempotencyKey(mapping, clientOrderId);
            Boolean isNew;
            try {
                isNew = redisTemplate.opsForValue()
                        .setIfAbsent(idempotencyKey, "SUBMITTING", IDEMPOTENCY_TTL);
            } catch (DataAccessException exception) {
                throw orderNotSentException("无法确认下单幂等状态，订单未发送，请稍后重试");
            }
            if (isNew == null) {
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "无法确认下单幂等状态；请勿重复提交");
            }
            if (!isNew) {
                return findByClientOrderId(mapping, clientOrderId)
                        .map(order -> resultForExistingOrder(order, request))
                        .orElseGet(() -> unknownOrderResult(null,
                                "相同下单请求正在处理或结果尚未确认；请勿重复提交"));
            }
        }

        Order order = null;
        if (clientOrderId != null) {
            try {
                User user = userRepository.findById(mapping.userId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
                order = createOrder(mapping, user, request, clientOrderId);
                orderRepository.save(order);
            } catch (DataAccessException exception) {
                throw orderNotSentException("订单记录无法保存，订单未发送，请稍后重试");
            }
        }

        if (!closeAllExecution) {
            try {
                if (isCloseAllOperationInProgress(mapping)) {
                    return rejectedOrder(order, "账户正在执行一键平仓；本订单未发送");
                }
            } catch (DataAccessException exception) {
                return rejectedOrder(order, "下单前检查失败，订单未发送，请稍后重试");
            }
        }

        OrderSubmissionAttempt attempt = createSubmissionAttempt(mapping, request, order);
        try {
            orderSubmissionAttemptRepository.saveAndFlush(attempt);
        } catch (DataAccessException exception) {
            throw orderNotSentException("提交记录无法保存，订单未发送，请稍后重试");
        }

        // The committed UNKNOWN intent and IN_PROGRESS attempt fence retries if the outcome is lost.
        PlaceOrderResult result;
        try {
            result = broker.placeOrder(mapping.accountId(), request);
        } catch (BrokerResponseException exception) {
            if (exception.getHttpStatus() == 500) {
                markSubmissionAttempt(
                        attempt, OrderSubmissionAttemptOutcome.UNKNOWN,
                        exception.getResponseDetails(), null, exception.getClass().getSimpleName());
                if (order != null) {
                    order.setStatus(OrderStatus.UNKNOWN);
                    orderRepository.save(order);
                }
                return unknownOrderResult(null,
                        "券商响应异常，订单结果尚未确认，请先核对订单一览，不要重复提交");
            }
            if (exception.getHttpStatus() >= 500) {
                markSubmissionAttempt(
                        attempt, OrderSubmissionAttemptOutcome.UNKNOWN,
                        exception.getResponseDetails(), null, exception.getClass().getSimpleName());
                throw exception;
            }
            markSubmissionAttempt(
                    attempt,
                    exception.getHttpStatus() == 429
                            ? OrderSubmissionAttemptOutcome.NOT_SUBMITTED
                            : OrderSubmissionAttemptOutcome.REJECTED,
                    exception.getResponseDetails(), null, exception.getClass().getSimpleName());
            String message = exception.getHttpStatus() == 429
                    ? "请求频率过高，订单未发送，请稍后重试"
                    : safeProviderRejectionMessage(exception.getMessage());
            return rejectedOrder(order, message);
        } catch (BrokerApiException exception) {
            boolean connectionFailedBeforeSend = isConnectionEstablishmentFailure(exception);
            if (isDefinitiveBrokerRejection(exception.getStatusCode())
                    || connectionFailedBeforeSend) {
                markSubmissionAttempt(
                        attempt,
                        OrderSubmissionAttemptOutcome.REJECTED,
                        exception.getResponseDetails(),
                        null,
                        exception.getClass().getSimpleName());
                String message = connectionFailedBeforeSend
                        ? "未能连接到券商，订单未发送，请稍后重试"
                        : safeBrokerRejectionMessage(exception);
                return rejectedOrder(order, message);
            }
            if (exception.getStatusCode() == 500) {
                markSubmissionAttempt(
                        attempt,
                        OrderSubmissionAttemptOutcome.UNKNOWN,
                        exception.getResponseDetails(),
                        null,
                        exception.getClass().getSimpleName());
                if (order != null) {
                    order.setStatus(OrderStatus.UNKNOWN);
                    orderRepository.save(order);
                }
                return unknownOrderResult(null,
                        "券商响应异常，订单结果尚未确认，请先核对订单一览，不要重复提交");
            }
            if (exception.getStatusCode() >= 500) {
                markSubmissionAttempt(
                        attempt,
                        OrderSubmissionAttemptOutcome.UNKNOWN,
                        exception.getResponseDetails(),
                        null,
                        exception.getClass().getSimpleName());
            }
            throw exception;
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.TOO_MANY_REQUESTS) {
                markSubmissionAttempt(
                        attempt, OrderSubmissionAttemptOutcome.NOT_SUBMITTED,
                        null, null, exception.getClass().getSimpleName());
                return rejectedOrder(order, "请求频率过高，订单未发送，请稍后重试");
            }
            if (exception.getErrorCode() == ErrorCode.INVALID_ARGUMENT) {
                markSubmissionAttempt(
                        attempt, OrderSubmissionAttemptOutcome.NOT_SUBMITTED,
                        null, null, exception.getClass().getSimpleName());
                return rejectedOrder(order, exception.getMessage());
            }
            markSubmissionAttempt(
                    attempt, OrderSubmissionAttemptOutcome.UNKNOWN,
                    null, null, exception.getClass().getSimpleName());
            if (order != null) {
                order.setStatus(OrderStatus.UNKNOWN);
                orderRepository.save(order);
            }
            throw exception;
        } catch (WebClientRequestException exception) {
            boolean connectionFailedBeforeSend = isConnectionEstablishmentFailure(exception);
            OrderSubmissionAttemptOutcome outcome = connectionFailedBeforeSend
                    ? OrderSubmissionAttemptOutcome.NOT_SUBMITTED
                    : OrderSubmissionAttemptOutcome.UNKNOWN;
            markSubmissionAttempt(
                    attempt, outcome, null, null, exception.getClass().getSimpleName());
            if (connectionFailedBeforeSend) {
                return rejectedOrder(order, "未能连接到券商，订单未发送，请稍后重试");
            }
            if (order != null) {
                order.setStatus(OrderStatus.UNKNOWN);
                orderRepository.save(order);
            }
            return unknownOrderResult(null,
                    "券商连接中断，订单结果尚未确认，请先核对订单一览，不要重复提交");
        }

        // 持久化委托记录
        if (result.isSuccess()) {
            if (order == null) {
                User user = userRepository.findById(mapping.userId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
                order = createOrder(mapping, user, request, null);
            }
            order.setExternalOrderId(result.getExternalOrderId());
            order.setStatus(result.getOrderStatus() == null
                    ? OrderStatus.PENDING
                    : result.getOrderStatus());
            if (result.getFilledQuantity() != null) {
                order.setFilledQuantity(result.getFilledQuantity());
            }
            if (result.getAverageFillPrice() != null) {
                order.setAveragePrice(result.getAverageFillPrice());
            }
            if (result.getFilledAt() != null) {
                order.setFilledAt(result.getFilledAt());
            }
            orderRepository.save(order);
            brokerService.evictAccountCache(mapping.brokerName(), mapping.accountId());
            log.info("下单成功 broker={} symbol={} externalOrderId={}",
                    mapping.brokerName(),
                    request.getSymbol(), result.getExternalOrderId());
        } else if (!result.isOutcomeUnknown()) {
            if (order == null) {
                User user = userRepository.findById(mapping.userId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
                order = createOrder(mapping, user, request, null);
            }
            order.setExternalOrderId(result.getExternalOrderId());
            order.setStatus(result.getOrderStatus() == null
                    ? OrderStatus.REJECTED
                    : result.getOrderStatus());
            if (order.getStatus() == OrderStatus.REJECTED) {
                setFailureReason(order, result.getMessage());
            }
            if (result.getFilledQuantity() != null) {
                order.setFilledQuantity(result.getFilledQuantity());
            }
            if (result.getAverageFillPrice() != null) {
                order.setAveragePrice(result.getAverageFillPrice());
            }
            if (result.getFilledAt() != null) {
                order.setFilledAt(result.getFilledAt());
            }
            orderRepository.save(order);
        }

        if (order != null) {
            attempt.setOrderId(order.getId());
        }
        OrderSubmissionAttemptOutcome outcome = result.isSuccess()
                ? OrderSubmissionAttemptOutcome.ACCEPTED
                : result.isOutcomeUnknown()
                        ? OrderSubmissionAttemptOutcome.UNKNOWN
                        : result.isOrderNotSubmitted()
                                ? OrderSubmissionAttemptOutcome.NOT_SUBMITTED
                                : OrderSubmissionAttemptOutcome.REJECTED;
        markSubmissionAttempt(
                attempt,
                outcome,
                result.getResponseDetails(),
                result.getExternalOrderId(),
                result.isSuccess() || result.isOutcomeUnknown()
                        ? null
                        : result.isOrderNotSubmitted()
                                ? "OrderNotSubmitted"
                                : "BrokerRejectedResult");
        return result;
    }

    private String safeBrokerRejectionMessage(BrokerApiException exception) {
        return exception.getStatusCode() == 422
                ? safeProviderRejectionMessage(exception.getMessage())
                : "订单未被接受，请检查订单信息或账户权限";
    }

    private String safeProviderRejectionMessage(String message) {
        if ("美股开盘期间才能提交开仓市价单".equals(message)
                || "账户购买力不足，请减少订单数量或检查账户资金".equals(message)
                || "同一标的存在方向相反的未完成订单，请先处理后再提交".equals(message)
                || "订单价格不符合要求，请检查价格精度和报价".equals(message)) {
            return message;
        }
        return "订单未提交，请检查订单信息或账户权限";
    }

    private OrderSubmissionAttempt createSubmissionAttempt(
            AccountMapping mapping, OrderRequest request, Order order) {
        OrderSubmissionAttempt attempt = new OrderSubmissionAttempt();
        attempt.setOrderId(order == null ? null : order.getId());
        attempt.setUserId(mapping.userId());
        attempt.setBrokerAccountId(mapping.brokerAccountId());
        attempt.setBrokerName(mapping.brokerName());
        attempt.setClientOrderId(request.getClientOrderId());
        attempt.setSymbol(request.getSymbol().trim().toUpperCase(Locale.ROOT));
        attempt.setSide(request.getSide().name());
        attempt.setQuantity(BigDecimal.valueOf(request.getQuantity()));
        attempt.setOrderType(request.getOrderType().name());
        attempt.setTimeInForce(request.getTimeInForce());
        attempt.setLimitPrice(request.getLimitPrice());
        if ("TASTYTRADE".equals(mapping.brokerName())) {
            try {
                BrokerMode mode = brokerAccountService.getTastytradeModeForAccount(mapping.accountId());
                attempt.setBrokerMode(mode == null ? null : mode.name());
            } catch (BusinessException | DataAccessException exception) {
                log.warn("Order submission attempt stored without broker mode accountId={} errorType={}",
                        mapping.brokerAccountId(), exception.getClass().getSimpleName());
            }
        }
        return attempt;
    }

    private void markSubmissionAttempt(
            OrderSubmissionAttempt attempt,
            OrderSubmissionAttemptOutcome outcome,
            BrokerResponseDetails details,
            String externalOrderId,
            String failureType) {
        attempt.setOutcome(outcome);
        attempt.setExternalOrderId(externalOrderId);
        attempt.setFailureType(failureType);
        attempt.setCompletedAt(LocalDateTime.now());
        if (details != null) {
            attempt.setHttpStatus(details.httpStatus());
            attempt.setProviderCode(details.providerCode());
            attempt.setProviderMessage(details.providerMessage());
            attempt.setProviderErrors(String.join("\n", details.errors()));
            attempt.setProviderWarnings(String.join("\n", details.warnings()));
            attempt.setProviderRequestId(details.requestId());
            attempt.setProviderSupportIdentifier(details.supportIdentifier());
        }
        orderSubmissionAttemptRepository.saveAndFlush(attempt);
    }

    private boolean isDefinitiveBrokerRejection(int statusCode) {
        return statusCode >= 400 && statusCode < 500;
    }

    private boolean isConnectionEstablishmentFailure(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException
                    || cause instanceof NoRouteToHostException
                    || cause instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }

    private String acquireOrderMutationLockForSubmission(String key) {
        try {
            return acquireOrderMutationLock(key);
        } catch (DataAccessException exception) {
            throw orderNotSentException("下单前检查失败，订单未发送，请稍后重试");
        }
    }

    private BusinessException orderNotSentException(String message) {
        return new BusinessException(ErrorCode.ORDER_NOT_SENT, message);
    }

    private void ensureFreshTastytradeQuote(
            AccountMapping mapping, BrokerClient broker, String requestedSymbol) {
        if (!"TASTYTRADE".equals(mapping.brokerName())) {
            return;
        }
        if (requestedSymbol == null
                || !TASTYTRADE_EQUITY_SYMBOL_PATTERN.matcher(requestedSymbol).matches()) {
            throw orderNotSentException("当前仅支持完成行情校验的 Tastytrade 美股订单");
        }

        BrokerMode mode;
        try {
            mode = brokerAccountService.getTastytradeModeForAccount(mapping.accountId());
        } catch (BusinessException | DataAccessException exception) {
            log.warn("Tastytrade quote validation blocked because account mode is unavailable error_type={}",
                    exception.getClass().getSimpleName());
            throw orderNotSentException("无法确认 Tastytrade 行情环境，订单未发送");
        }
        if (mode == null) {
            throw orderNotSentException("无法确认 Tastytrade 行情环境，订单未发送");
        }

        MarketData quote = marketDataService == null
                ? null
                : marketDataService.get(mapping.userId(), mapping.brokerAccountId(), requestedSymbol)
                        .orElse(null);
        if (isValidTastytradeQuote(quote, requestedSymbol, mode)) {
            return;
        }

        try {
            Map<String, MarketData> snapshots = broker.getBatchMarketData(
                    mapping.accountId(), List.of(requestedSymbol));
            quote = snapshots == null
                    ? null
                    : snapshots.entrySet().stream()
                            .filter(entry -> entry.getKey() != null
                                    && requestedSymbol.equalsIgnoreCase(entry.getKey()))
                            .map(Map.Entry::getValue)
                            .findFirst()
                            .orElse(null);
            if (isValidTastytradeQuote(quote, requestedSymbol, mode)
                    && marketDataService != null) {
                marketDataService.put(mapping.userId(), mapping.brokerAccountId(), quote);
            }
        } catch (BrokerApiException | BusinessException | WebClientRequestException exception) {
            log.warn("Tastytrade order quote refresh failed mode={} error_type={}",
                    mode, exception.getClass().getSimpleName());
            quote = null;
        }

        if (!isValidTastytradeQuote(quote, requestedSymbol, mode)) {
            throw orderNotSentException(
                    "缺少有效且未过期的 Tastytrade 行情，订单未发送");
        }
    }

    private boolean isValidTastytradeQuote(
            MarketData quote, String requestedSymbol, BrokerMode mode) {
        if (quote == null
                || quote.getSymbol() == null
                || !requestedSymbol.equalsIgnoreCase(quote.getSymbol())
                || quote.getTimestamp() <= 0
                || quote.getBidPrice() == null
                || quote.getAskPrice() == null
                || quote.getBidPrice().signum() <= 0
                || quote.getAskPrice().signum() <= 0
                || quote.getAskPrice().compareTo(quote.getBidPrice()) < 0) {
            return false;
        }
        long ageMillis = System.currentTimeMillis() - quote.getTimestamp();
        if (ageMillis < 0 || ageMillis > MAX_TASTYTRADE_QUOTE_AGE_MILLIS
                || !mode.name().equals(quote.getEnvironment())) {
            return false;
        }
        return switch (mode) {
            case MOCK -> "MOCK".equals(quote.getSource());
            case SANDBOX -> "TASTYTRADE_DXLINK".equals(quote.getSource())
                    || "TASTYTRADE_REST".equals(quote.getSource());
            case PRODUCTION -> "TASTYTRADE_DXLINK".equals(quote.getSource())
                    || "TASTYTRADE_REST".equals(quote.getSource());
        };
    }

    private PlaceOrderResult rejectedOrder(Order order, String message) {
        if (order != null) {
            order.setStatus(OrderStatus.REJECTED);
            setFailureReason(order, message);
            orderRepository.save(order);
        }
        return PlaceOrderResult.builder()
                .success(false)
                .orderStatus(OrderStatus.REJECTED)
                .message(message)
                .build();
    }

    private void setFailureReason(Order order, String failureReason) {
        if (failureReason == null || failureReason.isBlank()) {
            return;
        }
        OrderFailureReason reason = OrderFailureReason.fromMessage(failureReason);
        order.setFailureReason(reason.getCode());
    }

    private Order createOrder(
            AccountMapping mapping, User user, OrderRequest request, String clientOrderId) {
        Order order = new Order();
        order.setUser(user);
        order.setAccountId(mapping.accountId());
        order.setBrokerName(mapping.brokerName());
        order.setBrokerAccountId(mapping.brokerAccountId());
        order.setClientOrderId(clientOrderId);
        applyOrderRequest(order, request);
        if (clientOrderId != null) {
            order.setStatus(OrderStatus.UNKNOWN);
        }
        return order;
    }

    private void applyOrderRequest(Order order, OrderRequest request) {
        order.setSymbol(request.getSymbol().toUpperCase(Locale.ROOT));
        order.setSide(request.getSide());
        order.setQuantity(java.math.BigDecimal.valueOf(request.getQuantity()));
        order.setPrice(request.getLimitPrice());
        order.setLimitPrice(request.getLimitPrice());
        order.setOrderType(request.getOrderType().name());
        order.setTimeInForce(request.getTimeInForce());
        order.setStopPrice(request.getStopPrice());
        order.setPositionEffect(request.getPositionEffect());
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
        if (order.getStatus() == OrderStatus.REJECTED
                || order.getStatus() == OrderStatus.CANCELLED
                || order.getStatus() == OrderStatus.EXPIRED) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .externalOrderId(order.getExternalOrderId())
                    .orderStatus(order.getStatus())
                    .message("该幂等请求已结束，未受理新的订单")
                    .build();
        }
        if (order.getExternalOrderId() == null || order.getExternalOrderId().isBlank()) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .outcomeUnknown(true)
                    .message("已有下单记录尚未确认券商订单号；请勿重复提交")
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
                && sameTimeInForce(order, request);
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
    public void cancelOrder(String username, Long accountId, String externalOrderId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        ensureNoCloseAllOperation(mapping);
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }

        String resolvedExternalOrderId;
        Order requestedOrder;
        if (isValidExternalOrderId(externalOrderId)) {
            resolvedExternalOrderId = externalOrderId;
            requestedOrder = null;
        } else {
            requestedOrder = resolveLocalOrExternalOrder(mapping, externalOrderId);
            resolvedExternalOrderId = requestedOrder.getExternalOrderId();
            if (resolvedExternalOrderId == null || resolvedExternalOrderId.isBlank()) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "委托尚未取得券商订单编号");
            }
        }
        String lockKey = orderMutationKey(mapping, resolvedExternalOrderId);
        String lockToken = acquireOrderMutationLock(lockKey);
        try {
            if (requestedOrder == null) {
                requestedOrder = resolveLocalOrExternalOrder(mapping, externalOrderId);
            }
            Order order = requestedOrder;
            BrokerOrder current = getVerifiedBrokerOrder(
                    broker, mapping, resolvedExternalOrderId);
            applyBrokerOrderStatus(order, current);
            if (!isCancellableStatus(order.getStatus())) {
                orderRepository.save(order);
                throw new BusinessException(ErrorCode.INVALID_STATE,
                        "订单当前状态不可撤销；请先刷新订单状态");
            }

            OrderStatus verifiedStatus = order.getStatus();
            order.setStatus(OrderStatus.UNKNOWN);
            orderRepository.save(order);
            if (isCloseAllOperationInProgress(mapping)) {
                order.setStatus(verifiedStatus);
                orderRepository.save(order);
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "账户正在执行一键平仓；撤单请求未发送");
            }
            broker.cancelOrder(mapping.accountId(), resolvedExternalOrderId);
            brokerService.evictAccountCache(mapping.brokerName(), mapping.accountId());
            log.info("Order cancellation request accepted broker={}", mapping.brokerName());
        } finally {
            releaseOrderMutationLock(lockKey, lockToken);
        }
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
        Order requestedOrder = resolveLocalOrExternalOrder(mapping, externalOrderId);
        String resolvedExternalOrderId = requestedOrder.getExternalOrderId();
        if (resolvedExternalOrderId == null || resolvedExternalOrderId.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "委托尚未取得券商订单编号");
        }
        BrokerOrder current = getVerifiedBrokerOrder(
                broker, mapping, resolvedExternalOrderId);
        Order order = requestedOrder;
        String lockKey = orderMutationKey(mapping, resolvedExternalOrderId);
        if (isOrderMutationInProgress(lockKey)) {
            return current;
        }
        applyBrokerOrderStatus(order, current);
        orderRepository.save(order);
        return current;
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
        List<String> externalOrderIds = brokerOrders.stream()
                .filter(Objects::nonNull)
                .map(BrokerOrder::getExternalOrderId)
                .filter(Objects::nonNull)
                .filter(externalOrderId -> !externalOrderId.isBlank())
                .distinct()
                .toList();
        Map<String, Order> localOrdersByExternalId = externalOrderIds.isEmpty()
                ? Map.of()
                : orderRepository
                        .findByUserIdAndAccountIdAndBrokerNameAndExternalOrderIdIn(
                                mapping.userId(),
                                mapping.accountId(),
                                mapping.brokerName(),
                                externalOrderIds)
                        .stream()
                        .collect(Collectors.toMap(
                                Order::getExternalOrderId,
                                Function.identity()));
        return brokerOrders.stream()
                .map(order -> toLiveOrderResponse(
                        order,
                        mapping,
                        localOrdersByExternalId.get(
                                order == null ? null : order.getExternalOrderId())))
                .sorted(Comparator.comparing(OrderResponse::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private OrderResponse toLiveOrderResponse(
            BrokerOrder brokerOrder, AccountMapping mapping, Order localOrder) {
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
        BigDecimal price = "MARKET".equalsIgnoreCase(brokerOrder.getOrderType())
                ? brokerOrder.getAverageFillPrice()
                : brokerOrder.getPrice();
        return OrderResponse.builder()
                .id(localOrder == null ? null : localOrder.getId())
                .accountId(mapping.accountId())
                .symbol(brokerOrder.getSymbol())
                .side(side)
                .positionEffect(brokerOrder.getPositionEffect())
                .quantity(brokerOrder.getQuantity())
                .filledQuantity(brokerOrder.getFilledQuantity())
                .price(price)
                .status(status)
                .orderSource(localOrder == null ? OrderSource.BROKER : localOrder.getOrderSource())
                .orderType(brokerOrder.getOrderType())
                .timeInForce(brokerOrder.getTimeInForce())
                .stopPrice(brokerOrder.getStopPrice())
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

    public CloseAllPositionsPreviewResponse previewCloseAllPositions(
            String username, Long accountId, String clientOperationId) {
        String normalizedOperationId = normalizeCloseOperationId(clientOperationId);
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = resolveCloseAllBroker(mapping);
        ensureAccountNotRiskBlocked(mapping);
        CloseAllPlan plan = buildCloseAllPlan(mapping, broker, normalizedOperationId, true);
        return new CloseAllPositionsPreviewResponse(
                normalizedOperationId,
                plan.snapshotFingerprint(),
                plan.conflictFingerprint(),
                plan.conflicts().isEmpty()
                        ? plan.orders().stream().map(CloseOrderSpec::plan).toList()
                        : List.of(),
                plan.conflicts().stream().map(CloseOrderConflictDetail::response).toList());
    }

    public CloseAllConflictCancellationResponse cancelCloseAllConflicts(
            String username,
            Long accountId,
            String clientOperationId,
            String snapshotFingerprint,
            String conflictFingerprint) {
        String normalizedOperationId = normalizeCloseOperationId(clientOperationId);
        if (snapshotFingerprint == null
                || !SNAPSHOT_FINGERPRINT_PATTERN.matcher(snapshotFingerprint).matches()
                || conflictFingerprint == null
                || !SNAPSHOT_FINGERPRINT_PATTERN.matcher(conflictFingerprint).matches()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "平仓预览指纹格式无效");
        }

        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = resolveCloseAllBroker(mapping);
        ensureAccountNotRiskBlocked(mapping);
        String lockKey = closeAllMutationKey(mapping);
        String lockToken = acquireOrderMutationLock(lockKey, CLOSE_ALL_MUTATION_TTL);
        try {
            CloseAllPlan plan = buildCloseAllPlan(mapping, broker, normalizedOperationId, false);
            if (!plan.snapshotFingerprint().equalsIgnoreCase(snapshotFingerprint)
                    || !plan.conflictFingerprint().equalsIgnoreCase(conflictFingerprint)) {
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "持仓或挂单状态已变化，请重新预览");
            }
            if (plan.conflicts().isEmpty()) {
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "待处理挂单已变化，请重新预览");
            }

            List<CloseOrderConflictCancellationResult> results = new ArrayList<>();
            if (plan.conflicts().stream().anyMatch(conflict -> !conflict.response().cancellable())) {
                for (CloseOrderConflictDetail conflict : plan.conflicts()) {
                    results.add(conflictCancellationResult(
                            conflict,
                            conflict.response().status().equals(OrderStatus.UNKNOWN.name())
                                    ? OrderStatus.UNKNOWN.name()
                                    : "NOT_SUBMITTED"));
                }
                return new CloseAllConflictCancellationResponse(
                        normalizedOperationId, false, results);
            }

            for (int i = 0; i < plan.conflicts().size(); i++) {
                CloseOrderConflictDetail conflict = plan.conflicts().get(i);
                AccountMapping currentMapping =
                        resolveAuthorizedAccount(username, mapping.brokerAccountId());
                ensureAccountNotRiskBlocked(currentMapping);
                CloseOrderConflictCancellationResult result =
                        cancelCloseAllConflict(
                                currentMapping,
                                resolveCloseAllBroker(currentMapping),
                                conflict,
                                normalizedOperationId);
                results.add(result);
                if (!isTerminalOrderStatus(parseOrderStatus(result.status()))) {
                    for (int remaining = i + 1; remaining < plan.conflicts().size(); remaining++) {
                        results.add(conflictCancellationResult(
                                plan.conflicts().get(remaining), "NOT_SUBMITTED"));
                    }
                    return new CloseAllConflictCancellationResponse(
                            normalizedOperationId, false, results);
                }
            }
            return new CloseAllConflictCancellationResponse(
                    normalizedOperationId, true, results);
        } finally {
            releaseOrderMutationLock(lockKey, lockToken);
        }
    }

    public CloseAllPositionsExecutionResponse executeCloseAllPositions(
            String username, Long accountId, String clientOperationId, String snapshotFingerprint) {
        String normalizedOperationId = normalizeCloseOperationId(clientOperationId);
        if (snapshotFingerprint == null
                || !SNAPSHOT_FINGERPRINT_PATTERN.matcher(snapshotFingerprint).matches()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "持仓预览指纹格式无效");
        }

        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = resolveCloseAllBroker(mapping);
        ensureAccountNotRiskBlocked(mapping);
        String lockKey = closeAllMutationKey(mapping);
        String lockToken = acquireOrderMutationLock(lockKey, CLOSE_ALL_MUTATION_TTL);
        try {
            CloseAllPlan plan = buildCloseAllPlan(mapping, broker, normalizedOperationId, false);
            if (!plan.conflicts().isEmpty()) {
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "存在同标的未完成或结果未确认的订单；请先处理并重新预览");
            }
            if (!plan.snapshotFingerprint().equalsIgnoreCase(snapshotFingerprint)) {
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "持仓已变化，请重新预览并确认后再平仓");
            }

            List<CloseOrderExecutionResult> results = new ArrayList<>();
            for (int i = 0; i < plan.orders().size(); i++) {
                CloseOrderSpec spec = plan.orders().get(i);
                PlaceOrderResult result;
                try {
                    result = placeOrder(username, mapping.brokerAccountId(), spec.request(), true);
                } catch (BusinessException exception) {
                    boolean outcomeUnknown = exception.getErrorCode() == ErrorCode.ORDER_RESULT_UNCONFIRMED
                            || exception.getErrorCode() == ErrorCode.BROKER_UNAVAILABLE;
                    results.add(closeOrderFailure(mapping, spec, outcomeUnknown));
                    return stopCloseAll(normalizedOperationId, plan.orders(), results, i + 1);
                } catch (BrokerApiException exception) {
                    results.add(closeOrderFailure(mapping, spec, true));
                    return stopCloseAll(normalizedOperationId, plan.orders(), results, i + 1);
                } catch (DataAccessException exception) {
                    results.add(closeOrderFailure(mapping, spec, true));
                    return stopCloseAll(normalizedOperationId, plan.orders(), results, i + 1);
                }

                if (result == null || !result.isSuccess()
                        || !isValidExternalOrderId(result.getExternalOrderId())) {
                    results.add(closeOrderFailure(mapping, spec, true));
                    return stopCloseAll(normalizedOperationId, plan.orders(), results, i + 1);
                }
                results.add(new CloseOrderExecutionResult(
                        spec.plan().symbol(),
                        spec.plan().side(),
                        spec.plan().positionEffect(),
                        spec.plan().quantity(),
                        "ACCEPTED",
                        result.getExternalOrderId(),
                        "券商已受理，尚未确认成交"));
            }

            log.info("Close-all requests finished broker={} submitted={} operation={}",
                    mapping.brokerName(), results.size(), normalizedOperationId);
            return new CloseAllPositionsExecutionResponse(normalizedOperationId, true, results);
        } finally {
            releaseOrderMutationLock(lockKey, lockToken);
        }
    }

    public PlaceOrderResult replaceOrder(String username, Long accountId,
                                         String externalOrderId, OrderRequest request) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        ensureNoCloseAllOperation(mapping);
        BrokerClient broker = resolveOrderBroker(mapping, request);
        ensureAccountNotRiskBlocked(mapping);
        Order existing = resolveLocalOrExternalOrder(mapping, externalOrderId);
        String resolvedExternalOrderId = existing.getExternalOrderId();
        if (resolvedExternalOrderId == null || resolvedExternalOrderId.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "委托尚未取得券商订单编号");
        }
        String lockKey = orderMutationKey(mapping, resolvedExternalOrderId);
        String lockToken = acquireOrderMutationLock(lockKey);
        try {
            BrokerOrder current = getVerifiedBrokerOrder(
                    broker, mapping, resolvedExternalOrderId);
            applyBrokerOrderStatus(existing, current);
            if (existing.getStatus() != OrderStatus.PENDING
                    && existing.getStatus() != OrderStatus.PARTIALLY_FILLED) {
                orderRepository.save(existing);
                throw new BusinessException(ErrorCode.INVALID_STATE,
                        "只有未终结订单可以改单；请刷新订单状态");
            }
            validateReplaceIntent(existing, current, request);
            ensureFreshTastytradeQuote(mapping, broker, request.getSymbol());

            OrderStatus verifiedStatus = existing.getStatus();
            existing.setStatus(OrderStatus.UNKNOWN);
            orderRepository.save(existing);
            if (isCloseAllOperationInProgress(mapping)) {
                existing.setStatus(verifiedStatus);
                orderRepository.save(existing);
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "账户正在执行一键平仓；改单请求未发送");
            }

            PlaceOrderResult result = broker.replaceOrder(
                    mapping.accountId(), resolvedExternalOrderId, request);
            if (result == null) {
                throw new BrokerApiException(mapping.brokerName(), 502,
                        "订单替换响应无效");
            }
            if (!result.isSuccess()) {
                return result;
            }
            if (!isValidExternalOrderId(result.getExternalOrderId())) {
                throw new BrokerApiException(mapping.brokerName(), 502,
                        "订单替换结果缺少有效的券商订单 ID");
            }

            Order replacement = existing;
            if (!resolvedExternalOrderId.equals(result.getExternalOrderId())) {
                if (findLocalOrder(mapping, result.getExternalOrderId()).isPresent()) {
                    throw new BrokerApiException(mapping.brokerName(), 502,
                            "订单替换结果与现有订单编号冲突；请勿重复提交");
                }
                replacement = newReplacementOrder(mapping, existing, request);
            }
            replacement.setExternalOrderId(result.getExternalOrderId());
            replacement.setOrderSource(existing.getOrderSource());
            replacement.setBrokerAccountId(mapping.brokerAccountId());
            applyOrderRequest(replacement, request);
            if (result.getFilledQuantity() != null) {
                replacement.setFilledQuantity(result.getFilledQuantity());
            }
            if (result.getAverageFillPrice() != null) {
                replacement.setAveragePrice(result.getAverageFillPrice());
            }
            if (result.getFilledAt() != null) {
                replacement.setFilledAt(result.getFilledAt());
            }
            replacement.setStatus(result.getOrderStatus() == null
                    ? OrderStatus.UNKNOWN
                    : result.getOrderStatus());
            orderRepository.save(replacement);
            brokerService.evictAccountCache(mapping.brokerName(), mapping.accountId());
            log.info("Order replacement request accepted broker={}", mapping.brokerName());
            result.setLocalOrderId(replacement.getId());
            return result;
        } finally {
            releaseOrderMutationLock(lockKey, lockToken);
        }
    }

    public PlaceOrderResult placeComplexOrder(String username, Long accountId,
                                              ComplexOrderRequest request) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        if ("TASTYTRADE".equals(mapping.brokerName())) {
            throw orderNotSentException(
                    "Tastytrade 复杂订单尚未接入逐腿行情校验，订单未发送");
        }
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        ensureAccountNotRiskBlocked(mapping);
        ensureNoCloseAllOperation(mapping);
        return broker.placeComplexOrder(mapping.accountId(), request);
    }

    private BrokerClient resolveCloseAllBroker(AccountMapping mapping) {
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        return broker;
    }

    private CloseAllPlan buildCloseAllPlan(
            AccountMapping mapping, BrokerClient broker, String operationId, boolean previewOrders) {
        BrokerPortfolio portfolio = broker.getPortfolio(mapping.accountId());
        if (portfolio == null || portfolio.getPositions() == null) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓响应无效");
        }
        if ((portfolio.getAccountId() != null
                && !mapping.accountId().equals(portfolio.getAccountId()))
                || (portfolio.getBrokerName() != null
                && !mapping.brokerName().equalsIgnoreCase(portfolio.getBrokerName()))) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓响应账户范围不匹配");
        }

        List<BrokerPosition> positions = new ArrayList<>();
        Set<String> symbols = new HashSet<>();
        for (BrokerPosition position : portfolio.getPositions()) {
            if (position == null || position.getQuantity() == null) {
                throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓响应缺少数量");
            }
            if (position.getQuantity().signum() == 0) {
                continue;
            }
            if (position.getSymbol() == null || position.getSymbol().isBlank()) {
                throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓响应缺少标的");
            }
            String symbol = position.getSymbol().trim().toUpperCase(Locale.ROOT);
            if (!symbols.add(symbol)) {
                throw new BrokerApiException(mapping.brokerName(), 502, "券商持仓响应包含重复标的");
            }
            positions.add(BrokerPosition.builder()
                    .symbol(symbol)
                    .quantity(position.getQuantity())
                    .build());
        }
        positions.sort(Comparator.comparing(BrokerPosition::getSymbol));

        List<CloseOrderSpec> orders = new ArrayList<>();
        for (BrokerPosition position : positions) {
            int quantity;
            try {
                quantity = position.getQuantity().abs().intValueExact();
            } catch (ArithmeticException exception) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                        "持仓数量无法用整数订单安全表示: " + position.getSymbol());
            }

            OrderSide side = position.getQuantity().signum() > 0
                    ? OrderSide.SELL : OrderSide.BUY;
            if (!broker.supportsOrderAction(side, PositionEffect.CLOSE)) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                        "券商不支持平仓方向: " + position.getSymbol());
            }

            OrderRequest request = new OrderRequest();
            request.setSymbol(position.getSymbol());
            request.setSide(side);
            request.setPositionEffect(PositionEffect.CLOSE);
            request.setOrderType(OrderRequest.OrderType.MARKET);
            request.setQuantity(quantity);
            request.setTimeInForce("DAY");
            request.setClientOrderId(closeOrderClientId(operationId, position.getSymbol()));

            CloseOrderPlan orderPlan = new CloseOrderPlan(
                    position.getSymbol(),
                    side,
                    PositionEffect.CLOSE,
                    quantity,
                    OrderRequest.OrderType.MARKET,
                    "DAY");
            orders.add(new CloseOrderSpec(orderPlan, request));
        }

        List<CloseOrderConflictDetail> conflicts =
                findCloseOrderConflicts(mapping, broker, orders);
        if (previewOrders && conflicts.isEmpty()) {
            for (CloseOrderSpec spec : orders) {
                BrokerOrderPreview preview = broker.previewOrder(mapping.accountId(), spec.request());
                if (preview == null || !preview.isValid()) {
                    throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                            "券商预览未通过，未生成完整平仓计划: " + spec.plan().symbol());
                }
            }
        }

        List<CloseOrderConflictDetail> orderedConflicts = conflicts.stream()
                .sorted(Comparator.comparing((CloseOrderConflictDetail conflict) ->
                                conflict.response().symbol())
                        .thenComparing(conflict -> conflict.response().side())
                        .thenComparing(conflict -> conflict.response().quantity())
                        .thenComparing(conflict -> conflict.response().status())
                        .thenComparing(conflict -> conflict.localOrder() == null
                                ? "" : Objects.toString(conflict.localOrder().getId(), "")))
                .toList();
        return new CloseAllPlan(
                snapshotFingerprint(mapping, positions),
                conflictFingerprint(orderedConflicts),
                List.copyOf(orders),
                orderedConflicts);
    }

    private List<CloseOrderConflictDetail> findCloseOrderConflicts(
            AccountMapping mapping, BrokerClient broker, List<CloseOrderSpec> plannedOrders) {
        if (plannedOrders.isEmpty()) {
            return List.of();
        }
        Set<String> plannedSymbols = plannedOrders.stream()
                .map(spec -> spec.plan().symbol())
                .collect(Collectors.toSet());
        List<Order> activeOrders = orderRepository
                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                        mapping.userId(),
                        mapping.accountId(),
                        mapping.brokerName(),
                        List.of(
                                OrderStatus.PENDING,
                                OrderStatus.PARTIALLY_FILLED,
                                OrderStatus.UNKNOWN));
        if (activeOrders == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "无法核验当前账户订单");
        }

        Map<String, Order> localOrdersByExternalId = new HashMap<>();
        Map<String, CloseOrderConflictDetail> conflicts = new LinkedHashMap<>();
        for (Order order : activeOrders) {
            if (order == null || order.getSymbol() == null || order.getSymbol().isBlank()) {
                throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        "存在无法识别标的的未完成订单；请先核对订单");
            }
            String symbol = order.getSymbol().trim().toUpperCase(Locale.ROOT);
            if (!plannedSymbols.contains(symbol)) {
                continue;
            }
            String externalOrderId = order.getExternalOrderId();
            if (isValidExternalOrderId(externalOrderId)) {
                if (localOrdersByExternalId.putIfAbsent(externalOrderId, order) != null) {
                    throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                            "存在重复关联的未完成订单；请先核对订单");
                }
            }
            OrderStatus status = order.getStatus() == null
                    ? OrderStatus.UNKNOWN : order.getStatus();
            boolean cancellable = isCancellableStatus(status)
                    && isValidExternalOrderId(externalOrderId);
            String key = isValidExternalOrderId(externalOrderId)
                    ? "external:" + externalOrderId
                    : "local:" + Objects.toString(order.getId(), "unpersisted");
            conflicts.put(key, closeOrderConflict(order, status, cancellable));
        }

        List<BrokerOrder> brokerOrders = broker.getOrders(mapping.accountId());
        if (brokerOrders == null) {
            throw new BrokerApiException(mapping.brokerName(), 502, "券商订单响应无效");
        }
        Set<String> seenExternalIds = new HashSet<>();
        int unlinkedOrderIndex = 0;
        for (BrokerOrder brokerOrder : brokerOrders) {
            if (brokerOrder == null) {
                throw new BrokerApiException(mapping.brokerName(), 502, "券商订单响应包含无效订单");
            }
            OrderStatus brokerStatus = parseOrderStatus(brokerOrder.getStatus());
            if (!isActiveOrUnknownOrderStatus(brokerStatus)) {
                continue;
            }
            if (brokerOrder.getSymbol() == null || brokerOrder.getSymbol().isBlank()) {
                throw new BrokerApiException(mapping.brokerName(), 502,
                        "券商订单响应缺少标的，无法安全生成平仓预览");
            }
            String symbol = brokerOrder.getSymbol().trim().toUpperCase(Locale.ROOT);
            if (!plannedSymbols.contains(symbol)) {
                continue;
            }
            if (brokerOrder.getSide() == null
                    || brokerOrder.getSide().isBlank()
                    || brokerOrder.getQuantity() == null
                    || brokerOrder.getQuantity().signum() <= 0) {
                throw new BrokerApiException(mapping.brokerName(), 502,
                        "券商订单响应缺少有效方向或数量");
            }

            String externalOrderId = brokerOrder.getExternalOrderId();
            if (isValidExternalOrderId(externalOrderId)
                    && !seenExternalIds.add(externalOrderId)) {
                throw new BrokerApiException(mapping.brokerName(), 502,
                        "券商订单响应包含重复订单编号");
            }
            Order localOrder = isValidExternalOrderId(externalOrderId)
                    ? localOrdersByExternalId.get(externalOrderId)
                    : null;
            boolean orderMatches = localOrder != null && brokerOrderMatchesLocalOrder(
                    brokerOrder, localOrder);
            boolean cancellable = orderMatches
                    && isCancellableStatus(localOrder.getStatus())
                    && isCancellableStatus(brokerStatus);
            OrderStatus conflictStatus = localOrder == null
                    || orderMatches && localOrder.getStatus() != OrderStatus.UNKNOWN
                    ? brokerStatus
                    : OrderStatus.UNKNOWN;
            CloseOrderConflictDetail conflict = localOrder == null
                    ? new CloseOrderConflictDetail(
                            null,
                            new CloseOrderConflict(
                                    symbol,
                                    brokerOrder.getSide() == null
                                            ? "UNKNOWN" : brokerOrder.getSide().toUpperCase(Locale.ROOT),
                                    brokerOrder.getQuantity(),
                                    conflictStatus.name(),
                                    false),
                            externalOrderId)
                    : closeOrderConflict(localOrder, conflictStatus, cancellable);
            String key = isValidExternalOrderId(externalOrderId)
                    ? "external:" + externalOrderId
                    : "broker:" + symbol + ":" + unlinkedOrderIndex++;
            conflicts.put(key, conflict);
        }
        return List.copyOf(conflicts.values());
    }

    private CloseOrderConflictDetail closeOrderConflict(
            Order order, OrderStatus status, boolean cancellable) {
        if (order.getSide() == null || order.getQuantity() == null) {
            throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                    "存在订单信息不完整的挂单；请先核对订单");
        }
        return new CloseOrderConflictDetail(
                order,
                new CloseOrderConflict(
                        order.getSymbol().trim().toUpperCase(Locale.ROOT),
                        order.getSide().name(),
                        order.getQuantity(),
                        status.name(),
                        cancellable),
                order.getExternalOrderId());
    }

    private boolean brokerOrderMatchesLocalOrder(BrokerOrder brokerOrder, Order localOrder) {
        return brokerOrder.getSymbol() != null
                && brokerOrder.getSymbol().equalsIgnoreCase(localOrder.getSymbol())
                && brokerOrder.getSide() != null
                && localOrder.getSide() != null
                && brokerOrder.getSide().equalsIgnoreCase(localOrder.getSide().name())
                && brokerOrder.getQuantity() != null
                && localOrder.getQuantity() != null
                && brokerOrder.getQuantity().compareTo(localOrder.getQuantity()) == 0;
    }

    private boolean isActiveOrUnknownOrderStatus(OrderStatus status) {
        return isCancellableStatus(status) || status == OrderStatus.UNKNOWN;
    }

    private String conflictFingerprint(List<CloseOrderConflictDetail> conflicts) {
        String canonical = conflicts.stream()
                .map(conflict -> String.join(
                        "|",
                        conflict.localOrder() == null
                                ? "" : Objects.toString(conflict.localOrder().getId(), ""),
                        Objects.toString(conflict.externalOrderId(), ""),
                        conflict.response().symbol(),
                        conflict.response().side(),
                        Objects.toString(conflict.response().quantity(), ""),
                        conflict.response().status(),
                        Boolean.toString(conflict.response().cancellable())))
                .sorted()
                .collect(Collectors.joining("\n"));
        return sha256(canonical);
    }

    private CloseOrderConflictCancellationResult cancelCloseAllConflict(
            AccountMapping mapping,
            BrokerClient broker,
            CloseOrderConflictDetail conflict,
            String operationId) {
        Order order = conflict.localOrder();
        String externalOrderId = conflict.externalOrderId();
        if (order == null || !isValidExternalOrderId(externalOrderId)) {
            return conflictCancellationResult(conflict, "NOT_SUBMITTED");
        }

        String lockKey = orderMutationKey(mapping, externalOrderId);
        String lockToken = acquireOrderMutationLock(lockKey);
        try {
            BrokerOrder current = getVerifiedBrokerOrder(broker, mapping, externalOrderId);
            if (!brokerOrderMatchesLocalOrder(current, order)) {
                order.setStatus(OrderStatus.UNKNOWN);
                orderRepository.save(order);
                return conflictCancellationResult(conflict, OrderStatus.UNKNOWN.name());
            }
            applyBrokerOrderStatus(order, current);
            if (isTerminalOrderStatus(order.getStatus())) {
                orderRepository.save(order);
                log.info("Close-all conflict order is terminal broker={} operation={} status={}",
                        mapping.brokerName(), operationId, order.getStatus());
                return conflictCancellationResult(conflict, order.getStatus().name());
            }
            if (!isCancellableStatus(order.getStatus())) {
                order.setStatus(OrderStatus.UNKNOWN);
                orderRepository.save(order);
                return conflictCancellationResult(conflict, OrderStatus.UNKNOWN.name());
            }

            order.setStatus(OrderStatus.UNKNOWN);
            orderRepository.save(order);
            try {
                broker.cancelOrder(mapping.accountId(), externalOrderId);
                brokerService.evictAccountCache(mapping.brokerName(), mapping.accountId());
                BrokerOrder afterCancellation =
                        getVerifiedBrokerOrder(broker, mapping, externalOrderId);
                if (!brokerOrderMatchesLocalOrder(afterCancellation, order)) {
                    return conflictCancellationResult(conflict, OrderStatus.UNKNOWN.name());
                }
                applyBrokerOrderStatus(order, afterCancellation);
                if (!isTerminalOrderStatus(order.getStatus())) {
                    order.setStatus(OrderStatus.UNKNOWN);
                    log.warn(
                            "Close-all conflict cancellation remains unconfirmed broker={} operation={} symbol={}",
                            mapping.brokerName(), operationId, conflict.response().symbol());
                }
                orderRepository.save(order);
                if (isTerminalOrderStatus(order.getStatus())) {
                    log.info("Close-all conflict cancellation verified broker={} operation={} status={}",
                            mapping.brokerName(), operationId, order.getStatus());
                }
                return conflictCancellationResult(conflict, order.getStatus().name());
            } catch (BrokerApiException exception) {
                log.warn("Close-all conflict cancellation outcome is unconfirmed broker={} operation={}",
                        mapping.brokerName(), operationId);
                order.setStatus(OrderStatus.UNKNOWN);
                orderRepository.save(order);
                return conflictCancellationResult(conflict, OrderStatus.UNKNOWN.name());
            }
        } finally {
            releaseOrderMutationLock(lockKey, lockToken);
        }
    }

    private CloseOrderConflictCancellationResult conflictCancellationResult(
            CloseOrderConflictDetail conflict, String status) {
        return new CloseOrderConflictCancellationResult(
                conflict.response().symbol(),
                conflict.response().side(),
                conflict.response().quantity(),
                status);
    }

    private boolean isTerminalOrderStatus(OrderStatus status) {
        return status == OrderStatus.FILLED
                || status == OrderStatus.CANCELLED
                || status == OrderStatus.REJECTED
                || status == OrderStatus.EXPIRED;
    }

    private String snapshotFingerprint(AccountMapping mapping, List<BrokerPosition> positions) {
        StringBuilder canonical = new StringBuilder()
                .append(mapping.brokerName()).append('\n')
                .append(mapping.brokerAccountId()).append('\n')
                .append(mapping.accountId()).append('\n');
        for (BrokerPosition position : positions) {
            String symbol = position.getSymbol();
            canonical.append(symbol.length()).append(':').append(symbol).append('=')
                    .append(position.getQuantity().stripTrailingZeros().toPlainString())
                    .append('\n');
        }
        return sha256(canonical.toString());
    }

    private String closeOrderClientId(String operationId, String symbol) {
        return closeOperationClientOrderPrefix(operationId) + sha256(symbol).substring(0, 32);
    }

    private String closeOperationClientOrderPrefix(String operationId) {
        return "closeall:" + operationId + ":";
    }

    private String normalizeCloseOperationId(String operationId) {
        if (operationId == null || !CLOSE_OPERATION_ID_PATTERN.matcher(operationId).matches()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "平仓批次 ID 格式无效");
        }
        return operationId.toLowerCase(Locale.ROOT);
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private CloseOrderExecutionResult closeOrderFailure(
            AccountMapping mapping, CloseOrderSpec spec, boolean brokerOutcomeUnknown) {
        Optional<Order> savedOrder = findByClientOrderId(mapping, spec.request().getClientOrderId());
        String status;
        String externalOrderId = null;
        if (savedOrder.isPresent()) {
            Order order = savedOrder.get();
            externalOrderId = isValidExternalOrderId(order.getExternalOrderId())
                    ? order.getExternalOrderId() : null;
            if (isValidExternalOrderId(externalOrderId)) {
                status = "ACCEPTED";
            } else if (order.getStatus() == OrderStatus.REJECTED
                    || order.getStatus() == OrderStatus.CANCELLED) {
                status = "REJECTED";
            } else {
                status = "UNKNOWN";
            }
        } else {
            status = brokerOutcomeUnknown ? "UNKNOWN" : "REJECTED";
        }
        String message = switch (status) {
            case "ACCEPTED" -> "券商已受理，尚未确认成交";
            case "REJECTED" -> "该订单未提交，后续订单未发送";
            default -> "该订单结果未确认，后续订单未发送；请勿重复提交";
        };
        return new CloseOrderExecutionResult(
                spec.plan().symbol(),
                spec.plan().side(),
                spec.plan().positionEffect(),
                spec.plan().quantity(),
                status,
                externalOrderId,
                message);
    }

    private void appendNotSubmitted(
            List<CloseOrderExecutionResult> results, List<CloseOrderSpec> orders, int startIndex) {
        for (int i = startIndex; i < orders.size(); i++) {
            CloseOrderPlan plan = orders.get(i).plan();
            results.add(new CloseOrderExecutionResult(
                    plan.symbol(),
                    plan.side(),
                    plan.positionEffect(),
                    plan.quantity(),
                    "NOT_SUBMITTED",
                    null,
                    "前序订单未确认，未继续提交"));
        }
    }

    private CloseAllPositionsExecutionResponse stopCloseAll(
            String operationId,
            List<CloseOrderSpec> orders,
            List<CloseOrderExecutionResult> results,
            int nextOrderIndex) {
        String outcome = results.get(results.size() - 1).status();
        appendNotSubmitted(results, orders, nextOrderIndex);
        log.warn("Close-all requests stopped operation={} outcome={}",
                operationId, outcome);
        return new CloseAllPositionsExecutionResponse(operationId, false, results);
    }

    private String closeAllMutationKey(AccountMapping mapping) {
        return CLOSE_ALL_MUTATION_KEY_PREFIX + mapping.brokerAccountId();
    }

    private boolean isCloseAllOperationInProgress(AccountMapping mapping) {
        return redisTemplate.opsForValue().get(closeAllMutationKey(mapping)) != null;
    }

    private void ensureNoCloseAllOperation(AccountMapping mapping) {
        if (isCloseAllOperationInProgress(mapping)) {
            throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                    "账户正在执行一键平仓；请稍后再操作");
        }
    }

    private void ensureAccountNotRiskBlocked(AccountMapping mapping) {
        if (riskService.isAccountBlocked(mapping.accountId())) {
            throw new BusinessException(ErrorCode.ACCOUNT_RISK_BLOCKED);
        }
    }

    private Optional<Order> findLocalOrder(AccountMapping mapping, String externalOrderId) {
        return orderRepository.findByUserIdAndAccountIdAndBrokerNameAndExternalOrderId(
                mapping.userId(), mapping.accountId(), mapping.brokerName(), externalOrderId);
    }

    private Order resolveLocalOrExternalOrder(
            AccountMapping mapping, String orderResourceId) {
        try {
            Long localId = Long.valueOf(orderResourceId);
            Optional<Order> local = orderRepository
                    .findByIdAndUserIdAndAccountIdAndBrokerName(
                            localId,
                            mapping.userId(),
                            mapping.accountId(),
                            mapping.brokerName());
            if (local.isPresent()) {
                return local.get();
            }
        } catch (NumberFormatException ignored) {
        }
        validateExternalOrderId(orderResourceId);
        return findLocalOrder(mapping, orderResourceId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "委托不存在或不属于当前账户"));
    }

    private BrokerOrder getVerifiedBrokerOrder(
            BrokerClient broker, AccountMapping mapping, String externalOrderId) {
        BrokerOrder current = broker.getOrderStatus(mapping.accountId(), externalOrderId);
        if (current == null || !externalOrderId.equals(current.getExternalOrderId())) {
            throw new BrokerApiException(mapping.brokerName(), 502,
                    "券商订单状态响应无效");
        }
        return current;
    }

    private OrderStatus parseOrderStatus(String status) {
        if (status == null || status.isBlank()) return OrderStatus.UNKNOWN;
        try {
            return OrderStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return OrderStatus.UNKNOWN;
        }
    }

    private boolean isCancellableStatus(OrderStatus status) {
        return status == OrderStatus.PENDING || status == OrderStatus.PARTIALLY_FILLED;
    }

    private void applyBrokerOrderStatus(Order order, BrokerOrder brokerOrder) {
        order.setStatus(parseOrderStatus(brokerOrder.getStatus()));
        if (brokerOrder.getFilledQuantity() != null) {
            order.setFilledQuantity(brokerOrder.getFilledQuantity());
        }
        if (brokerOrder.getAverageFillPrice() != null) {
            order.setAveragePrice(brokerOrder.getAverageFillPrice());
        }
        if (brokerOrder.getFilledAt() != null) {
            order.setFilledAt(brokerOrder.getFilledAt());
        }
    }

    private void validateReplaceIntent(
            Order order, BrokerOrder brokerOrder, OrderRequest request) {
        BigDecimal requestedQuantity = BigDecimal.valueOf(request.getQuantity());
        BigDecimal filledQuantity = brokerOrder.getFilledQuantity() == null
                ? BigDecimal.ZERO : brokerOrder.getFilledQuantity();
        if (request.getOrderType() == null || request.getSymbol() == null
                || request.getSide() == null || request.getPositionEffect() == null
                || !Objects.equals(order.getSymbol(), request.getSymbol().trim().toUpperCase(Locale.ROOT))
                || order.getSide() != request.getSide()
                || order.getPositionEffect() != request.getPositionEffect()
                || order.getQuantity() == null
                || brokerOrder.getSymbol() == null
                || !brokerOrder.getSymbol().equalsIgnoreCase(request.getSymbol().trim())
                || !request.getSide().name().equalsIgnoreCase(brokerOrder.getSide())
                || brokerOrder.getPositionEffect() != request.getPositionEffect()
                || brokerOrder.getQuantity() == null
                || order.getQuantity().compareTo(brokerOrder.getQuantity()) != 0
                || filledQuantity.signum() < 0
                || filledQuantity.compareTo(brokerOrder.getQuantity()) > 0
                || requestedQuantity.compareTo(filledQuantity) <= 0
                || !isReplaceableOrderType(brokerOrder.getOrderType())
                || !isValidReplaceRequest(request)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT,
                    "订单参数无效或超出当前券商的改单范围");
        }
    }

    private boolean isReplaceableOrderType(String orderType) {
        if (orderType == null) return false;
        String normalized = orderType.trim().toUpperCase(Locale.ROOT);
        return "MARKET".equals(normalized) || "LIMIT".equals(normalized);
    }

    private boolean isValidReplaceRequest(OrderRequest request) {
        if (request.getQuantity() < 1 || request.getStopPrice() != null) return false;
        if (request.getOrderType() == OrderRequest.OrderType.LIMIT
                && (request.getLimitPrice() == null
                || request.getLimitPrice().signum() <= 0)) {
            return false;
        }
        if (request.getOrderType() == OrderRequest.OrderType.MARKET
                && request.getLimitPrice() != null) {
            return false;
        }
        String timeInForce = request.getTimeInForce();
        if (timeInForce == null) return true;
        return switch (timeInForce.trim().toUpperCase(Locale.ROOT)) {
            case "DAY", "GTC", "IOC", "FOK", "EXT", "EXT OVERNIGHT",
                    "GTC EXT", "GTC EXT OVERNIGHT" -> true;
            default -> false;
        };
    }

    private Order newReplacementOrder(
            AccountMapping mapping, Order original, OrderRequest request) {
        User user = userRepository.findById(mapping.userId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
        Order replacement = createOrder(mapping, user, request, null);
        replacement.setOrderSource(original.getOrderSource());
        replacement.setFilledQuantity(original.getFilledQuantity());
        replacement.setAveragePrice(original.getAveragePrice());
        replacement.setTotalValue(original.getTotalValue());
        replacement.setCommission(original.getCommission());
        replacement.setFilledAt(original.getFilledAt());
        return replacement;
    }

    private String orderMutationKey(AccountMapping mapping, String externalOrderId) {
        return ORDER_MUTATION_KEY_PREFIX + mapping.brokerAccountId()
                + ":" + externalOrderId.length() + ":" + externalOrderId;
    }

    private String acquireOrderMutationLock(String key) {
        return acquireOrderMutationLock(key, ORDER_MUTATION_TTL);
    }

    private String acquireOrderMutationLock(String key, Duration ttl) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(key, token, ttl);
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED,
                    "订单操作正在处理或结果尚未确认；请勿重复提交");
        }
        return token;
    }

    private boolean isOrderMutationInProgress(String key) {
        return redisTemplate.opsForValue().get(key) != null;
    }

    private void releaseOrderMutationLock(String key, String token) {
        try {
            redisTemplate.execute(RELEASE_MUTATION_LOCK_SCRIPT, List.of(key), token);
        } catch (DataAccessException exception) {
            log.warn("Could not release order mutation lock ({})",
                    exception.getClass().getSimpleName());
        }
    }

    private void validateExternalOrderId(String externalOrderId) {
        if (!isValidExternalOrderId(externalOrderId)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "券商订单 ID 格式无效");
        }
    }

    private boolean isValidExternalOrderId(String externalOrderId) {
        return externalOrderId != null
                && EXTERNAL_ORDER_ID_PATTERN.matcher(externalOrderId).matches();
    }

    public void cancelComplexOrder(String username, Long accountId,
                                   String externalComplexOrderId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        ensureNoCloseAllOperation(mapping);
        broker.cancelComplexOrder(mapping.accountId(), externalComplexOrderId);
    }

    public BrokerAccountSummary getAccountSummary(String username, Long accountId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        if ("TASTYTRADE".equals(mapping.brokerName())) {
            return balanceSyncService.getCurrentSummary(
                    mapping.userId(),
                    mapping.brokerAccountId(),
                    mapping.accountId(),
                    mapping.brokerName(),
                    mapping.apiEnvironment());
        }
        return brokerMap.get(mapping.brokerName()).getAccountSummary(mapping.accountId());
    }

    public BrokerTradingStatus getTradingStatus(String username, Long accountId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        return brokerMap.get(mapping.brokerName()).getTradingStatus(mapping.accountId());
    }

    public OrderValidityWindow getOrderValidityWindow(String username, Long accountId) {
        AccountMapping mapping = resolveAuthorizedAccount(username, accountId);
        if ("TASTYTRADE".equals(mapping.brokerName())) {
            return balanceSyncService.getCurrentMarketWindow(
                    mapping.userId(),
                    mapping.brokerAccountId(),
                    mapping.accountId(),
                    mapping.brokerName(),
                    mapping.apiEnvironment());
        }
        BrokerClient broker = brokerMap.get(mapping.brokerName());
        if (broker == null) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "未找到券商实现: " + mapping.brokerName());
        }
        return broker.getOrderValidityWindow(mapping.accountId());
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
        User user = userRepository.findByUserId(username)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
        BrokerAccountDto account = brokerAccountService.getCurrentAccountForUser(user.getId());
        if (!Objects.equals(account.getCurrentBindingUserId(), user.getId())) {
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
        return new AccountMapping(
                user.getId(),
                account.getId(),
                account.getAccountNo(),
                brokerName,
                account.getApiEnvironment());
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
            Long userId,
            Long brokerAccountId,
            String accountId,
            String brokerName,
            String apiEnvironment) {}

    private record CloseOrderSpec(CloseOrderPlan plan, OrderRequest request) {}

    private record CloseOrderConflictDetail(
            Order localOrder,
            CloseOrderConflict response,
            String externalOrderId) {}

    private record CloseAllPlan(
            String snapshotFingerprint,
            String conflictFingerprint,
            List<CloseOrderSpec> orders,
            List<CloseOrderConflictDetail> conflicts) {}
}
