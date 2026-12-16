package com.tradex.flashtrade.broker.tastytrade;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.entity.PositionEffect;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeBalanceSnapshot;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrder;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeOrdersResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradePosition;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradePositionsResponse;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeTransaction;

@Component
public class TastytradeMapper {

    public List<BrokerBalanceSnapshot> toBalanceSnapshots(
            String accountId, List<TastytradeBalanceSnapshot> snapshots) {
        if (snapshots == null) return Collections.emptyList();
        return snapshots.stream()
                .filter(Objects::nonNull)
                .map(snapshot -> new BrokerBalanceSnapshot(
                        accountId,
                        "TASTYTRADE",
                        LocalDate.parse(snapshot.getSnapshotDate()),
                        snapshot.getTimeOfDay(),
                        snapshot.getCurrency(),
                        snapshot.getCashBalance(),
                        snapshot.getNetLiquidatingValue(),
                        snapshot.getCashAvailableToWithdraw(),
                        snapshot.getEquityBuyingPower(),
                        snapshot.getDerivativeBuyingPower(),
                        snapshot.getAvailableTradingFunds()))
                .toList();
    }

    public BrokerPortfolio toPortfolio(TastytradePositionsResponse resp, String accountId) {
        if (resp == null || resp.getData() == null) {
            return BrokerPortfolio.builder()
                    .accountId(accountId)
                    .brokerName("TASTYTRADE")
                    .positions(Collections.emptyList())
                    .build();
        }

        List<BrokerPosition> positions = resp.getData().stream()
                .filter(Objects::nonNull)
                .map(this::toPosition)
                .collect(Collectors.toList());

        BigDecimal totalMarketValue = positions.stream()
                .map(BrokerPosition::getMarketValue)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return BrokerPortfolio.builder()
                .accountId(accountId)
                .brokerName("TASTYTRADE")
                .totalMarketValue(totalMarketValue)
                .positions(positions)
                .build();
    }

    private BrokerPosition toPosition(TastytradePosition p) {
        BigDecimal qty = signedQuantity(p);
        BigDecimal avg = p.getAverageOpenPrice();
        BigDecimal last = p.getMark() != null ? p.getMark() : p.getMarkPrice();
        BigDecimal multiplier = p.getMultiplier() == null ? BigDecimal.ONE : p.getMultiplier();
        BigDecimal marketValue = qty != null && last != null
                ? qty.multiply(last).multiply(multiplier) : null;
        BigDecimal unrealizedPnl = avg != null && last != null && qty != null
                ? last.subtract(avg).multiply(qty).multiply(multiplier) : null;

        return BrokerPosition.builder()
                .symbol(p.getSymbol())
                .quantity(qty)
                .averageCost(avg)
                .currentPrice(last)
                .marketValue(marketValue)
                .unrealizedPnl(unrealizedPnl)
                .build();
    }

    private BigDecimal signedQuantity(TastytradePosition position) {
        BigDecimal quantity = position.getQuantity();
        if (quantity == null) return null;
        if (position.getQuantityDirection() == null) return quantity;
        return switch (position.getQuantityDirection().trim().toLowerCase(Locale.ROOT)) {
            case "long" -> quantity.abs();
            case "short" -> quantity.abs().negate();
            case "zero" -> BigDecimal.ZERO;
            default -> quantity;
        };
    }

    public List<BrokerOrder> toOrders(TastytradeOrdersResponse resp) {
        if (resp == null || resp.getData() == null) return Collections.emptyList();
        return resp.getData().stream().filter(Objects::nonNull).map(this::toOrder).collect(Collectors.toList());
    }

    public PlaceOrderResult toPlaceOrderResult(TastytradeOrder o) {
        if (o == null) {
            return PlaceOrderResult.builder()
                    .success(false)
                    .outcomeUnknown(true)
                    .message("empty response")
                    .build();
        }
        BrokerOrder brokerOrder = toOrder(o);
        String status = brokerOrder.getStatus();
        boolean success = "FILLED".equals(status) || "PENDING".equals(status) || "PARTIALLY_FILLED".equals(status);
        OrderStatus orderStatus;
        try {
            orderStatus = OrderStatus.valueOf(status);
        } catch (IllegalArgumentException exception) {
            orderStatus = OrderStatus.UNKNOWN;
        }
        return PlaceOrderResult.builder()
            .success(success)
            .externalOrderId(o.getId())
            .outcomeUnknown(!success && orderStatus == OrderStatus.UNKNOWN)
            .orderStatus(orderStatus)
            .filledQuantity(brokerOrder.getFilledQuantity())
            .averageFillPrice(brokerOrder.getAverageFillPrice())
            .filledAt(brokerOrder.getFilledAt())
            .message(status + (o.getStatus() != null && !o.getStatus().equalsIgnoreCase(status) ? "(" + o.getStatus() + ")" : ""))
            .responseDetails(o.getResponseDetails())
            .build();
    }

