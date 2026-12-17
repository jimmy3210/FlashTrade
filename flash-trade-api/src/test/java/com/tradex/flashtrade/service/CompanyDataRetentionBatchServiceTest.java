package com.tradex.flashtrade.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CompanyDataRetentionBatchServiceTest {

    private JdbcTemplate jdbc;
    private CompanyDataRetentionBatchService service;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any()))
                .thenReturn(mock(TransactionStatus.class));
        service = new CompanyDataRetentionBatchService(
                jdbc, transactionManager, "America/New_York");
    }

    @Test
    void dailyPnlSnapshotsRemainAvailableForThreeCalendarMonthAnalyticsRange() {
        LocalDate today = LocalDate.of(2026, 12, 31);

        assertThat(CompanyDataRetentionBatchService.dailyPnlSnapshotCutoff(today, 90))
                .isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(CompanyDataRetentionBatchService.dailyPnlSnapshotCutoff(today, 120))
                .isEqualTo(LocalDate.of(2026, 9, 2));
    }

    @Test
    void cleanupSelectionIsCompanyScopedAndProtectsUnresolvedTradingRecords() {
        List<String> selectQueries = new ArrayList<>();
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    selectQueries.add(sql);
                    if (sql.contains("SELECT data_retention_days")) {
                        return List.of(90);
                    }
                    if (sql.startsWith("SELECT p.id")) {
                        return List.of(101L);
                    }
                    if (sql.startsWith("SELECT t.id")) {
                        return List.of(202L);
                    }
                    if (sql.startsWith("SELECT o.id")) {
                        return List.of(303L);
                    }
                    if (sql.startsWith("SELECT attempt.id")) {
                        return List.of(404L);
                    }
                    return List.of(505L);
                });
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        var result = service.processBatch(17L);

        assertThat(result.positions()).isEqualTo(1);
        assertThat(result.trades()).isEqualTo(1);
        assertThat(result.orders()).isEqualTo(1);
        assertThat(result.attempts()).isEqualTo(1);
        assertThat(result.accountPnlSnapshots()).isEqualTo(1);
        assertThat(result.stockPnlSnapshots()).isEqualTo(1);
        assertThat(result.positionHistorySnapshots()).isEqualTo(1);
        assertThat(selectQueries).hasSize(8);
        assertThat(selectQueries)
                .filteredOn(sql -> sql.startsWith("SELECT p.id"))
                .singleElement()
                .satisfies(sql -> assertThat(sql)
                        .contains("u.company_id = ?")
                        .contains("p.status = 'CLOSED'")
                        .contains("RECONCILIATION_REQUIRED")
                        .contains("s.quantity <> 0"));
        assertThat(selectQueries)
                .filteredOn(sql -> sql.startsWith("SELECT t.id"))
                .singleElement()
                .satisfies(sql -> assertThat(sql)
                        .contains("trade_user.company_id = ?")
                        .contains("last_processed_trade_id >= t.id")
                        .contains("'IN_PROGRESS', 'UNKNOWN'"));
        assertThat(selectQueries)
                .filteredOn(sql -> sql.startsWith("SELECT o.id"))
                .singleElement()
                .satisfies(sql -> assertThat(sql)
                        .contains("u.company_id = ?")
                        .contains("'FILLED', 'CANCELLED', 'REJECTED', 'EXPIRED'")
                        .contains("attempt.outcome IN ('IN_PROGRESS', 'UNKNOWN')")
                        .contains("modification.status = 'PENDING'"));
        assertThat(selectQueries)
                .filteredOn(sql -> sql.contains("FROM `t_daily_pnl_account`"))
                .singleElement()
                .satisfies(sql -> assertThat(sql)
                        .contains("account.company_id = ?")
                        .contains("account.account_no = s.broker_account_id")
                        .contains("LOWER(broker.broker_code) = LOWER(s.broker_name)")
                        .contains("s.snapshot_date < ?"));
        assertThat(selectQueries)
                .anyMatch(sql -> sql.contains("FROM `t_daily_pnl_stock`"))
                .anyMatch(sql -> sql.contains("FROM `t_position_history`"));

        var calls = inOrder(jdbc);
        calls.verify(jdbc).update(startsWith("UPDATE position_snapshot"), any(Object[].class));
        calls.verify(jdbc).update(startsWith("DELETE FROM positions"), any(Object[].class));
        calls.verify(jdbc).update(startsWith("DELETE FROM trades"), any(Object[].class));
        calls.verify(jdbc).update(
                startsWith("DELETE FROM order_submission_attempts WHERE order_id"),
                any(Object[].class));
        calls.verify(jdbc).update(startsWith("DELETE FROM orders"), any(Object[].class));
        calls.verify(jdbc).update(
                startsWith("DELETE FROM order_submission_attempts WHERE id"),
                any(Object[].class));
        calls.verify(jdbc).update(
                startsWith("DELETE FROM `t_daily_pnl_account`"),
                any(Object[].class));
        calls.verify(jdbc).update(
                startsWith("DELETE FROM `t_daily_pnl_stock`"),
                any(Object[].class));
        calls.verify(jdbc).update(
                startsWith("DELETE FROM `t_position_history`"),
                any(Object[].class));
    }
}
