package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.LogRetentionSchedule;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class LogRetentionCleanupJobTest {

    @Test
    void cleanupWindowIncludesStartButStopsAtConfiguredDeadline() {
        LogRetentionSchedule schedule = new LogRetentionSchedule();
        schedule.setStartTime(LocalTime.of(2, 0));
        schedule.setStopTime(LocalTime.of(3, 45));

        assertThat(LogRetentionCleanupJob.isWithinWindow(schedule, LocalTime.of(1, 59, 59)))
                .isFalse();
        assertThat(LogRetentionCleanupJob.isWithinWindow(schedule, LocalTime.of(2, 0)))
                .isTrue();
        assertThat(LogRetentionCleanupJob.isWithinWindow(schedule, LocalTime.of(3, 44, 59)))
                .isTrue();
        assertThat(LogRetentionCleanupJob.isWithinWindow(schedule, LocalTime.of(3, 45)))
                .isFalse();
    }
}
