package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.portfolio.PositionView;
import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.Order;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.entity.Trade;
import com.tradex.flashtrade.repository.OrderRepository;
import com.tradex.flashtrade.repository.TradeRepository;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 资产视图聚合引擎（PositionAggregator）
 * <p>
 * 根据 trades + orders + 实时行情，计算每个 (accountId, symbol) 的聚合资产视图。
 * 计算结果为纯内存计算，不持久化到数据库。
 *
 * <h3>计算规则</h3>
 * <ul>
 *   <li>netQuantity = Σ BUY成交量 - Σ SELL成交量</li>
 *   <li>avgCost = 当前方向开仓成交金额 / 当前方向开仓成交量</li>
 *   <li>realizedPnl = 按当前净仓方向估算的平仓盈亏，扣除已平仓部分平台费</li>
 *   <li>unrealizedPnl = (lastPrice - avgCost) × netQuantity，扣除未平仓部分平台费</li>
 *   <li>totalQuantity = 当日成交量（BUY + SELL，用于手续费统计）</li>
 *   <li>pendingBuy / pendingSell 来自 OPEN 状态委托</li>
 *   <li>availableQuantity = max(0, |netQuantity| - 未成交平仓量)</li>
 *   <li>隔夜持仓的浮动盈亏按当前市价实时重算，不累加历史</li>
 * </ul>
 */
@Service
public class PositionAggregatorService {

    private static final Logger log = LoggerFactory.getLogger(PositionAggregatorService.class);

    private static final List<OrderStatus> OPEN_STATUSES =
            List.of(OrderStatus.PENDING, OrderStatus.PARTIALLY_FILLED);

    private final TradeRepository    tradeRepository;
    private final OrderRepository    orderRepository;
    private final MarketDataService  marketDataService;
    private final BrokerAccountService brokerAccountService;
    private final ZoneId snapshotZone;

    public PositionAggregatorService(TradeRepository tradeRepository,
                                     OrderRepository orderRepository,
                                     MarketDataService marketDataService,
                                     BrokerAccountService brokerAccountService,
                                     @Value("${app.snapshot.timezone:America/New_York}")
                                     String snapshotTimezone) {
        this.tradeRepository    = tradeRepository;
        this.orderRepository    = orderRepository;
        this.marketDataService  = marketDataService;
        this.brokerAccountService = brokerAccountService;
        this.snapshotZone = ZoneId.of(snapshotTimezone);
    }

