package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.analytics.PnlRangeResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

@Service
public class AnalyticsService {

    private final JdbcTemplate jdbc;
    private final ZoneId snapshotZone;

    public AnalyticsService(
            JdbcTemplate jdbc,
            @Value("${app.snapshot.timezone:America/New_York}") String snapshotTimezone) {
        this.jdbc = jdbc;
        this.snapshotZone = ZoneId.of(snapshotTimezone);
    }

    public PnlRangeResponse getPnlRange(Long userId, LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(snapshotZone);
        LocalDate earliestDate = YearMonth.from(today).minusMonths(2).atDay(1);
        if (from == null || to == null || from.isAfter(to)
                || from.isBefore(earliestDate) || to.isAfter(today)) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "查询范围仅支持最近三个月且不能晚于今天");
        }

        return queryPnlRange(userId, from, to);
    }

    public PnlRangeResponse getPnlMonth(Long userId, int monthsAgo) {
        if (monthsAgo < 0 || monthsAgo > 2) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "仅支持查询最近三个月");
        }

        LocalDate today = LocalDate.now(snapshotZone);
        YearMonth month = YearMonth.from(today).minusMonths(monthsAgo);
        LocalDate to = monthsAgo == 0 ? today : month.atEndOfMonth();
        return queryPnlRange(userId, month.atDay(1), to);
    }

    private PnlRangeResponse queryPnlRange(Long userId, LocalDate from, LocalDate to) {
        String sql = """
                SELECT a.snapshot_date,
                       SUM(a.total_pnl) AS total_pnl,
                       SUM(a.total_realized_pnl) AS total_realized_pnl,
                       SUM(a.total_market_value) AS total_market_value
                  FROM t_daily_pnl_account a
                  JOIN t_broker_account ba
                    ON ba.account_no = a.broker_account_id
                  JOIN t_broker b
                    ON b.id = ba.broker_id
                   AND LOWER(b.broker_code) = LOWER(a.broker_name)
                  JOIN t_user_broker_account_binding binding
                    ON binding.broker_account_id = ba.id
                 WHERE binding.user_id = ?
                   AND a.snapshot_date BETWEEN ? AND ?
                 GROUP BY a.snapshot_date
                 ORDER BY a.snapshot_date
                """;

        List<PnlRangeResponse.DailyPnlSnapshot> data = jdbc.query(
                sql,
                (resultSet, rowNumber) -> new PnlRangeResponse.DailyPnlSnapshot(
                        resultSet.getDate("snapshot_date").toLocalDate(),
                        resultSet.getBigDecimal("total_pnl"),
                        resultSet.getBigDecimal("total_realized_pnl"),
                        resultSet.getBigDecimal("total_market_value")),
                userId,
                from,
                to);

        return new PnlRangeResponse(from, to, data);
    }
}
