package com.tradex.flashtrade.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.tradex.flashtrade.entity.OrderSubmissionAttempt;

@Repository
public interface OrderSubmissionAttemptRepository
        extends JpaRepository<OrderSubmissionAttempt, Long> {
}
