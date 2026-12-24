package com.tradex.flashtrade.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tradex.flashtrade.broker.dto.BrokerWatchlist;
import com.tradex.flashtrade.broker.dto.BrokerWatchlistItem;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.watchlist.WatchlistItemResponse;
import com.tradex.flashtrade.entity.Stock;
import com.tradex.flashtrade.entity.Watchlist;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.StockRepository;
import com.tradex.flashtrade.repository.WatchlistRepository;

@Service
public class WatchlistService {

    private static final Logger log = LoggerFactory.getLogger(WatchlistService.class);
    private static final String BROKER_WATCHLIST_NAME = "FlashTrade";

    private final WatchlistRepository watchlistRepository;
    private final StockRepository stockRepository;
    private final StockService stockService;
    private final UserLookupService userLookupService;
    private final MarketDataService marketDataService;
    private final BrokerAccountService brokerAccountService;
    private final BrokerService brokerService;
    private final WatchlistSnapshotService watchlistSnapshotService;
    private final Executor brokerTaskExecutor;
    private final Set<String> activeWatchlistSyncs = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Object> watchlistLocks = new ConcurrentHashMap<>();

    public WatchlistService(WatchlistRepository watchlistRepository,
                            StockRepository stockRepository,
                            StockService stockService,
                            UserLookupService userLookupService,
                            MarketDataService marketDataService,
                            BrokerAccountService brokerAccountService,
                            BrokerService brokerService,
                            WatchlistSnapshotService watchlistSnapshotService,
                            @Qualifier("brokerTaskExecutor") Executor brokerTaskExecutor) {
        this.watchlistRepository = watchlistRepository;
        this.stockRepository = stockRepository;
        this.stockService = stockService;
        this.userLookupService = userLookupService;
        this.marketDataService = marketDataService;
        this.brokerAccountService = brokerAccountService;
        this.brokerService = brokerService;
        this.watchlistSnapshotService = watchlistSnapshotService;
        this.brokerTaskExecutor = brokerTaskExecutor;
    }

    public List<WatchlistItemResponse> getWatchlist(String username) {
        long startedAt = System.nanoTime();
        Long userId = userLookupService.getUserIdByUsername(username);
        BrokerAccountDto currentAccount = currentAccountForUser(userId);
        ensureAccountBelongsToUser(userId, currentAccount);
        boolean brokerSyncSupported = supportsBrokerWatchlistSync(currentAccount);
        if (currentAccount == null) {
            log.info("Watchlist read uses local data reason=no_current_broker_account");
        } else if (!brokerSyncSupported) {
            log.info("Watchlist read uses local data broker={} reason=sync_unsupported_or_inactive",
                    currentAccount.getBrokerCode());
        }
        if (brokerSyncSupported) {
            scheduleBrokerWatchlistSync(userId, currentAccount);
        }
        List<WatchlistItemResponse> localResponses = localResponses(userId, currentAccount, null);
        Map<String, Double> brokerChanges = localResponses.stream()
                .anyMatch(response -> response.changePercent() == null)
                ? brokerChangePercents(currentAccount)
                : Map.of();
        List<WatchlistItemResponse> responses = localResponses.stream()
                .map(response -> withChangePercent(
                        response,
                        brokerChanges.get(response.symbol().toUpperCase(Locale.ROOT))))
                .toList();
        log.info("Watchlist snapshot served broker={} item_count={} background_sync_supported={} duration_ms={}",
                currentAccount == null ? "none" : currentAccount.getBrokerCode(),
                responses.size(),
                brokerSyncSupported,
                elapsedMillis(startedAt));
        return responses;
    }

    private Map<String, Double> brokerChangePercents(BrokerAccountDto account) {
        if (account == null) {
            return Map.of();
        }
        try {
            return brokerService.getWatchlist(account.getBrokerCode(), account.getAccountNo()).stream()
                    .filter(item -> item.getSymbol() != null && item.getChangePercent() != null)
                    .collect(Collectors.toMap(
                            item -> item.getSymbol().toUpperCase(Locale.ROOT),
                            BrokerWatchlistItem::getChangePercent,
                            (left, right) -> right));
        } catch (RuntimeException exception) {
            log.warn("Could not read broker watchlist change percentages broker={} errorType={}",
                    account.getBrokerCode(), exception.getClass().getSimpleName());
            return Map.of();
        }
    }

