package com.tradex.flashtrade.repository;

import com.tradex.flashtrade.entity.BrokerAccountBalanceSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BrokerAccountBalanceSnapshotRepository
        extends JpaRepository<BrokerAccountBalanceSnapshot, Long> {

    Optional<BrokerAccountBalanceSnapshot> findByBrokerAccountId(Long brokerAccountId);
}
