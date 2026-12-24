package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.LogRetentionSchedule;
import com.tradex.flashtrade.repository.LogRetentionScheduleRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class CompanyDataRetentionCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(CompanyDataRetentionCleanupJob.class);
    private static final long GLOBAL_LOCK_WAIT_SECONDS = 0L;
    private static final String LOCK_NAME = "flashtrade.company.data.retention.cleanup";

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final LogRetentionScheduleRepository scheduleRepository;
    private final CompanyDataRetentionBatchService batchService;

    public CompanyDataRetentionCleanupJob(
            DataSource dataSource,
            JdbcTemplate jdbc,
            LogRetentionScheduleRepository scheduleRepository,
            CompanyDataRetentionBatchService batchService) {
        this.dataSource = dataSource;
        this.jdbc = jdbc;
        this.scheduleRepository = scheduleRepository;
        this.batchService = batchService;
    }

    @Scheduled(fixedDelayString = "${app.company-data-retention.poll-interval-ms:60000}")
    public void runScheduledCleanup() {
        LogRetentionSchedule schedule = findSchedule();
        if (!isWithinWindow(schedule, nowInZone(schedule.getTimeZone()))) {
            return;
        }

        try (Connection lockConnection = dataSource.getConnection()) {
            if (!acquireLock(lockConnection)) {
                return;
            }
            runWhileWindowOpen(lockConnection);
        } catch (SQLException exception) {
            log.error("Company data retention cleanup could not acquire or release its database lock");
            throw new IllegalStateException("Company data retention cleanup lock failed", exception);
        }
    }

    static boolean isWithinWindow(LogRetentionSchedule schedule, LocalTime now) {
        return !now.isBefore(schedule.getStartTime()) && now.isBefore(schedule.getStopTime());
    }

    private void runWhileWindowOpen(Connection lockConnection) throws SQLException {
        RuntimeException processingFailure = null;
        try {
            while (true) {
                LogRetentionSchedule schedule = findSchedule();
                if (!isWithinWindow(schedule, nowInZone(schedule.getTimeZone()))) {
                    return;
                }

                List<Long> companyIds = jdbc.query(
                        "SELECT id FROM t_company ORDER BY id",
                        (resultSet, rowNumber) -> resultSet.getLong(1));
                if (companyIds.isEmpty()) {
                    return;
                }

                int processed = 0;
                for (Long companyId : companyIds) {
                    schedule = findSchedule();
                    if (!isWithinWindow(schedule, nowInZone(schedule.getTimeZone()))) {
                        break;
                    }

                    CompanyDataRetentionBatchService.BatchResult result =
                            batchService.processBatch(companyId);
                    processed += result.processed();
                    if (result.processed() > 0) {
                        log.info(
                                "Company data retention batch completed companyId={} positionsDeleted={} "
                                        + "tradesDeleted={} ordersDeleted={} attemptsDeleted={} "
                                        + "accountPnlSnapshotsDeleted={} stockPnlSnapshotsDeleted={} "
                                        + "positionHistorySnapshotsDeleted={}",
                                companyId,
                                result.positions(),
                                result.trades(),
                                result.orders(),
                                result.attempts(),
                                result.accountPnlSnapshots(),
                                result.stockPnlSnapshots(),
                                result.positionHistorySnapshots());
                    }
                }
                if (processed == 0) {
                    return;
                }
            }
        } catch (RuntimeException exception) {
            processingFailure = exception;
            log.error("Company data retention cleanup stopped; remaining rows will be retried", exception);
            throw exception;
        } finally {
            try {
                releaseLock(lockConnection);
            } catch (SQLException releaseException) {
                if (processingFailure != null) {
                    processingFailure.addSuppressed(releaseException);
                } else {
                    throw releaseException;
                }
            }
        }
    }

    private LogRetentionSchedule findSchedule() {
        return scheduleRepository.findById(1L)
                .orElseThrow(() -> new IllegalStateException(
                        "Global log retention schedule is not configured"));
    }

    private LocalTime nowInZone(String timeZone) {
        return LocalTime.now(ZoneId.of(timeZone));
    }

    private boolean acquireLock(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
            statement.setString(1, LOCK_NAME);
            statement.setLong(2, GLOBAL_LOCK_WAIT_SECONDS);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new SQLException("Database did not return a named lock result");
                }
                return resultSet.getInt(1) == 1;
            }
        }
    }

    private void releaseLock(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            statement.setString(1, LOCK_NAME);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next() || resultSet.getInt(1) != 1) {
                    throw new SQLException("Could not release the company data retention named lock");
                }
            }
        }
    }
}
