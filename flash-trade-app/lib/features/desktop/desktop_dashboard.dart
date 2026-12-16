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
import '../../features/portfolio/providers/live_portfolio_provider.dart';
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
    required PositionResponse? selectedPosition,
    required String estimatedAmount,
    required bool isSelectedSymbolInWatchlist,
    required AsyncValue<List<PositionResponse>> positionsAsync,
    required AsyncValue<List<OrderResponse>> ordersAsync,
    required AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync,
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
            const SizedBox(width: 2),
            Flexible(
              flex: 78,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Expanded(
                    flex: 2,
                    child: _QuoteAndTradeRow(
                      selectedSymbol: selectedSymbol,
                      selectedPosition: selectedPosition,
                      estimatedAmount: estimatedAmount,
                      isInWatchlist: isSelectedSymbolInWatchlist,
                      onAddToWatchlist: _addSelectedSymbolToWatchlist,
                      onBuy: () => _openTrade('BUY'),
                      onSell: () => _openTrade('SELL'),
                    ),
                  ),
                  const SizedBox(height: 2),
                  Expanded(
                    flex: 1,
                    child: _BottomCardsRow(
                      positionsAsync: positionsAsync,
                      ordersAsync: ordersAsync,
                      syncStatusAsync: syncStatusAsync,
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
          selectedPosition: selectedPosition,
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
    final accountStatus = ref.watch(currentAccountBoundProvider);
    final accountBound =
        !accountStatus.isLoading &&
        !accountStatus.hasError &&
        accountStatus.valueOrNull == true;
    if (accountBound) {
      ref.listen(portfolioSyncStatusProvider, (previous, next) {
        final previousStatus = previous?.valueOrNull;
        final currentStatus = next.valueOrNull;
        if (currentStatus == null) return;
        final orderSyncCompleted =
            previousStatus?.orders.isRunning == true &&
            !currentStatus.orders.isRunning;
        final initialSnapshotAvailable =
            previous == null &&
            !currentStatus.isRunning &&
            (currentStatus.orders.lastSuccessAt != null ||
                currentStatus.positions.lastSuccessAt != null);
        final isTastytrade =
            currentStatus.brokerName.toUpperCase() == 'TASTYTRADE';
        if (!isTastytrade && (orderSyncCompleted || initialSnapshotAvailable)) {
          ref.invalidate(ordersProvider);
        }
      });
    }

    final positionsAsync = accountBound
        ? ref.watch(livePositionsProvider)
        : const AsyncData<List<PositionResponse>>([]);
    final ordersAsync = accountBound
        ? ref.watch(ordersProvider)
        : const AsyncData<List<OrderResponse>>([]);
    final syncStatusAsync = accountBound
        ? ref.watch(portfolioSyncStatusProvider)
        : const AsyncLoading<PortfolioSyncStatusResponse>();
    final suggestionsAsync = _searchQuery.isNotEmpty
        ? ref.watch(stockSearchProvider(_searchQuery))
        : const AsyncValue.data(<StockSuggestion>[]);

    final watchlistAsync = ref.watch(watchlistProvider);
    final marketQuotesAsync = ref.watch(marketQuotesProvider);
    final selectedSymbol = _selectedSymbol.isNotEmpty
        ? _selectedSymbol
        : positionsAsync.maybeWhen(
            data: (positions) =>
                positions.isNotEmpty ? positions.first.symbol : '',
            orElse: () => '',
          );
    final selectedPosition = positionsAsync.maybeWhen(
      data: (positions) => positions
          .where((position) => position.symbol == selectedSymbol)
          .cast<PositionResponse?>()
          .firstWhere((position) => position != null, orElse: () => null),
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
          const SizedBox(height: 2),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Expanded(
                  child: _buildViewContent(
                    view: _currentView,
                    selectedSymbol: selectedSymbol,
                    selectedPosition: selectedPosition,
                    estimatedAmount: estimatedAmount,
                    isSelectedSymbolInWatchlist: isSelectedSymbolInWatchlist,
                    positionsAsync: positionsAsync,
                    ordersAsync: ordersAsync,
                    syncStatusAsync: syncStatusAsync,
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
                const SizedBox(height: 2),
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
        if (items.isEmpty) return const SizedBox.shrink();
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
                            radius: 12,
                            borderRadius: BorderRadius.circular(5),
                            splashColor: AppColors.accent.withValues(
                              alpha: 0.15,
                            ),
                            child: Container(
                              width: 32,
                              height: 32,
                              decoration: BoxDecoration(
                                color: AppColors.secondaryBg,
                                borderRadius: BorderRadius.circular(5),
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
      loading: () => const SizedBox.shrink(),
      error: (_, _) => const SizedBox.shrink(),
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
    final filtered = (watchlistAsync.valueOrNull ?? const <WatchlistItem>[])
        .where(
          (item) =>
              searchQuery.isEmpty ||
              item.symbol.toUpperCase().contains(searchQuery.toUpperCase()) ||
              item.companyName.toLowerCase().contains(
                searchQuery.toLowerCase(),
              ),
        )
        .toList();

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
          if (filtered.isNotEmpty) ...[
            const SizedBox(height: 10),
            const _WatchListHeader(),
            const SizedBox(height: 8),
            Expanded(
              child: SingleChildScrollView(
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
              ),
            ),
          ],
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
    required this.selectedPosition,
    required this.estimatedAmount,
    required this.isInWatchlist,
    required this.onAddToWatchlist,
    required this.onBuy,
    required this.onSell,
  });

  final String selectedSymbol;
  final PositionResponse? selectedPosition;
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
            position: selectedPosition,
            isInWatchlist: isInWatchlist,
            onAddToWatchlist: onAddToWatchlist,
          ),
        ),
        const SizedBox(width: 2),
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
    required this.position,
    required this.isInWatchlist,
    required this.onAddToWatchlist,
  });

  final String selectedSymbol;
  final PositionResponse? position;
  final bool isInWatchlist;
  final VoidCallback onAddToWatchlist;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final symbol = selectedSymbol.isNotEmpty ? selectedSymbol : '未选择股票';
    final currentPosition = position;
    final currency = NumberFormat.currency(symbol: '\$', decimalDigits: 2);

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
                  if (currentPosition != null) ...[
                    const SizedBox(height: 5),
                    Row(
                      crossAxisAlignment: CrossAxisAlignment.end,
                      children: [
                        Text(
                          currency.format(currentPosition.currentPrice),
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
                              '${currentPosition.unrealizedPnlRate >= 0 ? '+' : ''}${(currentPosition.unrealizedPnlRate * 100).toStringAsFixed(2)}%',
                              style: TextStyle(
                                color: currentPosition.unrealizedPnlRate >= 0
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
                      children: [
                        _StatItem(
                          label: '持仓未实现盈亏',
                          value: currency.format(currentPosition.unrealizedPnl),
                        ),
                      ],
                    ),
                  ],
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
  });

  final AsyncValue<List<PositionResponse>> positionsAsync;
  final AsyncValue<List<OrderResponse>> ordersAsync;
  final AsyncValue<PortfolioSyncStatusResponse> syncStatusAsync;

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
        const SizedBox(width: 2),
        Flexible(
          flex: 38,
          child: _OrdersPanel(
            ordersAsync: ordersAsync,
            syncStatusAsync: syncStatusAsync,
          ),
        ),
        const SizedBox(width: 2),
        Flexible(
          flex: 28,
          child: _AccountSummaryPanel(positionsAsync: positionsAsync),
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
    if (!_isAccountBound(ref.read(currentAccountBoundProvider))) {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(const SnackBar(content: Text('账户状态未确认，交易已禁用')));
      return;
    }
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
        _recheckAccountBindingAfterNotFound(exception);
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
      _recheckAccountBindingAfterNotFound(exception);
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
        if (shouldRefresh &&
            _isAccountBound(ref.read(currentAccountBoundProvider))) {
          ref.invalidate(realtimePortfolioSnapshotProvider);
          ref.invalidate(positionsProvider);
          ref.invalidate(ordersProvider);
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

  bool _isAccountBound(AsyncValue<bool> status) =>
      !status.isLoading && !status.hasError && status.valueOrNull == true;

  void _recheckAccountBindingAfterNotFound(DioException exception) {
    recheckCurrentAccountAfterNotFound(
      exception,
      recheck: () {
        ref.read(currentAccountBindingRecoveryProvider.notifier).state = true;
        ref.invalidate(currentAccountBoundProvider);
      },
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final positions =
        widget.positionsAsync.valueOrNull ?? const <PositionResponse>[];
    final hasPositions = positions.isNotEmpty;
    final accountBound = _isAccountBound(
      ref.watch(currentAccountBoundProvider),
    );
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
              if (supportsCloseAll && hasPositions)
                FilledButton.icon(
                  onPressed: _isClosingAll || !accountBound
                      ? null
                      : _closeAllPositions,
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
          if (hasPositions) ...[
            _PortfolioSnapshotNotice(syncStatusAsync: widget.syncStatusAsync),
            const SizedBox(height: 5),
            const _PositionHeader(),
            const SizedBox(height: 5),
          ],
          Expanded(
            child: widget.positionsAsync.when(
              loading: () => const SizedBox.shrink(),
              error: (_, _) => const SizedBox.shrink(),
              data: (positions) {
                if (positions.isEmpty) return const SizedBox.shrink();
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
          if (hasPositions) ...[
            const SizedBox(height: 5),
            Text(
              '${l10n.desktopTotalMarketValue}: ${NumberFormat.currency(symbol: '\$', decimalDigits: 0).format(positions.fold(0.0, (sum, item) => sum + item.marketValue))}',
              style: const TextStyle(
                color: AppColors.textSecondary,
                fontSize: 12,
              ),
            ),
          ],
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
    final hasOrders = ordersAsync.valueOrNull?.isNotEmpty ?? false;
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
          if (hasOrders) ...[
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
          ],
          Expanded(
            child: ordersAsync.when(
              skipLoadingOnRefresh: true,
              skipLoadingOnReload: true,
              skipError: true,
              loading: () => const SizedBox.shrink(),
              error: (_, _) => const SizedBox.shrink(),
              data: (orders) {
                if (orders.isEmpty) return const SizedBox.shrink();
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
  const _AccountSummaryPanel({required this.positionsAsync});

  final AsyncValue<List<PositionResponse>> positionsAsync;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final positions = positionsAsync.valueOrNull ?? const <PositionResponse>[];
    final hasPositions = positions.isNotEmpty;
    final totalValue = positions.fold(
      0.0,
      (sum, position) => sum + position.marketValue,
    );
    final totalPnl = positions.fold(
      0.0,
      (sum, position) => sum + position.unrealizedPnl,
    );
    final currency = NumberFormat.currency(symbol: '\$', decimalDigits: 0);
    final pnlColor = totalPnl >= 0 ? AppColors.gain : AppColors.loss;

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
            if (hasPositions) ...[
              const SizedBox(height: 5),
              _AccountMetric(
                label: l10n.desktopTotalMarketValue,
                value: currency.format(totalValue),
              ),
              const SizedBox(height: 5),
              _AccountMetric(
                label: '持仓未实现盈亏',
                value:
                    '${totalPnl >= 0 ? '+' : ''}${NumberFormat.currency(symbol: '\$', decimalDigits: 2).format(totalPnl)}',
                valueColor: pnlColor,
              ),
            ],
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
    final hasPositions = positionsAsync.valueOrNull?.isNotEmpty ?? false;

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
          if (hasPositions) ...[
            _PortfolioSnapshotNotice(syncStatusAsync: syncStatusAsync),
            const SizedBox(height: 16),
          ],
          Expanded(
            child: positionsAsync.when(
              loading: () => const SizedBox.shrink(),
              error: (_, _) => const SizedBox.shrink(),
              data: (positions) {
                if (positions.isEmpty) return const SizedBox.shrink();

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
    final hasOrders = ordersAsync.valueOrNull?.isNotEmpty ?? false;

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
          if (hasOrders) ...[
            _PortfolioSnapshotNotice(
              syncStatusAsync: syncStatusAsync,
              showOrders: true,
            ),
            const SizedBox(height: 16),
          ],
          Expanded(
            child: ordersAsync.when(
              skipLoadingOnRefresh: true,
              skipLoadingOnReload: true,
              skipError: true,
              loading: () => const SizedBox.shrink(),
              error: (_, _) => const SizedBox.shrink(),
              data: (orders) {
                if (orders.isEmpty) return const SizedBox.shrink();

                return SingleChildScrollView(
                  child: DataTable(
                    columns: const [
                      DataColumn(label: Text('股票代码')),
                      DataColumn(label: Text('方向')),
                      DataColumn(label: Text('状态')),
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
    return syncStatusAsync.when(
      loading: () => const SizedBox.shrink(),
      error: (_, _) => const SizedBox.shrink(),
      data: (status) {
        final state = showOrders ? status.orders : status.positions;
        final message = switch (state.status) {
          'RUNNING' || 'NOT_SYNCED' => null,
          'FAILED' when state.lastSuccessAt != null =>
            AppLocalizations.of(context).portfolioSnapshotSyncFailedAt(
              state.lastSuccessAt!.replaceFirst('T', ' '),
            ),
          'FAILED' => AppLocalizations.of(context).portfolioSnapshotSyncFailed,
          'SUCCESS' when state.lastSuccessAt != null =>
            AppLocalizations.of(context).portfolioSnapshotUpdatedAt(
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
    required this.selectedPosition,
    required this.estimatedAmount,
    required this.onBuy,
    required this.onSell,
  });

  final String selectedSymbol;
  final PositionResponse? selectedPosition;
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
                  if (selectedPosition != null) ...[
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
                            ).format(selectedPosition!.currentPrice),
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
