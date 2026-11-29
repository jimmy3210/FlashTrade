package com.tradex.flashtrade.repository;

import com.tradex.flashtrade.entity.BrokerSyncState;
import com.tradex.flashtrade.entity.BrokerSyncType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BrokerSyncStateRepository extends JpaRepository<BrokerSyncState, Long> {

    Optional<BrokerSyncState> findByBrokerAccountIdAndDataType(
            Long brokerAccountId, BrokerSyncType dataType);
}
