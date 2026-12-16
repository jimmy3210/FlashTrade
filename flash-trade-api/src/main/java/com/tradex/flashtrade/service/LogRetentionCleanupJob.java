package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.LogRetentionPolicy;
import com.tradex.flashtrade.entity.LogRetentionSchedule;
import com.tradex.flashtrade.repository.LogRetentionPolicyRepository;
import com.tradex.flashtrade.repository.LogRetentionScheduleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

@Service
public class LogRetentionCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(LogRetentionCleanupJob.class);
    private static final long GLOBAL_LOCK_WAIT_SECONDS = 0L;
    private static final String LOCK_NAME = "flashtrade.log.retention.cleanup";

    private final DataSource dataSource;
    private final LogRetentionPolicyRepository policyRepository;
    private final LogRetentionScheduleRepository scheduleRepository;
    private final LogRetentionBatchService batchService;

    public LogRetentionCleanupJob(
            DataSource dataSource,
            LogRetentionPolicyRepository policyRepository,
            LogRetentionScheduleRepository scheduleRepository,
            LogRetentionBatchService batchService) {
        this.dataSource = dataSource;
        this.policyRepository = policyRepository;
        this.scheduleRepository = scheduleRepository;
        this.batchService = batchService;
    }

    @Scheduled(fixedDelayString = "${app.log-retention.poll-interval-ms:60000}")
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
            log.error("Log retention cleanup could not acquire or release its database lock");
            throw new IllegalStateException("Log retention cleanup lock failed", exception);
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

                List<LogRetentionPolicy> policies = policyRepository.findAll().stream()
                        .filter(policy -> Boolean.TRUE.equals(policy.getEnabled()))
                        .filter(policy -> policy.getRetentionDays() != null)
                        .toList();
                if (policies.isEmpty()) {
                    return;
                }

                int processed = 0;
                int archived = 0;
                int purged = 0;
                for (LogRetentionPolicy policy : policies) {
                    schedule = findSchedule();
                    if (!isWithinWindow(schedule, nowInZone(schedule.getTimeZone()))) {
                        break;
                    }
                    LogRetentionBatchService.BatchResult result = batchService.processBatch(
                            policy, schedule.getArchiveRetentionDays());
                    archived += result.archived();
                    purged += result.purged();
                    processed += result.processed();
                }
                if (processed == 0) {
                    return;
                }
                log.info("Log retention batch cycle completed archived={} purged={}",
                        archived, purged);
            }
        } catch (RuntimeException exception) {
            processingFailure = exception;
            log.error("Log retention cleanup stopped; remaining rows will be retried", exception);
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
                    throw new SQLException("Could not release the log retention named lock");
                }
            }
        }
    }
}
