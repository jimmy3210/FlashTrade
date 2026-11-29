import 'dart:math';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/constants/app_colors.dart';
import '../../orders/domain/models.dart';
import '../../orders/providers/orders_provider.dart';
import '../../portfolio/domain/models.dart';
import '../../portfolio/providers/portfolio_provider.dart';
import '../../stock/domain/stock_suggestion.dart';
import '../../stock/providers/stock_provider.dart';
import '../../watchlist/domain/market_quote.dart';
import '../../watchlist/domain/watchlist_item.dart';
import '../../watchlist/providers/watchlist_provider.dart';
import '../providers/trade_provider.dart';

class QuickTradeWorkspaceScreen extends ConsumerStatefulWidget {
  const QuickTradeWorkspaceScreen({super.key});

  @override
  ConsumerState<QuickTradeWorkspaceScreen> createState() =>
      _QuickTradeWorkspaceScreenState();
}

class _QuickTradeWorkspaceScreenState
    extends ConsumerState<QuickTradeWorkspaceScreen> {
  static final _secureRandom = Random.secure();
  final _watchlistSearch = TextEditingController();
  final _symbolController = TextEditingController();
  final _quantityController = TextEditingController();
  final _buyLimitController = TextEditingController();
  final _sellLimitController = TextEditingController();
  final _modifySymbolController = TextEditingController();
  final _modifyPriceController = TextEditingController();
  final _modifyQuantityController = TextEditingController();
  final _ordersScrollController = ScrollController();
  final _positionsScrollController = ScrollController();
  AsyncValue<List<OrderResponse>> _ordersState = const AsyncLoading();
  AsyncValue<List<PositionResponse>> _positionsState = const AsyncLoading();
  AsyncValue<List<AssetViewResponse>> _assetViewState = const AsyncLoading();
  AsyncValue<List<WatchlistItem>> _watchlistState = const AsyncLoading();
  AsyncValue<Map<String, MarketQuote>> _quotesState = const AsyncLoading();

  String _selectedSymbol = '';
  String _orderFilter = 'OPEN';
  String _watchlistFilter = '';
  OrderResponse? _editingOrder;
  String _modifyOrderType = 'LIMIT';
  String _modifyTimeInForce = 'DAY';
  bool _isSubmitting = false;
  final Set<String> _addingSymbols = {};

  @override
  void initState() {
    super.initState();
    _watchlistSearch.addListener(_onWatchlistSearchChanged);
  }

  @override
  void dispose() {
    _watchlistSearch
      ..removeListener(_onWatchlistSearchChanged)
      ..dispose();
    _symbolController.dispose();
    _quantityController.dispose();
    _buyLimitController.dispose();
    _sellLimitController.dispose();
    _modifySymbolController.dispose();
    _modifyPriceController.dispose();
    _modifyQuantityController.dispose();
    _ordersScrollController.dispose();
    _positionsScrollController.dispose();
    super.dispose();
  }

  void _onWatchlistSearchChanged() {
    setState(
      () => _watchlistFilter = _watchlistSearch.text.trim().toUpperCase(),
    );
  }

  bool _isInWatchlist(String symbol) =>
      (_watchlistState.valueOrNull ?? const <WatchlistItem>[]).any(
        (item) => item.symbol.toUpperCase() == symbol.toUpperCase(),
      );

  Future<void> _addToWatchlist(String symbol) async {
    final normalizedSymbol = symbol.trim().toUpperCase();
    if (normalizedSymbol.isEmpty ||
        _isInWatchlist(normalizedSymbol) ||
        _addingSymbols.contains(normalizedSymbol)) {
      return;
    }

    setState(() => _addingSymbols.add(normalizedSymbol));
    try {
      await ref
          .read(watchlistRepositoryProvider)
          .addToWatchlist(normalizedSymbol);
      if (!mounted) return;
      ref.invalidate(watchlistProvider);
      _showNotice('$normalizedSymbol 已添加到自选股');
    } on DioException catch (exception) {
      if (mounted) {
        _showNotice(_responseMessage(exception, '添加自选股失败，请稍后重试'));
      }
    } finally {
      if (mounted) setState(() => _addingSymbols.remove(normalizedSymbol));
    }
  }

  List<OrderResponse> get _visibleOrders {
    final orders = _ordersState.valueOrNull ?? const <OrderResponse>[];
    return orders.where((order) {
      switch (_orderFilter) {
        case 'OPEN':
          return order.status == 'PENDING' ||
              order.status == 'PARTIALLY_FILLED' ||
              order.status == 'UNKNOWN' ||
              order.status == 'REJECTED';
        case 'FILLED':
          return order.status == 'FILLED';
        case 'CANCELLED':
          return order.status == 'CANCELLED';
        case 'REJECTED':
          return order.status == 'REJECTED';
        default:
          return true;
      }
    }).toList();
  }

  List<_PositionRow> get _positionRows {
    final assetViews = _assetViewState.valueOrNull;
    if (assetViews != null) {
      return assetViews
          .where((asset) => asset.quantity != 0)
          .map(
            (asset) => _PositionRow(
              symbol: asset.symbol,
              quantity: asset.quantity,
              averageCost:
                  asset.averageCost ??
                  (asset.quantity == 0
                      ? 0
                      : asset.costValue / asset.quantity.abs()),
              currentPrice: asset.currentPrice,
              unrealizedPnl: asset.unrealizedPnl,
              realizedPnl: asset.realizedPnl,
              totalPnl: asset.totalPnl,
              totalQuantity: asset.totalQuantity,
            ),
          )
          .toList();
    }
    return (_positionsState.valueOrNull ?? const <PositionResponse>[])
        .map(
          (position) => _PositionRow(
            symbol: position.symbol,
            quantity: position.quantity,
            averageCost: position.averageCost,
            currentPrice: position.currentPrice,
            unrealizedPnl: position.unrealizedPnl,
          ),
        )
        .toList();
  }

  void _selectQuote(WatchlistItem quote) {
    setState(() {
      _selectedSymbol = quote.symbol;
      _symbolController.text = quote.symbol;
    });
    ref.read(tradeFormProvider.notifier).setSymbol(quote.symbol);
  }

  bool _applySymbolInput() {
    final symbol = _symbolController.text.trim().toUpperCase();
    if (!RegExp(r'^[A-Z0-9][A-Z0-9._-]{0,19}$').hasMatch(symbol)) {
      _showNotice('请输入有效的股票代码');
      return false;
    }
    setState(() => _selectedSymbol = symbol);
    _symbolController.text = symbol;
    ref.read(tradeFormProvider.notifier).setSymbol(symbol);
    return true;
  }

  Future<void> _runQuickAction(String side, String orderType) async {
    if (!_applySymbolInput()) return;
    await _submitOrder(side, orderType);
  }

  void _showNotice(String message) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  String _responseMessage(DioException exception, String fallback) {
    final response = exception.response?.data;
    final message = response is Map ? response['message'] : null;
    return message is String && message.isNotEmpty ? message : fallback;
  }

  Future<bool> _confirmAction({
    required String title,
    required String details,
    required String actionLabel,
  }) async {
    return await showDialog<bool>(
          context: context,
          builder: (context) => AlertDialog(
            title: Text(title),
            content: SizedBox(
              width: 460,
              child: SingleChildScrollView(child: SelectableText(details)),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(context, false),
                child: const Text('返回'),
              ),
              FilledButton(
                onPressed: () => Navigator.pop(context, true),
                child: Text(actionLabel),
              ),
            ],
          ),
        ) ??
        false;
  }

  Future<void> _submitOrder(String side, String orderType) async {
    if (_isSubmitting) return;
    final quantity = int.tryParse(_quantityController.text.trim());
    if (quantity == null || quantity < 1) {
      _showNotice('请输入有效数量');
      return;
    }
    final limitPriceText = side == 'BUY'
        ? _buyLimitController.text
        : _sellLimitController.text;
    final price = orderType == 'LIMIT'
        ? double.tryParse(limitPriceText.trim())
        : null;
    if (orderType == 'LIMIT' && (price == null || price <= 0)) {
      _showNotice('请输入有效限价');
      return;
    }
    if (_selectedSymbol.isEmpty) {
      _showNotice('请输入股票代码');
      return;
    }

    final sideLabel = side == 'BUY' ? '买入' : '卖出';
    final orderLabel = orderType == 'MARKET'
        ? '市价'
        : '限价 ${price!.toStringAsFixed(2)}';
    final confirmed = await _confirmAction(
      title: '确认提交订单',
      details:
          '$sideLabel $_selectedSymbol\n'
          '数量：$quantity\n'
          '类型：$orderLabel\n有效期：DAY\n'
          '开平仓由后端依据券商当前持仓判断；跨仓时先平仓，受理后再提交剩余部分。',
      actionLabel: '确认提交',
    );
    if (!confirmed || !mounted) return;

    setState(() => _isSubmitting = true);
    final notifier = ref.read(tradeFormProvider.notifier);
    notifier
      ..setSymbol(_selectedSymbol)
      ..setSide(side)
      ..setOrderType(orderType)
      ..setQuantity(quantity.toString())
      ..setPrice(price?.toString() ?? '');
    try {
      final submitted = await notifier.submitOrder();
      if (!mounted) return;
      if (submitted) {
        _quantityController.clear();
        _buyLimitController.clear();
        _sellLimitController.clear();
        _invalidateTradingData();
        _showNotice('订单请求已提交，请核对订单状态');
      } else {
        _invalidateTradingData();
        final message = ref.read(tradeFormProvider).errorMessage;
        _showNotice(message ?? '订单结果未确认，请核对订单状态后再操作');
      }
    } finally {
      if (mounted) setState(() => _isSubmitting = false);
    }
  }

  Future<void> _resolvePendingOrder() async {
    final confirmed = await _confirmAction(
      title: '确认订单状态已核实',
      details: '请先在券商端查询该订单。只有确认原请求已查清且不会重复执行后，才能解除下单保护；此操作不会撤销或重发订单。',
      actionLabel: '我已核对，解除保护',
    );
    if (!confirmed || !mounted) return;

    final resolved = await ref
        .read(tradeFormProvider.notifier)
        .confirmPendingOrderReconciled();
    if (!mounted) return;
    final formState = ref.read(tradeFormProvider);
    if (resolved &&
        !formState.hasUnconfirmedOrder &&
        !formState.pendingOrderStorageUnavailable) {
      _showNotice('本地下单保护已解除，可以重新下单');
    } else {
      _showNotice(formState.errorMessage ?? '仍有订单状态未核实，请勿重复提交');
    }
  }

  Future<void> _retryPendingOrderRecovery() async {
    await ref.read(tradeFormProvider.notifier).refreshPendingOrder();
    if (!mounted) return;
    final formState = ref.read(tradeFormProvider);
    _showNotice(
      formState.pendingOrderStorageUnavailable
          ? formState.errorMessage ?? '安全存储仍不可用，请稍后重试'
          : formState.hasUnconfirmedOrder
          ? '仍有未核实订单，请先查询券商订单状态'
          : '待核对订单状态已恢复',
    );
  }

  void _editOrder(OrderResponse order) {
    setState(() {
      _editingOrder = order;
      _modifySymbolController.text = order.symbol;
      _modifyPriceController.text = order.price?.toString() ?? '';
      _modifyQuantityController.text = order.quantity.toString();
      _modifyOrderType = (order.orderType ?? '').toUpperCase();
      _modifyTimeInForce = (order.timeInForce ?? 'DAY').toUpperCase();
    });
    _showNotice('已载入订单信息；改单仅支持调整订单价格');
  }

  bool get _canReplaceEditingOrder {
    final order = _editingOrder;
    return !_isSubmitting &&
        order != null &&
        order.externalOrderId.isNotEmpty &&
        order.brokerName == 'TASTYTRADE' &&
        (order.status == 'PENDING' || order.status == 'PARTIALLY_FILLED') &&
        (order.orderType ?? '').toUpperCase() == 'LIMIT' &&
        order.positionEffect != null &&
        order.quantity == order.quantity.truncateToDouble();
  }

  Future<void> _replaceOrder() async {
    if (_isSubmitting) return;
    final order = _editingOrder;
    if (order == null || order.externalOrderId.isEmpty) {
      _showNotice('请先选择一笔可改单的订单');
      return;
    }
    if (order.brokerName != 'TASTYTRADE' ||
        _modifyOrderType != 'LIMIT' ||
        order.positionEffect == null ||
        order.quantity != order.quantity.truncateToDouble() ||
        (order.status != 'PENDING' && order.status != 'PARTIALLY_FILLED')) {
      _showNotice('该订单不支持改单');
      return;
    }
    final price = double.tryParse(_modifyPriceController.text.trim());
    if (price == null || price <= 0) {
      _showNotice('请输入有效限价，订单未发送');
      return;
    }

    final confirmed = await _confirmAction(
      title: '确认改单',
      details:
          '${order.symbol} ${order.side} ${order.positionEffect} · '
          '${order.quantity} 股\n'
          '订单号：${order.externalOrderId}\n'
          '新限价：${price.toStringAsFixed(2)}',
      actionLabel: '确认改单',
    );
    if (!confirmed || !mounted) return;
    setState(() => _isSubmitting = true);
    try {
      await ref
          .read(ordersRepositoryProvider)
          .replaceOrder(
            order.externalOrderId,
            symbol: order.symbol,
            side: order.side,
            positionEffect: order.positionEffect!,
            orderType: 'LIMIT',
            quantity: order.quantity.toInt(),
            timeInForce: _modifyTimeInForce,
            limitPrice: price,
          );
      if (!mounted) return;
      _invalidateTradingData();
      _showNotice('改单请求已提交；最终状态尚待核对');
    } on DioException catch (exception) {
      if (!mounted) return;
      _showNotice(_responseMessage(exception, '改单结果未确认，请刷新订单状态'));
    } finally {
      if (mounted) setState(() => _isSubmitting = false);
    }
  }

  Future<void> _cancelOrder(OrderResponse order) async {
    if (_isSubmitting) return;
    if (order.externalOrderId.isEmpty) {
      _showNotice('该订单缺少券商订单号，无法发送撤单请求');
      return;
    }
    final confirmed = await _confirmAction(
      title: '确认撤单',
      details:
          '${order.symbol} ${order.side} ${order.positionEffect ?? ''} · '
          '${order.quantity} 股\n订单号：${order.externalOrderId}',
      actionLabel: '确认撤单',
    );
    if (!confirmed || !mounted) return;
    setState(() => _isSubmitting = true);
    try {
      await ref
          .read(ordersRepositoryProvider)
          .cancelOrder(order.externalOrderId);
      if (!mounted) return;
      _invalidateTradingData();
      _showNotice('撤单请求已提交，请核对订单状态');
    } on DioException catch (exception) {
      if (!mounted) return;
      _showNotice(_responseMessage(exception, '撤单结果未确认，请刷新订单状态'));
    } finally {
      if (mounted) setState(() => _isSubmitting = false);
    }
  }

  Future<void> _cancelAllOrders() async {
    if (_isSubmitting) return;
    final openOrders = (_ordersState.valueOrNull ?? const <OrderResponse>[])
        .where(
          (order) =>
              (order.status == 'PENDING' ||
                  order.status == 'PARTIALLY_FILLED' ||
                  order.status == 'UNKNOWN') &&
              order.externalOrderId.isNotEmpty,
        )
        .toList();
    if (openOrders.isEmpty) {
      _showNotice('没有可撤销的未完成订单');
      return;
    }
    final confirmed = await _confirmAction(
      title: '批量撤单确认',
      details: openOrders
          .map(
            (order) =>
                '${order.symbol} ${order.side} ${order.quantity} 股 · ${order.externalOrderId}',
          )
          .join('\n'),
      actionLabel: '逐笔提交撤单',
    );
    if (!confirmed || !mounted) return;

    setState(() => _isSubmitting = true);
    var cancelled = 0;
    String? failureMessage;
    try {
      for (final order in openOrders) {
        try {
          await ref
              .read(ordersRepositoryProvider)
              .cancelOrder(order.externalOrderId);
          cancelled++;
        } on DioException catch (exception) {
          failureMessage = _responseMessage(
            exception,
            '第 ${cancelled + 1} 笔撤单结果未确认；后续请求未发送',
          );
          break;
        }
      }
    } finally {
      if (mounted) setState(() => _isSubmitting = false);
    }
    if (!mounted) return;
    _invalidateTradingData();
    _showNotice(
      failureMessage == null
          ? '已提交 $cancelled/${openOrders.length} 笔撤单请求，请刷新核对状态'
          : '已提交 $cancelled/${openOrders.length} 笔撤单请求；$failureMessage',
    );
  }

  Future<void> _closeAllPositions() async {
    if (_isSubmitting) return;
    final clientOperationId = List<int>.generate(
      16,
      (_) => _secureRandom.nextInt(256),
    ).map((byte) => byte.toRadixString(16).padLeft(2, '0')).join();
    setState(() => _isSubmitting = true);
    try {
      final repository = ref.read(tradeRepositoryProvider);
      final preview = await repository.previewCloseAllPositions(
        clientOperationId: clientOperationId,
      );
      if (!mounted) return;
      if (preview.orders.isEmpty) {
        _showNotice('当前账户没有可平仓持仓');
        return;
      }
      final confirmed = await _confirmAction(
        title: '高风险：确认一键平仓',
        details: preview.orders
            .map(
              (order) =>
                  '${order.symbol} ${order.side} ${order.positionEffect} '
                  '${order.quantity} · ${order.orderType}/${order.timeInForce}',
            )
            .join('\n'),
        actionLabel: '确认提交 ${preview.orders.length} 笔平仓订单',
      );
      if (!confirmed || !mounted) return;

      final execution = await repository.executeCloseAllPositions(
        clientOperationId: preview.clientOperationId,
        snapshotFingerprint: preview.snapshotFingerprint,
      );
      if (!mounted) return;
      _invalidateTradingData();
      await showDialog<void>(
        context: context,
        builder: (context) => AlertDialog(
          title: Text(execution.allAccepted ? '平仓订单已提交' : '平仓结果需核对'),
          content: SizedBox(
            width: 460,
            child: ListView(
              shrinkWrap: true,
              children: execution.results
                  .map(
                    (result) => Padding(
                      padding: const EdgeInsets.symmetric(vertical: 5),
                      child: Text(
                        '${result.symbol} ${result.side} ${result.quantity} · '
                        '${_closeResultStatus(result.status)}'
                        '${result.message == null ? '' : '\n${result.message}'}',
                      ),
                    ),
                  )
                  .toList(),
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('关闭'),
            ),
          ],
        ),
      );
    } on DioException catch (exception) {
      if (!mounted) return;
      _showNotice(_responseMessage(exception, '平仓请求未确认，请刷新核对状态'));
    } on FormatException catch (exception) {
      if (!mounted) return;
      _showNotice('平仓响应无法核对：${exception.message}');
    } finally {
      if (mounted) setState(() => _isSubmitting = false);
    }
  }

  String _closeResultStatus(String status) => switch (status) {
    'ACCEPTED' => '券商已受理（未确认成交）',
    'REJECTED' => '未受理',
    'UNKNOWN' => '结果未确认',
    'NOT_SUBMITTED' => '未提交',
    _ => '状态未知',
  };

  void _invalidateTradingData() {
    ref
      ..invalidate(ordersProvider)
      ..invalidate(positionsProvider)
      ..invalidate(assetViewProvider)
      ..invalidate(watchlistProvider)
      ..invalidate(marketQuotesProvider);
  }

  Future<void> _refreshAll() async {
    ref
      ..invalidate(ordersProvider)
      ..invalidate(positionsProvider)
      ..invalidate(assetViewProvider)
      ..invalidate(watchlistProvider)
      ..invalidate(marketQuotesProvider);
    try {
      await Future.wait([
        ref.read(ordersProvider.future),
        ref.read(positionsProvider.future),
        ref.read(assetViewProvider.future),
        ref.read(watchlistProvider.future),
      ]);
    } on DioException catch (exception) {
      if (mounted) _showNotice(_responseMessage(exception, '刷新失败，请稍后重试'));
    }
  }

  MarketQuote? _quoteFor(String symbol) {
    final liveQuote = _quotesState.valueOrNull?[symbol.toUpperCase()];
    final watchlistQuote =
        (_watchlistState.valueOrNull ?? const <WatchlistItem>[])
            .where((item) => item.symbol.toUpperCase() == symbol.toUpperCase())
            .firstOrNull;
    if (liveQuote == null && watchlistQuote == null) return null;
    return MarketQuote(
      symbol: symbol,
      lastPrice: liveQuote?.lastPrice ?? watchlistQuote?.lastPrice,
      bidPrice: liveQuote?.bidPrice ?? watchlistQuote?.bidPrice,
      askPrice: liveQuote?.askPrice ?? watchlistQuote?.askPrice,
      timestamp: liveQuote?.timestamp,
    );
  }

  @override
  Widget build(BuildContext context) {
    _ordersState = ref.watch(ordersProvider);
    _positionsState = ref.watch(positionsProvider);
    _assetViewState = ref.watch(assetViewProvider);
    _watchlistState = ref.watch(watchlistProvider);
    _quotesState = ref.watch(marketQuotesProvider);
    final formState = ref.watch(tradeFormProvider);
    final orderEntryBlocked =
        _isSubmitting ||
        formState.isLoading ||
        formState.isRestoringPendingOrder ||
        formState.hasUnconfirmedOrder ||
        formState.pendingOrderStorageUnavailable;
    if (_selectedSymbol.isEmpty &&
        (_watchlistState.valueOrNull?.isNotEmpty ?? false)) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || _selectedSymbol.isNotEmpty) return;
        _selectQuote(_watchlistState.valueOrNull!.first);
      });
    }

    return Scaffold(
      backgroundColor: AppColors.primaryBg,
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(8),
          child: LayoutBuilder(
            builder: (context, constraints) {
              if (constraints.maxWidth < 800) {
                return _buildMobileLayout(orderEntryBlocked: orderEntryBlocked);
              }
              return _buildDesktopLayout(orderEntryBlocked: orderEntryBlocked);
            },
          ),
        ),
      ),
    );
  }

  Widget _buildDesktopLayout({required bool orderEntryBlocked}) {
    return Row(
      children: [
        Expanded(
          flex: 22,
          child: _TradePanel(title: '自选股', child: _buildWatchlist()),
        ),
        const SizedBox(width: 8),
        Expanded(
          flex: 78,
          child: Column(
            children: [
              Expanded(
                flex: 64,
                child: Row(
                  children: [
                    Expanded(flex: 58, child: _buildOrdersPanel()),
                    const SizedBox(width: 8),
                    Expanded(
                      flex: 42,
                      child: Column(
                        children: [
                          Expanded(
                            flex: 50,
                            child: _buildOrderTicket(
                              orderEntryBlocked: orderEntryBlocked,
                            ),
                          ),
                          const SizedBox(height: 6),
                          Expanded(flex: 50, child: _changeOrderPanel()),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 8),
              Expanded(flex: 46, child: _buildPositionsPanel()),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildMobileLayout({required bool orderEntryBlocked}) {
    return RefreshIndicator(
      onRefresh: _refreshAll,
      child: ListView(
        children: [
          SizedBox(height: 250, child: _watchlistPanel()),
          const SizedBox(height: 8),
          SizedBox(height: 360, child: _ordersPanel()),
          const SizedBox(height: 8),
          SizedBox(
            height: 310,
            child: _orderTicketPanel(orderEntryBlocked: orderEntryBlocked),
          ),
          const SizedBox(height: 8),
          SizedBox(height: 230, child: _changeOrderPanel()),
          const SizedBox(height: 8),
          SizedBox(height: 330, child: _positionsPanel()),
        ],
      ),
    );
  }

  Widget _watchlistPanel() =>
      _TradePanel(title: '自选股', child: _buildWatchlist());

  Widget _ordersPanel() => _TradePanel(
    title: '订单一览',
    trailing: _orderPanelActions(),
    child: _buildOrdersTable(),
  );

  Widget _orderTicketPanel({required bool orderEntryBlocked}) =>
      _buildOrderTicket(orderEntryBlocked: orderEntryBlocked);

  Widget _changeOrderPanel() => _TradePanel(
    title: '更改订单',
    contentPadding: const EdgeInsets.fromLTRB(8, 14, 8, 0),
    child: _buildChangeOrder(),
  );

  Widget _positionsPanel() => _TradePanel(
    title: '在仓一览',
    trailing: FilledButton.icon(
      key: const ValueKey('close-all-positions-button'),
      onPressed: _isSubmitting ? null : _closeAllPositions,
      icon: const Icon(Icons.warning_amber_rounded, size: 16),
      label: const Text('一键平仓'),
      style: FilledButton.styleFrom(
        backgroundColor: AppColors.loss,
        foregroundColor: AppColors.textPrimary,
        minimumSize: const Size(112, 34),
        padding: const EdgeInsets.symmetric(horizontal: 12),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(5)),
      ),
    ),
    child: _buildPositionsTable(),
  );

  Widget _buildOrdersPanel() => _ordersPanel();

  Widget _buildOrderTicket({required bool orderEntryBlocked}) => _TradePanel(
    title: '快速下单',
    contentPadding: const EdgeInsets.fromLTRB(8, 14, 8, 0),
    child: _buildTicket(orderEntryBlocked: orderEntryBlocked),
  );

  Widget _buildPositionsPanel() => _positionsPanel();

  Widget _buildWatchlist() {
    final searchResults = _watchlistFilter.isEmpty
        ? const AsyncValue.data(<StockSuggestion>[])
        : ref.watch(stockSearchProvider(_watchlistFilter));
    return Column(
      children: [
        TextField(
          key: const ValueKey('watchlist-search-input'),
          controller: _watchlistSearch,
          style: const TextStyle(color: AppColors.textPrimary, fontSize: 14),
          decoration: InputDecoration(
            hintText: '搜索股票代码或名称',
            isDense: true,
            prefixIcon: const Icon(Icons.search, size: 18),
            suffixIcon: _watchlistFilter.isEmpty
                ? null
                : IconButton(
                    key: const ValueKey('watchlist-search-clear'),
                    tooltip: '清除搜索',
                    onPressed: _watchlistSearch.clear,
                    icon: const Icon(Icons.clear, size: 18),
                  ),
            contentPadding: const EdgeInsets.symmetric(vertical: 10),
          ),
        ),
        const SizedBox(height: 8),
        Expanded(
          child: _watchlistFilter.isNotEmpty
              ? _buildStockSearchResults(searchResults)
              : _watchlistState.when(
                  loading: () =>
                      const Center(child: CircularProgressIndicator()),
                  error: (_, _) => const Center(
                    child: Text(
                      '自选股加载失败，请刷新重试',
                      style: TextStyle(color: AppColors.loss),
                    ),
                  ),
                  data: (items) {
                    if (items.isEmpty) {
                      return const Center(
                        child: Text(
                          '暂无自选股，可搜索股票代码或名称添加',
                          style: TextStyle(color: AppColors.textSecondary),
                        ),
                      );
                    }
                    return ListView.builder(
                      itemCount: items.length,
                      itemBuilder: (context, index) {
                        final quote = items[index];
                        final marketQuote = _quoteFor(quote.symbol);
                        final selected = quote.symbol == _selectedSymbol;
                        return InkWell(
                          onTap: () => _selectQuote(quote),
                          child: Container(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 8,
                              vertical: 10,
                            ),
                            decoration: BoxDecoration(
                              color: selected
                                  ? AppColors.accent.withValues(alpha: 0.12)
                                  : Colors.transparent,
                              border: Border(
                                left: BorderSide(
                                  color: selected
                                      ? AppColors.accent
                                      : Colors.transparent,
                                  width: 2,
                                ),
                                bottom: const BorderSide(
                                  color: AppColors.border,
                                ),
                              ),
                            ),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Row(
                                  children: [
                                    Expanded(
                                      child: Text(
                                        quote.symbol,
                                        style: const TextStyle(
                                          color: AppColors.textPrimary,
                                          fontWeight: FontWeight.w600,
                                        ),
                                      ),
                                    ),
                                    Text(
                                      marketQuote?.lastPrice?.toStringAsFixed(
                                            2,
                                          ) ??
                                          '—',
                                      style: const TextStyle(
                                        color: AppColors.textPrimary,
                                        fontSize: 14,
                                      ),
                                    ),
                                  ],
                                ),
                                const SizedBox(height: 3),
                                Row(
                                  children: [
                                    Expanded(
                                      child: Text(
                                        quote.companyName.isNotEmpty
                                            ? quote.companyName
                                            : quote.exchange,
                                        overflow: TextOverflow.ellipsis,
                                        style: const TextStyle(
                                          color: AppColors.textSecondary,
                                          fontSize: 12,
                                        ),
                                      ),
                                    ),
                                    if (quote.exchange.isNotEmpty)
                                      Text(
                                        quote.exchange,
                                        style: const TextStyle(
                                          color: AppColors.textSecondary,
                                          fontSize: 12,
                                        ),
                                      ),
                                  ],
                                ),
                              ],
                            ),
                          ),
                        );
                      },
                    );
                  },
                ),
        ),
      ],
    );
  }

  Widget _buildStockSearchResults(
    AsyncValue<List<StockSuggestion>> searchResults,
  ) {
    return searchResults.when(
      loading: () => const Center(child: CircularProgressIndicator()),
      error: (_, _) => Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Text('股票搜索失败，请重试', style: TextStyle(color: AppColors.loss)),
            TextButton.icon(
              onPressed: () =>
                  ref.invalidate(stockSearchProvider(_watchlistFilter)),
              icon: const Icon(Icons.refresh),
              label: const Text('重试'),
            ),
          ],
        ),
      ),
      data: (items) {
        if (items.isEmpty) {
          return Center(
            child: Text(
              '没有找到匹配“${_watchlistSearch.text.trim()}”的股票',
              style: const TextStyle(color: AppColors.textSecondary),
            ),
          );
        }
        return ListView.separated(
          itemCount: items.length,
          separatorBuilder: (_, _) =>
              const Divider(height: 1, color: AppColors.border),
          itemBuilder: (context, index) {
            final item = items[index];
            final symbol = item.symbol.toUpperCase();
            final alreadyAdded = _isInWatchlist(symbol);
            final isAdding = _addingSymbols.contains(symbol);
            return Padding(
              padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 8),
              child: Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          symbol,
                          style: const TextStyle(
                            color: AppColors.textPrimary,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                        if (item.companyName.isNotEmpty)
                          Text(
                            item.companyName,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              color: AppColors.textSecondary,
                              fontSize: 12,
                            ),
                          ),
                      ],
                    ),
                  ),
                  if (item.exchange.isNotEmpty)
                    Padding(
                      padding: const EdgeInsets.only(right: 4),
                      child: Text(
                        item.exchange,
                        style: const TextStyle(
                          color: AppColors.textSecondary,
                          fontSize: 11,
                        ),
                      ),
                    ),
                  IconButton(
                    key: ValueKey('watchlist-add-$symbol'),
                    tooltip: alreadyAdded
                        ? '已在自选股'
                        : item.active
                        ? '添加到自选股'
                        : '该股票不可用',
                    onPressed: alreadyAdded || isAdding || !item.active
                        ? null
                        : () => _addToWatchlist(symbol),
                    icon: isAdding
                        ? const SizedBox(
                            width: 18,
                            height: 18,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : Icon(
                            alreadyAdded
                                ? Icons.favorite
                                : Icons.favorite_border,
                          ),
                  ),
                ],
              ),
            );
          },
        );
      },
    );
  }

  Widget _buildOrdersTable() {
    final orders = _visibleOrders;
    if (_ordersState.isLoading) {
      return const Center(child: CircularProgressIndicator());
    }
    if (_ordersState.hasError) {
      return const Center(
        child: Text('订单加载失败，请刷新重试', style: TextStyle(color: AppColors.loss)),
      );
    }
    if (orders.isEmpty) {
      return const Center(
        child: Text('暂无订单', style: TextStyle(color: AppColors.textSecondary)),
      );
    }
    return Scrollbar(
      controller: _ordersScrollController,
      thumbVisibility: true,
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: SingleChildScrollView(
          controller: _ordersScrollController,
          child: DataTable(
            headingRowHeight: 40,
            dataRowMinHeight: 42,
            dataRowMaxHeight: 48,
            horizontalMargin: 8,
            columnSpacing: 14,
            headingTextStyle: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 13,
              fontWeight: FontWeight.w600,
            ),
            dataTextStyle: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 13,
            ),
            columns: const [
              DataColumn(label: Text('操作')),
              DataColumn(label: Text('代码')),
              DataColumn(label: Text('价格'), numeric: true),
              DataColumn(label: Text('数量'), numeric: true),
              DataColumn(label: Text('已成交'), numeric: true),
              DataColumn(label: Text('方向')),
              DataColumn(label: Text('状态')),
            ],
            rows: orders.map((order) {
              final canManage =
                  !_isSubmitting &&
                  (order.status == 'PENDING' ||
                      order.status == 'PARTIALLY_FILLED') &&
                  order.externalOrderId.isNotEmpty;
              final canReplace =
                  canManage &&
                  order.brokerName == 'TASTYTRADE' &&
                  (order.orderType ?? '').toUpperCase() == 'LIMIT' &&
                  order.positionEffect != null &&
                  order.quantity == order.quantity.truncateToDouble();
              return DataRow(
                cells: [
                  _orderDataCell(
                    order,
                    SizedBox(
                      width: 74,
                      child: Row(
                        children: [
                          _miniAction(
                            tooltip: '改单',
                            icon: Icons.edit_outlined,
                            onPressed: canReplace
                                ? () => _editOrder(order)
                                : null,
                          ),
                          _miniAction(
                            tooltip: '撤单',
                            icon: Icons.close,
                            onPressed: canManage
                                ? () => _cancelOrder(order)
                                : null,
                            color: AppColors.loss,
                          ),
                        ],
                      ),
                    ),
                    canManage: canManage,
                  ),
                  _orderDataCell(
                    order,
                    Text(order.symbol),
                    canManage: canManage,
                  ),
                  _orderDataCell(
                    order,
                    Text(order.price?.toStringAsFixed(2) ?? '—'),
                    canManage: canManage,
                  ),
                  _orderDataCell(
                    order,
                    Text('${order.quantity}'),
                    canManage: canManage,
                  ),
                  _orderDataCell(
                    order,
                    Text(order.filledQuantity?.toString() ?? '—'),
                    canManage: canManage,
                  ),
                  _orderDataCell(
                    order,
                    Text(
                      order.side == 'BUY' ? '买入' : '卖出',
                      style: TextStyle(
                        color: order.side == 'BUY'
                            ? AppColors.gain
                            : AppColors.loss,
                      ),
                    ),
                    canManage: canManage,
                  ),
                  _orderDataCell(
                    order,
                    _statusChip(order.status),
                    canManage: canManage,
                  ),
                ],
              );
            }).toList(),
          ),
        ),
      ),
    );
  }

  DataCell _orderDataCell(
    OrderResponse order,
    Widget child, {
    required bool canManage,
  }) {
    return DataCell(
      child,
      onDoubleTap: canManage ? () => _editOrder(order) : null,
    );
  }

  Widget _orderPanelActions() {
    final orders = _ordersState.valueOrNull ?? const <OrderResponse>[];
    final cancelledCount = orders
        .where((order) => order.status == 'CANCELLED')
        .length;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(
          '订单 ${orders.length}',
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 12),
        ),
        Container(
          key: const ValueKey('order-count-divider'),
          width: 1,
          height: 16,
          margin: const EdgeInsets.symmetric(horizontal: 5),
          color: AppColors.border,
        ),
        Text(
          '撤单 $cancelledCount',
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 12),
        ),
        Container(
          key: const ValueKey('order-filter-divider'),
          width: 1,
          height: 16,
          margin: const EdgeInsets.symmetric(horizontal: 5),
          color: AppColors.border,
        ),
        DropdownButtonHideUnderline(
          child: DropdownButton<String>(
            value: _orderFilter,
            dropdownColor: AppColors.cardBg,
            style: const TextStyle(color: AppColors.textPrimary, fontSize: 12),
            items: const [
              DropdownMenuItem(value: 'OPEN', child: Text('未完成/失败')),
              DropdownMenuItem(value: 'ALL', child: Text('全部')),
              DropdownMenuItem(value: 'FILLED', child: Text('已成交')),
              DropdownMenuItem(value: 'REJECTED', child: Text('失败')),
              DropdownMenuItem(value: 'CANCELLED', child: Text('已撤销')),
              DropdownMenuItem(value: 'UNKNOWN', child: Text('结果未确认')),
            ],
            onChanged: (value) {
              if (value != null) setState(() => _orderFilter = value);
            },
          ),
        ),
        PopupMenuButton<String>(
          tooltip: '订单操作',
          onSelected: (value) {
            if (value == 'refresh') {
              _refreshAll();
            } else if (value == 'cancel') {
              _cancelAllOrders();
            }
          },
          itemBuilder: (context) => const [
            PopupMenuItem(value: 'refresh', child: Text('刷新数据')),
            PopupMenuItem(value: 'cancel', child: Text('批量撤单')),
          ],
        ),
      ],
    );
  }

  Widget _buildTicket({required bool orderEntryBlocked}) {
    final quote = _quoteFor(_selectedSymbol);
    final formState = ref.watch(tradeFormProvider);
    if (formState.isRestoringPendingOrder ||
        formState.pendingOrderStorageUnavailable ||
        formState.hasUnconfirmedOrder) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(8),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              if (formState.isRestoringPendingOrder)
                const CircularProgressIndicator()
              else
                const Icon(
                  Icons.warning_amber_rounded,
                  color: AppColors.loss,
                  size: 28,
                ),
              const SizedBox(height: 8),
              Text(
                formState.isRestoringPendingOrder
                    ? '正在恢复待核对订单状态，请稍候。'
                    : formState.pendingOrderStorageUnavailable
                    ? formState.errorMessage ?? '安全存储不可用，已暂停下单。'
                    : '订单结果尚未确认。请先查询券商订单，确认已核实后再解除下单保护。',
                textAlign: TextAlign.center,
                style: const TextStyle(
                  color: AppColors.textPrimary,
                  fontSize: 12,
                ),
              ),
              if (!formState.isRestoringPendingOrder &&
                  formState.pendingOrderStorageUnavailable)
                TextButton(
                  key: const ValueKey('retry-pending-order-recovery'),
                  onPressed: _retryPendingOrderRecovery,
                  child: const Text('重试恢复'),
                )
              else if (!formState.isRestoringPendingOrder &&
                  formState.hasUnconfirmedOrder)
                TextButton(
                  key: const ValueKey('resolve-unconfirmed-order'),
                  onPressed: _resolvePendingOrder,
                  child: const Text('我已核对券商订单，解除保护'),
                ),
            ],
          ),
        ),
      );
    }

    return Column(
      children: [
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: _ticketInput(
                label: '代码',
                controller: _symbolController,
                key: const ValueKey('trade-symbol-input'),
                onSubmitted: (_) => _applySymbolInput(),
                capitalization: TextCapitalization.characters,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _quoteActionColumn(
                label: 'BID',
                value: quote?.bidPrice?.toStringAsFixed(2) ?? '—',
                actionLabel: '市价买',
                side: 'BUY',
                type: 'MARKET',
                color: AppColors.gain,
                orderEntryBlocked: orderEntryBlocked,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _quoteActionColumn(
                label: 'ASK',
                value: quote?.askPrice?.toStringAsFixed(2) ?? '—',
                actionLabel: '市价卖',
                side: 'SELL',
                type: 'MARKET',
                color: AppColors.loss,
                orderEntryBlocked: orderEntryBlocked,
              ),
            ),
          ],
        ),
        const SizedBox(height: 10),
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: Column(
                children: [
                  _ticketInput(
                    label: '数量',
                    controller: _quantityController,
                    key: const ValueKey('trade-quantity-input'),
                    suffix: '股',
                    numeric: true,
                  ),
                ],
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _limitActionColumn(
                controller: _buyLimitController,
                inputKey: const ValueKey('trade-buy-limit-input'),
                actionLabel: '限价买',
                side: 'BUY',
                color: AppColors.gain,
                orderEntryBlocked: orderEntryBlocked,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _limitActionColumn(
                controller: _sellLimitController,
                inputKey: const ValueKey('trade-sell-limit-input'),
                actionLabel: '限价卖',
                side: 'SELL',
                color: AppColors.loss,
                orderEntryBlocked: orderEntryBlocked,
              ),
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildChangeOrder() {
    return Column(
      children: [
        Row(
          children: [
            Expanded(
              child: _ticketInput(
                label: '代码',
                controller: _modifySymbolController,
                capitalization: TextCapitalization.characters,
                readOnly: true,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _ticketInput(
                label: '金额',
                controller: _modifyPriceController,
                key: const ValueKey('modify-order-price-input'),
                decimal: true,
              ),
            ),
          ],
        ),
        const SizedBox(height: 9),
        _ticketInput(
          label: '数量',
          controller: _modifyQuantityController,
          numeric: true,
          readOnly: true,
        ),
        const SizedBox(height: 16),
        SizedBox(
          width: double.infinity,
          height: 26,
          child: FilledButton(
            onPressed: _canReplaceEditingOrder ? _replaceOrder : null,
            style: FilledButton.styleFrom(
              backgroundColor: AppColors.accent,
              foregroundColor: AppColors.textPrimary,
              padding: const EdgeInsets.symmetric(horizontal: 8),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(4),
              ),
            ),
            child: const Text('更改订单'),
          ),
        ),
        const SizedBox(height: 8),
        const Row(
          children: [
            Icon(Icons.info_outline, color: AppColors.warning, size: 14),
            SizedBox(width: 4),
            Expanded(
              child: Text(
                '提示：双击订单行载入改单信息',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(color: AppColors.warning, fontSize: 11),
              ),
            ),
          ],
        ),
      ],
    );
  }

  Widget _quoteActionColumn({
    required String label,
    required String value,
    required String actionLabel,
    required String side,
    required String type,
    required Color color,
    required bool orderEntryBlocked,
  }) {
    return Column(
      children: [
        _quoteValue(label, value, color),
        const SizedBox(height: 5),
        _quickOrderButton(
          actionLabel: actionLabel,
          side: side,
          type: type,
          color: color,
          orderEntryBlocked: orderEntryBlocked,
        ),
      ],
    );
  }

  Widget _limitActionColumn({
    required TextEditingController controller,
    required Key inputKey,
    required String actionLabel,
    required String side,
    required Color color,
    required bool orderEntryBlocked,
  }) {
    return Column(
      children: [
        _ticketInput(
          label: '限价',
          controller: controller,
          key: inputKey,
          decimal: true,
        ),
        const SizedBox(height: 5),
        _quickOrderButton(
          actionLabel: actionLabel,
          side: side,
          type: 'LIMIT',
          color: color,
          orderEntryBlocked: orderEntryBlocked,
        ),
      ],
    );
  }

  Widget _quoteValue(String label, String value, Color color) {
    return SizedBox(
      height: 36,
      child: InputDecorator(
        decoration: _ticketInputDecoration(label: label),
        child: Align(
          alignment: Alignment.centerRight,
          child: Text(
            value,
            style: TextStyle(
              color: color,
              fontSize: 14,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ),
    );
  }

  Widget _ticketInput({
    required String label,
    required TextEditingController controller,
    Key? key,
    String? suffix,
    bool decimal = false,
    bool numeric = false,
    bool readOnly = false,
    ValueChanged<String>? onSubmitted,
    TextCapitalization capitalization = TextCapitalization.none,
  }) {
    return SizedBox(
      height: 36,
      child: Focus(
        onFocusChange: (_) => setState(() {}),
        child: Builder(
          builder: (context) => InputDecorator(
            isFocused: Focus.of(context).hasFocus,
            decoration: _ticketInputDecoration(label: label, suffix: suffix),
            child: SizedBox.expand(
              child: TextField(
                key: key,
                controller: controller,
                keyboardType: decimal
                    ? const TextInputType.numberWithOptions(decimal: true)
                    : numeric
                    ? TextInputType.number
                    : TextInputType.text,
                textCapitalization: capitalization,
                onSubmitted: onSubmitted,
                readOnly: readOnly,
                textAlign: TextAlign.right,
                textAlignVertical: TextAlignVertical.bottom,
                style: const TextStyle(
                  color: AppColors.textPrimary,
                  fontSize: 14,
                ),
                decoration: const InputDecoration.collapsed(hintText: '')
                    .copyWith(
                      filled: false,
                      fillColor: Colors.transparent,
                      border: InputBorder.none,
                      enabledBorder: InputBorder.none,
                      focusedBorder: InputBorder.none,
                      errorBorder: InputBorder.none,
                      focusedErrorBorder: InputBorder.none,
                    ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  InputDecoration _ticketInputDecoration({
    required String label,
    String? suffix,
  }) => InputDecoration(
    labelText: label,
    suffixText: suffix,
    floatingLabelBehavior: FloatingLabelBehavior.always,
    isDense: true,
    constraints: const BoxConstraints.tightFor(height: 36),
    contentPadding: const EdgeInsets.symmetric(horizontal: 9, vertical: 2),
    border: _ticketFieldBorder(AppColors.border),
    enabledBorder: _ticketFieldBorder(AppColors.border),
    focusedBorder: _ticketFieldBorder(AppColors.accent),
    errorBorder: _ticketFieldBorder(AppColors.loss),
    focusedErrorBorder: _ticketFieldBorder(AppColors.loss),
  );

  OutlineInputBorder _ticketFieldBorder(Color color) => OutlineInputBorder(
    borderRadius: BorderRadius.circular(4),
    borderSide: BorderSide(color: color),
  );

  Widget _quickOrderButton({
    required String actionLabel,
    required String side,
    required String type,
    required Color color,
    required bool orderEntryBlocked,
  }) {
    return SizedBox(
      width: double.infinity,
      height: 24,
      child: FilledButton(
        onPressed: orderEntryBlocked || _selectedSymbol.isEmpty
            ? null
            : () => _runQuickAction(side, type),
        style: FilledButton.styleFrom(
          backgroundColor: color,
          foregroundColor: AppColors.textPrimary,
          padding: const EdgeInsets.symmetric(horizontal: 6),
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(4)),
        ),
        child: Text(
          actionLabel,
          maxLines: 1,
          style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w600),
        ),
      ),
    );
  }

  Widget _buildPositionsTable() {
    final positions = _positionRows;
    final hasPositionSnapshot =
        _assetViewState.valueOrNull != null ||
        _positionsState.valueOrNull != null;
    final unrealizedProfit = hasPositionSnapshot
        ? positions.fold<double>(
            0,
            (total, position) => total + position.unrealizedPnl,
          )
        : null;
    final realizedProfit =
        hasPositionSnapshot &&
            positions.every((position) => position.realizedPnl != null)
        ? positions.fold<double>(
            0,
            (total, position) => total + position.realizedPnl!,
          )
        : null;
    final totalShares = hasPositionSnapshot
        ? positions.fold<double>(
            0,
            (total, position) => total + position.quantity.abs(),
          )
        : null;
    return Column(
      children: [
        Container(
          width: double.infinity,
          margin: const EdgeInsets.only(bottom: 6),
          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
          decoration: BoxDecoration(
            color: AppColors.warning.withValues(alpha: 0.10),
            border: Border.all(color: AppColors.warning.withValues(alpha: 0.4)),
            borderRadius: BorderRadius.circular(4),
          ),
          child: const Row(
            children: [
              Icon(
                Icons.warning_amber_rounded,
                color: AppColors.warning,
                size: 14,
              ),
              SizedBox(width: 6),
              Expanded(
                child: Text(
                  '高风险：一键平仓将关闭当前账户全部持仓；确认前会展示完整订单计划。',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(color: AppColors.warning, fontSize: 12),
                ),
              ),
            ],
          ),
        ),
        Expanded(
          child: LayoutBuilder(
            builder: (context, constraints) {
              final compact = constraints.maxWidth < 700;
              final summary = _positionsSummary(
                unrealizedProfit: unrealizedProfit,
                realizedProfit: realizedProfit,
                totalShares: totalShares,
                compact: compact,
              );
              if (compact) {
                return Column(
                  children: [
                    SizedBox(height: 62, child: summary),
                    const Divider(height: 8, color: AppColors.border),
                    Expanded(child: _buildPositionsDataTable()),
                  ],
                );
              }
              return Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(
                    child: SizedBox(
                      height: constraints.maxHeight,
                      child: _buildPositionsDataTable(),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Container(
                    key: const ValueKey('positions-summary-divider'),
                    width: 1,
                    height: constraints.maxHeight,
                    color: AppColors.border,
                  ),
                  const SizedBox(width: 10),
                  SizedBox(
                    width: 180,
                    height: constraints.maxHeight,
                    child: Center(child: summary),
                  ),
                ],
              );
            },
          ),
        ),
      ],
    );
  }

  Widget _buildPositionsDataTable() {
    if (_positionsState.isLoading && _assetViewState.isLoading) {
      return const Center(child: CircularProgressIndicator());
    }
    final positions = _positionRows;
    if (_positionsState.hasError &&
        _assetViewState.hasError &&
        positions.isEmpty) {
      return const Center(
        child: Text('持仓加载失败，请刷新重试', style: TextStyle(color: AppColors.loss)),
      );
    }
    if (positions.isEmpty) {
      return const Center(
        child: Text('暂无持仓', style: TextStyle(color: AppColors.textSecondary)),
      );
    }
    return Scrollbar(
      controller: _positionsScrollController,
      thumbVisibility: true,
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: SingleChildScrollView(
          controller: _positionsScrollController,
          child: DataTable(
            headingRowHeight: 40,
            dataRowMinHeight: 42,
            dataRowMaxHeight: 48,
            horizontalMargin: 8,
            columnSpacing: 16,
            headingTextStyle: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 13,
              fontWeight: FontWeight.w600,
            ),
            dataTextStyle: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 13,
            ),
            columns: const [
              DataColumn(label: Text('股票代码')),
              DataColumn(label: Text('方向')),
              DataColumn(label: Text('持仓股数'), numeric: true),
              DataColumn(label: Text('平均成本价'), numeric: true),
              DataColumn(label: Text('现价'), numeric: true),
              DataColumn(label: Text('持仓盈亏'), numeric: true),
              DataColumn(label: Text('已实现盈亏'), numeric: true),
              DataColumn(label: Text('总净利'), numeric: true),
              DataColumn(label: Text('总股数'), numeric: true),
            ],
            rows: positions.map((position) {
              return DataRow(
                cells: [
                  DataCell(Text(position.symbol)),
                  DataCell(Text(position.quantity < 0 ? '空仓' : '多仓')),
                  DataCell(Text(_formatQuantity(position.quantity.abs()))),
                  DataCell(Text(position.averageCost.toStringAsFixed(2))),
                  DataCell(Text(position.currentPrice.toStringAsFixed(2))),
                  DataCell(_pnlCell(position.unrealizedPnl)),
                  DataCell(_pnlCell(position.realizedPnl)),
                  DataCell(_pnlCell(position.totalPnl)),
                  DataCell(
                    Text(
                      position.totalQuantity == null
                          ? '—'
                          : _formatQuantity(position.totalQuantity!),
                    ),
                  ),
                ],
              );
            }).toList(),
          ),
        ),
      ),
    );
  }

  Widget _positionsSummary({
    required double? unrealizedProfit,
    required double? realizedProfit,
    required double? totalShares,
    required bool compact,
  }) {
    final unrealizedColor = (unrealizedProfit ?? 0) >= 0
        ? AppColors.gain
        : AppColors.loss;
    final realizedColor = (realizedProfit ?? 0) >= 0
        ? AppColors.gain
        : AppColors.loss;
    final unrealizedText = unrealizedProfit == null
        ? '—'
        : '${unrealizedProfit >= 0 ? '+' : ''}${unrealizedProfit.toStringAsFixed(2)}';
    final realizedText = realizedProfit == null
        ? '—'
        : '${realizedProfit >= 0 ? '+' : ''}${realizedProfit.toStringAsFixed(2)}';
    final metrics = [
      ('浮动盈亏', unrealizedText, unrealizedColor),
      ('已实现盈亏', realizedText, realizedColor),
      (
        '持仓股数',
        totalShares == null ? '—' : _formatQuantity(totalShares),
        AppColors.textPrimary,
      ),
    ];

    return Container(
      key: const ValueKey('positions-summary'),
      width: double.infinity,
      padding: EdgeInsets.symmetric(
        horizontal: compact ? 8 : 10,
        vertical: compact ? 6 : 10,
      ),
      decoration: BoxDecoration(
        color: AppColors.primaryBg,
        border: Border.all(color: AppColors.border),
        borderRadius: BorderRadius.circular(4),
      ),
      child: compact
          ? Row(
              children: [
                for (var index = 0; index < metrics.length; index++) ...[
                  if (index > 0) const SizedBox(width: 8),
                  Expanded(
                    child: _compactSummaryMetric(
                      metrics[index].$1,
                      metrics[index].$2,
                      metrics[index].$3,
                    ),
                  ),
                ],
              ],
            )
          : Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                for (var index = 0; index < metrics.length; index++) ...[
                  if (index > 0)
                    const Divider(height: 12, color: AppColors.border),
                  _summaryMetric(
                    metrics[index].$1,
                    metrics[index].$2,
                    metrics[index].$3,
                  ),
                ],
              ],
            ),
    );
  }

  Widget _summaryMetric(String label, String value, Color color) {
    return Row(
      children: [
        Expanded(
          child: Text(
            label,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
        ),
        Text(
          value,
          textAlign: TextAlign.right,
          style: TextStyle(color: color, fontSize: 13),
        ),
      ],
    );
  }

  Widget _compactSummaryMetric(String label, String value, Color color) {
    return Column(
      mainAxisAlignment: MainAxisAlignment.center,
      crossAxisAlignment: CrossAxisAlignment.end,
      children: [
        Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 11),
        ),
        Text(
          value,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          textAlign: TextAlign.right,
          style: TextStyle(color: color, fontSize: 12),
        ),
      ],
    );
  }

  Widget _pnlCell(double? value) => Text(
    value == null ? '—' : '${value >= 0 ? '+' : ''}${value.toStringAsFixed(2)}',
    style: TextStyle(
      color: value == null
          ? AppColors.textSecondary
          : value >= 0
          ? AppColors.gain
          : AppColors.loss,
    ),
  );

  String _formatQuantity(double value) {
    final text = value.toStringAsFixed(4);
    return text.replaceFirst(RegExp(r'\.?0+$'), '');
  }

  Widget _statusChip(String status) {
    final (label, color) = switch (status) {
      'PENDING' => ('未成交', AppColors.warning),
      'PARTIALLY_FILLED' => ('部分成交', AppColors.accent),
      'FILLED' => ('已成交', AppColors.gain),
      'REJECTED' => ('失败', AppColors.loss),
      'CANCELLED' => ('已撤销', AppColors.textSecondary),
      'UNKNOWN' => ('结果未确认', AppColors.warning),
      _ => ('未知', AppColors.textSecondary),
    };
    return Text(label, style: TextStyle(color: color, fontSize: 12));
  }

  Widget _miniAction({
    required String tooltip,
    required IconData icon,
    required VoidCallback? onPressed,
    Color color = AppColors.textSecondary,
  }) {
    return Tooltip(
      message: tooltip,
      child: InkWell(
        onTap: onPressed,
        borderRadius: BorderRadius.circular(4),
        child: Padding(
          padding: const EdgeInsets.all(4),
          child: Icon(
            icon,
            size: 18,
            color: onPressed == null ? AppColors.border : color,
          ),
        ),
      ),
    );
  }
}

class _TradePanel extends StatelessWidget {
  const _TradePanel({
    required this.title,
    required this.child,
    this.trailing,
    this.contentPadding = const EdgeInsets.all(8),
  });

  final String title;
  final Widget child;
  final Widget? trailing;
  final EdgeInsets contentPadding;

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(5),
        border: Border.all(color: AppColors.border),
      ),
      child: Column(
        children: [
          SizedBox(
            height: 46,
            child: Padding(
              padding: const EdgeInsets.only(left: 12, right: 5),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      title,
                      style: const TextStyle(
                        color: AppColors.textPrimary,
                        fontSize: 15,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                  if (trailing != null) trailing!,
                ],
              ),
            ),
          ),
          const Divider(height: 1),
          Expanded(
            child: Padding(padding: contentPadding, child: child),
          ),
        ],
      ),
    );
  }
}

class _PositionRow {
  const _PositionRow({
    required this.symbol,
    required this.quantity,
    required this.averageCost,
    required this.currentPrice,
    required this.unrealizedPnl,
    this.realizedPnl,
    this.totalPnl,
    this.totalQuantity,
  });

  final String symbol;
  final double quantity;
  final double averageCost;
  final double currentPrice;
  final double unrealizedPnl;
  final double? realizedPnl;
  final double? totalPnl;
  final double? totalQuantity;
}
