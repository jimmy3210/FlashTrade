package com.tradex.flashtrade.repository;

import com.tradex.flashtrade.entity.PositionSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PositionSnapshotRepository extends JpaRepository<PositionSnapshot, Long> {

    List<PositionSnapshot> findByUserIdAndBrokerAccountIdAndBrokerNameOrderBySymbolAsc(
            Long userId, Long brokerAccountId, String brokerName);

    Optional<PositionSnapshot> findByUserIdAndBrokerAccountIdAndSymbolAndBrokerName(
            Long userId, Long brokerAccountId, String symbol, String brokerName);

    List<PositionSnapshot> findByUserIdAndAccountIdAndBrokerNameOrderBySymbolAsc(
            Long userId, String accountId, String brokerName);

    long deleteByUserIdAndAccountIdAndBrokerNameAndSymbolNotIn(
            Long userId, String accountId, String brokerName, List<String> symbols);

    long deleteByUserIdAndAccountIdAndBrokerName(
            Long userId, String accountId, String brokerName);

    long deleteByUserIdAndBrokerAccountIdAndBrokerNameAndSymbolNotIn(
            Long userId, Long brokerAccountId, String brokerName, List<String> symbols);

    long deleteByUserIdAndBrokerAccountIdAndBrokerName(
            Long userId, Long brokerAccountId, String brokerName);
}
