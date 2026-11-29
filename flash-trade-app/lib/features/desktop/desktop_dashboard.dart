import 'dart:math';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import '../../core/constants/app_colors.dart';
import '../../features/orders/domain/models.dart';
import '../../features/orders/providers/orders_provider.dart';
import '../../features/portfolio/domain/models.dart';
import '../../features/portfolio/providers/portfolio_provider.dart';
import '../../features/stock/domain/stock_suggestion.dart';
import '../../features/stock/providers/stock_provider.dart';
import '../../features/trade/providers/trade_provider.dart';
import '../../features/trade/domain/close_all_positions.dart';
import '../../features/watchlist/domain/watchlist_item.dart';
import '../../features/watchlist/domain/market_quote.dart';
import '../../features/watchlist/providers/watchlist_provider.dart';
import '../../l10n/app_localizations.dart';

class DesktopDashboard extends ConsumerStatefulWidget {
  const DesktopDashboard({super.key});

  @override
  ConsumerState<DesktopDashboard> createState() => _DesktopDashboardState();
}

class _DesktopDashboardState extends ConsumerState<DesktopDashboard> {
  final _searchController = TextEditingController();
  String _searchQuery = '';
  String _selectedSymbol = '';
  final String _currentView = 'dashboard'; // 当前视图

  @override
  void initState() {
    super.initState();
    _searchController.addListener(() {
      setState(() {
        _searchQuery = _searchController.text.trim();
      });
    });
  }

  @override
  void dispose() {
    _searchController.dispose();
    super.dispose();
  }

  void _selectSymbol(String symbol) {
    setState(() {
      _selectedSymbol = symbol;
      _searchController.text = symbol;
      _searchQuery = symbol;
    });
  }

  void _openTrade(String side) {
    if (_selectedSymbol.isEmpty) return;
    ref.read(selectedSymbolProvider.notifier).state = _selectedSymbol;
    ref.read(tradeFormProvider.notifier).setSymbol(_selectedSymbol);
    ref.read(tradeFormProvider.notifier).setSide(side);
    ref.read(tradeFormProvider.notifier).setOrderType('MARKET');
    context.go('/home/quick-trade');
  }

  Future<void> _addSelectedSymbolToWatchlist() async {
    if (_selectedSymbol.isEmpty) return;
    await _addSymbolToWatchlist(_selectedSymbol);
  }

  Future<void> _addSymbolToWatchlist(String symbol) async {
    if (symbol.isEmpty) return;
    try {
      await ref.read(watchlistRepositoryProvider).addToWatchlist(symbol);
      // ignore: unused_result
      ref.refresh(watchlistProvider);
    } catch (_) {
      // ignore failure for now
    }
  }

