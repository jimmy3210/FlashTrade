package com.tradex.flashtrade.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tradex.flashtrade.broker.dto.BrokerWatchlistItem;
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

    private final WatchlistRepository watchlistRepository;
    private final StockRepository stockRepository;
    private final StockService stockService;
    private final UserLookupService userLookupService;
    private final MarketDataService marketDataService;
    private final BrokerService brokerService;
    private final BrokerAccountService brokerAccountService;
    private final WatchlistSnapshotService watchlistSnapshotService;

    public WatchlistService(WatchlistRepository watchlistRepository,
                            StockRepository stockRepository,
                            StockService stockService,
                            UserLookupService userLookupService,
                            MarketDataService marketDataService,
                            BrokerService brokerService,
                            BrokerAccountService brokerAccountService,
                            WatchlistSnapshotService watchlistSnapshotService) {
        this.watchlistRepository = watchlistRepository;
        this.stockRepository = stockRepository;
        this.stockService = stockService;
        this.userLookupService = userLookupService;
        this.marketDataService = marketDataService;
        this.brokerService = brokerService;
        this.brokerAccountService = brokerAccountService;
        this.watchlistSnapshotService = watchlistSnapshotService;
    }

    public List<WatchlistItemResponse> getWatchlist(String username) {
        Long userId = userLookupService.getUserIdByUsername(username);
        String refreshedBroker = syncRemoteWatchlistIfAvailable(userId);
        return watchlistRepository.findByUserIdOrderBySortOrderAsc(userId).stream()
                .map(item -> toResponse(item, refreshedBroker))
                .collect(Collectors.toList());
    }

    @Transactional
    public WatchlistItemResponse addToWatchlist(String username, String symbol) {
        Long userId = userLookupService.getUserIdByUsername(username);
        Stock stock = stockService.validateAndRegister(symbol);
        String normalizedSymbol = stock.getStockCode();

        Optional<Watchlist> existing = watchlistRepository.findByUserIdAndSymbol(userId, normalizedSymbol);
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }

        Watchlist watchlist = new Watchlist();
        watchlist.setUserId(userId);
        watchlist.setSymbol(normalizedSymbol);
        watchlist.setSortOrder(0);
        Watchlist saved = watchlistRepository.save(watchlist);
        return toResponse(saved);
    }

    @Transactional
    public void removeFromWatchlist(String username, String symbol) {
        Long userId = userLookupService.getUserIdByUsername(username);
        watchlistRepository.deleteByUserIdAndSymbol(userId, symbol.trim().toUpperCase(Locale.ROOT));
    }

    private WatchlistItemResponse toResponse(Watchlist watchlist, String refreshedBroker) {
        String source = watchlist.getBrokerName() == null
                ? "LOCAL"
                : refreshedBroker != null && watchlist.getBrokerName().equalsIgnoreCase(refreshedBroker)
                        ? "BROKER" : "LOCAL_BACKUP";
        Long sourceUpdatedAt = watchlist.getBrokerSyncedAt() == null
                ? null
                : watchlist.getBrokerSyncedAt().toInstant(ZoneOffset.UTC).toEpochMilli();
        return stockRepository.findByStockCode(watchlist.getSymbol())
                .map(stock -> toResponse(stock, source, sourceUpdatedAt))
                .orElseGet(() -> new WatchlistItemResponse(
                watchlist.getSymbol(),
                watchlist.getSymbol(),
                "US",
                true,
                null, null, null, null, 0L, source, sourceUpdatedAt));
    }

    private WatchlistItemResponse toResponse(Watchlist watchlist) {
        return toResponse(watchlist, null);
    }

    private String syncRemoteWatchlistIfAvailable(Long userId) {
        BrokerAccountDto account;
        try {
            account = brokerAccountService.getCurrentAccountForUser(userId);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.RESOURCE_NOT_FOUND) {
                return null;
            }
            throw exception;
        }
        if (!userId.equals(account.getCurrentBindingUserId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        if (!"ACTIVE".equalsIgnoreCase(account.getStatus())
                || account.getAccountNo() == null || account.getAccountNo().isBlank()
                || account.getBrokerCode() == null || account.getBrokerCode().isBlank()) {
            return null;
        }

        String brokerName = account.getBrokerCode().trim().toUpperCase(Locale.ROOT);
        String accountId = account.getAccountNo();
        if (!brokerService.supportsWatchlist(brokerName, accountId)) {
            return null;
        }

        List<BrokerWatchlistItem> remoteItems;
        try {
            remoteItems = brokerService.getWatchlist(brokerName, accountId);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() != ErrorCode.BROKER_UNAVAILABLE) {
                throw exception;
            }
            log.warn("券商自选股暂不可用，改用本地备份 userId={} broker={} code={}",
                    userId, brokerName, exception.getErrorCode());
            return null;
        }
        if (remoteItems == null) {
            throw new BrokerApiException(brokerName, 502, "券商自选股响应为空");
        }

        List<String> remoteSymbols = remoteItems.stream()
                .map(item -> {
                    if (item == null || item.getSymbol() == null || item.getSymbol().isBlank()) {
                        throw new BrokerApiException(brokerName, 502, "券商自选股响应缺少标的代码");
                    }
                    return stockService.validateAndRegister(item.getSymbol()).getStockCode();
                })
                .distinct()
                .toList();
        watchlistSnapshotService.replaceBrokerSnapshot(
                userId, brokerName, remoteSymbols, LocalDateTime.now(ZoneOffset.UTC));
        return brokerName;
    }

    private WatchlistItemResponse toResponse(Stock stock, String source, Long sourceUpdatedAt) {
        // 尝试从缓存读取行情
        var opt = marketDataService.get(stock.getStockCode());
        if (opt.isPresent()) {
            var md = opt.get();
            Double change = null; // 若需计算变化率，可在数据源处提供
            return new WatchlistItemResponse(
                stock.getStockCode(),
                stock.getStockName(),
                stock.getExchange(),
                stock.isActive(),
                md.getLastPrice(),
                md.getBidPrice(),
                md.getAskPrice(),
                change,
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
}
