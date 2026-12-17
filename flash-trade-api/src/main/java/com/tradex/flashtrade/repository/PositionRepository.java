package com.tradex.flashtrade.repository;

import com.tradex.flashtrade.entity.Position;
import com.tradex.flashtrade.entity.PositionLifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PositionRepository extends JpaRepository<Position, Long> {

    Optional<Position> findByLifecycleKey(String lifecycleKey);

    List<Position> findByUserIdAndBrokerAccountIdAndBrokerNameOrderBySymbolAsc(
            Long userId, Long brokerAccountId, String brokerName);

    List<Position> findByUserIdAndBrokerAccountIdAndBrokerNameAndStatusInOrderByIdDesc(
            Long userId,
            Long brokerAccountId,
            String brokerName,
            List<PositionLifecycleStatus> statuses);

    List<Position> findByUserIdAndBrokerAccountIdAndSymbolAndBrokerNameAndStatusInOrderByIdDesc(
            Long userId,
            Long brokerAccountId,
            String symbol,
            String brokerName,
            List<PositionLifecycleStatus> statuses);
}