  Widget _buildViewContent({
    required String view,
    required String selectedSymbol,
    required AssetViewResponse? selectedAsset,
    required String estimatedAmount,
    required bool isSelectedSymbolInWatchlist,
    required AsyncValue<List<PositionResponse>> positionsAsync,
    required AsyncValue<List<OrderResponse>> ordersAsync,
    required AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync,
    required AsyncValue<List<AssetViewResponse>> assetViewAsync,
    required AsyncValue<List<WatchlistItem>> watchlistAsync,
    required AsyncValue<Map<String, MarketQuote>> marketQuotesAsync,
    required String searchQuery,
    required void Function(String) onSelectSymbol,
    required Set<String> watchlistSymbols,
  }) {
    switch (view) {
      case 'dashboard':
        return Row(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Flexible(
              flex: 22,
              child: _WatchListPanel(
                watchlistAsync: watchlistAsync,
                marketQuotesAsync: marketQuotesAsync,
                searchQuery: searchQuery,
                selectedSymbol: selectedSymbol,
                onSelectSymbol: onSelectSymbol,
              ),
            ),
            const SizedBox(width: 5),
            Flexible(
              flex: 78,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Expanded(
                    flex: 2,
                    child: _QuoteAndTradeRow(
                      selectedSymbol: selectedSymbol,
                      selectedAsset: selectedAsset,
                      estimatedAmount: estimatedAmount,
                      isInWatchlist: isSelectedSymbolInWatchlist,
                      onAddToWatchlist: _addSelectedSymbolToWatchlist,
                      onBuy: () => _openTrade('BUY'),
                      onSell: () => _openTrade('SELL'),
                    ),
                  ),
                  const SizedBox(height: 5),
                  Expanded(
                    flex: 1,
                    child: _BottomCardsRow(
                      positionsAsync: positionsAsync,
                      ordersAsync: ordersAsync,
                      syncStatusAsync: syncStatusAsync,
                      assetViewAsync: assetViewAsync,
                    ),
                  ),
                ],
              ),
            ),
          ],
        );

      case 'portfolio':
        return _PortfolioView(
          positionsAsync: positionsAsync,
          syncStatusAsync: syncStatusAsync,
        );

      case 'orders':
        return _OrdersView(
          ordersAsync: ordersAsync,
          syncStatusAsync: syncStatusAsync,
        );

      case 'trade':
        return _TradeView(
          selectedSymbol: selectedSymbol,
          selectedAsset: selectedAsset,
          estimatedAmount: estimatedAmount,
          onBuy: () => _openTrade('BUY'),
          onSell: () => _openTrade('SELL'),
        );

      default:
        return const Center(child: Text('页面不存在'));
    }
  }

  @override
  Widget build(BuildContext context) {
    ref.listen(portfolioSyncStatusProvider, (previous, next) {
      final wasRunning =
          previous?.maybeWhen(
            data: (value) => value.isRunning,
            orElse: () => false,
          ) ??
          false;
      final syncCompleted = next.maybeWhen(
        data: (value) => wasRunning && !value.isRunning,
        orElse: () => false,
      );
      final initialSnapshotAvailable =
          previous == null &&
          next.maybeWhen(
            data: (value) =>
                !value.isRunning &&
                (value.orders.lastSuccessAt != null ||
                    value.positions.lastSuccessAt != null),
            orElse: () => false,
          );
      if (syncCompleted || initialSnapshotAvailable) {
        ref.invalidate(positionsProvider);
        ref.invalidate(ordersProvider);
        ref.invalidate(assetViewProvider);
      }
    });

    final positionsAsync = ref.watch(positionsProvider);
    final assetViewAsync = ref.watch(assetViewProvider);
    final ordersAsync = ref.watch(ordersProvider);
    final syncStatusAsync = ref.watch(portfolioSyncStatusProvider);
    final suggestionsAsync = _searchQuery.isNotEmpty
        ? ref.watch(stockSearchProvider(_searchQuery))
        : const AsyncValue.data(<StockSuggestion>[]);

    final watchlistAsync = ref.watch(watchlistProvider);
    final marketQuotesAsync = ref.watch(marketQuotesProvider);
    final selectedSymbol = _selectedSymbol.isNotEmpty
        ? _selectedSymbol
        : assetViewAsync.maybeWhen(
            data: (assets) => assets.isNotEmpty ? assets.first.symbol : '',
            orElse: () => '',
          );
    final selectedAsset = assetViewAsync.maybeWhen(
      data: (assets) {
        if (assets.isEmpty) return null;
        return assets.firstWhere(
          (item) => item.symbol == selectedSymbol,
          orElse: () => assets.first,
        );
      },
      orElse: () => null,
    );
    final isSelectedSymbolInWatchlist = watchlistAsync.maybeWhen(
      data: (items) => items.any((item) => item.symbol == selectedSymbol),
      orElse: () => false,
    );
    const estimatedAmount = '-';

    return Scaffold(
      backgroundColor: AppColors.primaryBg,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (_searchQuery.isNotEmpty)
            _SearchSuggestionPanel(
              searchResults: suggestionsAsync,
              onSelectSymbol: _selectSymbol,
              onAddToWatchlist: _addSymbolToWatchlist,
              watchlistSymbols: watchlistAsync.maybeWhen(
                data: (items) => items.map((item) => item.symbol).toSet(),
                orElse: () => <String>{},
              ),
            ),
          const SizedBox(height: 5),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Expanded(
                  child: _buildViewContent(
                    view: _currentView,
                    selectedSymbol: selectedSymbol,
                    selectedAsset: selectedAsset,
                    estimatedAmount: estimatedAmount,
                    isSelectedSymbolInWatchlist: isSelectedSymbolInWatchlist,
                    positionsAsync: positionsAsync,
                    ordersAsync: ordersAsync,
                    syncStatusAsync: syncStatusAsync,
                    assetViewAsync: assetViewAsync,
                    watchlistAsync: watchlistAsync,
                    marketQuotesAsync: marketQuotesAsync,
                    searchQuery: _searchQuery,
                    onSelectSymbol: _selectSymbol,
                    watchlistSymbols: watchlistAsync.maybeWhen(
                      data: (items) => items.map((item) => item.symbol).toSet(),
                      orElse: () => <String>{},
                    ),
                  ),
                ),
                const SizedBox(height: 5),
                const _BottomStatusBar(),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _SearchSuggestionPanel extends StatelessWidget {
  const _SearchSuggestionPanel({
    required this.searchResults,
    required this.onSelectSymbol,
    required this.onAddToWatchlist,
    required this.watchlistSymbols,
  });

  final AsyncValue<List<StockSuggestion>> searchResults;
  final void Function(String) onSelectSymbol;
  final void Function(String) onAddToWatchlist;
  final Set<String> watchlistSymbols;

  @override
  Widget build(BuildContext context) {
    return searchResults.when(
      data: (items) {
        if (items.isEmpty) {
          return Container(
            width: double.infinity,
            padding: const EdgeInsets.all(10),
            decoration: BoxDecoration(
              color: AppColors.cardBg,
              borderRadius: BorderRadius.circular(5),
              border: Border.all(color: AppColors.border),
            ),
            child: const Text(
              '没有搜索结果',
              style: TextStyle(color: AppColors.textSecondary),
            ),
          );
        }
        return Container(
          width: double.infinity,
          constraints: const BoxConstraints(maxHeight: 220),
          decoration: BoxDecoration(
            color: AppColors.cardBg,
            borderRadius: BorderRadius.circular(5),
            border: Border.all(color: AppColors.border),
          ),
          child: ListView.separated(
            padding: const EdgeInsets.all(8),
            itemCount: items.length,
            itemBuilder: (context, index) {
              final item = items[index];
              return InkWell(
                onTap: () => onSelectSymbol(item.symbol),
                child: Padding(
                  padding: const EdgeInsets.symmetric(
                    vertical: 8,
                    horizontal: 10,
                  ),
                  child: Row(
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              item.symbol,
                              style: const TextStyle(
                                color: AppColors.textPrimary,
                                fontWeight: FontWeight.bold,
                              ),
                            ),
                            const SizedBox(height: 2),
                            Text(
                              item.companyName,
                              style: const TextStyle(
                                color: AppColors.textSecondary,
                                fontSize: 12,
                              ),
                            ),
                          ],
                        ),
                      ),
                      Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Text(
                            item.exchange,
                            style: const TextStyle(
                              color: AppColors.textSecondary,
                              fontSize: 12,
                            ),
                          ),
                          const SizedBox(width: 10),
                          InkResponse(
                            onTap: watchlistSymbols.contains(item.symbol)
                                ? null
                                : () => onAddToWatchlist(item.symbol),
                            radius: 18,
                            borderRadius: BorderRadius.circular(18),
                            splashColor: AppColors.accent.withValues(
                              alpha: 0.15,
                            ),
                            child: Container(
                              width: 32,
                              height: 32,
                              decoration: BoxDecoration(
                                color: AppColors.secondaryBg,
                                borderRadius: BorderRadius.circular(16),
                                border: Border.all(color: AppColors.border),
                              ),
                              child: Icon(
                                watchlistSymbols.contains(item.symbol)
                                    ? Icons.favorite
                                    : Icons.favorite_border,
                                size: 18,
                                color: watchlistSymbols.contains(item.symbol)
                                    ? AppColors.accent
                                    : AppColors.textSecondary,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              );
            },
            separatorBuilder: (context, index) =>
                const Divider(height: 1, color: AppColors.border),
          ),
        );
      },
      loading: () => Container(
        width: double.infinity,
        padding: const EdgeInsets.all(10),
        decoration: BoxDecoration(
          color: AppColors.cardBg,
          borderRadius: BorderRadius.circular(5),
          border: Border.all(color: AppColors.border),
        ),
        child: const Text(
          '搜索中…',
          style: TextStyle(color: AppColors.textSecondary),
        ),
      ),
      error: (error, stack) => Container(
        width: double.infinity,
        padding: const EdgeInsets.all(10),
        decoration: BoxDecoration(
          color: AppColors.cardBg,
          borderRadius: BorderRadius.circular(5),
          border: Border.all(color: AppColors.border),
        ),
        child: Text(
          '搜索失败，请稍后重试',
          style: const TextStyle(color: AppColors.textSecondary),
        ),
      ),
    );
  }
}

class _WatchListPanel extends StatelessWidget {
  const _WatchListPanel({
    required this.watchlistAsync,
    required this.marketQuotesAsync,
    required this.searchQuery,
    required this.selectedSymbol,
    required this.onSelectSymbol,
  });

  final AsyncValue<List<WatchlistItem>> watchlistAsync;
  final AsyncValue<Map<String, MarketQuote>> marketQuotesAsync;
  final String searchQuery;
  final String selectedSymbol;
  final Function(String) onSelectSymbol;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);

    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.desktopWatchList,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 16,
              fontWeight: FontWeight.bold,
            ),
          ),
          const SizedBox(height: 10),
          const _WatchListHeader(),
          const SizedBox(height: 8),
          Expanded(
            child: watchlistAsync.when(
              loading: () => const Center(
                child: CircularProgressIndicator(color: AppColors.accent),
              ),
              error: (_, _) => Center(
                child: Text(
                  '自选股加载失败',
                  style: const TextStyle(color: AppColors.textSecondary),
                ),
              ),
              data: (items) {
                final filtered = searchQuery.isEmpty
                    ? items
                    : items
                          .where(
                            (item) =>
                                item.symbol.toUpperCase().contains(
                                  searchQuery.toUpperCase(),
                                ) ||
                                item.companyName.toLowerCase().contains(
                                  searchQuery.toLowerCase(),
                                ),
                          )
                          .toList();

                if (filtered.isEmpty) {
                  return Center(
                    child: Text(
                      searchQuery.isNotEmpty
                          ? '没有找到匹配“$searchQuery”的自选股'
                          : '暂无自选股',
                      style: const TextStyle(color: AppColors.textSecondary),
                    ),
                  );
                }

                return SingleChildScrollView(
                  child: Column(
                    children: filtered
                        .map(
                          (item) => _WatchListRow(
                            item: item,
                            quote: marketQuotesAsync
                                .value?[item.symbol.toUpperCase()],
                            isSelected: item.symbol == selectedSymbol,
                            onTap: () => onSelectSymbol(item.symbol),
                          ),
                        )
                        .toList(),
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

class _WatchListHeader extends StatelessWidget {
  const _WatchListHeader();

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 8.0),
      child: const SizedBox(
        height: 28,
        child: Row(
          children: [
            Expanded(
              flex: 28,
              child: Text(
                '股票代码',
                maxLines: 1,
                overflow: TextOverflow.visible,
                style: TextStyle(
                  color: AppColors.textSecondary,
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
            Expanded(
              flex: 37,
              child: Text(
                '公司名称',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: AppColors.textSecondary,
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                ),
                textAlign: TextAlign.left,
              ),
            ),
            Expanded(
              flex: 35,
              child: Text(
                '交易所',
                maxLines: 1,
                overflow: TextOverflow.visible,
                softWrap: false,
                style: TextStyle(
                  color: AppColors.textSecondary,
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                ),
                textAlign: TextAlign.right,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _WatchListRow extends StatelessWidget {
  const _WatchListRow({
    required this.item,
    required this.quote,
    required this.isSelected,
    required this.onTap,
  });

  final WatchlistItem item;
  final MarketQuote? quote;
  final bool isSelected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 8),
        decoration: BoxDecoration(
          color: isSelected
              ? AppColors.accent.withValues(alpha: 0.15)
              : Colors.transparent,
          borderRadius: BorderRadius.circular(5),
        ),
        child: Row(
          children: [
            Expanded(
              flex: 30,
              child: Text(
                item.symbol,
                style: TextStyle(
                  color: isSelected ? AppColors.accent : AppColors.textPrimary,
                  fontSize: 12,
                  fontWeight: isSelected ? FontWeight.w600 : FontWeight.normal,
                ),
              ),
            ),
            Expanded(
              flex: 45,
              child: Text(
                item.companyName,
                style: const TextStyle(
                  color: AppColors.textPrimary,
                  fontSize: 12,
                ),
                textAlign: TextAlign.left,
              ),
            ),
            Expanded(
              flex: 25,
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Text(
                    item.exchange,
                    style: const TextStyle(
                      color: AppColors.textPrimary,
                      fontSize: 12,
                    ),
                    textAlign: TextAlign.right,
                  ),
                  if (quote?.lastPrice != null)
                    Text(
                      quote!.lastPrice!.toStringAsFixed(2),
                      style: const TextStyle(
                        color: AppColors.accent,
                        fontSize: 11,
                        fontWeight: FontWeight.w600,
                      ),
                      textAlign: TextAlign.right,
                    ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _QuoteAndTradeRow extends StatelessWidget {
  const _QuoteAndTradeRow({
    required this.selectedSymbol,
    required this.selectedAsset,
    required this.estimatedAmount,
    required this.isInWatchlist,
    required this.onAddToWatchlist,
    required this.onBuy,
    required this.onSell,
  });

  final String selectedSymbol;
  final AssetViewResponse? selectedAsset;
  final String estimatedAmount;
  final bool isInWatchlist;
  final VoidCallback onAddToWatchlist;
  final VoidCallback onBuy;
  final VoidCallback onSell;

  @override
  Widget build(BuildContext context) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Flexible(
          flex: 65,
          child: _QuotePanel(
            selectedSymbol: selectedSymbol,
            asset: selectedAsset,
            isInWatchlist: isInWatchlist,
            onAddToWatchlist: onAddToWatchlist,
          ),
        ),
        const SizedBox(width: 5),
        Flexible(
          flex: 35,
          child: _TradePanel(
            symbol: selectedSymbol,
            estimatedAmount: estimatedAmount,
            onBuy: onBuy,
            onSell: onSell,
          ),
        ),
      ],
    );
  }
}

class _QuotePanel extends StatelessWidget {
  const _QuotePanel({
    required this.selectedSymbol,
    required this.asset,
    required this.isInWatchlist,
    required this.onAddToWatchlist,
  });

  final String selectedSymbol;
  final AssetViewResponse? asset;
  final bool isInWatchlist;
  final VoidCallback onAddToWatchlist;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final symbol = selectedSymbol.isNotEmpty ? selectedSymbol : '未选择股票';
    final price = asset != null
        ? NumberFormat.currency(
            symbol: '\$',
            decimalDigits: 2,
          ).format(asset!.currentPrice)
        : '-';
    final pnlRate = asset?.unrealizedPnlRate ?? 0;
    final pnlRateText = asset != null
        ? '${pnlRate >= 0 ? '+' : ''}${(pnlRate * 100).toStringAsFixed(2)}%'
        : '-';
    final pnlAmountText = asset != null
        ? NumberFormat.currency(
            symbol: '\$',
            decimalDigits: 2,
          ).format(asset!.unrealizedPnl)
        : '-';

    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          return SingleChildScrollView(
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: constraints.maxHeight),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              '$symbol · FlashTrade',
                              style: const TextStyle(
                                color: AppColors.textPrimary,
                                fontSize: 18,
                                fontWeight: FontWeight.bold,
                              ),
                            ),
                            const SizedBox(height: 6),
                            Text(
                              '持仓参考价',
                              style: const TextStyle(
                                color: AppColors.textSecondary,
                                fontSize: 12,
                              ),
                            ),
                          ],
                        ),
                      ),
                      IconButton(
                        onPressed: selectedSymbol.isEmpty || isInWatchlist
                            ? null
                            : onAddToWatchlist,
                        icon: Icon(
                          isInWatchlist
                              ? Icons.favorite
                              : Icons.favorite_border,
                          color: isInWatchlist
                              ? AppColors.accent
                              : AppColors.textSecondary,
                        ),
                        tooltip: isInWatchlist
                            ? l10n.desktopAlreadyInWatchlist
                            : l10n.desktopAddToWatchlist,
                      ),
                    ],
                  ),
                  const SizedBox(height: 5),
                  Row(
                    crossAxisAlignment: CrossAxisAlignment.end,
                    children: [
                      Text(
                        price,
                        style: const TextStyle(
                          color: AppColors.textPrimary,
                          fontSize: 40,
                          fontWeight: FontWeight.bold,
                        ),
                      ),
                      const SizedBox(width: 5),
                      Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          const Text(
                            '持仓盈亏率',
                            style: TextStyle(
                              color: AppColors.textSecondary,
                              fontSize: 12,
                            ),
                          ),
                          Text(
                            pnlRateText,
                            style: TextStyle(
                              color: pnlRate >= 0
                                  ? AppColors.gain
                                  : AppColors.loss,
                              fontSize: 16,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                  const SizedBox(height: 5),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      _StatItem(label: l10n.desktopBid, value: '—'),
                      _StatItem(label: l10n.desktopAsk, value: '—'),
                      _StatItem(label: l10n.desktopSpread, value: '—'),
                    ],
                  ),
                  const SizedBox(height: 5),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      _StatItem(label: '持仓未实现盈亏', value: pnlAmountText),
                      _StatItem(label: l10n.desktopAvg10D, value: '—'),
                      _StatItem(label: l10n.desktopPrevClose, value: '—'),
                    ],
                  ),
                  const SizedBox(height: 5),
                  SizedBox(
                    height: 220,
                    child: Container(
                      decoration: BoxDecoration(
                        color: AppColors.secondaryBg,
                        borderRadius: BorderRadius.circular(5),
                      ),
                      child: Center(
                        child: Text(
                          '行情图表数据尚未接入',
                          style: const TextStyle(
                            color: AppColors.textSecondary,
                          ),
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          );
        },
      ),
    );
  }
}

class _StatItem extends StatelessWidget {
  const _StatItem({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    return Expanded(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            label,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
          const SizedBox(height: 6),
          Text(
            value,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontWeight: FontWeight.w600,
            ),
          ),
        ],
      ),
    );
  }
}

class _TradePanel extends StatelessWidget {
  const _TradePanel({
    required this.symbol,
    required this.estimatedAmount,
    required this.onBuy,
    required this.onSell,
  });

  final String symbol;
  final String estimatedAmount;
  final VoidCallback onBuy;
  final VoidCallback onSell;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final canTrade = symbol.isNotEmpty;
    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.desktopOrderEntry,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 16,
              fontWeight: FontWeight.bold,
            ),
          ),
          const SizedBox(height: 5),
          _FieldLabel(label: l10n.tradeSymbol),
          const SizedBox(height: 8),
          _InputBox(text: symbol.isEmpty ? l10n.tradeSymbolHint : symbol),
          const SizedBox(height: 5),
          _FieldLabel(label: l10n.tradeOrderType),
          const SizedBox(height: 8),
          _InputBox(text: l10n.tradeMarket),
          const SizedBox(height: 5),
          Row(
            children: [
              Expanded(
                child: _FieldWithValue(label: l10n.desktopQty, value: '—'),
              ),
              const SizedBox(width: 5),
              Expanded(
                child: _FieldWithValue(label: l10n.desktopTif, value: '—'),
              ),
            ],
          ),
          const SizedBox(height: 5),
          _FieldLabel(label: l10n.desktopEstimatedAmount),
          const SizedBox(height: 8),
          Text(
            estimatedAmount,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 18,
              fontWeight: FontWeight.w600,
            ),
          ),
          const Spacer(),
          Row(
            children: [
              Expanded(
                child: OutlinedButton(
                  onPressed: canTrade ? onSell : null,
                  style: OutlinedButton.styleFrom(
                    foregroundColor: AppColors.textPrimary,
                    side: const BorderSide(color: AppColors.border),
                    minimumSize: const Size.fromHeight(38),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(5),
                    ),
                  ),
                  child: Text(l10n.desktopPreviewSell),
                ),
              ),
              const SizedBox(width: 5),
              Expanded(
                child: ElevatedButton(
                  onPressed: canTrade ? onBuy : null,
                  style: ElevatedButton.styleFrom(
                    backgroundColor: AppColors.accent,
                    foregroundColor: AppColors.textPrimary,
                    minimumSize: const Size.fromHeight(38),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(5),
                    ),
                  ),
                  child: Text(l10n.desktopPreviewBuy),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _FieldLabel extends StatelessWidget {
  const _FieldLabel({required this.label});

  final String label;

  @override
  Widget build(BuildContext context) => Text(
    label,
    style: const TextStyle(color: AppColors.textSecondary, fontSize: 12),
  );
}

class _InputBox extends StatelessWidget {
  const _InputBox({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 44,
      padding: const EdgeInsets.symmetric(horizontal: 14),
      decoration: BoxDecoration(
        color: AppColors.secondaryBg,
        borderRadius: BorderRadius.circular(5),
      ),
      alignment: Alignment.centerLeft,
      child: Text(text, style: const TextStyle(color: AppColors.textPrimary)),
    );
  }
}

class _FieldWithValue extends StatelessWidget {
  const _FieldWithValue({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 12),
        ),
        const SizedBox(height: 8),
        Container(
          height: 44,
          decoration: BoxDecoration(
            color: AppColors.secondaryBg,
            borderRadius: BorderRadius.circular(5),
          ),
          alignment: Alignment.centerLeft,
          padding: const EdgeInsets.symmetric(horizontal: 14),
          child: Text(
            value,
            style: const TextStyle(color: AppColors.textPrimary),
          ),
        ),
      ],
    );
  }
}

class _BottomCardsRow extends StatelessWidget {
  const _BottomCardsRow({
    required this.positionsAsync,
    required this.ordersAsync,
    required this.syncStatusAsync,
    required this.assetViewAsync,
  });

  final AsyncValue<List<PositionResponse>> positionsAsync;
  final AsyncValue<List<OrderResponse>> ordersAsync;
  final AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync;
  final AsyncValue<List<AssetViewResponse>> assetViewAsync;

  @override
  Widget build(BuildContext context) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Flexible(
          flex: 34,
          child: _PositionsPanel(
            positionsAsync: positionsAsync,
            syncStatusAsync: syncStatusAsync,
          ),
        ),
        const SizedBox(width: 5),
        Flexible(
          flex: 38,
          child: _OrdersPanel(
            ordersAsync: ordersAsync,
            syncStatusAsync: syncStatusAsync,
          ),
        ),
        const SizedBox(width: 5),
        Flexible(
          flex: 28,
          child: _AccountSummaryPanel(assetViewAsync: assetViewAsync),
        ),
      ],
    );
  }
}

