package com.tradex.flashtrade.dto.analytics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record PnlRangeResponse(
        LocalDate from,
        LocalDate to,
        List<DailyPnlSnapshot> data) {

    public PnlRangeResponse {
        data = List.copyOf(data);
    }

    public record DailyPnlSnapshot(
            LocalDate snapshotDate,
            BigDecimal totalPnl,
            BigDecimal totalRealizedPnl,
            BigDecimal totalMarketValue) {}
}
