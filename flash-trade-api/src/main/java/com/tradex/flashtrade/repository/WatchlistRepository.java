package com.tradex.flashtrade.repository;

import java.util.List;
import java.util.Optional;
import java.util.Collection;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tradex.flashtrade.entity.Watchlist;

public interface WatchlistRepository extends JpaRepository<Watchlist, Long> {

    List<Watchlist> findByUserIdOrderBySortOrderAsc(Long userId);

    Optional<Watchlist> findByUserIdAndSymbol(Long userId, String symbol);

    boolean existsByUserIdAndSymbol(Long userId, String symbol);

    void deleteByUserIdAndSymbol(Long userId, String symbol);

    void deleteByUserId(Long userId);

    void deleteByUserIdAndSymbolNotIn(Long userId, Collection<String> symbols);

    void deleteByUserIdAndBrokerName(Long userId, String brokerName);

    void deleteByUserIdAndBrokerNameAndSymbolNotIn(
            Long userId, String brokerName, Collection<String> symbols);
}