class _PositionsPanel extends ConsumerStatefulWidget {
  const _PositionsPanel({
    required this.positionsAsync,
    required this.syncStatusAsync,
  });

  final AsyncValue<List<PositionResponse>> positionsAsync;
  final AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync;

  @override
  ConsumerState<_PositionsPanel> createState() => _PositionsPanelState();
}

class _PositionsPanelState extends ConsumerState<_PositionsPanel> {
  static final Random _secureRandom = Random.secure();
  bool _isClosingAll = false;

  Future<void> _closeAllPositions() async {
    if (_isClosingAll) return;
    setState(() => _isClosingAll = true);
    var shouldRefresh = false;
    final l10n = AppLocalizations.of(context);
    try {
      final operationId = List<int>.generate(
        16,
        (_) => _secureRandom.nextInt(256),
      ).map((byte) => byte.toRadixString(16).padLeft(2, '0')).join();
      final repository = ref.read(tradeRepositoryProvider);
      final preview = await repository.previewCloseAllPositions(
        clientOperationId: operationId,
      );
      if (!mounted) return;
      if (preview.clientOperationId.toLowerCase() != operationId) {
        throw const FormatException(
          'Close-all preview operation identifier does not match',
        );
      }
      if (preview.orders.isEmpty) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text(l10n.closeAllPositionsEmpty)));
        return;
      }

      final confirmed = await showDialog<bool>(
        context: context,
        barrierDismissible: false,
        builder: (dialogContext) => AlertDialog(
          title: Text(l10n.closeAllPositionsPreviewTitle),
          content: SizedBox(
            width: 540,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(l10n.closeAllPositionsWarning),
                const SizedBox(height: 12),
                ConstrainedBox(
                  constraints: const BoxConstraints(maxHeight: 320),
                  child: SingleChildScrollView(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: preview.orders.map((order) {
                        final orderType = switch (order.orderType) {
                          'MARKET' => l10n.orderTypeMarket,
                          'LIMIT' => l10n.orderTypeLimit,
                          _ => order.orderType,
                        };
                        final positionEffect = order.positionEffect == 'CLOSE'
                            ? l10n.closeAllPositionsEffectClose
                            : order.positionEffect;
                        return Padding(
                          padding: const EdgeInsets.symmetric(vertical: 4),
                          child: Text(
                            l10n.closeAllPositionsOrderLine(
                              order.symbol,
                              positionEffect,
                              order.side,
                              order.quantity,
                              orderType,
                              order.timeInForce,
                            ),
                          ),
                        );
                      }).toList(),
                    ),
                  ),
                ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(dialogContext).pop(false),
              child: Text(l10n.closeAllPositionsCancel),
            ),
            FilledButton(
              style: FilledButton.styleFrom(
                backgroundColor: AppColors.loss,
                foregroundColor: Colors.white,
              ),
              onPressed: () => Navigator.of(dialogContext).pop(true),
              child: Text(l10n.closeAllPositionsConfirm(preview.orders.length)),
            ),
          ],
        ),
      );
      if (!mounted || confirmed != true) return;

      shouldRefresh = true;
      try {
        final execution = await repository.executeCloseAllPositions(
          clientOperationId: preview.clientOperationId,
          snapshotFingerprint: preview.snapshotFingerprint,
        );
        if (execution.clientOperationId.toLowerCase() !=
            preview.clientOperationId.toLowerCase()) {
          throw const FormatException(
            'Close-all execution operation identifier does not match',
          );
        }
        if (mounted) await _showCloseAllResults(execution);
      } on DioException catch (exception) {
        if (mounted) {
          await _showCloseAllExecutionUnknown(
            _responseMessage(exception) ??
                l10n.closeAllPositionsExecutionUnknown,
          );
        }
      } on FormatException {
        if (mounted) {
          await _showCloseAllExecutionUnknown(
            l10n.closeAllPositionsExecutionUnknown,
          );
        }
      }
    } on DioException catch (exception) {
      if (mounted) {
        final message = _responseMessage(exception);
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              message == null
                  ? l10n.closeAllPositionsPreviewFailed
                  : '${l10n.closeAllPositionsPreviewFailed} $message',
            ),
          ),
        );
      }
    } on FormatException {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text(l10n.closeAllPositionsPreviewFailed)),
        );
      }
    } finally {
      if (mounted) {
        setState(() => _isClosingAll = false);
        if (shouldRefresh) {
          ref.invalidate(positionsProvider);
          ref.invalidate(ordersProvider);
          ref.invalidate(assetViewProvider);
        }
      }
    }
  }

  Future<void> _showCloseAllResults(
    CloseAllPositionsExecution execution,
  ) async {
    final l10n = AppLocalizations.of(context);
    await showDialog<void>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(l10n.closeAllPositionsResultTitle),
        content: SizedBox(
          width: 540,
          child: SingleChildScrollView(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              mainAxisSize: MainAxisSize.min,
              children: execution.results.map((result) {
                final status = switch (result.status) {
                  'ACCEPTED' => l10n.closeAllPositionsStatusAccepted,
                  'UNKNOWN' => l10n.closeAllPositionsStatusUnknown,
                  'REJECTED' => l10n.closeAllPositionsStatusRejected,
                  'NOT_SUBMITTED' => l10n.closeAllPositionsStatusNotSubmitted,
                  _ => l10n.closeAllPositionsStatusUnknown,
                };
                final positionEffect = result.positionEffect == 'CLOSE'
                    ? l10n.closeAllPositionsEffectClose
                    : result.positionEffect;
                const timeInForce = 'DAY';
                return Padding(
                  padding: const EdgeInsets.symmetric(vertical: 5),
                  child: Text(
                    '${l10n.closeAllPositionsOrderLine(result.symbol, positionEffect, result.side, result.quantity, l10n.orderTypeMarket, timeInForce)}\n$status'
                    '${result.externalOrderId == null ? '' : '\n${result.externalOrderId}'}',
                  ),
                );
              }).toList(),
            ),
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(),
            child: Text(l10n.closeAllPositionsDismiss),
          ),
        ],
      ),
    );
  }

  Future<void> _showCloseAllExecutionUnknown(String message) async {
    final l10n = AppLocalizations.of(context);
    await showDialog<void>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(l10n.closeAllPositionsResultTitle),
        content: Text(message),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(),
            child: Text(l10n.closeAllPositionsDismiss),
          ),
        ],
      ),
    );
  }

  String? _responseMessage(DioException exception) {
    final data = exception.response?.data;
    if (data is Map && data['message'] is String) {
      final message = (data['message'] as String).trim();
      if (message.isNotEmpty) return message;
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final supportsCloseAll = widget.syncStatusAsync.maybeWhen(
      data: (status) => status.brokerName.toUpperCase() == 'TASTYTRADE',
      orElse: () => false,
    );
    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  l10n.desktopPositions,
                  style: const TextStyle(
                    color: AppColors.textPrimary,
                    fontSize: 16,
                    fontWeight: FontWeight.bold,
                  ),
                ),
              ),
              if (supportsCloseAll)
                FilledButton.icon(
                  onPressed: _isClosingAll ? null : _closeAllPositions,
                  style: FilledButton.styleFrom(
                    backgroundColor: AppColors.loss,
                    foregroundColor: Colors.white,
                    minimumSize: const Size(0, 34),
                  ),
                  icon: _isClosingAll
                      ? const SizedBox(
                          width: 14,
                          height: 14,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : const Icon(Icons.close_fullscreen, size: 16),
                  label: Text(
                    _isClosingAll
                        ? l10n.closeAllPositionsLoading
                        : l10n.closeAllPositionsButton,
                  ),
                ),
            ],
          ),
          _PortfolioSnapshotNotice(syncStatusAsync: widget.syncStatusAsync),
          const SizedBox(height: 5),
          const _PositionHeader(),
          const SizedBox(height: 5),
          Expanded(
            child: widget.positionsAsync.when(
              loading: () => const Center(
                child: CircularProgressIndicator(color: AppColors.accent),
              ),
              error: (_, _) => Center(
                child: Text(
                  '持仓加载失败',
                  style: const TextStyle(color: AppColors.textSecondary),
                ),
              ),
              data: (positions) {
                if (positions.isEmpty) {
                  return Center(
                    child: Text(
                      '暂无持仓',
                      style: const TextStyle(color: AppColors.textSecondary),
                    ),
                  );
                }
                return SingleChildScrollView(
                  child: DataTable(
                    dataRowMinHeight: 40,
                    dataRowMaxHeight: 40,
                    headingRowHeight: 40,
                    dividerThickness: 1,
                    headingRowColor: WidgetStateColor.resolveWith(
                      (states) => AppColors.secondaryBg,
                    ),
                    headingTextStyle: const TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 12,
                      fontWeight: FontWeight.w600,
                    ),
                    dataRowColor: WidgetStateColor.resolveWith(
                      (states) => AppColors.cardBg,
                    ),
                    dataTextStyle: const TextStyle(
                      color: AppColors.textPrimary,
                      fontSize: 13,
                    ),
                    columns: const [
                      DataColumn(label: Text('股票代码')),
                      DataColumn(label: Text('数量')),
                      DataColumn(label: Text('市值')),
                      DataColumn(label: Text('盈亏比例')),
                    ],
                    rows: positions
                        .map(
                          (position) => DataRow(
                            cells: [
                              DataCell(Text(position.symbol)),
                              DataCell(Text('${position.quantity}')),
                              DataCell(
                                Text(
                                  NumberFormat.currency(
                                    symbol: '\$',
                                    decimalDigits: 0,
                                  ).format(position.marketValue),
                                ),
                              ),
                              DataCell(
                                Text(
                                  '${position.unrealizedPnlRate >= 0 ? '+' : ''}${(position.unrealizedPnlRate * 100).toStringAsFixed(2)}%',
                                  style: TextStyle(
                                    color: position.unrealizedPnlRate >= 0
                                        ? AppColors.gain
                                        : AppColors.loss,
                                  ),
                                ),
                              ),
                            ],
                          ),
                        )
                        .toList(),
                  ),
                );
              },
            ),
          ),
          const SizedBox(height: 5),
          Text(
            '${l10n.desktopTotalMarketValue}: ${widget.positionsAsync.maybeWhen(
              data: (positions) => NumberFormat.currency(symbol: '\$', decimalDigits: 0).format(positions.fold(0.0, (sum, item) => sum + item.marketValue)),
              orElse: () => '-',
            )}',
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
        ],
      ),
    );
  }
}