    private WatchlistItemResponse withChangePercent(
            WatchlistItemResponse response, Double brokerChangePercent) {
        Double changePercent = response.changePercent() != null
                ? response.changePercent()
                : brokerChangePercent != null
                ? brokerChangePercent
                : 0.0;
        return new WatchlistItemResponse(
                response.symbol(),
                response.companyName(),
                response.exchange(),
                response.active(),
                response.lastPrice(),
                response.bidPrice(),
                response.askPrice(),
                changePercent,
                response.timestamp(),
                response.source(),
                response.sourceUpdatedAt());
    }

    private void scheduleBrokerWatchlistSync(Long userId, BrokerAccountDto expectedAccount) {
        String syncKey = userId + ":" + expectedAccount.getId();
        if (!activeWatchlistSyncs.add(syncKey)) {
            return;
        }

        try {
            brokerTaskExecutor.execute(() -> synchronizeBrokerWatchlist(
                    userId, expectedAccount, syncKey));
        } catch (RejectedExecutionException exception) {
            activeWatchlistSyncs.remove(syncKey);
            log.warn("Broker watchlist background sync was not scheduled broker={} errorType={}",
                    expectedAccount.getBrokerCode(), exception.getClass().getSimpleName());
        }
    }

    private void synchronizeBrokerWatchlist(
            Long userId, BrokerAccountDto expectedAccount, String syncKey) {
        long startedAt = System.nanoTime();
        try {
            synchronized (watchlistLock(userId, expectedAccount)) {
                BrokerAccountDto currentAccount = currentAccountForUser(userId);
                ensureAccountBelongsToUser(userId, currentAccount);
                if (!sameAccount(expectedAccount, currentAccount)
                        || !supportsBrokerWatchlistSync(currentAccount)) {
                    log.info("Broker watchlist background sync skipped reason=account_changed");
                    return;
                }

                Optional<BrokerWatchlist> remote = findBrokerWatchlist(currentAccount);
                if (remote.isPresent()) {
                    BrokerWatchlistState state =
                            brokerWatchlistState(userId, currentAccount, remote.get());
                    if (state.needsSync()) {
                        BrokerWatchlist updated = brokerService.upsertWatchlist(
                                currentAccount.getBrokerCode(),
                                currentAccount.getAccountNo(),
                                BROKER_WATCHLIST_NAME,
                                state.symbols());
                        saveBrokerSnapshot(userId, currentAccount, updated);
                    } else {
                        saveBrokerSnapshot(userId, currentAccount, remote.get());
                    }
                } else {
                    List<Watchlist> localItems =
                            watchlistRepository.findByUserIdOrderBySortOrderAsc(userId);
                    if (!localItems.isEmpty()) {
                        BrokerWatchlist created = brokerService.upsertWatchlist(
                                currentAccount.getBrokerCode(),
                                currentAccount.getAccountNo(),
                                BROKER_WATCHLIST_NAME,
                                symbols(localItems));
                        saveBrokerSnapshot(userId, currentAccount, created);
                    }
                }
                log.info("Broker watchlist background sync completed broker={} environment={} "
                                + "dedicated_list_found={} symbol_count={} duration_ms={}",
                        currentAccount.getBrokerCode(),
                        currentAccount.getApiEnvironment(),
                        remote.isPresent(),
                        remote.map(watchlist -> watchlist.symbols().size()).orElse(0),
                        elapsedMillis(startedAt));
            }
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.BROKER_UNAVAILABLE) {
                log.warn("Broker watchlist background sync failed broker={} errorCode={} duration_ms={}",
                        expectedAccount.getBrokerCode(), exception.getErrorCode().getCode(),
                        elapsedMillis(startedAt));
            } else {
                log.error("Broker watchlist background sync stopped broker={} errorCode={} duration_ms={}",
                        expectedAccount.getBrokerCode(), exception.getErrorCode().getCode(),
                        elapsedMillis(startedAt));
            }
        } catch (BrokerApiException exception) {
            log.warn("Broker watchlist background sync failed broker={} status={} duration_ms={}",
                    expectedAccount.getBrokerCode(), exception.getStatusCode(), elapsedMillis(startedAt));
        } catch (RuntimeException exception) {
            log.error("Broker watchlist background sync failed broker={} errorType={} duration_ms={}",
                    expectedAccount.getBrokerCode(), exception.getClass().getSimpleName(),
                    elapsedMillis(startedAt));
        } finally {
            activeWatchlistSyncs.remove(syncKey);
        }
    }

    private boolean sameAccount(BrokerAccountDto expected, BrokerAccountDto current) {
        return current != null
                && Objects.equals(expected.getId(), current.getId())
                && equalsIgnoreCase(expected.getBrokerCode(), current.getBrokerCode())
                && Objects.equals(expected.getAccountNo(), current.getAccountNo())
                && equalsIgnoreCase(expected.getApiEnvironment(), current.getApiEnvironment());
    }

    private boolean equalsIgnoreCase(String left, String right) {
        return left == null ? right == null : left.equalsIgnoreCase(right);
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    private Object watchlistLock(Long userId, BrokerAccountDto account) {
        return watchlistLocks.computeIfAbsent(userId + ":" + account.getId(), ignored -> new Object());
    }

    @Transactional
    public WatchlistItemResponse addToWatchlist(String username, String symbol) {
        Long userId = userLookupService.getUserIdByUsername(username);
        BrokerAccountDto currentAccount = currentAccountForUser(userId);
        ensureAccountBelongsToUser(userId, currentAccount);
        Long marketAccountId = marketAccountId(userId, currentAccount);
        Stock stock = stockService.validateAndRegister(symbol);
        String normalizedSymbol = stock.getStockCode();

        if (supportsBrokerWatchlistSync(currentAccount)) {
            synchronized (watchlistLock(userId, currentAccount)) {
                BrokerWatchlistState state = brokerWatchlistState(userId, currentAccount);
                List<String> desiredSymbols = new ArrayList<>(state.symbols());
                boolean changed = !desiredSymbols.contains(normalizedSymbol);
                if (changed) {
                    desiredSymbols.add(normalizedSymbol);
                }
                if (changed || state.needsSync() || !state.existsOnBroker()) {
                    BrokerWatchlist updated = brokerService.upsertWatchlist(
                            currentAccount.getBrokerCode(),
                            currentAccount.getAccountNo(),
                            BROKER_WATCHLIST_NAME,
                            desiredSymbols);
                    saveBrokerSnapshot(userId, currentAccount, updated);
                } else {
                    saveBrokerSnapshot(userId, currentAccount,
                            new BrokerWatchlist(BROKER_WATCHLIST_NAME, desiredSymbols));
                }
                return watchlistRepository.findByUserIdAndSymbol(userId, normalizedSymbol)
                        .map(item -> toResponse(
                                item, userId, marketAccountId, currentAccount.getBrokerCode()))
                        .orElseThrow(() -> new BusinessException(
                                ErrorCode.BROKER_UNAVAILABLE, "Broker watchlist update was not confirmed"));
            }
        }

        Optional<Watchlist> existing = watchlistRepository.findByUserIdAndSymbol(userId, normalizedSymbol);
        if (existing.isPresent()) {
            return toResponse(existing.get(), userId, marketAccountId, null);
        }

        Watchlist watchlist = new Watchlist();
        watchlist.setUserId(userId);
        watchlist.setSymbol(normalizedSymbol);
        watchlist.setSortOrder(0);
        Watchlist saved = watchlistRepository.save(watchlist);
        return toResponse(saved, userId, marketAccountId, null);
    }

    @Transactional
    public void removeFromWatchlist(String username, String symbol) {
        Long userId = userLookupService.getUserIdByUsername(username);
        BrokerAccountDto currentAccount = currentAccountForUser(userId);
        ensureAccountBelongsToUser(userId, currentAccount);
        String normalizedSymbol = symbol.trim().toUpperCase(Locale.ROOT);

        if (supportsBrokerWatchlistSync(currentAccount)) {
            synchronized (watchlistLock(userId, currentAccount)) {
                BrokerWatchlistState state = brokerWatchlistState(userId, currentAccount);
                List<String> desiredSymbols = new ArrayList<>(state.symbols());
                boolean changed = desiredSymbols.removeIf(normalizedSymbol::equals);
                if (state.existsOnBroker() && (changed || state.needsSync())) {
                    BrokerWatchlist updated = brokerService.upsertWatchlist(
                            currentAccount.getBrokerCode(),
                            currentAccount.getAccountNo(),
                            BROKER_WATCHLIST_NAME,
                            desiredSymbols);
                    saveBrokerSnapshot(userId, currentAccount, updated);
                } else if (state.existsOnBroker()) {
                    saveBrokerSnapshot(userId, currentAccount,
                            new BrokerWatchlist(BROKER_WATCHLIST_NAME, desiredSymbols));
                } else if (changed && !desiredSymbols.isEmpty()) {
                    BrokerWatchlist created = brokerService.upsertWatchlist(
                            currentAccount.getBrokerCode(),
                            currentAccount.getAccountNo(),
                            BROKER_WATCHLIST_NAME,
                            desiredSymbols);
                    saveBrokerSnapshot(userId, currentAccount, created);
                } else if (changed) {
                    watchlistRepository.deleteByUserIdAndSymbol(userId, normalizedSymbol);
                }
            }
            return;
        }

        watchlistRepository.deleteByUserIdAndSymbol(userId, normalizedSymbol);
    }

    private List<WatchlistItemResponse> localResponses(
            Long userId, BrokerAccountDto account, String refreshedBroker) {
        return localResponses(userId, account, refreshedBroker, false);
    }

    private List<WatchlistItemResponse> localResponses(
            Long userId, BrokerAccountDto account, String refreshedBroker, boolean brokerReadFailed) {
        return watchlistRepository.findByUserIdOrderBySortOrderAsc(userId).stream()
                .map(item -> toResponse(
                        item,
                        userId,
                        marketAccountId(userId, account),
                        refreshedBroker,
                        brokerReadFailed))
                .collect(Collectors.toList());
    }

    private BrokerWatchlistState brokerWatchlistState(Long userId, BrokerAccountDto account) {
        return findBrokerWatchlist(account)
                .map(remote -> brokerWatchlistState(userId, account, remote))
                .orElseGet(() -> new BrokerWatchlistState(
                        false, false,
                        normalizeSymbols(symbols(
                                watchlistRepository.findByUserIdOrderBySortOrderAsc(userId)))));
    }

    private BrokerWatchlistState brokerWatchlistState(
            Long userId, BrokerAccountDto account, BrokerWatchlist remote) {
        List<Watchlist> localItems = watchlistRepository.findByUserIdOrderBySortOrderAsc(userId);
        LinkedHashSet<String> mergedSymbols = new LinkedHashSet<>(
                normalizeSymbols(remote.symbols()));
        for (Watchlist item : localItems) {
            if (item.getBrokerName() == null
                    || !item.getBrokerName().equalsIgnoreCase(account.getBrokerCode())
                    || item.getBrokerSyncedAt() == null) {
                mergedSymbols.add(item.getSymbol().trim().toUpperCase(Locale.ROOT));
            }
        }
        List<String> symbols = List.copyOf(mergedSymbols);
        return new BrokerWatchlistState(
                true, !symbols.equals(normalizeSymbols(remote.symbols())), symbols);
    }

    private Optional<BrokerWatchlist> findBrokerWatchlist(BrokerAccountDto account) {
        return brokerService.getWatchlists(account.getBrokerCode(), account.getAccountNo()).stream()
                .filter(watchlist -> BROKER_WATCHLIST_NAME.equalsIgnoreCase(watchlist.name()))
                .findFirst();
    }

    private void saveBrokerSnapshot(Long userId, BrokerAccountDto account, BrokerWatchlist watchlist) {
        watchlistSnapshotService.replaceBrokerSnapshot(
                userId,
                account.getBrokerCode(),
                normalizeSymbols(watchlist.symbols()),
                LocalDateTime.now(ZoneOffset.UTC));
    }

    private List<String> symbols(List<Watchlist> watchlistItems) {
        return watchlistItems.stream().map(Watchlist::getSymbol).toList();
    }

    private List<String> normalizeSymbols(List<String> symbols) {
        return symbols.stream()
                .filter(symbol -> symbol != null && !symbol.isBlank())
                .map(symbol -> symbol.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    private boolean supportsBrokerWatchlistSync(BrokerAccountDto account) {
        return account != null
                && "ACTIVE".equalsIgnoreCase(account.getStatus())
                && brokerService.supportsWatchlistSync(account.getBrokerCode(), account.getAccountNo());
    }

    private void ensureAccountBelongsToUser(Long userId, BrokerAccountDto account) {
        if (account != null && !userId.equals(account.getCurrentBindingUserId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    private WatchlistItemResponse toResponse(
            Watchlist watchlist, Long userId, Long marketAccountId, String refreshedBroker) {
        return toResponse(watchlist, userId, marketAccountId, refreshedBroker, false);
    }

    private WatchlistItemResponse toResponse(
            Watchlist watchlist,
            Long userId,
            Long marketAccountId,
            String refreshedBroker,
            boolean brokerReadFailed) {
        String source = brokerReadFailed
                ? "LOCAL_BACKUP"
                : watchlist.getBrokerName() == null
                ? "LOCAL"
                : refreshedBroker != null && watchlist.getBrokerName().equalsIgnoreCase(refreshedBroker)
                        ? "BROKER" : "LOCAL_BACKUP";
        Long sourceUpdatedAt = watchlist.getBrokerSyncedAt() == null
                ? null
                : watchlist.getBrokerSyncedAt().toInstant(ZoneOffset.UTC).toEpochMilli();
        return stockRepository.findByStockCode(watchlist.getSymbol())
                .map(stock -> toResponse(
                        stock, userId, marketAccountId, source, sourceUpdatedAt))
                .orElseGet(() -> new WatchlistItemResponse(
                watchlist.getSymbol(),
                watchlist.getSymbol(),
                "US",
                true,
                null, null, null, null, 0L, source, sourceUpdatedAt));
    }

    private BrokerAccountDto currentAccountForUser(Long userId) {
        try {
            return brokerAccountService.getCurrentAccountForUser(userId);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.RESOURCE_NOT_FOUND) {
                return null;
            }
            throw exception;
        }
    }

    private Long marketAccountId(Long userId, BrokerAccountDto account) {
        return account != null
                && userId.equals(account.getCurrentBindingUserId())
                && "ACTIVE".equalsIgnoreCase(account.getStatus())
                ? account.getId()
                : null;
    }

    private record BrokerWatchlistState(boolean existsOnBroker, boolean needsSync, List<String> symbols) {}

    private WatchlistItemResponse toResponse(
            Stock stock, Long userId, Long marketAccountId, String source, Long sourceUpdatedAt) {
        Optional<MarketData> opt = marketAccountId == null
                ? Optional.empty()
                : marketDataService.get(userId, marketAccountId, stock.getStockCode());
        if (opt.isPresent()) {
            var md = opt.get();
            return new WatchlistItemResponse(
                stock.getStockCode(),
                stock.getStockName(),
                stock.getExchange(),
                stock.isActive(),
                md.getLastPrice(),
                md.getBidPrice(),
                md.getAskPrice(),
                changePercent(md.getLastPrice(), md.getPreviousClose()),
                md.getTimestamp(),
                source,
                sourceUpdatedAt);
        }

        return new WatchlistItemResponse(
            stock.getStockCode(),
            stock.getStockName(),
            stock.getExchange(),
            stock.isActive(),
            null, null, null, null, 0L, source, sourceUpdatedAt);
    }

    private Double changePercent(BigDecimal lastPrice, BigDecimal previousClose) {
        if (lastPrice == null || previousClose == null || previousClose.signum() <= 0) {
            return null;
        }
        return lastPrice.subtract(previousClose)
                .multiply(BigDecimal.valueOf(100))
                .divide(previousClose, 8, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
