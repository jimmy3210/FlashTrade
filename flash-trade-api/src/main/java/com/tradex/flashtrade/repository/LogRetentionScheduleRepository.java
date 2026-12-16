package com.tradex.flashtrade.repository;

import com.tradex.flashtrade.entity.LogRetentionSchedule;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LogRetentionScheduleRepository
        extends JpaRepository<LogRetentionSchedule, Long> {}