class _PositionHeader extends StatelessWidget {
  const _PositionHeader();

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    return Row(
      children: [
        Expanded(
          child: Text(
            l10n.tradeSymbol,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
        ),
        Expanded(
          child: Text(
            l10n.desktopQty,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
        ),
        Expanded(
          child: Text(
            l10n.desktopMarketValue,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
            textAlign: TextAlign.right,
          ),
        ),
      ],
    );
  }
}

class _OrdersPanel extends StatelessWidget {
  const _OrdersPanel({
    required this.ordersAsync,
    required this.syncStatusAsync,
  });

  final AsyncValue<List<OrderResponse>> ordersAsync;
  final AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.desktopOrders,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 16,
              fontWeight: FontWeight.bold,
            ),
          ),
          _PortfolioSnapshotNotice(
            syncStatusAsync: syncStatusAsync,
            showOrders: true,
          ),
          const SizedBox(height: 5),
          Row(
            children: [
              _OrderTab(label: l10n.desktopOrderTabWorking, active: true),
              const SizedBox(width: 5),
              _OrderTab(label: l10n.desktopOrderTabFilled),
              const SizedBox(width: 5),
              _OrderTab(label: l10n.desktopOrderTabCancelled),
            ],
          ),
          const SizedBox(height: 5),
          Expanded(
            child: ordersAsync.when(
              loading: () => const Center(
                child: CircularProgressIndicator(color: AppColors.accent),
              ),
              error: (_, _) => Center(
                child: Text(
                  '订单加载失败',
                  style: const TextStyle(color: AppColors.textSecondary),
                ),
              ),
              data: (orders) {
                if (orders.isEmpty) {
                  return Center(
                    child: Text(
                      '暂无未完成订单',
                      style: const TextStyle(color: AppColors.textSecondary),
                    ),
                  );
                }
                return SingleChildScrollView(
                  child: DataTable(
                    dataRowMinHeight: 40,
                    dataRowMaxHeight: 40,
                    headingRowHeight: 40,
                    dividerThickness: 1,
                    headingRowColor: WidgetStateColor.resolveWith(
                      (states) => AppColors.secondaryBg,
                    ),
                    headingTextStyle: const TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 12,
                      fontWeight: FontWeight.w600,
                    ),
                    dataRowColor: WidgetStateColor.resolveWith(
                      (states) => AppColors.cardBg,
                    ),
                    dataTextStyle: const TextStyle(
                      color: AppColors.textPrimary,
                      fontSize: 13,
                    ),
                    columns: const [
                      DataColumn(label: Text('股票代码')),
                      DataColumn(label: Text('方向')),
                      DataColumn(label: Text('数量')),
                      DataColumn(label: Text('价格')),
                      DataColumn(label: Text('时间')),
                    ],
                    rows: orders
                        .map(
                          (order) => DataRow(
                            cells: [
                              DataCell(Text(order.symbol)),
                              DataCell(Text(order.side == 'BUY' ? '买入' : '卖出')),
                              DataCell(Text('${order.quantity}')),
                              DataCell(
                                Text(
                                  order.price != null
                                      ? NumberFormat.currency(
                                          symbol: '\$',
                                          decimalDigits: 2,
                                        ).format(order.price!)
                                      : '市价',
                                ),
                              ),
                              DataCell(
                                Text(
                                  order.createdAt.isNotEmpty
                                      ? order.createdAt.split('T').last
                                      : '-',
                                ),
                              ),
                            ],
                          ),
                        )
                        .toList(),
                  ),
                );
              },
            ),
          ),
          const Spacer(),
          Text(
            l10n.desktopViewAllOrders,
            style: const TextStyle(
              color: AppColors.accent,
              fontWeight: FontWeight.w600,
            ),
          ),
        ],
      ),
    );
  }
}

