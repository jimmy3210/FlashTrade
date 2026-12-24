package com.tradex.flashtrade.repository;

import com.tradex.flashtrade.entity.BrokerAccountMarketStatusSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BrokerAccountMarketStatusSnapshotRepository
        extends JpaRepository<BrokerAccountMarketStatusSnapshot, Long> {

    Optional<BrokerAccountMarketStatusSnapshot> findByBrokerAccountId(Long brokerAccountId);
}
