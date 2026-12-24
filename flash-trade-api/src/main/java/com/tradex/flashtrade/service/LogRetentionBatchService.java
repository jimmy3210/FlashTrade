package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.LogRetentionPolicy;
import com.tradex.flashtrade.repository.LogRetentionPolicyRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class LogRetentionBatchService {

    private static final int BATCH_SIZE = 100;

    private final JdbcTemplate jdbcTemplate;
    private final LogRetentionPolicyRepository policyRepository;
    private final TransactionTemplate transactionTemplate;

    public LogRetentionBatchService(
            JdbcTemplate jdbcTemplate,
            LogRetentionPolicyRepository policyRepository,
            PlatformTransactionManager transactionManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.policyRepository = policyRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setTimeout(20);
    }

    public BatchResult processBatch(LogRetentionPolicy policy, int archiveRetentionDays) {
        BatchResult result = transactionTemplate.execute(status -> {
            LogRetentionPolicy currentPolicy = policyRepository.findByLogType(policy.getLogType());
            if (currentPolicy == null || !Boolean.TRUE.equals(currentPolicy.getEnabled())
                    || currentPolicy.getRetentionDays() == null) {
                return BatchResult.EMPTY;
            }
            if (currentPolicy.getRetentionDays() <= 0
                    || archiveRetentionDays < 30
                    || archiveRetentionDays % 30 != 0) {
                throw new IllegalStateException("Log retention periods are invalid");
            }

            LocalDateTime now = LocalDateTime.now();
            int archived = archiveExpiredRows(
                    LogTable.forType(currentPolicy.getLogType()),
                    now.minusDays(currentPolicy.getRetentionDays()),
                    now);
            int purged = deleteExpiredArchiveRows(
                    LogTable.forType(currentPolicy.getLogType()),
                    now.minusDays(archiveRetentionDays));
            return new BatchResult(archived, purged);
        });
        return Objects.requireNonNull(result, "Log retention batch returned no result");
    }

    private int archiveExpiredRows(LogTable table, LocalDateTime cutoff, LocalDateTime archivedAt) {
        String expiredIdsSql = "SELECT id FROM `" + table.activeTable()
                + "` WHERE `" + table.eventTimeColumn() + "` < ?"
                + table.additionalArchiveCondition()
                + " ORDER BY `" + table.eventTimeColumn() + "`, id LIMIT ?";
        List<Long> ids = jdbcTemplate.query(
                expiredIdsSql,
                (resultSet, rowNumber) -> resultSet.getLong("id"),
                cutoff,
                BATCH_SIZE);
        if (ids.isEmpty()) {
            return 0;
        }

        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        String sourceIdCondition = " WHERE source.id IN (" + placeholders + ")";
        String insertSql = "INSERT INTO `" + table.archiveTable() + "` "
                + "SELECT source.*, ? FROM `" + table.activeTable() + "` source"
                + sourceIdCondition;
        List<Object> insertArguments = new ArrayList<>(ids.size() + 1);
        insertArguments.add(archivedAt);
        insertArguments.addAll(ids);
        int archived = jdbcTemplate.update(insertSql, insertArguments.toArray());
        if (archived != ids.size()) {
            throw new IllegalStateException("Could not archive the complete log batch");
        }

        String deleteSql = "DELETE FROM `" + table.activeTable()
                + "` WHERE id IN (" + placeholders + ")";
        int deleted = jdbcTemplate.update(deleteSql, ids.toArray());
        if (deleted != archived) {
            throw new IllegalStateException("Could not remove the complete archived log batch");
        }
        return deleted;
    }

    private int deleteExpiredArchiveRows(LogTable table, LocalDateTime cutoff) {
        return jdbcTemplate.update(
                "DELETE FROM `" + table.archiveTable()
                        + "` WHERE archived_at < ? ORDER BY archived_at, id LIMIT ?",
                cutoff,
                BATCH_SIZE);
    }

    public record BatchResult(int archived, int purged) {
        private static final BatchResult EMPTY = new BatchResult(0, 0);

        public int processed() {
            return archived + purged;
        }
    }

    private enum LogTable {
        OPERATION("OPERATION", "operation_log", "operation_log_archive", "created_at", ""),
        LOGIN("LOGIN", "login_log", "login_log_archive", "login_time", ""),
        API_CALL("API_CALL", "api_call_log", "api_call_log_archive", "created_at", ""),
        SYSTEM_EVENT(
                "SYSTEM_EVENT",
                "system_event_log",
                "system_event_log_archive",
                "created_at",
                " AND resolved = 1");

        private final String logType;
        private final String activeTable;
        private final String archiveTable;
        private final String eventTimeColumn;
        private final String additionalArchiveCondition;

        LogTable(
                String logType,
                String activeTable,
                String archiveTable,
                String eventTimeColumn,
                String additionalArchiveCondition) {
            this.logType = logType;
            this.activeTable = activeTable;
            this.archiveTable = archiveTable;
            this.eventTimeColumn = eventTimeColumn;
            this.additionalArchiveCondition = additionalArchiveCondition;
        }

        private String activeTable() { return activeTable; }
        private String archiveTable() { return archiveTable; }
        private String eventTimeColumn() { return eventTimeColumn; }
        private String additionalArchiveCondition() { return additionalArchiveCondition; }

        private static LogTable forType(String logType) {
            for (LogTable table : values()) {
                if (table.logType.equals(logType)) {
                    return table;
                }
            }
            throw new IllegalArgumentException("Unsupported log retention type");
        }
    }
}
