package com.tradex.flashtrade.broker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record BrokerBalanceSnapshot(
        String accountId,
        String brokerName,
        LocalDate snapshotDate,
        String timeOfDay,
        String currency,
        BigDecimal cashBalance,
        BigDecimal netLiquidatingValue,
        BigDecimal cashAvailableToWithdraw,
        BigDecimal equityBuyingPower,
        BigDecimal derivativeBuyingPower,
        BigDecimal availableTradingFunds) {
}
