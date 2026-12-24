package com.tradex.flashtrade.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CompanyDataRetentionBatchService {

    private static final int BATCH_SIZE = 100;
    private static final String TERMINAL_ORDER_STATUSES =
            "'FILLED', 'CANCELLED', 'REJECTED', 'EXPIRED'";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;
    private final ZoneId snapshotZone;

    public CompanyDataRetentionBatchService(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            @Value("${app.snapshot.timezone:America/New_York}") String snapshotTimezone) {
        this.jdbc = jdbc;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setTimeout(20);
        this.snapshotZone = ZoneId.of(snapshotTimezone);
    }

    public BatchResult processBatch(Long companyId) {
        BatchResult result = transactionTemplate.execute(status -> {
            List<Integer> configuredDays = jdbc.query(
                    """
                    SELECT data_retention_days
                      FROM t_company
                     WHERE id = ?
                     FOR UPDATE
                    """,
                    (resultSet, rowNumber) -> resultSet.getInt(1),
                    companyId);
            if (configuredDays.isEmpty()) {
                return BatchResult.EMPTY;
            }

            int retentionDays = configuredDays.get(0);
            if (!CompanyDataRetentionService.isSupportedRetentionDays(retentionDays)) {
                throw new IllegalStateException("Company data retention period is invalid");
            }

            LocalDateTime cutoff = LocalDateTime.now(snapshotZone).minusDays(retentionDays);
            LocalDate today = LocalDate.now(snapshotZone);
            LocalDate snapshotCutoff = today.minusDays(retentionDays);
            LocalDate pnlSnapshotCutoff = dailyPnlSnapshotCutoff(today, retentionDays);
            int positions = deleteExpiredPositions(companyId, cutoff);
            int trades = deleteExpiredTrades(companyId, cutoff);
            int orders = deleteExpiredOrders(companyId, cutoff);
            int attempts = deleteExpiredUnlinkedAttempts(companyId, cutoff);
            int accountPnlSnapshots = deleteExpiredSnapshots(
                    SnapshotTable.ACCOUNT_PNL, companyId, pnlSnapshotCutoff);
            int stockPnlSnapshots = deleteExpiredSnapshots(
                    SnapshotTable.STOCK_PNL, companyId, pnlSnapshotCutoff);
            int positionHistorySnapshots = deleteExpiredSnapshots(
                    SnapshotTable.POSITION_HISTORY, companyId, snapshotCutoff);
            return new BatchResult(
                    positions,
                    trades,
                    orders,
                    attempts,
                    accountPnlSnapshots,
                    stockPnlSnapshots,
                    positionHistorySnapshots);
        });
        return Objects.requireNonNull(result, "Company data retention batch returned no result");
    }

    static LocalDate dailyPnlSnapshotCutoff(LocalDate today, int retentionDays) {
        LocalDate configuredCutoff = today.minusDays(retentionDays);
        LocalDate earliestAnalyticsDate = YearMonth.from(today).minusMonths(2).atDay(1);
        return configuredCutoff.isBefore(earliestAnalyticsDate)
                ? configuredCutoff
                : earliestAnalyticsDate;
    }

    private int deleteExpiredPositions(Long companyId, LocalDateTime cutoff) {
        List<Long> ids = jdbc.query(
                """
                SELECT p.id
                  FROM positions p
                  JOIN users u ON u.id = p.user_id
                 WHERE u.company_id = ?
                   AND p.status = 'CLOSED'
                   AND p.closed_at IS NOT NULL
                   AND p.closed_at < ?
                   AND p.history_quality <> 'RECONCILIATION_REQUIRED'
                   AND NOT EXISTS (
                       SELECT 1
                         FROM trades t
                        WHERE (t.id = p.opening_trade_id OR t.id = p.closing_trade_id)
                          AND t.traded_at >= ?
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM position_snapshot s
                        WHERE s.lifecycle_position_id = p.id
                          AND s.quantity <> 0
                   )
                 ORDER BY p.closed_at, p.id
                 LIMIT ?
                 FOR UPDATE SKIP LOCKED
                """,
                idMapper(),
                companyId,
                cutoff,
                cutoff,
                BATCH_SIZE);
        if (ids.isEmpty()) {
            return 0;
        }

        String placeholders = placeholders(ids.size());
        jdbc.update(
                "UPDATE position_snapshot SET lifecycle_position_id = NULL "
                        + "WHERE lifecycle_position_id IN (" + placeholders + ")",
                ids.toArray());
        int deleted = jdbc.update(
                "DELETE FROM positions WHERE id IN (" + placeholders + ")",
                ids.toArray());
        requireCompleteBatch(ids, deleted, "closed positions");
        return deleted;
    }

    private int deleteExpiredTrades(Long companyId, LocalDateTime cutoff) {
        List<Long> ids = jdbc.query(
                """
                SELECT t.id
                  FROM trades t
                  JOIN users trade_user ON trade_user.id = t.user_id
                 WHERE trade_user.company_id = ?
                   AND t.traded_at < ?
                   AND (
                       t.broker_account_id IS NULL
                       OR EXISTS (
                           SELECT 1
                             FROM position_lifecycle_sync_state state
                            WHERE state.broker_account_id = t.broker_account_id
                              AND state.last_processed_trade_id >= t.id
                       )
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM positions p
                        WHERE p.opening_trade_id = t.id
                           OR p.closing_trade_id = t.id
                   )
                   AND (
                       t.order_id IS NULL
                       OR EXISTS (
                           SELECT 1
                             FROM orders o
                             JOIN users order_user ON order_user.id = o.user_id
                            WHERE o.id = t.order_id
                              AND order_user.company_id = ?
                              AND o.status IN (
                """ + TERMINAL_ORDER_STATUSES + """
                              )
                              AND o.updated_at < ?
                              AND NOT EXISTS (
                                  SELECT 1
                                    FROM order_submission_attempts attempt
                                   WHERE attempt.order_id = o.id
                                     AND (attempt.outcome IN ('IN_PROGRESS', 'UNKNOWN')
                                          OR attempt.completed_at IS NULL)
                              )
                              AND NOT EXISTS (
                                  SELECT 1
                                    FROM order_modifications modification
                                   WHERE modification.order_id = o.id
                                     AND (modification.status = 'PENDING'
                                          OR modification.processed_at IS NULL)
                              )
                       )
                   )
                 ORDER BY t.traded_at, t.id
                 LIMIT ?
                 FOR UPDATE SKIP LOCKED
                """,
                idMapper(),
                companyId,
                cutoff,
                companyId,
                cutoff,
                BATCH_SIZE);
        if (ids.isEmpty()) {
            return 0;
        }

        String placeholders = placeholders(ids.size());
        int deleted = jdbc.update(
                "DELETE FROM trades WHERE id IN (" + placeholders + ")",
                ids.toArray());
        requireCompleteBatch(ids, deleted, "trades");
        return deleted;
    }

    private int deleteExpiredOrders(Long companyId, LocalDateTime cutoff) {
        List<Long> ids = jdbc.query(
                """
                SELECT o.id
                  FROM orders o
                  JOIN users u ON u.id = o.user_id
                 WHERE u.company_id = ?
                   AND o.status IN (
                """ + TERMINAL_ORDER_STATUSES + """
                   )
                   AND o.updated_at < ?
                   AND NOT EXISTS (
                       SELECT 1 FROM trades t WHERE t.order_id = o.id
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM order_submission_attempts attempt
                        WHERE attempt.order_id = o.id
                          AND (attempt.outcome IN ('IN_PROGRESS', 'UNKNOWN')
                               OR attempt.completed_at IS NULL)
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM order_modifications modification
                        WHERE modification.order_id = o.id
                          AND (modification.status = 'PENDING'
                               OR modification.processed_at IS NULL)
                   )
                 ORDER BY o.updated_at, o.id
                 LIMIT ?
                 FOR UPDATE SKIP LOCKED
                """,
                idMapper(),
                companyId,
                cutoff,
                BATCH_SIZE);
        if (ids.isEmpty()) {
            return 0;
        }

        String placeholders = placeholders(ids.size());
        jdbc.update(
                "DELETE FROM order_submission_attempts WHERE order_id IN ("
                        + placeholders + ")",
                ids.toArray());
        int deleted = jdbc.update(
                "DELETE FROM orders WHERE id IN (" + placeholders + ")",
                ids.toArray());
        requireCompleteBatch(ids, deleted, "terminal orders");
        return deleted;
    }

    private int deleteExpiredUnlinkedAttempts(Long companyId, LocalDateTime cutoff) {
        List<Long> ids = jdbc.query(
                """
                SELECT attempt.id
                  FROM order_submission_attempts attempt
                  JOIN users u ON u.id = attempt.user_id
                 WHERE u.company_id = ?
                   AND attempt.order_id IS NULL
                   AND attempt.outcome NOT IN ('IN_PROGRESS', 'UNKNOWN')
                   AND attempt.completed_at IS NOT NULL
                   AND attempt.completed_at < ?
                 ORDER BY attempt.started_at, attempt.id
                 LIMIT ?
                 FOR UPDATE SKIP LOCKED
                """,
                idMapper(),
                companyId,
                cutoff,
                BATCH_SIZE);
        if (ids.isEmpty()) {
            return 0;
        }

        int deleted = jdbc.update(
                "DELETE FROM order_submission_attempts WHERE id IN ("
                        + placeholders(ids.size()) + ")",
                ids.toArray());
        requireCompleteBatch(ids, deleted, "completed unlinked order attempts");
        return deleted;
    }

    private int deleteExpiredSnapshots(
            SnapshotTable table,
            Long companyId,
            LocalDate cutoff) {
        String selectSql = """
                SELECT s.id
                  FROM `%s` s
                  JOIN t_broker_account account
                    ON account.account_no = s.broker_account_id
                  JOIN t_broker broker
                    ON broker.id = account.broker_id
                   AND LOWER(broker.broker_code) = LOWER(s.broker_name)
                 WHERE account.company_id = ?
                   AND s.snapshot_date < ?
                 ORDER BY s.snapshot_date, s.id
                 LIMIT ?
                 FOR UPDATE SKIP LOCKED
                """.formatted(table.tableName());
        List<Long> ids = jdbc.query(
                selectSql,
                idMapper(),
                companyId,
                java.sql.Date.valueOf(cutoff),
                BATCH_SIZE);
        if (ids.isEmpty()) {
            return 0;
        }

        String placeholders = placeholders(ids.size());
        int deleted = jdbc.update(
                "DELETE FROM `" + table.tableName() + "` WHERE id IN ("
                        + placeholders + ")",
                ids.toArray());
        requireCompleteBatch(ids, deleted, table.tableName());
        return deleted;
    }

    private RowMapper<Long> idMapper() {
        return (resultSet, rowNumber) -> resultSet.getLong(1);
    }

    private String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    private void requireCompleteBatch(List<Long> selectedIds, int deleted, String dataType) {
        if (deleted != selectedIds.size()) {
            throw new IllegalStateException("Could not delete the complete expired batch of " + dataType);
        }
    }

    public record BatchResult(
            int positions,
            int trades,
            int orders,
            int attempts,
            int accountPnlSnapshots,
            int stockPnlSnapshots,
            int positionHistorySnapshots) {
        private static final BatchResult EMPTY = new BatchResult(0, 0, 0, 0, 0, 0, 0);

        public int processed() {
            return positions + trades + orders + attempts
                    + accountPnlSnapshots + stockPnlSnapshots + positionHistorySnapshots;
        }
    }

    private enum SnapshotTable {
        ACCOUNT_PNL("t_daily_pnl_account"),
        STOCK_PNL("t_daily_pnl_stock"),
        POSITION_HISTORY("t_position_history");

        private final String tableName;

        SnapshotTable(String tableName) {
            this.tableName = tableName;
        }

        private String tableName() {
            return tableName;
        }
    }
}
