package com.tradex.flashtrade.repository;

import com.tradex.flashtrade.entity.PositionLifecycleSyncState;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PositionLifecycleSyncStateRepository
        extends JpaRepository<PositionLifecycleSyncState, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from PositionLifecycleSyncState s where s.brokerAccountId = :brokerAccountId")
    Optional<PositionLifecycleSyncState> findByBrokerAccountIdForUpdate(
            @Param("brokerAccountId") Long brokerAccountId);
}
