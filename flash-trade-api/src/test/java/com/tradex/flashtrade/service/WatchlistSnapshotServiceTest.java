package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.Watchlist;
import com.tradex.flashtrade.repository.WatchlistRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WatchlistSnapshotServiceTest {

    @Mock
    private WatchlistRepository watchlistRepository;

    @InjectMocks
    private WatchlistSnapshotService snapshotService;

    @Test
    void replacesBrokerSnapshotAndRetainsManualEntryWithSameSymbolAsBrokerItem() {
        Long userId = 12L;
        String brokerName = "TASTYTRADE";
        LocalDateTime syncedAt = LocalDateTime.of(2026, 11, 27, 11, 30);
        Watchlist existingManualItem = new Watchlist();
        existingManualItem.setUserId(userId);
        existingManualItem.setSymbol("AAPL");
        when(watchlistRepository.findByUserIdAndSymbol(userId, "AAPL"))
                .thenReturn(Optional.of(existingManualItem));
        when(watchlistRepository.findByUserIdAndSymbol(userId, "QQQ"))
                .thenReturn(Optional.empty());

        snapshotService.replaceBrokerSnapshot(
                userId, brokerName, List.of("AAPL", "QQQ"), syncedAt);

        verify(watchlistRepository).deleteByUserIdAndBrokerNameAndSymbolNotIn(
                userId, brokerName, List.of("AAPL", "QQQ"));
        ArgumentCaptor<Watchlist> saved = ArgumentCaptor.forClass(Watchlist.class);
        verify(watchlistRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).allSatisfy(item -> {
            assertThat(item.getBrokerName()).isEqualTo(brokerName);
            assertThat(item.getBrokerSyncedAt()).isEqualTo(syncedAt);
        });
        assertThat(saved.getAllValues()).extracting(Watchlist::getSortOrder)
                .containsExactly(0, 1);
    }

    @Test
    void emptySnapshotDeletesOnlyItemsManagedByThatBroker() {
        snapshotService.replaceBrokerSnapshot(
                12L, "TASTYTRADE", List.of(), LocalDateTime.now());

        verify(watchlistRepository).deleteByUserIdAndBrokerName(12L, "TASTYTRADE");
        verify(watchlistRepository, never()).save(any(Watchlist.class));
        verify(watchlistRepository, never())
                .deleteByUserIdAndBrokerNameAndSymbolNotIn(eq(12L), eq("TASTYTRADE"), any());
    }
}