class _OrderTab extends StatelessWidget {
  const _OrderTab({required this.label, this.active = false});

  final String label;
  final bool active;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 34,
      padding: const EdgeInsets.symmetric(horizontal: 14),
      decoration: BoxDecoration(
        color: active ? AppColors.accent : AppColors.secondaryBg,
        borderRadius: BorderRadius.circular(5),
      ),
      alignment: Alignment.center,
      child: Text(
        label,
        style: TextStyle(
          color: active ? AppColors.primaryBg : AppColors.textPrimary,
          fontWeight: active ? FontWeight.w600 : FontWeight.normal,
        ),
      ),
    );
  }
}

class _AccountSummaryPanel extends StatelessWidget {
  const _AccountSummaryPanel({required this.assetViewAsync});

  final AsyncValue<List<AssetViewResponse>> assetViewAsync;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final totals = assetViewAsync.maybeWhen(
      data: (assets) {
        final totalValue = assets.fold(
          0.0,
          (sum, item) => sum + item.marketValue,
        );
        final totalPnl = assets.fold(
          0.0,
          (sum, item) => sum + item.unrealizedPnl,
        );
        return {
          'marketValue': NumberFormat.currency(
            symbol: '\$',
            decimalDigits: 0,
          ).format(totalValue),
          'pnl':
              '${totalPnl >= 0 ? '+' : ''}${NumberFormat.currency(symbol: '\$', decimalDigits: 2).format(totalPnl)}',
        };
      },
      orElse: () => {'marketValue': '—', 'pnl': '—'},
    );
    final pnlColor = assetViewAsync.maybeWhen(
      data: (assets) {
        final totalPnl = assets.fold(
          0.0,
          (sum, item) => sum + item.unrealizedPnl,
        );
        return totalPnl >= 0 ? AppColors.gain : AppColors.loss;
      },
      orElse: () => AppColors.textSecondary,
    );

    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: SingleChildScrollView(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              l10n.desktopAccountSummary,
              style: const TextStyle(
                color: AppColors.textPrimary,
                fontSize: 16,
                fontWeight: FontWeight.bold,
              ),
            ),
            const SizedBox(height: 5),
            _AccountMetric(
              label: l10n.desktopTotalMarketValue,
              value: totals['marketValue']!,
            ),
            const SizedBox(height: 5),
            _AccountMetric(label: l10n.desktopCashBalance, value: '—'),
            const SizedBox(height: 5),
            _AccountMetric(label: l10n.desktopBuyingPower, value: '—'),
            const SizedBox(height: 5),
            _AccountMetric(
              label: '持仓未实现盈亏',
              value: totals['pnl']!,
              valueColor: pnlColor,
            ),
          ],
        ),
      ),
    );
  }
}

