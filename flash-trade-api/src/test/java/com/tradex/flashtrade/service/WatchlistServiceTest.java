package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerWatchlist;
import com.tradex.flashtrade.broker.dto.BrokerWatchlistItem;
import com.tradex.flashtrade.broker.dto.MarketData;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WatchlistServiceTest {

    private static final Long USER_ID = 7L;
    private static final Long MARKET_ACCOUNT_ID = 42L;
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
    private final List<Runnable> backgroundTasks = new ArrayList<>();

    @BeforeEach
    void setUp() {
        watchlistService = new WatchlistService(
                watchlistRepository, stockRepository, stockService, userLookupService,
                marketDataService, brokerAccountService, brokerService, watchlistSnapshotService,
                backgroundTasks::add);
        when(userLookupService.getUserIdByUsername(USERNAME)).thenReturn(USER_ID);
        when(brokerAccountService.getCurrentAccountForUser(USER_ID)).thenReturn(account("ACTIVE"));
    }

    @Test
    void cachedBrokerWatchlistIsReadWithoutCallingBrokerApi() {
        Stock stock = stock("AAPL");
        Watchlist mirroredItem = watchlist("AAPL", BROKER, BACKUP_TIME);
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(mirroredItem));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "AAPL")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("AAPL");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL_BACKUP");
        assertThat(result.getFirst().sourceUpdatedAt())
                .isEqualTo(BACKUP_TIME.toInstant(ZoneOffset.UTC).toEpochMilli());
        verify(brokerService).supportsWatchlistSync(BROKER, ACCOUNT_ID);
        verifyNoMoreInteractions(brokerService);
        verifyNoInteractions(watchlistSnapshotService, stockService);
    }

    @Test
    void localWatchlistLoadsWithoutCallingBrokerApi() {
        Stock stock = stock("MSFT");
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("MSFT", null, null)));
        when(stockRepository.findByStockCode("MSFT")).thenReturn(Optional.of(stock));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "MSFT")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("MSFT");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL");
        verify(brokerService).supportsWatchlistSync(BROKER, ACCOUNT_ID);
        verifyNoMoreInteractions(brokerService);
        verifyNoInteractions(watchlistSnapshotService);
    }

    @Test
    void watchlistCalculatesChangePercentFromBrokerPreviousClose() {
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("AAPL", BROKER, BACKUP_TIME)));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock("AAPL")));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "AAPL"))
                .thenReturn(Optional.of(MarketData.builder()
                        .symbol("AAPL")
                        .lastPrice(new BigDecimal("110.00"))
                        .previousClose(new BigDecimal("100.00"))
                        .build()));

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result.getFirst().lastPrice()).isEqualByComparingTo("110.00");
        assertThat(result.getFirst().changePercent()).isEqualTo(10.0);
    }

    @Test
    void watchlistLeavesChangePercentUnavailableWithoutValidPreviousClose() {
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("AAPL", BROKER, BACKUP_TIME)));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock("AAPL")));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "AAPL"))
                .thenReturn(Optional.of(MarketData.builder()
                        .symbol("AAPL")
                        .lastPrice(new BigDecimal("110.00"))
                        .previousClose(BigDecimal.ZERO)
                        .build()));

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result.getFirst().changePercent()).isNull();
    }

    @Test
    void watchlistUsesBrokerChangePercentWhenMarketDataHasNoPreviousClose() {
        when(brokerService.supportsWatchlistSync(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlist(BROKER, ACCOUNT_ID))
                .thenReturn(List.of(new BrokerWatchlistItem(BROKER, "FlashTrade", "AAPL", 2.5)));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("AAPL", BROKER, BACKUP_TIME)));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock("AAPL")));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "AAPL")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result.getFirst().changePercent()).isEqualTo(2.5);
        verify(brokerService).getWatchlist(BROKER, ACCOUNT_ID);
    }

    @Test
    void emptyLocalWatchlistReturnsImmediatelyWithoutBrokerRefresh() {
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID)).thenReturn(List.of());

        assertThat(watchlistService.getWatchlist(USERNAME)).isEmpty();
        verify(brokerService).supportsWatchlistSync(BROKER, ACCOUNT_ID);
        verifyNoMoreInteractions(brokerService);
        verifyNoInteractions(watchlistSnapshotService, stockService);
    }

    @Test
    void staleBrokerSnapshotRemainsAvailableWithoutRequiringBrokerAvailability() {
        Stock stock = stock("MSFT");
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("MSFT", BROKER, BACKUP_TIME)));
        when(stockRepository.findByStockCode("MSFT")).thenReturn(Optional.of(stock));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "MSFT")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("MSFT");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL_BACKUP");
        assertThat(result.getFirst().sourceUpdatedAt())
                .isEqualTo(BACKUP_TIME.toInstant(ZoneOffset.UTC).toEpochMilli());
        verify(brokerService).supportsWatchlistSync(BROKER, ACCOUNT_ID);
        verifyNoMoreInteractions(brokerService);
        verifyNoInteractions(watchlistSnapshotService);
    }

    @Test
    void unboundUserUsesLocalWatchlistWithoutBrokerAccess() {
        when(brokerAccountService.getCurrentAccountForUser(USER_ID))
                .thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID)).thenReturn(List.of());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).isEmpty();
        verifyNoInteractions(brokerService, watchlistSnapshotService);
    }

    @Test
    void inactiveAccountUsesLocalWatchlistWithoutBrokerApi() {
        when(brokerAccountService.getCurrentAccountForUser(USER_ID)).thenReturn(account("SUSPENDED"));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID)).thenReturn(List.of());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).isEmpty();
        verifyNoInteractions(brokerService, watchlistSnapshotService);
    }

    @Test
    void watchlistReturnsLocalSnapshotBeforeRefreshingFromBroker() {
        when(brokerService.supportsWatchlistSync(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlists(BROKER, ACCOUNT_ID))
                .thenReturn(List.of(new BrokerWatchlist("FlashTrade", List.of("AAPL"))));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("AAPL", BROKER, BACKUP_TIME)));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock("AAPL")));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "AAPL")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("AAPL");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL_BACKUP");
        verifyNoInteractions(watchlistSnapshotService);

        runBackgroundTask();

        verify(watchlistSnapshotService).replaceBrokerSnapshot(
                eq(USER_ID), eq(BROKER), eq(List.of("AAPL")), any(LocalDateTime.class));
    }

    @Test
    void firstSyncMergesExistingLocalSymbolsIntoDedicatedBrokerList() {
        when(brokerService.supportsWatchlistSync(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlists(BROKER, ACCOUNT_ID))
                .thenReturn(List.of(new BrokerWatchlist("FlashTrade", List.of("AAPL"))));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(
                        List.of(watchlist("AAPL", BROKER, BACKUP_TIME), watchlist("QQQ", null, null)),
                        List.of(watchlist("AAPL", BROKER, BACKUP_TIME), watchlist("QQQ", null, null)));
        when(brokerService.upsertWatchlist(BROKER, ACCOUNT_ID, "FlashTrade", List.of("AAPL", "QQQ")))
                .thenReturn(new BrokerWatchlist("FlashTrade", List.of("AAPL", "QQQ")));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock("AAPL")));
        when(stockRepository.findByStockCode("QQQ")).thenReturn(Optional.of(stock("QQQ")));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "AAPL")).thenReturn(Optional.empty());
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "QQQ")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("AAPL", "QQQ");
        verifyNoInteractions(watchlistSnapshotService);

        runBackgroundTask();

        verify(brokerService).upsertWatchlist(BROKER, ACCOUNT_ID, "FlashTrade", List.of("AAPL", "QQQ"));
    }

    @Test
    void firstBrokerReadCreatesDedicatedListFromExistingLocalSymbols() {
        when(brokerService.supportsWatchlistSync(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlists(BROKER, ACCOUNT_ID))
                .thenReturn(List.of(new BrokerWatchlist("Other", List.of("TSLA"))));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("AAPL", null, null)),
                        List.of(watchlist("AAPL", null, null)));
        when(brokerService.upsertWatchlist(BROKER, ACCOUNT_ID, "FlashTrade", List.of("AAPL")))
                .thenReturn(new BrokerWatchlist("FlashTrade", List.of("AAPL")));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock("AAPL")));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "AAPL")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("AAPL");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL");

        runBackgroundTask();

        verify(brokerService).upsertWatchlist(BROKER, ACCOUNT_ID, "FlashTrade", List.of("AAPL"));
        verify(watchlistSnapshotService).replaceBrokerSnapshot(
                eq(USER_ID), eq(BROKER), eq(List.of("AAPL")), any(LocalDateTime.class));
    }

    @Test
    void unavailableRemoteWatchlistDoesNotDelayLocalSnapshotResponse() {
        when(brokerService.supportsWatchlistSync(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlists(BROKER, ACCOUNT_ID))
                .thenThrow(new BusinessException(ErrorCode.BROKER_UNAVAILABLE));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID))
                .thenReturn(List.of(watchlist("AAPL", null, null)));
        when(stockRepository.findByStockCode("AAPL")).thenReturn(Optional.of(stock("AAPL")));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "AAPL")).thenReturn(Optional.empty());

        var result = watchlistService.getWatchlist(USERNAME);

        assertThat(result).extracting("symbol").containsExactly("AAPL");
        assertThat(result.getFirst().source()).isEqualTo("LOCAL");

        runBackgroundTask();

        verifyNoInteractions(watchlistSnapshotService);
    }

    @Test
    void unavailableRemoteWatchlistWithoutSnapshotReturnsEmptyImmediately() {
        when(brokerService.supportsWatchlistSync(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlists(BROKER, ACCOUNT_ID))
                .thenThrow(new BusinessException(ErrorCode.BROKER_UNAVAILABLE));
        when(watchlistRepository.findByUserIdOrderBySortOrderAsc(USER_ID)).thenReturn(List.of());

        assertThat(watchlistService.getWatchlist(USERNAME)).isEmpty();

        runBackgroundTask();

        verify(brokerService).getWatchlists(BROKER, ACCOUNT_ID);
    }

    @Test
    void addToWatchlistWritesTheUpdatedDedicatedBrokerList() {
        when(brokerService.supportsWatchlistSync(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlists(BROKER, ACCOUNT_ID))
                .thenReturn(List.of(new BrokerWatchlist("FlashTrade", List.of("AAPL"))));
        when(stockService.validateAndRegister("MSFT")).thenReturn(stock("MSFT"));
        when(brokerService.upsertWatchlist(
                BROKER, ACCOUNT_ID, "FlashTrade", List.of("AAPL", "MSFT")))
                .thenReturn(new BrokerWatchlist("FlashTrade", List.of("AAPL", "MSFT")));
        when(watchlistRepository.findByUserIdAndSymbol(USER_ID, "MSFT"))
                .thenReturn(Optional.of(watchlist("MSFT", BROKER, BACKUP_TIME)));
        when(stockRepository.findByStockCode("MSFT")).thenReturn(Optional.of(stock("MSFT")));
        when(marketDataService.get(USER_ID, MARKET_ACCOUNT_ID, "MSFT")).thenReturn(Optional.empty());

        var result = watchlistService.addToWatchlist(USERNAME, "MSFT");

        assertThat(result.symbol()).isEqualTo("MSFT");
        assertThat(result.source()).isEqualTo("BROKER");
        verify(watchlistSnapshotService).replaceBrokerSnapshot(
                eq(USER_ID), eq(BROKER), eq(List.of("AAPL", "MSFT")), any(LocalDateTime.class));
    }

    @Test
    void removeFromWatchlistWritesTheUpdatedDedicatedBrokerList() {
        when(brokerService.supportsWatchlistSync(BROKER, ACCOUNT_ID)).thenReturn(true);
        when(brokerService.getWatchlists(BROKER, ACCOUNT_ID))
                .thenReturn(List.of(new BrokerWatchlist("FlashTrade", List.of("AAPL", "MSFT"))));
        when(brokerService.upsertWatchlist(BROKER, ACCOUNT_ID, "FlashTrade", List.of("AAPL")))
                .thenReturn(new BrokerWatchlist("FlashTrade", List.of("AAPL")));

        watchlistService.removeFromWatchlist(USERNAME, "MSFT");

        verify(watchlistSnapshotService).replaceBrokerSnapshot(
                eq(USER_ID), eq(BROKER), eq(List.of("AAPL")), any(LocalDateTime.class));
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
        account.setId(MARKET_ACCOUNT_ID);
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

    private void runBackgroundTask() {
        assertThat(backgroundTasks).hasSize(1);
        backgroundTasks.remove(0).run();
    }
}
