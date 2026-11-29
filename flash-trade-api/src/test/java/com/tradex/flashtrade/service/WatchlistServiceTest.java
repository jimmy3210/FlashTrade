package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerWatchlistItem;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.Stock;
import com.tradex.flashtrade.entity.Watchlist;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.StockRepository;
import com.tradex.flashtrade.repository.WatchlistRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WatchlistServiceTest {

    private static final Long USER_ID = 7L;
    private static final String USERNAME = "trader";
    private static final String BROKER = "TASTYTRADE";
    private static final String ACCOUNT_ID = "mock-account";
    private static final LocalDateTime BACKUP_TIME = LocalDateTime.of(2026, 11, 27, 10, 0);

    @Mock private WatchlistRepository watchlistRepository;
    @Mock private StockRepository stockRepository;
    @Mock private StockService stockService;
    @Mock private UserLookupService userLookupService;
    @Mock private MarketDataService marketDataService;
    @Mock private BrokerService brokerService;
    @Mock private BrokerAccountService brokerAccountService;
    @Mock private WatchlistSnapshotService watchlistSnapshotService;

    private WatchlistService watchlistService;

    @BeforeEach
    void setUp() {
        watchlistService = new WatchlistService(
                watchlistRepository, stockRepository, stockService, userLookupService,
                marketDataService, brokerService, brokerAccountService, watchlistSnapshotService);
        when(userLookupService.getUserIdByUsername(USERNAME)).thenReturn(USER_ID);
        when(brokerAccountService.getCurrentAccountForUser(USER_ID)).thenReturn(account("ACTIVE"));
    }

    @Test
    void supportedBrokerWatchlistIsReadAndPersistedAsLocalBackup() {
        Stock stock = stock("AAPL");
        Watchlist mirroredItem = watchlist("AAPL", BROKER, BACKUP_TIME);
        when(brokerService.supportsWatchlist(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlist(BROKER, ACCOUNT_ID))
                .thenReturn(List.of(new BrokerWatchlistItem(BROKER, "Main", "AAPL")));
        when(stockService.validateAndRegister("AAPL")).thenReturn(stock);
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(mirroredItem));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock));
        when(marketDataService.get("AAPL")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("AAPL");
        assertThat(result.getFirst().source()).isEqualTo("BROKER");
        assertThat(result.getFirst().sourceUpdatedAt())
                .isEqualTo(BACKUP_TIME.toInstant(ZoneOffset.UTC).toEpochMilli());
        verify(watchlistSnapshotService).replaceBrokerSnapshot(
                eq(USER_ID), eq(BROKER), eq(List.of("AAPL")), any(LocalDateTime.class));
    }

    @Test
    void unsupportedBrokerUsesLocalWatchlistWithoutCallingBrokerApi() {
        Stock stock = stock("MSFT");
        when(brokerService.supportsWatchlist(BROKER, ACCOUNT_ID)).thenReturn(false);
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("MSFT", null, null)));
        when(stockRepository.findByStockCode("MSFT")).thenReturn(Optional.of(stock));
        when(marketDataService.get("MSFT")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("MSFT");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL");
        verify(brokerService, never()).getWatchlist(any(), any());
    }

    @Test
    void emptyBrokerSnapshotReplacesBrokerItemsButRetainsLocalItems() {
        Stock stock = stock("MSFT");
        when(brokerService.supportsWatchlist(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlist(BROKER, ACCOUNT_ID)).thenReturn(List.of());
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("MSFT", null, null)));
        when(stockRepository.findByStockCode("MSFT")).thenReturn(Optional.of(stock));
        when(marketDataService.get("MSFT")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("MSFT");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL");
        verify(watchlistSnapshotService).replaceBrokerSnapshot(
                eq(USER_ID), eq(BROKER), eq(List.of()), any(LocalDateTime.class));
        verifyNoInteractions(stockService);
    }

    @Test
    void temporarilyUnavailableBrokerFallsBackToTimestampedLocalBackup() {
        Stock stock = stock("MSFT");
        when(brokerService.supportsWatchlist(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlist(BROKER, ACCOUNT_ID))
                .thenThrow(new BusinessException(ErrorCode.BROKER_UNAVAILABLE));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("MSFT", BROKER, BACKUP_TIME)));
        when(stockRepository.findByStockCode("MSFT")).thenReturn(Optional.of(stock));
        when(marketDataService.get("MSFT")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("MSFT");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL_BACKUP");
        assertThat(result.getFirst().sourceUpdatedAt())
                .isEqualTo(BACKUP_TIME.toInstant(ZoneOffset.UTC).toEpochMilli());
        verify(watchlistSnapshotService, never()).replaceBrokerSnapshot(
                any(), any(), any(), any());
    }

    @Test
    void unboundUserUsesLocalWatchlistWithoutBrokerAccess() {
        when(brokerAccountService.getCurrentAccountForUser(USER_ID))
                .thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID)).thenReturn(List.of());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).isEmpty();
        verifyNoInteractions(brokerService);
    }

    @Test
    void inactiveAccountDoesNotCallBrokerApi() {
        when(brokerAccountService.getCurrentAccountForUser(USER_ID)).thenReturn(account("SUSPENDED"));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID)).thenReturn(List.of());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).isEmpty();
        verifyNoInteractions(brokerService);
    }

    @Test
    void accountBoundToDifferentUserIsRejectedBeforeBrokerAccess() {
        BrokerAccountDto otherUsersAccount = account("ACTIVE");
        otherUsersAccount.setCurrentBindingUserId(USER_ID + 1);
        when(brokerAccountService.getCurrentAccountForUser(USER_ID)).thenReturn(otherUsersAccount);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> watchlistService.getWatchlist(USERNAME))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCESS_DENIED);

        verifyNoInteractions(brokerService, watchlistRepository);
    }

    private BrokerAccountDto account(String status) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setCurrentBindingUserId(USER_ID);
        account.setBrokerCode(BROKER);
        account.setAccountNo(ACCOUNT_ID);
        account.setStatus(status);
        return account;
    }

    private Stock stock(String symbol) {
        Stock stock = new Stock();
        stock.setStockCode(symbol);
        stock.setStockName(symbol);
        stock.setExchange("US");
        stock.setActive(true);
        return stock;
    }

    private Watchlist watchlist(String symbol, String brokerName, LocalDateTime syncedAt) {
        Watchlist watchlist = new Watchlist();
        watchlist.setUserId(USER_ID);
        watchlist.setSymbol(symbol);
        watchlist.setBrokerName(brokerName);
        watchlist.setBrokerSyncedAt(syncedAt);
        return watchlist;
    }
}