class _AccountMetric extends StatelessWidget {
  const _AccountMetric({
    required this.label,
    required this.value,
    this.valueColor = AppColors.textPrimary,
  });

  final String label;
  final String value;
  final Color valueColor;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 12),
        ),
        const SizedBox(height: 6),
        Text(
          value,
          style: TextStyle(color: valueColor, fontWeight: FontWeight.w600),
        ),
      ],
    );
  }
}

class _BottomStatusBar extends StatelessWidget {
  const _BottomStatusBar();

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    return Container(
      height: 64,
      padding: const EdgeInsets.symmetric(horizontal: 18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Flexible(
            flex: 1,
            fit: FlexFit.tight,
            child: SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: Row(
                children: [
                  const _StatusItem(
                    label: 'DOW',
                    value: '34,620',
                    diff: '+0.45%',
                  ),
                  const _StatusDivider(),
                  const _StatusItem(
                    label: 'S&P 500',
                    value: '4,215',
                    diff: '+0.32%',
                  ),
                  const _StatusDivider(),
                  const _StatusItem(
                    label: 'NASDAQ',
                    value: '13,888',
                    diff: '+0.78%',
                  ),
                  const _StatusDivider(),
                  const _StatusItem(
                    label: 'VIX',
                    value: '18.04',
                    diff: '-1.20%',
                  ),
                ],
              ),
            ),
          ),
          Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(
                l10n.desktopDataAsOf('09:53'),
                softWrap: false,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  color: AppColors.textSecondary,
                  fontSize: 12,
                ),
              ),
              const SizedBox(width: 5),
              const Icon(Icons.link, color: AppColors.textSecondary, size: 18),
              const SizedBox(width: 8),
              Text(
                l10n.desktopConnected,
                softWrap: false,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(color: AppColors.accent, fontSize: 12),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _StatusItem extends StatelessWidget {
  const _StatusItem({
    required this.label,
    required this.value,
    required this.diff,
  });

  final String label;
  final String value;
  final String diff;

  @override
  Widget build(BuildContext context) {
    final isPositive = diff.startsWith('+');
    return Padding(
      padding: const EdgeInsets.only(right: 22),
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            label,
            softWrap: false,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            value,
            softWrap: false,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 2),
          Text(
            diff,
            softWrap: false,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              color: isPositive ? AppColors.gain : AppColors.loss,
              fontSize: 12,
            ),
          ),
        ],
      ),
    );
  }
}