    /**
     * 计算指定用户当前绑定账户的资产视图。
     *
     * @param userId 用户 ID
     * @return symbol 维度的资产视图列表（已按 symbol 排序）
     */
    @Transactional(readOnly = true)
    public List<PositionView> aggregate(Long userId) {
        BrokerAccountDto account = currentBoundAccount(userId, null);
        if (account == null) {
            return List.of();
        }
        List<Trade> trades = tradeRepository
                .findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                        userId, account.getAccountNo(), account.getBrokerCode());
        return buildViews(userId, account.getAccountNo(), account.getId(),
                account.getBrokerCode(), trades, LocalDate.now(snapshotZone));
    }

    /**
     * 计算指定用户、指定账户的资产视图。
     *
     * @param userId    用户 ID
     * @param accountId 账户 ID
     * @return symbol 维度的资产视图列表
     */
    @Transactional(readOnly = true)
    public List<PositionView> aggregateByAccount(Long userId, String accountId) {
        BrokerAccountDto account = currentBoundAccount(userId, accountId);
        if (account == null) {
            return List.of();
        }
        List<Trade> trades = tradeRepository
                .findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                        userId, account.getAccountNo(), account.getBrokerCode());
        return buildViews(userId, account.getAccountNo(), account.getId(),
                account.getBrokerCode(), trades, LocalDate.now(snapshotZone));
    }

    public List<PositionView> aggregateLive(
            Long userId,
            String accountId,
            List<PositionResponse> livePositions,
            List<OrderResponse> liveOrders) {
        BrokerAccountDto boundAccount = currentBoundAccount(userId, accountId);
        if (boundAccount == null) {
            return List.of();
        }
        Long marketAccountId = boundAccount.getId();
        String brokerName = boundAccount.getBrokerCode();
        LocalDate businessDate = LocalDate.now(snapshotZone);
        List<Trade> accountTrades =
                tradeRepository.findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                        userId, accountId, brokerName);
        Map<String, PositionView> historicalBySymbol = buildViews(
                        userId, accountId, marketAccountId, brokerName, accountTrades,
                        businessDate).stream()
                .collect(Collectors.toMap(PositionView::getSymbol, view -> view, (first, ignored) -> first));
        Map<String, List<OrderResponse>> activeOrdersBySymbol = liveOrders.stream()
                .filter(order -> OPEN_STATUSES.contains(order.getStatus()))
                .collect(Collectors.groupingBy(OrderResponse::getSymbol));
        Map<String, BigDecimal> filledQuantityBySymbol = new HashMap<>();
        for (OrderResponse order : liveOrders) {
            LocalDateTime fillTime = order.getFilledAt() != null
                    ? order.getFilledAt()
                    : order.getCreatedAt();
            if (order.getSymbol() == null || order.getFilledQuantity() == null
                    || fillTime == null || !businessDate.equals(fillTime.toLocalDate())) {
                continue;
            }
            String symbol = order.getSymbol().trim().toUpperCase(Locale.ROOT);
            if (!symbol.isEmpty()) {
                filledQuantityBySymbol.merge(
                        symbol, order.getFilledQuantity().abs(), BigDecimal::add);
            }
        }

        List<PositionView> result = new ArrayList<>();
        for (PositionResponse position : livePositions) {
            PositionView view = historicalBySymbol.get(position.getSymbol());
            if (view == null) {
                view = new PositionView();
                view.setAccountId(accountId);
                view.setSymbol(position.getSymbol());
                view.setTotalQuantity(BigDecimal.ZERO);
                view.setRealizedPnl(BigDecimal.ZERO);
            }

            BigDecimal quantity = position.getQuantity();
            BigDecimal averageCost = position.getAverageCost() != null
                    ? position.getAverageCost()
                    : view.getAvgCost() == null ? BigDecimal.ZERO : view.getAvgCost();

            BigDecimal pendingBuy = BigDecimal.ZERO;
            BigDecimal pendingSell = BigDecimal.ZERO;
            BigDecimal pendingClosingQuantity = BigDecimal.ZERO;
            for (OrderResponse order : activeOrdersBySymbol.getOrDefault(position.getSymbol(), List.of())) {
                BigDecimal orderQuantity = order.getQuantity();
                if (order.getSide() == OrderSide.BUY) {
                    pendingBuy = pendingBuy.add(orderQuantity);
                } else {
                    pendingSell = pendingSell.add(orderQuantity);
                }
                boolean closesLong = quantity.signum() > 0
                        && order.getPositionEffect() == PositionEffect.CLOSE
                        && order.getSide() == OrderSide.SELL;
                boolean closesShort = quantity.signum() < 0
                        && order.getPositionEffect() == PositionEffect.CLOSE
                        && order.getSide() == OrderSide.BUY;
                if (closesLong || closesShort) {
                    pendingClosingQuantity = pendingClosingQuantity.add(orderQuantity);
                }
            }

            BigDecimal lastPrice = marketDataService.getLastPrice(
                    userId, marketAccountId, position.getSymbol());
            if (lastPrice == null || lastPrice.signum() <= 0) {
                lastPrice = position.getCurrentPrice() != null
                        ? position.getCurrentPrice()
                        : averageCost;
            }
            BigDecimal unrealizedPnl = lastPrice.subtract(averageCost).multiply(quantity);
            unrealizedPnl = unrealizedPnl.subtract(openPlatformFee(
                    accountTrades.stream()
                            .filter(trade -> position.getSymbol().equalsIgnoreCase(trade.getSymbol()))
                            .toList(),
                    quantity));
            BigDecimal realizedPnl = view.getRealizedPnl() == null
                    ? BigDecimal.ZERO
                    : view.getRealizedPnl();
            BigDecimal marketValue = lastPrice.multiply(quantity);

            view.setAccountId(accountId);
            view.setBrokerName(position.getBrokerName());
            view.setSymbol(position.getSymbol());
            view.setNetQuantity(quantity);
            view.setPendingBuy(pendingBuy);
            view.setPendingSell(pendingSell);
            view.setAvailableQuantity(quantity.abs().subtract(pendingClosingQuantity).max(BigDecimal.ZERO));
            BigDecimal historicalTotalQuantity = view.getTotalQuantity() == null
                    ? BigDecimal.ZERO
                    : view.getTotalQuantity();
            BigDecimal liveFilledQuantity = filledQuantityBySymbol.getOrDefault(
                    position.getSymbol().trim().toUpperCase(Locale.ROOT), BigDecimal.ZERO);
            view.setTotalQuantity(historicalTotalQuantity.max(liveFilledQuantity));
            view.setAvgCost(averageCost.setScale(4, RoundingMode.HALF_UP));
            view.setRealizedPnl(realizedPnl.setScale(4, RoundingMode.HALF_UP));
            view.setUnrealizedPnl(unrealizedPnl.setScale(4, RoundingMode.HALF_UP));
            view.setTotalPnl(realizedPnl.add(unrealizedPnl).setScale(4, RoundingMode.HALF_UP));
            view.setLastPrice(lastPrice.setScale(4, RoundingMode.HALF_UP));
            view.setMarketValue(marketValue.setScale(4, RoundingMode.HALF_UP));
            view.setCostValue(averageCost.multiply(quantity.abs()).setScale(4, RoundingMode.HALF_UP));
            view.setUpdateTime(System.currentTimeMillis());
            result.add(view);
        }

        result.sort((first, second) -> first.getSymbol().compareTo(second.getSymbol()));
        return result;
    }

    public List<PositionResponse> deductOpenPlatformFees(
            Long userId, String accountId, List<PositionResponse> positions) {
        if (positions.isEmpty()) {
            return positions;
        }
        BrokerAccountDto account = currentBoundAccount(userId, accountId);
        if (account == null) {
            return List.of();
        }
        List<Trade> trades = tradeRepository
                .findByUserIdAndAccountIdAndBrokerNameOrderByTradedAtAsc(
                        userId, account.getAccountNo(), account.getBrokerCode());
        Map<String, List<Trade>> tradesBySymbol = trades.stream()
                .collect(Collectors.groupingBy(
                        trade -> trade.getSymbol().trim().toUpperCase(Locale.ROOT)));
        return positions.stream()
                .map(position -> {
                    BigDecimal fee = openPlatformFee(
                            tradesBySymbol.getOrDefault(
                                    position.getSymbol().trim().toUpperCase(Locale.ROOT), List.of()),
                            position.getQuantity());
                    BigDecimal unrealizedPnl = position.getUnrealizedPnl() == null
                            ? null
                            : position.getUnrealizedPnl().subtract(fee)
                                    .setScale(4, RoundingMode.HALF_UP);
                    return PositionResponse.builder()
                            .id(position.getId())
                            .accountId(position.getAccountId())
                            .symbol(position.getSymbol())
                            .quantity(position.getQuantity())
                            .averageCost(position.getAverageCost())
                            .currentPrice(position.getCurrentPrice())
                            .marketValue(position.getMarketValue())
                            .unrealizedPnl(unrealizedPnl)
                            .brokerName(position.getBrokerName())
                            .updatedAt(position.getUpdatedAt())
                            .build();
                })
                .toList();
    }

    // -------------------------------------------------------------------------
    // 内部聚合逻辑
    // -------------------------------------------------------------------------

    private List<PositionView> buildViews(
            Long userId,
            String filterAccountId,
            Long marketAccountId,
            String filterBrokerName,
            List<Trade> trades,
            LocalDate businessDate) {
        if (trades.isEmpty()) return List.of();

        // 按 (accountId, symbol) 分组
        Map<String, List<Trade>> grouped = trades.stream()
                .collect(Collectors.groupingBy(
                        t -> t.getAccountId() + "|" + t.getSymbol(),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        List<PositionView> result = new ArrayList<>();

        for (Map.Entry<String, List<Trade>> entry : grouped.entrySet()) {
            String   key       = entry.getKey();
            String[] parts     = key.split("\\|", 2);
            String   accountId = parts[0];
            String   symbol    = parts[1];

            List<Trade> symbolTrades = entry.getValue();

            // 计算基础聚合数据
            BigDecimal totalBuyAmount  = BigDecimal.ZERO;
            BigDecimal totalBuyQty     = BigDecimal.ZERO;
            BigDecimal totalBuyPlatformFees = BigDecimal.ZERO;
            BigDecimal totalSellAmount = BigDecimal.ZERO;
            BigDecimal totalSellQty    = BigDecimal.ZERO;
            BigDecimal totalSellPlatformFees = BigDecimal.ZERO;
            BigDecimal totalQuantity   = BigDecimal.ZERO;

            for (Trade t : symbolTrades) {
                BigDecimal qty = t.getQuantity().abs();
                if (t.getTradedAt() != null
                        && businessDate.equals(t.getTradedAt().toLocalDate())) {
                    totalQuantity = totalQuantity.add(qty);
                }

                if (t.getSide() == OrderSide.BUY) {
                    totalBuyQty    = totalBuyQty.add(qty);
                    totalBuyAmount = totalBuyAmount.add(qty.multiply(t.getPrice()));
                    totalBuyPlatformFees = totalBuyPlatformFees.add(platformFee(t));
                } else {
                    totalSellQty    = totalSellQty.add(qty);
                    totalSellAmount = totalSellAmount.add(qty.multiply(t.getPrice()));
                    totalSellPlatformFees = totalSellPlatformFees.add(platformFee(t));
                }
            }

            // netQuantity = BUY量 - SELL量
            BigDecimal netQuantity = totalBuyQty.subtract(totalSellQty);
            BigDecimal costQuantity = netQuantity.signum() < 0 ? totalSellQty : totalBuyQty;
            BigDecimal costAmount = netQuantity.signum() < 0 ? totalSellAmount : totalBuyAmount;
            BigDecimal avgCost = costQuantity.compareTo(BigDecimal.ZERO) > 0
                    ? costAmount.divide(costQuantity, 4, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            BigDecimal realizedPnl = netQuantity.signum() < 0
                    ? totalBuyQty.multiply(avgCost).subtract(totalBuyAmount)
                    : totalSellAmount.subtract(totalSellQty.multiply(avgCost));
            BigDecimal openPlatformFee = openPlatformFee(
                    netQuantity, totalBuyQty, totalBuyPlatformFees, totalSellQty, totalSellPlatformFees);
            BigDecimal totalPlatformFees = totalBuyPlatformFees.add(totalSellPlatformFees);
            realizedPnl = realizedPnl.subtract(totalPlatformFees.subtract(openPlatformFee));

            // 获取未成交委托
            BigDecimal pendingBuy  = BigDecimal.ZERO;
            BigDecimal pendingSell = BigDecimal.ZERO;
            BigDecimal pendingClosingQuantity = BigDecimal.ZERO;
            try {
                List<Order> openOrders = filterBrokerName == null
                        ? orderRepository.findByUserIdAndAccountIdAndStatusInOrderByCreatedAtDesc(
                                userId, accountId, OPEN_STATUSES)
                        : orderRepository
                                .findByUserIdAndAccountIdAndBrokerNameAndStatusInOrderByCreatedAtDesc(
                                        userId, accountId, filterBrokerName, OPEN_STATUSES);
                for (Order o : openOrders) {
                    if (!symbol.equals(o.getSymbol())) continue;
                    BigDecimal qty = o.getQuantity();
                    if (o.getSide() == OrderSide.BUY)  pendingBuy  = pendingBuy.add(qty);
                    else                               pendingSell = pendingSell.add(qty);
                    boolean closesLong = netQuantity.signum() > 0
                            && o.getPositionEffect() == PositionEffect.CLOSE
                            && o.getSide() == OrderSide.SELL;
                    boolean closesShort = netQuantity.signum() < 0
                            && o.getPositionEffect() == PositionEffect.CLOSE
                            && o.getSide() == OrderSide.BUY;
                    if (closesLong || closesShort) {
                        pendingClosingQuantity = pendingClosingQuantity.add(qty);
                    }
                }
            } catch (Exception e) {
                log.warn("查询未成交委托失败 userId={} accountId={} symbol={}: {}",
                         userId, accountId, symbol, e.getMessage());
            }

            BigDecimal availableQuantity = netQuantity.abs()
                    .subtract(pendingClosingQuantity)
                    .max(BigDecimal.ZERO);

            // 获取最新市场价；行情缺失时以成本价作为估算基准。
            BigDecimal lastPrice = marketDataService.getLastPrice(userId, marketAccountId, symbol);
            if (lastPrice == null || lastPrice.compareTo(BigDecimal.ZERO) == 0) {
                lastPrice = avgCost;
            }

            // unrealizedPnl = (lastPrice - avgCost) × netQuantity（不累加历史）
            BigDecimal unrealizedPnl = BigDecimal.ZERO;
            if (netQuantity.signum() != 0 && lastPrice.compareTo(BigDecimal.ZERO) > 0) {
                unrealizedPnl = lastPrice.subtract(avgCost)
                        .multiply(netQuantity);
            }
            unrealizedPnl = unrealizedPnl.subtract(openPlatformFee);

            BigDecimal totalPnl   = realizedPnl.add(unrealizedPnl);
            BigDecimal marketValue = lastPrice.multiply(netQuantity);
            BigDecimal costValue   = avgCost.multiply(netQuantity.abs());

            // 获取 brokerName（从任意一笔成交记录取）
            String brokerName = symbolTrades.isEmpty() ? "" : symbolTrades.get(0).getBrokerName();

            PositionView view = new PositionView();
            view.setAccountId(accountId);
            view.setBrokerName(brokerName);
            view.setSymbol(symbol);
            view.setNetQuantity(netQuantity);
            view.setPendingBuy(pendingBuy);
            view.setPendingSell(pendingSell);
            view.setAvailableQuantity(availableQuantity);
            view.setTotalQuantity(totalQuantity);
            view.setAvgCost(avgCost.setScale(4, RoundingMode.HALF_UP));
            view.setRealizedPnl(realizedPnl.setScale(4, RoundingMode.HALF_UP));
            view.setUnrealizedPnl(unrealizedPnl.setScale(4, RoundingMode.HALF_UP));
            view.setTotalPnl(totalPnl.setScale(4, RoundingMode.HALF_UP));
            view.setLastPrice(lastPrice.setScale(4, RoundingMode.HALF_UP));
            view.setMarketValue(marketValue.setScale(4, RoundingMode.HALF_UP));
            view.setCostValue(costValue.setScale(4, RoundingMode.HALF_UP));
            view.setUpdateTime(System.currentTimeMillis());

            result.add(view);
        }

        result.sort((a, b) -> a.getSymbol().compareTo(b.getSymbol()));
        return result;
    }

    private BrokerAccountDto currentBoundAccount(Long userId, String accountNo) {
        return brokerAccountService.findCurrentAccountForUser(userId)
                .filter(account -> userId.equals(account.getCurrentBindingUserId()))
                .filter(account -> "ACTIVE".equalsIgnoreCase(account.getStatus()))
                .filter(account -> accountNo == null || accountNo.equals(account.getAccountNo()))
                .filter(account -> account.getAccountNo() != null
                        && account.getBrokerCode() != null
                        && !account.getBrokerCode().isBlank())
                .orElse(null);
    }

    private BigDecimal platformFee(Trade trade) {
        return trade.getPlatformFee() == null ? BigDecimal.ZERO : trade.getPlatformFee();
    }

    private BigDecimal openPlatformFee(
            BigDecimal netQuantity,
            BigDecimal totalBuyQty,
            BigDecimal totalBuyFees,
            BigDecimal totalSellQty,
            BigDecimal totalSellFees) {
        if (netQuantity.signum() > 0 && totalBuyQty.signum() > 0) {
            return totalBuyFees.multiply(netQuantity.min(totalBuyQty))
                    .divide(totalBuyQty, 8, RoundingMode.HALF_UP);
        }
        if (netQuantity.signum() < 0 && totalSellQty.signum() > 0) {
            return totalSellFees.multiply(netQuantity.abs().min(totalSellQty))
                    .divide(totalSellQty, 8, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    private BigDecimal openPlatformFee(List<Trade> trades, BigDecimal netQuantity) {
        BigDecimal buyQuantity = BigDecimal.ZERO;
        BigDecimal buyFees = BigDecimal.ZERO;
        BigDecimal sellQuantity = BigDecimal.ZERO;
        BigDecimal sellFees = BigDecimal.ZERO;
        for (Trade trade : trades) {
            if (trade.getSide() == OrderSide.BUY) {
                buyQuantity = buyQuantity.add(trade.getQuantity().abs());
                buyFees = buyFees.add(platformFee(trade));
            } else {
                sellQuantity = sellQuantity.add(trade.getQuantity().abs());
                sellFees = sellFees.add(platformFee(trade));
            }
        }
        return openPlatformFee(netQuantity, buyQuantity, buyFees, sellQuantity, sellFees);
    }
}
