package com.tradex.flashtrade.broker.binancestocks;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksOrder;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksQuoteResponse;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTrade;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksTokenizedAsset;
import com.tradex.flashtrade.broker.binancestocks.dto.BinanceStocksWalletBalance;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.broker.dto.BrokerTrade;
import com.tradex.flashtrade.broker.dto.MarketData;

@Component
public class BinanceStocksMapper {

    public MarketData toMarketData(BinanceStocksQuoteResponse response) {
        if (response == null) {
            return null;
        }
        BigDecimal bid = decimal(response.getBidPrice());
        BigDecimal ask = decimal(response.getAskPrice());
        BigDecimal last = bid != null && ask != null
                ? bid.add(ask).divide(BigDecimal.valueOf(2))
                : bid != null ? bid : ask;
        return MarketData.builder()
                .symbol(response.getSymbol())
                .lastPrice(last)
                .bidPrice(bid)
                .askPrice(ask)
                .timestamp(response.getTimestamp() == null
                        ? System.currentTimeMillis()
                        : response.getTimestamp())
                .source("BINANCE_STOCKS")
                .environment("LIVE")
                .build();
    }

    public BrokerOrder toOrder(BinanceStocksOrder order) {
        if (order == null) {
            return null;
        }
        String quantity = order.getQty() != null
                ? order.getQty()
                : order.getNotional();
        return BrokerOrder.builder()
                .externalOrderId(order.getOrderId())
                .clientOrderId(order.getClientOrderId())
                .symbol(order.getSymbol())
                .side(order.getSide())
                .quantity(decimal(quantity))
                .filledQuantity(decimal(order.getFilledQty()))
                .price(decimal(order.getLimitPrice()))
                .averageFillPrice(decimal(order.getAvgFilledPrice()))
                .orderType(order.getOrderType())
                .timeInForce(null)
                .status(normalizeStatus(order.getStatus()))
                .createdAt(epochMillis(order.getCreatedAt()))
                .filledAt(order.getUpdatedAt() == null
                        ? null
                        : epochMillis(order.getUpdatedAt()))
                .build();
    }

    public List<BrokerOrder> toOrders(List<BinanceStocksOrder> orders) {
        if (orders == null || orders.isEmpty()) {
            return List.of();
        }
        return orders.stream()
                .map(this::toOrder)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public BrokerTrade toTrade(BinanceStocksTrade trade) {
        if (trade == null) {
            return null;
        }
        return BrokerTrade.builder()
                .externalTradeId(trade.getExecutionId())
                .externalOrderId(trade.getOrderId())
                .symbol(trade.getSymbol())
                .side(trade.getSide())
                .quantity(decimal(trade.getQty()))
                .price(decimal(trade.getPrice()))
                .tradedAt(epochMillis(trade.getExecutionAt()))
                .build();
    }

    public List<BrokerTrade> toTrades(
            List<BinanceStocksTrade> trades) {
        if (trades == null || trades.isEmpty()) {
            return List.of();
        }
        return trades.stream()
                .map(this::toTrade)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public BrokerAccountSummary toAccountSummary(
            String accountId,
            BinanceStocksWalletBalance[] walletBalances) {
        BigDecimal cashBalance = BigDecimal.ZERO;
        if (walletBalances != null) {
            for (BinanceStocksWalletBalance wallet : walletBalances) {
                if (wallet == null || wallet.getBalance() == null) {
                    continue;
                }
                BigDecimal balance = decimal(wallet.getBalance());
                if (balance != null) {
                    cashBalance = cashBalance.add(balance);
                }
            }
        }
        return new BrokerAccountSummary(
                accountId,
                "BINANCE_STOCKS",
                cashBalance,
                cashBalance,
                cashBalance);
    }

    public BrokerPortfolio toPortfolio(
            String accountId,
            BinanceStocksWalletBalance[] walletBalances,
            BinanceStocksTokenizedAsset[] tokenizedAssets,
            Map<String, MarketData> quotes) {
        Map<String, BinanceStocksTokenizedAsset> assetMap =
                tokenizedAssets == null
                        ? Map.of()
                        : java.util.Arrays.stream(tokenizedAssets)
                                .filter(Objects::nonNull)
                                .filter(asset -> asset.getAssetCode() != null)
                                .collect(Collectors.toMap(
                                        BinanceStocksTokenizedAsset::getAssetCode,
                                        Function.identity(),
                                        (left, right) -> left));
        java.util.ArrayList<BrokerPosition> positions =
                new java.util.ArrayList<>();
        if (walletBalances != null) {
            for (BinanceStocksWalletBalance wallet : walletBalances) {
                if (wallet == null || wallet.getAssetBalances() == null) {
                    continue;
                }
                for (var assetBalance : wallet.getAssetBalances()) {
                    if (assetBalance == null || assetBalance.getAsset() == null) {
                        continue;
                    }
                    BinanceStocksTokenizedAsset tokenized =
                            assetMap.get(assetBalance.getAsset());
                    if (tokenized == null
                            || tokenized.getUnderlyingEquitySymbol() == null
                            || tokenized.getMultiplier() == null
                            || !Boolean.TRUE.equals(tokenized.getMultiplierValid())) {
                        continue;
                    }
                    BigDecimal quantity = decimal(assetBalance.getFree());
                    BigDecimal locked = decimal(assetBalance.getLocked());
                    quantity = quantity == null ? BigDecimal.ZERO : quantity;
                    locked = locked == null ? BigDecimal.ZERO : locked;
                    quantity = quantity.add(locked);
                    BigDecimal multiplier = decimal(tokenized.getMultiplier());
                    if (multiplier == null || quantity.signum() == 0) {
                        continue;
                    }
                    quantity = quantity.multiply(multiplier);
                    MarketData quote = quotes.get(
                            tokenized.getUnderlyingEquitySymbol());
                    BigDecimal currentPrice = quote == null
                            ? null
                            : quote.getLastPrice();
                    BigDecimal marketValue = currentPrice == null
                            ? null
                            : quantity.multiply(currentPrice);
                    positions.add(BrokerPosition.builder()
                            .symbol(tokenized.getUnderlyingEquitySymbol())
                            .quantity(quantity)
                            .currentPrice(currentPrice)
                            .marketValue(marketValue)
                            .build());
                }
            }
        }
        BigDecimal totalMarketValue = positions.stream()
                .map(BrokerPosition::getMarketValue)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return BrokerPortfolio.builder()
                .accountId(accountId)
                .brokerName("BINANCE_STOCKS")
                .totalMarketValue(totalMarketValue)
                .positions(List.copyOf(positions))
                .build();
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return "UNKNOWN";
        }
        return switch (status.trim().toUpperCase(Locale.ROOT)) {
            case "NEW", "ACCEPTED" -> "PENDING";
            case "PARTIALLY_FILLED" -> "PARTIALLY_FILLED";
            case "FILLED" -> "FILLED";
            case "CANCELED", "CANCELLED" -> "CANCELLED";
            case "EXPIRED" -> "EXPIRED";
            case "REJECTED" -> "REJECTED";
            default -> "UNKNOWN";
        };
    }

    private BigDecimal decimal(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private LocalDateTime epochMillis(Long value) {
        if (value == null) {
            return null;
        }
        return LocalDateTime.ofInstant(
                Instant.ofEpochMilli(value),
                ZoneOffset.UTC);
    }
}