class _StatusDivider extends StatelessWidget {
  const _StatusDivider();

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 34,
      width: 1,
      color: AppColors.border,
      margin: const EdgeInsets.symmetric(horizontal: 12),
    );
  }
}

// ── Portfolio View ──
class _PortfolioView extends StatelessWidget {
  const _PortfolioView({
    required this.positionsAsync,
    required this.syncStatusAsync,
  });

  final AsyncValue<List<PositionResponse>> positionsAsync;
  final AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);

    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.navPortfolio,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 20,
              fontWeight: FontWeight.bold,
            ),
          ),
          _PortfolioSnapshotNotice(syncStatusAsync: syncStatusAsync),
          const SizedBox(height: 16),
          Expanded(
            child: positionsAsync.when(
              loading: () => const Center(
                child: CircularProgressIndicator(color: AppColors.accent),
              ),
              error: (e, _) => Center(
                child: Text(
                  l10n.errorLoadFailed,
                  style: const TextStyle(color: AppColors.textSecondary),
                ),
              ),
              data: (positions) {
                if (positions.isEmpty) {
                  return Center(
                    child: Text(
                      l10n.homeNoPosions,
                      style: const TextStyle(color: AppColors.textSecondary),
                    ),
                  );
                }

                final totalValue = positions.fold<double>(
                  0.0,
                  (sum, p) => sum + p.marketValue,
                );

                return SingleChildScrollView(
                  child: Column(
                    children: [
                      Container(
                        padding: const EdgeInsets.all(12),
                        decoration: BoxDecoration(
                          color: AppColors.secondaryBg,
                          borderRadius: BorderRadius.circular(5),
                        ),
                        child: Row(
                          mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                          children: [
                            Column(
                              children: [
                                Text(
                                  l10n.desktopTotalMarketValue,
                                  style: const TextStyle(
                                    color: AppColors.textSecondary,
                                    fontSize: 12,
                                  ),
                                ),
                                const SizedBox(height: 8),
                                Text(
                                  NumberFormat.currency(
                                    symbol: '\$',
                                    decimalDigits: 0,
                                  ).format(totalValue),
                                  style: const TextStyle(
                                    color: AppColors.textPrimary,
                                    fontSize: 16,
                                    fontWeight: FontWeight.bold,
                                  ),
                                ),
                              ],
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 16),
                      DataTable(
                        columns: const [
                          DataColumn(label: Text('股票代码')),
                          DataColumn(label: Text('数量')),
                          DataColumn(label: Text('市值')),
                          DataColumn(label: Text('盈亏比例')),
                        ],
                        rows: positions
                            .map(
                              (p) => DataRow(
                                cells: [
                                  DataCell(Text(p.symbol)),
                                  DataCell(Text('${p.quantity}')),
                                  DataCell(
                                    Text(
                                      NumberFormat.currency(
                                        symbol: '\$',
                                        decimalDigits: 0,
                                      ).format(p.marketValue),
                                    ),
                                  ),
                                  DataCell(
                                    Text(
                                      '${p.unrealizedPnlRate >= 0 ? '+' : ''}${(p.unrealizedPnlRate * 100).toStringAsFixed(2)}%',
                                      style: TextStyle(
                                        color: p.unrealizedPnlRate >= 0
                                            ? AppColors.gain
                                            : AppColors.loss,
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                            )
                            .toList(),
                      ),
                    ],
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

// ── Orders View ──
class _OrdersView extends StatelessWidget {
  const _OrdersView({required this.ordersAsync, required this.syncStatusAsync});

  final AsyncValue<List<OrderResponse>> ordersAsync;
  final AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);

    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.navOrders,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 20,
              fontWeight: FontWeight.bold,
            ),
          ),
          _PortfolioSnapshotNotice(
            syncStatusAsync: syncStatusAsync,
            showOrders: true,
          ),
          const SizedBox(height: 16),
          Expanded(
            child: ordersAsync.when(
              loading: () => const Center(
                child: CircularProgressIndicator(color: AppColors.accent),
              ),
              error: (e, _) => Center(
                child: Text(
                  l10n.errorLoadFailed,
                  style: const TextStyle(color: AppColors.textSecondary),
                ),
              ),
              data: (orders) {
                if (orders.isEmpty) {
                  return Center(
                    child: Text(
                      '暂无订单',
                      style: const TextStyle(color: AppColors.textSecondary),
                    ),
                  );
                }

                return SingleChildScrollView(
                  child: DataTable(
                    columns: const [
                      DataColumn(label: Text('股票代码')),
                      DataColumn(label: Text('方向')),
                      DataColumn(label: Text('状态')),
                      DataColumn(label: Text('来源')),
                      DataColumn(label: Text('数量')),
                      DataColumn(label: Text('价格')),
                      DataColumn(label: Text('时间')),
                    ],
                    rows: orders
                        .map(
                          (order) => DataRow(
                            cells: [
                              DataCell(Text(order.symbol)),
                              DataCell(
                                Text(
                                  order.side == 'BUY' ? '买入' : '卖出',
                                  style: TextStyle(
                                    color: order.side == 'BUY'
                                        ? AppColors.gain
                                        : AppColors.loss,
                                  ),
                                ),
                              ),
                              DataCell(Text(order.status)),
                              DataCell(
                                Text(
                                  order.orderSource == 'BROKER'
                                      ? 'Tastytrade'
                                      : 'FlashTrade',
                                ),
                              ),
                              DataCell(Text('${order.quantity}')),
                              DataCell(
                                Text(
                                  order.price != null
                                      ? NumberFormat.currency(
                                          symbol: '\$',
                                          decimalDigits: 2,
                                        ).format(order.price!)
                                      : '市价',
                                ),
                              ),
                              DataCell(
                                Text(
                                  order.createdAt.isNotEmpty
                                      ? order.createdAt.split('T').last
                                      : '-',
                                ),
                              ),
                            ],
                          ),
                        )
                        .toList(),
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

class _PortfolioSnapshotNotice extends StatelessWidget {
  const _PortfolioSnapshotNotice({
    required this.syncStatusAsync,
    this.showOrders = false,
  });

  final AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync;
  final bool showOrders;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    return syncStatusAsync.when(
      loading: () => const SizedBox.shrink(),
      error: (_, _) => Text(
        l10n.errorLoadFailed,
        style: const TextStyle(color: AppColors.textSecondary, fontSize: 12),
      ),
      data: (status) {
        final state = showOrders ? status.orders : status.positions;
        final message = switch (state.status) {
          'RUNNING' => l10n.portfolioSnapshotSyncRunning,
          'FAILED' when state.lastSuccessAt != null =>
            l10n.portfolioSnapshotSyncFailedAt(
              state.lastSuccessAt!.replaceFirst('T', ' '),
            ),
          'FAILED' => l10n.portfolioSnapshotSyncFailed,
          'NOT_SYNCED' => l10n.portfolioSnapshotNotSynced,
          'SUCCESS' when state.lastSuccessAt != null =>
            l10n.portfolioSnapshotUpdatedAt(
              state.lastSuccessAt!.replaceFirst('T', ' '),
            ),
          _ => null,
        };
        if (message == null) return const SizedBox.shrink();
        return Padding(
          padding: const EdgeInsets.only(top: 5),
          child: Text(
            message,
            style: TextStyle(
              color: state.status == 'FAILED'
                  ? AppColors.loss
                  : AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
        );
      },
    );
  }
}

// ── Trade View ──
class _TradeView extends StatelessWidget {
  const _TradeView({
    required this.selectedSymbol,
    required this.selectedAsset,
    required this.estimatedAmount,
    required this.onBuy,
    required this.onSell,
  });

  final String selectedSymbol;
  final AssetViewResponse? selectedAsset;
  final String estimatedAmount;
  final VoidCallback onBuy;
  final VoidCallback onSell;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final canTrade = selectedSymbol.isNotEmpty;

    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.navTrade,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 20,
              fontWeight: FontWeight.bold,
            ),
          ),
          const SizedBox(height: 16),
          Expanded(
            child: SingleChildScrollView(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  // Quote Panel
                  if (selectedAsset != null) ...[
                    Container(
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: AppColors.secondaryBg,
                        borderRadius: BorderRadius.circular(5),
                      ),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            selectedSymbol,
                            style: const TextStyle(
                              color: AppColors.textPrimary,
                              fontSize: 18,
                              fontWeight: FontWeight.bold,
                            ),
                          ),
                          const SizedBox(height: 8),
                          Text(
                            NumberFormat.currency(
                              symbol: '\$',
                              decimalDigits: 2,
                            ).format(selectedAsset!.currentPrice),
                            style: const TextStyle(
                              color: AppColors.textPrimary,
                              fontSize: 24,
                              fontWeight: FontWeight.bold,
                            ),
                          ),
                        ],
                      ),
                    ),
                    const SizedBox(height: 16),
                  ],

                  // Trade Form
                  Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: AppColors.secondaryBg,
                      borderRadius: BorderRadius.circular(5),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Text(
                          l10n.desktopOrderEntry,
                          style: const TextStyle(
                            color: AppColors.textPrimary,
                            fontSize: 16,
                            fontWeight: FontWeight.bold,
                          ),
                        ),
                        const SizedBox(height: 12),
                        Row(
                          children: [
                            Expanded(
                              child: ElevatedButton(
                                onPressed: canTrade ? onBuy : null,
                                style: ElevatedButton.styleFrom(
                                  backgroundColor: AppColors.gain,
                                ),
                                child: Text(l10n.desktopPreviewBuy),
                              ),
                            ),
                            const SizedBox(width: 12),
                            Expanded(
                              child: OutlinedButton(
                                onPressed: canTrade ? onSell : null,
                                child: Text(l10n.desktopPreviewSell),
                              ),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
