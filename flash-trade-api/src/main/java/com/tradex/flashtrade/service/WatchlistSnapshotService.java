package com.tradex.flashtrade.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tradex.flashtrade.entity.Watchlist;
import com.tradex.flashtrade.repository.WatchlistRepository;

@Service
public class WatchlistSnapshotService {

    private final WatchlistRepository watchlistRepository;

    public WatchlistSnapshotService(WatchlistRepository watchlistRepository) {
        this.watchlistRepository = watchlistRepository;
    }

    @Transactional
    public void replaceBrokerSnapshot(
            Long userId, String brokerName, List<String> symbols, LocalDateTime syncedAt) {
        if (symbols.isEmpty()) {
            watchlistRepository.deleteByUserIdAndBrokerName(userId, brokerName);
            return;
        }

        watchlistRepository.deleteByUserIdAndBrokerNameAndSymbolNotIn(userId, brokerName, symbols);
        for (int index = 0; index < symbols.size(); index++) {
            String symbol = symbols.get(index);
            Watchlist item = watchlistRepository.findByUserIdAndSymbol(userId, symbol)
                    .orElseGet(() -> newWatchlistItem(userId, symbol));
            item.setBrokerName(brokerName);
            item.setBrokerSyncedAt(syncedAt);
            item.setSortOrder(index);
            watchlistRepository.save(item);
        }
    }

    private Watchlist newWatchlistItem(Long userId, String symbol) {
        Watchlist item = new Watchlist();
        item.setUserId(userId);
        item.setSymbol(symbol);
        return item;
    }
}