    public BrokerOrder toOrder(TastytradeOrder o) {
        if (o == null) return null;
        List<TastytradeOrder.TastytradeOrderLeg> legs = o.getLegs().stream()
                .filter(Objects::nonNull)
                .toList();
        TastytradeOrder.TastytradeOrderLeg firstLeg = legs.isEmpty() ? null : legs.get(0);
        List<TastytradeOrder.TastytradeFill> fills = orderFills(o);
        BigDecimal filledQuantity = fills.stream()
                .map(TastytradeOrder.TastytradeFill::getQuantity)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal filledNotional = fills.stream()
                .filter(fill -> fill.getQuantity() != null && fill.getPrice() != null)
                .map(fill -> fill.getQuantity().multiply(fill.getPrice()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal quantityWithPrice = fills.stream()
                .filter(fill -> fill.getQuantity() != null && fill.getPrice() != null)
                .map(TastytradeOrder.TastytradeFill::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal quantity = o.getQuantity() != null ? o.getQuantity()
                : firstLeg == null ? null : firstLeg.getQuantity();
        String status = normalizeStatus(o.getStatus());
        if (legs.size() == 1 && quantity != null && quantity.signum() > 0) {
            if ("FILLED".equals(status)) {
                filledQuantity = quantity;
            } else if ("PENDING".equals(status) || "PARTIALLY_FILLED".equals(status)) {
                if (filledQuantity.compareTo(quantity) >= 0) {
                    status = "FILLED";
                } else if (filledQuantity.signum() > 0) {
                    status = "PARTIALLY_FILLED";
                }
            }
        }
        return BrokerOrder.builder()
                .externalOrderId(o.getId())
                .clientOrderId(o.getExternalIdentifier())
                .symbol(firstNonBlank(o.getSymbol(), firstLeg == null ? null : firstLeg.getSymbol()))
                .side(firstNonBlank(o.getSide(), firstLeg == null ? null : normalizeTradeSide(firstLeg.getAction())))
                .positionEffect(firstLeg == null ? null : normalizePositionEffect(firstLeg.getAction()))
                .quantity(quantity)
                .filledQuantity(fills.stream().anyMatch(fill -> fill.getQuantity() != null)
                        ? filledQuantity
                        : "FILLED".equals(status) && legs.size() == 1 ? quantity : null)
                .averageFillPrice(quantityWithPrice.signum() == 0 ? null
                        : filledNotional.divide(quantityWithPrice, 8, RoundingMode.HALF_UP))
                .price(o.getPrice())
                .orderType(normalizeOrderType(o.getOrderType()))
                .timeInForce(o.getTimeInForce())
                .status(status)
                .createdAt(parseIso(o.getReceivedAt()))
                .filledAt(fills.stream()
                        .map(fill -> parseIso(firstNonBlank(fill.getFilled_at(), o.getReceivedAt())))
                        .filter(Objects::nonNull)
                        .max(LocalDateTime::compareTo)
                        .orElse(null))
                .build();
    }

    private List<TastytradeOrder.TastytradeFill> orderFills(TastytradeOrder order) {
        List<TastytradeOrder.TastytradeOrderLeg> legs = order.getLegs().stream()
                .filter(Objects::nonNull)
                .toList();
        boolean hasLegFills = legs.stream().anyMatch(leg -> !leg.getFills().isEmpty());
        if (hasLegFills) {
            return legs.stream()
                    .flatMap(leg -> leg.getFills().stream())
                    .filter(Objects::nonNull)
                    .toList();
        }
        return order.getFills().stream()
                .filter(Objects::nonNull)
                .toList();
    }

    private String normalizeOrderType(String orderType) {
        if (orderType == null || orderType.isBlank()) return null;
        return orderType.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private LocalDateTime parseIso(String iso) {
        if (iso == null || iso.isBlank()) return null;
        try {
            return java.time.OffsetDateTime.parse(iso).toLocalDateTime();
        } catch (Exception e) {
            return null;
        }
    }

    private String normalizeStatus(String tastyStatus) {
        if (tastyStatus == null) return "UNKNOWN";
        String s = tastyStatus.trim().toLowerCase();
        return switch (s) {
            case "filled", "completed" -> "FILLED";
            case "partially_filled", "partially-filled", "partially filled" -> "PARTIALLY_FILLED";
            case "cancelled", "canceled" -> "CANCELLED";
            case "expired" -> "EXPIRED";
            case "submitted", "accepted", "pending", "received", "routed", "in flight",
                    "contingent", "live", "working", "cancel requested", "replace requested" -> "PENDING";
            case "rejected", "failed" -> "REJECTED";
            default -> tastyStatus.toUpperCase();
        };
    }

    public List<BrokerTrade> toTrades(TastytradeOrdersResponse resp) {
        if (resp == null || resp.getData() == null) return Collections.emptyList();
        List<BrokerTrade> trades = new java.util.ArrayList<>();
        for (TastytradeOrder order : resp.getData()) {
            if (order == null) continue;
            List<TastytradeOrder.TastytradeOrderLeg> legs = order.getLegs().stream()
                    .filter(Objects::nonNull)
                    .toList();
            boolean hasLegFills = legs.stream().anyMatch(leg -> !leg.getFills().isEmpty());
            if (hasLegFills) {
                for (TastytradeOrder.TastytradeOrderLeg leg : legs) {
                    addTrades(trades, order, leg.getSymbol(), leg.getAction(), leg.getFills());
                }
            } else if (legs.size() == 1) {
                TastytradeOrder.TastytradeOrderLeg leg = legs.get(0);
                addTrades(trades, order, firstNonBlank(order.getSymbol(), leg.getSymbol()),
                        firstNonBlank(order.getSide(), leg.getAction()), order.getFills());
            } else if (legs.isEmpty()) {
                addTrades(trades, order, order.getSymbol(), order.getSide(), order.getFills());
            }
        }
        return trades;
    }

    public List<BrokerTrade> toTrades(String accountId, List<TastytradeTransaction> transactions) {
        if (transactions == null) return Collections.emptyList();
        return transactions.stream()
                .filter(Objects::nonNull)
                .filter(transaction -> "trade".equalsIgnoreCase(transaction.getTransactionType()))
                .filter(transaction -> transaction.getQuantity() != null && transaction.getPrice() != null)
                .map(transaction -> {
                    String side = normalizeTradeSide(firstNonBlank(
                            transaction.getAction(), transaction.getTransactionSubType()));
                    String symbol = firstNonBlank(
                            transaction.getSymbol(), transaction.getUnderlyingSymbol());
                    String tradeId = transaction.getId() == null
                            ? firstNonBlank(transaction.getExternalExecutionId(), transaction.getExecutionId())
                            : transaction.getId().toString();
                    if ((!"BUY".equals(side) && !"SELL".equals(side))
                            || symbol == null || symbol.isBlank() || tradeId == null) {
                        return null;
                    }
                    return BrokerTrade.builder()
                            .externalTradeId(accountId + ":" + tradeId)
                            .externalOrderId(transaction.getOrderId() == null
                                    ? null : transaction.getOrderId().toString())
                            .symbol(symbol)
                            .side(side)
                            .quantity(transaction.getQuantity())
                            .price(transaction.getPrice())
                            .commission(transaction.getCommission() == null
                                    ? BigDecimal.ZERO : transaction.getCommission())
                            .tradedAt(parseTransactionTimestamp(
                                    transaction.getExecutedAt(), transaction.getTransactionDate()))
                            .build();
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private LocalDateTime parseTransactionTimestamp(String executedAt, String transactionDate) {
        LocalDateTime executed = parseIso(executedAt);
        if (executed != null) return executed;
        if (transactionDate == null || transactionDate.isBlank()) return null;
        try {
            return LocalDate.parse(transactionDate).atStartOfDay();
        } catch (Exception exception) {
            return null;
        }
    }

    private void addTrades(
            List<BrokerTrade> trades,
            TastytradeOrder order,
            String symbol,
            String action,
            List<TastytradeOrder.TastytradeFill> fills) {
        for (TastytradeOrder.TastytradeFill fill : fills) {
            if (fill == null) continue;
            trades.add(BrokerTrade.builder()
                    .externalTradeId(firstNonBlank(fill.getId(), fill.getFill_id()))
                    .externalOrderId(order.getId())
                    .symbol(symbol)
                    .side(normalizeTradeSide(action))
                    .quantity(fill.getQuantity())
                    .price(fill.getPrice())
                    .commission(null)
                    .tradedAt(parseIso(firstNonBlank(fill.getFilled_at(), order.getReceivedAt())))
                    .build());
        }
    }

    private String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private String normalizeTradeSide(String action) {
        if (action == null) return null;
        String normalized = action.toUpperCase();
        return normalized.startsWith("BUY") ? "BUY" : normalized.startsWith("SELL") ? "SELL" : action;
    }

    private PositionEffect normalizePositionEffect(String action) {
        if (action == null) return null;
        String normalized = action.trim().toUpperCase();
        if (normalized.endsWith("TO OPEN")) return PositionEffect.OPEN;
        if (normalized.endsWith("TO CLOSE")) return PositionEffect.CLOSE;
        return null;
    }
}
