import 'dart:async';
import 'dart:math';

import 'package:data_table_2/data_table_2.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../../core/constants/app_colors.dart';
import '../../../core/network/read_retry.dart';
import '../../../core/network/user_error_message.dart';
import '../../../core/theme/app_button_styles.dart';
import '../../../l10n/app_localizations.dart';
import '../../orders/domain/models.dart';
import '../../orders/providers/orders_provider.dart';
import '../../portfolio/domain/models.dart';
import '../../portfolio/providers/portfolio_provider.dart';
import '../../portfolio/providers/live_portfolio_provider.dart';
import '../../stock/domain/stock_suggestion.dart';
import '../../stock/providers/stock_provider.dart';
import '../../watchlist/domain/market_quote.dart';
import '../../watchlist/domain/watchlist_item.dart';
import '../../watchlist/providers/watchlist_provider.dart';
import '../domain/close_all_positions.dart';
import '../domain/order_validity_window.dart';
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
  static const _inlineNoticeDuration = Duration(seconds: 4);
  static const _closeAllButtonBackground = Color(0xFF8C4E08);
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
  Timer? _symbolQuoteDebounce;
  AsyncValue<List<OrderResponse>> _ordersState = const AsyncLoading();
  AsyncValue<List<PositionResponse>> _positionsState = const AsyncLoading();
  AsyncValue<List<AssetViewResponse>> _assetViewState = const AsyncLoading();
  AsyncValue<List<WatchlistItem>> _watchlistState = const AsyncLoading();
  AsyncValue<Map<String, MarketQuote>> _quotesState = const AsyncLoading();

  String _selectedSymbol = '';
  String _orderFilter = 'ALL';
  bool _isOrderFilterMenuOpen = false;
  String _watchlistFilter = '';
  OrderResponse? _editingOrder;
  final Map<String, _PendingOrderReplacement> _pendingOrderReplacements = {};
  final Map<String, String> _inlineNotices = {};
  final Map<String, Timer> _inlineNoticeTimers = {};
  String _modifyOrderType = 'LIMIT';
  String _modifyTimeInForce = 'DAY';
  bool _isSubmitting = false;
  bool _isClosingAllPositions = false;
  bool _isCancellingAllOrders = false;
  bool _buyLimitEdited = false;
  bool _sellLimitEdited = false;
  bool _didRefreshWatchlistOnDependencies = false;
  final Set<String> _addingSymbols = {};
  final Set<String> _cancellingOrderIds = {};

  @override
  void initState() {
    super.initState();
    _watchlistSearch.addListener(_onWatchlistSearchChanged);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_didRefreshWatchlistOnDependencies) return;
    _didRefreshWatchlistOnDependencies = true;
    ref.invalidate(watchlistProvider);
  }

  @override
  void dispose() {
    _symbolQuoteDebounce?.cancel();
    for (final timer in _inlineNoticeTimers.values) {
      timer.cancel();
    }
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
      _watchlistSearch.clear();
      FocusScope.of(context).unfocus();
      _showNotice('$normalizedSymbol 已添加到自选股');
    } on DioException catch (exception) {
      if (mounted) {
        _showNotice(_responseMessage(exception, '添加自选股失败，请稍后重试'));
      }
    } finally {
      if (mounted) setState(() => _addingSymbols.remove(normalizedSymbol));
    }
  }

  List<OrderResponse> get _todayOrders {
    final orders = _ordersState.valueOrNull ?? const <OrderResponse>[];
    final today = DateTime.now();
    return orders.where((order) {
      final timestamp = order.createdAt.trim();
      final createdAt = DateTime.tryParse(timestamp)?.toLocal();
      if (createdAt == null) return false;
      if (createdAt.year == today.year &&
          createdAt.month == today.month &&
          createdAt.day == today.day) {
        return true;
      }

      final hasTimezone = RegExp(
        r'(?:Z|[+-]\d{2}:?\d{2})$',
        caseSensitive: false,
      ).hasMatch(timestamp);
      return !hasTimezone &&
          createdAt.difference(today).abs() <= const Duration(hours: 14);
    }).toList();
  }

  List<OrderResponse> get _visibleOrders {
    return _todayOrders.where((order) {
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
        case 'UNKNOWN':
          return order.status == 'UNKNOWN';
        default:
          return true;
      }
    }).toList();
  }

  List<_PositionRow> get _positionRows {
    final assetViewsBySymbol = {
      for (final asset
          in _assetViewState.valueOrNull ?? const <AssetViewResponse>[])
        asset.symbol.toUpperCase(): asset,
    };
    return (_positionsState.valueOrNull ?? const <PositionResponse>[]).map((
      position,
    ) {
      final asset = assetViewsBySymbol[position.symbol.toUpperCase()];
      final quotePrice = _liveQuoteFor(position.symbol)?.lastPrice;
      if (quotePrice != null && quotePrice.isFinite && quotePrice > 0) {
        final markedAsset = asset?.markToMarket(quotePrice);
        if (markedAsset != null) {
          return _PositionRow(
            symbol: position.symbol,
            quantity: position.quantity,
            averageCost: position.averageCost,
            currentPrice: markedAsset.currentPrice,
            marketValue: markedAsset.marketValue,
            unrealizedPnl: markedAsset.unrealizedPnl,
            unrealizedPnlRate: markedAsset.unrealizedPnlRate,
            realizedPnl: markedAsset.realizedPnl,
            totalPnl: markedAsset.totalPnl,
            totalQuantity: markedAsset.totalQuantity,
          );
        }
        final markedPosition = position.markToMarket(quotePrice);
        return _PositionRow(
          symbol: position.symbol,
          quantity: markedPosition.quantity,
          averageCost: markedPosition.averageCost,
          currentPrice: markedPosition.currentPrice,
          marketValue: markedPosition.marketValue,
          unrealizedPnl: markedPosition.unrealizedPnl,
          unrealizedPnlRate: markedPosition.unrealizedPnlRate,
        );
      }
      final hasBrokerPrice =
          position.currentPrice.isFinite && position.currentPrice > 0;
      final hasBrokerMark =
          hasBrokerPrice &&
          (position.marketValue != 0 || position.quantity == 0);
      final assetPrice = asset?.currentPrice;
      final hasAssetPrice =
          assetPrice != null && assetPrice.isFinite && assetPrice > 0;
      final assetMarketValue = asset?.marketValue;
      final hasAssetMark =
          hasAssetPrice &&
          assetMarketValue != null &&
          (assetMarketValue != 0 || asset?.quantity == 0);
      if (hasAssetMark) {
        return _PositionRow(
          symbol: position.symbol,
          quantity: position.quantity,
          averageCost: position.averageCost,
          currentPrice: assetPrice,
          marketValue: assetMarketValue,
          unrealizedPnl: asset!.unrealizedPnl,
          unrealizedPnlRate: asset.unrealizedPnlRate,
          realizedPnl: asset.realizedPnl,
          totalPnl: asset.totalPnl,
          totalQuantity: asset.totalQuantity,
        );
      }

      return _PositionRow(
        symbol: position.symbol,
        quantity: position.quantity,
        averageCost: position.averageCost,
        currentPrice: hasBrokerMark
            ? position.currentPrice
            : hasAssetPrice
            ? assetPrice
            : null,
        marketValue: hasBrokerMark ? position.marketValue : null,
        unrealizedPnl: hasBrokerMark
            ? position.unrealizedPnl
            : asset?.unrealizedPnl ?? position.unrealizedPnl,
        unrealizedPnlRate: hasBrokerMark
            ? position.unrealizedPnlRate
            : asset?.unrealizedPnlRate ?? position.unrealizedPnlRate,
        realizedPnl: asset?.realizedPnl,
        totalPnl: asset?.totalPnl,
        totalQuantity: asset?.totalQuantity,
      );
    }).toList();
  }

  void _selectQuote(WatchlistItem quote) {
    _setSelectedSymbol(quote.symbol);
  }

  void _setSelectedSymbol(String symbol) {
    _symbolQuoteDebounce?.cancel();
    final normalizedSymbol = symbol.trim().toUpperCase();
    final changed = normalizedSymbol != _selectedSymbol;
    setState(() {
      _selectedSymbol = normalizedSymbol;
      _symbolController.text = normalizedSymbol;
      if (changed) {
        _quantityController.text = '100';
        _buyLimitEdited = false;
        _sellLimitEdited = false;
        final quote = _liveQuoteFor(normalizedSymbol);
        _buyLimitController.text = quote?.askPrice?.toStringAsFixed(2) ?? '';
        _sellLimitController.text = quote?.bidPrice?.toStringAsFixed(2) ?? '';
      }
    });
    ref.read(selectedSymbolProvider.notifier).state = normalizedSymbol;
    ref.read(tradeFormProvider.notifier).setSymbol(normalizedSymbol);
  }

  void _onTradeSymbolChanged(String value) {
    final symbol = value.trim().toUpperCase();
    _symbolQuoteDebounce?.cancel();
    if (symbol.isEmpty ||
        !RegExp(r'^[A-Z0-9][A-Z0-9._-]{0,19}$').hasMatch(symbol)) {
      if (symbol.isEmpty) {
        setState(() {
          if (!_buyLimitEdited) _buyLimitController.clear();
          if (!_sellLimitEdited) _sellLimitController.clear();
        });
      }
      ref.read(selectedSymbolProvider.notifier).state = '';
      return;
    }

    if (symbol != _selectedSymbol) {
      setState(() {
        _selectedSymbol = symbol;
        _quantityController.text = '100';
        _buyLimitEdited = false;
        _sellLimitEdited = false;
        _buyLimitController.clear();
        _sellLimitController.clear();
      });
      ref.read(tradeFormProvider.notifier).setSymbol(symbol);
    }

    _symbolQuoteDebounce = Timer(const Duration(milliseconds: 300), () {
      if (!mounted || _symbolController.text.trim().toUpperCase() != symbol) {
        return;
      }
      ref.read(selectedSymbolProvider.notifier).state = symbol;
    });
  }

  void _initializeLimitPricesFromQuote() {
    final symbol = _selectedSymbol;
    if (symbol.isEmpty) return;
    final quote = _liveQuoteFor(symbol);
    if (quote == null) return;
    final needsBuyPrice =
        !_buyLimitEdited &&
        _buyLimitController.text.isEmpty &&
        quote.askPrice != null;
    final needsSellPrice =
        !_sellLimitEdited &&
        _sellLimitController.text.isEmpty &&
        quote.bidPrice != null;
    if (!needsBuyPrice && !needsSellPrice) return;

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || symbol != _selectedSymbol) return;
      final latestQuote = _liveQuoteFor(symbol);
      if (latestQuote == null) return;
      if (!_buyLimitEdited && _buyLimitController.text.isEmpty) {
        final askPrice = latestQuote.askPrice;
        if (askPrice != null) {
          _buyLimitController.text = askPrice.toStringAsFixed(2);
        }
      }
      if (!_sellLimitEdited && _sellLimitController.text.isEmpty) {
        final bidPrice = latestQuote.bidPrice;
        if (bidPrice != null) {
          _sellLimitController.text = bidPrice.toStringAsFixed(2);
        }
      }
    });
  }

  KeyEventResult _handleTicketInputKey(
    TextEditingController controller,
    KeyEvent event, {
    required bool numeric,
    required bool decimal,
    required bool readOnly,
    ValueChanged<String>? onChanged,
  }) {
    if (readOnly || (event is! KeyDownEvent && event is! KeyRepeatEvent)) {
      return KeyEventResult.ignored;
    }

    final key = event.logicalKey;
    if (decimal) {
      final adjustmentCents = switch (key) {
        LogicalKeyboardKey.arrowUp => 5,
        LogicalKeyboardKey.arrowDown => -5,
        LogicalKeyboardKey.arrowLeft => -1,
        LogicalKeyboardKey.arrowRight => 1,
        _ => null,
      };
      if (adjustmentCents == null) return KeyEventResult.ignored;

      final currentCents = ((double.tryParse(controller.text) ?? 0) * 100)
          .round();
      final nextCents = max(0, currentCents + adjustmentCents);
      final text =
          '${nextCents ~/ 100}.${(nextCents % 100).toString().padLeft(2, '0')}';
      controller.value = TextEditingValue(
        text: text,
        selection: TextSelection.collapsed(offset: text.length),
      );
      onChanged?.call(text);
      return KeyEventResult.handled;
    }

    if (numeric) {
      final offset = controller.selection.extentOffset.clamp(
        0,
        controller.text.length,
      );
      final nextOffset = switch (key) {
        LogicalKeyboardKey.arrowUp ||
        LogicalKeyboardKey.arrowLeft => max(0, offset - 1),
        LogicalKeyboardKey.arrowDown || LogicalKeyboardKey.arrowRight => min(
          controller.text.length,
          offset + 1,
        ),
        _ => null,
      };
      if (nextOffset == null) return KeyEventResult.ignored;
      controller.selection = TextSelection.collapsed(offset: nextOffset);
      return KeyEventResult.handled;
    }

    return KeyEventResult.ignored;
  }

  bool _applySymbolInput() {
    final symbol = _symbolController.text.trim().toUpperCase();
    if (!RegExp(r'^[A-Z0-9][A-Z0-9._-]{0,19}$').hasMatch(symbol)) {
      _showOrderEntryNotice('请输入有效的股票代码');
      return false;
    }
    _setSelectedSymbol(symbol);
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

  void _showOrderEntryNotice(String message) {
    _showInlineNotice('quick-order', message);
  }

  void _showModifyOrderNotice(String message) {
    _showInlineNotice('modify-order', message);
  }

  void _showInlineNotice(String name, String message) {
    if (!mounted) return;
    _inlineNoticeTimers.remove(name)?.cancel();
    setState(() => _inlineNotices[name] = message);
    late final Timer timer;
    timer = Timer(_inlineNoticeDuration, () {
      if (!mounted || !identical(_inlineNoticeTimers[name], timer)) return;
      _inlineNoticeTimers.remove(name);
      setState(() => _inlineNotices.remove(name));
    });
    _inlineNoticeTimers[name] = timer;
  }

  Widget _inlineTradeNotice(String message, {required String key}) => Container(
    key: ValueKey(key),
    padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 4),
    decoration: BoxDecoration(
      color: AppColors.warning.withValues(alpha: 0.10),
      borderRadius: BorderRadius.circular(4),
    ),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Icon(Icons.info_outline, color: AppColors.warning, size: 14),
        const SizedBox(width: 4),
        Expanded(
          child: Text(
            message,
            maxLines: 2,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(color: AppColors.warning, fontSize: 11),
          ),
        ),
      ],
    ),
  );

  void _showOrderKeyboardShortcutHelp() {
    _showTradingHelp('订单操作说明', [
      _HelpSection(
        title: '订单操作',
        steps: [
          '点击可改单订单的改单图标，或双击订单行，可载入“更改订单”区域。',
          '未在编辑输入框时，按 Esc 撤销最上方的未完成订单。',
          '未在编辑输入框时，按 Shift+Esc 撤销当日全部未完成订单。',
          '撤单前会显示确认信息，确认后再提交。',
        ],
      ),
    ]);
  }

  void _showQuickOrderKeyboardShortcutHelp() {
    _showTradingHelp('快速下单说明', [
      _HelpSection(
        title: '基本操作',
        steps: ['输入股票代码与数量。', '选择市价或限价订单类型。', '点击买入 / 卖出提交订单。'],
      ),
      _HelpSection(
        title: '价格方向键快捷微调',
        icon: Icons.keyboard_outlined,
        description: '编辑限价时，使用键盘方向键快速微调价格',
        shortcuts: const [
          _HelpShortcut('↑', '增加 0.05'),
          _HelpShortcut('↓', '减少 0.05'),
          _HelpShortcut('←', '减少 0.01'),
          _HelpShortcut('→', '增加 0.01'),
        ],
      ),
    ]);
  }

  void _showModifyOrderHelp() {
    _showTradingHelp('改单说明', [
      _HelpSection(
        title: '改单操作',
        steps: [
          '点击可改单订单的改单图标，或双击订单行，将其载入此处。',
          '调整限价或数量后，点击“更改订单”并确认。',
          '新总数量需大于已成交股数。',
        ],
      ),
      _HelpSection(
        title: '金额键盘微调',
        icon: Icons.keyboard_outlined,
        description: '金额输入框获得焦点时，可用方向键调整限价。',
        shortcuts: const [
          _HelpShortcut('↑', '增加 0.05'),
          _HelpShortcut('↓', '减少 0.05'),
          _HelpShortcut('←', '减少 0.01'),
          _HelpShortcut('→', '增加 0.01'),
        ],
      ),
    ]);
  }

  void _showPositionsHelp() {
    _showTradingHelp('在仓一览说明', [
      _HelpSection(
        title: '当前持仓与估值',
        description:
            '持仓股数、方向、平均成本、现价和市值对应本页显示的持仓。未成交订单不会增加持仓股数；空头按负股数显示，价格上涨可能产生亏损。',
      ),
      _HelpSection(
        title: '盈亏口径',
        description:
            '持仓盈亏反映当前持仓的盈亏，已实现盈亏反映已成交交易的盈亏；页面盈亏已计入适用手续费。总净利＝已实现盈亏＋持仓盈亏。',
      ),
      _HelpSection(
        title: '今日成交股数',
        description:
            '只统计今天已成交的买入和卖出股数，不把隔夜持仓计入；今天卖出隔夜持仓时，该笔成交会计入今天。显示 0 表示今天没有成交；当前持仓请看“持仓股数”列。',
      ),
    ]);
  }

  void _showCloseAllPositionsHelp() {
    final localizations = AppLocalizations.of(context);
    _showTradingHelp(localizations.closeAllPositionsHelpTitle, [
      _HelpSection(
        title: localizations.closeAllPositionsButton,
        description: localizations.closeAllPositionsHelpContent,
      ),
    ]);
  }

  void _showTradingHelp(String title, List<_HelpSection> sections) {
    showDialog<void>(
      context: context,
      builder: (dialogContext) =>
          _TradingHelpDialog(title: title, sections: sections),
    );
  }

  Widget _keyboardShortcutHelpButton(
    String key, {
    required String tooltip,
    required VoidCallback onPressed,
  }) => IconButton(
    key: ValueKey(key),
    tooltip: tooltip,
    onPressed: onPressed,
    icon: const Icon(Icons.help_outline, size: 18),
    visualDensity: VisualDensity.compact,
    padding: EdgeInsets.zero,
    constraints: const BoxConstraints.tightFor(width: 28, height: 28),
  );

  String _responseMessage(DioException exception, String fallback) {
    return sanitizeApiResponseMessage(
          exception.response?.data,
          fallback: fallback,
        ) ??
        fallback;
  }

  WatchlistItem? _selectedWatchlistItem() {
    final symbol = _selectedSymbol.toUpperCase();
    return (_watchlistState.valueOrNull ?? const <WatchlistItem>[])
        .where((item) => item.symbol.toUpperCase() == symbol)
        .firstOrNull;
  }

  Future<bool> _confirmOrder({
    required String side,
    required int quantity,
    required String orderType,
    required double? price,
    required OrderValidityWindow validityWindow,
  }) async {
    final item = _selectedWatchlistItem();
    final symbol = _selectedSymbol.toUpperCase();
    final quote = _quoteFor(symbol);
    final referencePrice =
        price ??
        (side == 'BUY'
            ? quote?.askPrice ?? quote?.lastPrice
            : quote?.bidPrice ?? quote?.lastPrice);
    final estimatedAmount = referencePrice == null
        ? null
        : referencePrice * quantity;
    return await showDialog<bool>(
          context: context,
          builder: (context) => _OrderConfirmationDialog(
            symbol: symbol,
            companyName: item?.companyName.trim() ?? '',
            exchange: item?.exchange.trim() ?? '',
            side: side,
            quantity: quantity,
            orderType: orderType,
            price: price,
            validity: validityWindow.label,
            referencePrice: referencePrice,
            estimatedAmount: estimatedAmount,
          ),
        ) ??
        false;
  }

  Future<bool> _confirmAction({
    required String title,
    required String details,
    required String actionLabel,
    Color actionColor = AppColors.accent,
  }) async {
    return await showDialog<bool>(
          context: context,
          builder: (context) => _TradeActionConfirmationDialog(
            title: title,
            details: details,
            actionLabel: actionLabel,
            actionColor: actionColor,
          ),
        ) ??
        false;
  }

  Future<void> _submitOrder(String side, String orderType) async {
    if (_isSubmitting) return;
    final accountStatus = ref.read(currentAccountBoundProvider);
    if (!_isAccountBound(accountStatus)) {
      _showOrderEntryNotice(
        _isAccountUnbound(accountStatus) ? '未绑定交易账户，交易不可用' : '账户状态未确认，交易已禁用',
      );
      return;
    }
    final quantity = int.tryParse(_quantityController.text.trim());
    if (quantity == null || quantity < 1) {
      _showOrderEntryNotice('请输入有效数量');
      return;
    }
    final limitPriceText = side == 'BUY'
        ? _buyLimitController.text
        : _sellLimitController.text;
    final price = orderType == 'LIMIT'
        ? double.tryParse(limitPriceText.trim())
        : null;
    if (orderType == 'LIMIT' && (price == null || price <= 0)) {
      _showOrderEntryNotice('请输入有效限价');
      return;
    }
    if (_selectedSymbol.isEmpty) {
      _showOrderEntryNotice('请输入股票代码');
      return;
    }

    setState(() => _isSubmitting = true);
    try {
      final OrderValidityWindow validityWindow;
      try {
        validityWindow = await ref
            .read(tradeRepositoryProvider)
            .getCurrentOrderValidityWindow();
      } on DioException {
        if (mounted) _showOrderEntryNotice('当前无法确认订单有效期，请稍后重试');
        return;
      } on FormatException {
        if (mounted) _showOrderEntryNotice('当前无法确认订单有效期，请稍后重试');
        return;
      }
      if (validityWindow == OrderValidityWindow.unavailable) {
        if (mounted) _showOrderEntryNotice('${validityWindow.label}，请稍后再试');
        return;
      }

      final confirmed = await _confirmOrder(
        side: side,
        quantity: quantity,
        orderType: orderType,
        price: price,
        validityWindow: validityWindow,
      );
      if (!confirmed || !mounted) return;

      final notifier = ref.read(tradeFormProvider.notifier);
      notifier
        ..setSymbol(_selectedSymbol)
        ..setSide(side)
        ..setOrderType(orderType)
        ..setQuantity(quantity.toString())
        ..setPrice(price?.toString() ?? '');
      final submitted = await notifier.submitOrder();
      if (!mounted) return;
      _quantityController.clear();
      if (submitted) {
        _buyLimitController.clear();
        _invalidateTradingData();
        _showOrderEntryNotice('订单请求已提交，状态可在订单一览查看');
      } else {
        _invalidateTradingData();
        final message = ref.read(tradeFormProvider).errorMessage;
        _showOrderEntryNotice(message ?? '订单提交结果尚未确认，请勿重复提交。');
      }
    } finally {
      if (mounted) setState(() => _isSubmitting = false);
    }
  }

  bool _isAccountBound(AsyncValue<bool> accountStatus) =>
      !accountStatus.isLoading &&
      !accountStatus.hasError &&
      accountStatus.valueOrNull == true;

  bool _isAccountUnbound(AsyncValue<bool> accountStatus) =>
      !accountStatus.isLoading &&
      !accountStatus.hasError &&
      accountStatus.valueOrNull == false;

  bool _ensureTradingAccount({void Function(String)? showNotice}) {
    final accountStatus = ref.read(currentAccountBoundProvider);
    if (_isAccountBound(accountStatus)) return true;
    final message = _isAccountUnbound(accountStatus)
        ? '未绑定交易账户，交易不可用'
        : '账户状态未确认，交易已禁用';
    (showNotice ?? _showNotice)(message);
    return false;
  }

  void _showOrderPanelNotice(String message) {
    _showInlineNotice('orders', message);
  }

  void _showPositionsNotice(String message) {
    _showInlineNotice('positions', message);
  }

  void _recheckAccountBindingAfterNotFound(DioException exception) {
    recheckCurrentAccountAfterNotFound(
      exception,
      recheck: () {
        ref.read(currentAccountBindingRecoveryProvider.notifier).state = true;
        ref.invalidate(currentBrokerAccountIdProvider);
      },
    );
  }

  void _editOrder(OrderResponse order) {
    if (_isReplacementAwaiting(order)) {
      _showModifyOrderNotice('订单状态正在自动更新，请稍后再试');
      return;
    }
    setState(() {
      _editingOrder = order;
      _modifySymbolController.text = order.symbol;
      _modifyPriceController.text = order.price?.toString() ?? '';
      _modifyQuantityController.text = order.quantity.toInt().toString();
      _modifyOrderType = (order.orderType ?? '').toUpperCase();
      _modifyTimeInForce = (order.timeInForce ?? 'DAY').toUpperCase();
    });
    _showModifyOrderNotice('已载入订单信息；可调整限价和数量');
  }

  void _clearOrderEdit() {
    if (_isSubmitting) return;
    setState(() {
      _editingOrder = null;
      _modifySymbolController.clear();
      _modifyPriceController.clear();
      _modifyQuantityController.clear();
      _modifyOrderType = 'LIMIT';
      _modifyTimeInForce = 'DAY';
    });
    _showModifyOrderNotice('已取消本次改单');
  }

  bool get _canReplaceEditingOrder {
    final order = _editingOrder;
    return _isAccountBound(ref.read(currentAccountBoundProvider)) &&
        !_isSubmitting &&
        order != null &&
        !_isReplacementAwaiting(order) &&
        order.id.isNotEmpty &&
        (order.status == 'PENDING' || order.status == 'PARTIALLY_FILLED') &&
        (order.orderType ?? '').toUpperCase() == 'LIMIT' &&
        order.positionEffect != null &&
        order.quantity == order.quantity.truncateToDouble();
  }

  _PendingOrderReplacement? _replacementForOrder(OrderResponse order) =>
      _pendingOrderReplacements.values
          .where(
            (replacement) => replacement.externalOrderIds.contains(order.id),
          )
          .firstOrNull;

  bool _isReplacementAwaiting(OrderResponse order) =>
      _replacementForOrder(order) != null;

  void _rememberPendingReplacement({
    required OrderResponse order,
    String? replacementOrderId,
  }) {
    final replacement = _PendingOrderReplacement(
      externalOrderIds: {
        order.id,
        if (replacementOrderId != null && replacementOrderId.isNotEmpty)
          replacementOrderId,
      },
      verificationOrderId: replacementOrderId?.isNotEmpty == true
          ? replacementOrderId!
          : order.id,
    );
    setState(() {
      _editingOrder = null;
      _modifySymbolController.clear();
      _modifyPriceController.clear();
      _modifyQuantityController.clear();
      _modifyOrderType = 'LIMIT';
      _modifyTimeInForce = 'DAY';
      _pendingOrderReplacements[order.id] = replacement;
    });
  }

  void _reconcilePendingOrderReplacements(List<OrderResponse> orders) {
    final confirmedReplacementIds = _pendingOrderReplacements.entries
        .where((entry) {
          final order = orders
              .where(
                (candidate) => candidate.id == entry.value.verificationOrderId,
              )
              .firstOrNull;
          return order != null && order.status != 'UNKNOWN';
        })
        .map((entry) => entry.key)
        .toList();
    if (confirmedReplacementIds.isEmpty || !mounted) return;
    setState(() {
      for (final orderId in confirmedReplacementIds) {
        _pendingOrderReplacements.remove(orderId);
      }
    });
  }

  Future<void> _replaceOrder() async {
    if (_isSubmitting ||
        !_ensureTradingAccount(showNotice: _showModifyOrderNotice)) {
      return;
    }
    final order = _editingOrder;
    if (order == null || order.id.isEmpty) {
      _showModifyOrderNotice('请先选择一笔可改单的订单');
      return;
    }
    if (_isReplacementAwaiting(order)) {
      _showModifyOrderNotice('订单状态正在自动更新，请稍后再试');
      return;
    }
    if (_modifyOrderType != 'LIMIT' ||
        order.positionEffect == null ||
        order.quantity != order.quantity.truncateToDouble() ||
        (order.status != 'PENDING' && order.status != 'PARTIALLY_FILLED')) {
      _showModifyOrderNotice('该订单不支持改单');
      return;
    }
    final price = double.tryParse(_modifyPriceController.text.trim());
    if (price == null || price <= 0) {
      _showModifyOrderNotice('请输入有效限价，订单未发送');
      return;
    }
    final quantity = int.tryParse(_modifyQuantityController.text.trim());
    if (quantity == null || quantity < 1) {
      _showModifyOrderNotice('请输入有效的整数数量，订单未发送');
      return;
    }
    if (quantity <= (order.filledQuantity ?? 0)) {
      _showModifyOrderNotice('改单后的总数量必须大于已成交数量，订单未发送');
      return;
    }

    final confirmed = await _confirmAction(
      title: '确认改单',
      details:
          '${order.symbol} ${order.side} ${order.positionEffect} · '
          '原数量 ${_formatQuantity(order.quantity)} 股，'
          '已成交 ${_formatQuantity(order.filledQuantity ?? 0)} 股\n'
          '新总数量 $quantity 股\n'
          '新限价：${price.toStringAsFixed(2)}',
      actionLabel: '确认改单',
      actionColor: AppColors.accent,
    );
    if (!confirmed || !mounted) return;
    setState(() => _isSubmitting = true);
    try {
      final replacementOrderId = await ref
          .read(ordersRepositoryProvider)
          .replaceOrder(
            order.id,
            symbol: order.symbol,
            side: order.side,
            positionEffect: order.positionEffect!,
            orderType: 'LIMIT',
            quantity: quantity,
            timeInForce: _modifyTimeInForce,
            limitPrice: price,
          );
      if (!mounted) return;
      _rememberPendingReplacement(
        order: order,
        replacementOrderId: replacementOrderId,
      );
      _invalidateTradingData();
      _showModifyOrderNotice('改单已提交');
    } on DioException catch (exception) {
      _recheckAccountBindingAfterNotFound(exception);
      if (!mounted) return;
      _rememberPendingReplacement(order: order);
      _invalidateTradingData();
      ref.invalidate(ordersProvider);
      _showModifyOrderNotice(_responseMessage(exception, '改单结果尚未确认，请勿重复提交。'));
    } on FormatException {
      if (!mounted) return;
      _rememberPendingReplacement(order: order);
      _invalidateTradingData();
      _showModifyOrderNotice('改单结果尚未确认，请勿重复提交。');
    } finally {
      if (mounted) setState(() => _isSubmitting = false);
    }
  }

  Future<void> _cancelOrder(OrderResponse order) async {
    if (!_ensureTradingAccount()) return;
    if (order.id.isEmpty) {
      _showNotice('该订单信息不完整，暂时无法撤单');
      return;
    }
    if (!_isCancellableOrder(order)) {
      _showNotice('该订单状态暂不支持撤单');
      return;
    }
    if (_cancellingOrderIds.contains(order.id)) return;
    final confirmed = await _confirmAction(
      title: '确认撤单',
      details:
          '${order.symbol} ${order.side} ${order.positionEffect ?? ''} · '
          '${_formatQuantity(order.quantity)} 股',
      actionLabel: '确认撤单',
      actionColor: AppColors.loss,
    );
    if (!confirmed || !mounted) return;
    setState(() => _cancellingOrderIds.add(order.id));
    try {
      await ref.read(ordersRepositoryProvider).cancelOrder(order.id);
      if (!mounted) return;
      _invalidateTradingData();
      _showNotice('撤单请求已提交，最终状态会在订单一览更新');
    } on DioException catch (exception) {
      if (!mounted) return;
      _showNotice(_responseMessage(exception, '撤单结果尚未确认，请勿重复提交。'));
    } finally {
      if (mounted) {
        setState(() => _cancellingOrderIds.remove(order.id));
      }
    }
  }

  Future<void> _cancelAllOrders() async {
    if (_isCancellingAllOrders ||
        !_ensureTradingAccount(showNotice: _showOrderPanelNotice)) {
      return;
    }
    if (_ordersState.isLoading) {
      _showOrderPanelNotice('订单仍在加载，暂不能撤单');
      return;
    }
    if (_ordersState.hasError) {
      _showOrderPanelNotice('订单读取失败，无法确定撤单范围');
      return;
    }
    final openOrders = _todayOrders
        .where(
          (order) =>
              _isCancellableOrder(order) &&
              !_cancellingOrderIds.contains(order.id),
        )
        .toList();
    if (openOrders.isEmpty) {
      _showOrderPanelNotice('没有可撤销的未完成订单');
      return;
    }
    final confirmed = await _confirmAction(
      title: '批量撤单确认',
      details: openOrders
          .map(
            (order) =>
                '${order.symbol} ${order.side} '
                '${_formatQuantity(order.quantity)} 股',
          )
          .join('\n'),
      actionLabel: '确认一键撤单',
      actionColor: AppColors.loss,
    );
    if (!confirmed || !mounted) return;

    setState(() {
      _isCancellingAllOrders = true;
      _cancellingOrderIds.addAll(openOrders.map((order) => order.id));
    });
    var cancelled = 0;
    String? failureMessage;
    try {
      for (final order in openOrders) {
        try {
          await ref.read(ordersRepositoryProvider).cancelOrder(order.id);
          cancelled++;
          if (mounted) {
            setState(() => _cancellingOrderIds.remove(order.id));
          }
        } on DioException catch (exception) {
          failureMessage = _responseMessage(
            exception,
            '第 ${cancelled + 1} 笔撤单结果未确认；后续请求未发送',
          );
          break;
        }
      }
    } finally {
      if (mounted) {
        setState(() {
          _isCancellingAllOrders = false;
          _cancellingOrderIds.removeAll(openOrders.map((order) => order.id));
        });
      }
    }
    if (!mounted) return;
    _invalidateTradingData();
    _showOrderPanelNotice(
      failureMessage == null
          ? '已提交 $cancelled/${openOrders.length} 笔撤单请求，最终状态会在订单一览更新'
          : '已提交 $cancelled/${openOrders.length} 笔撤单请求；$failureMessage',
    );
  }

  bool _isCancellableOrder(OrderResponse order) =>
      (order.status == 'PENDING' || order.status == 'PARTIALLY_FILLED') &&
      !_isReplacementAwaiting(order) &&
      !_hasOrderStatusMismatch(order) &&
      order.id.isNotEmpty;

  bool _isEditableOrder(OrderResponse order) =>
      _isCancellableOrder(order) &&
      (order.orderType ?? '').toUpperCase() == 'LIMIT' &&
      order.positionEffect != null &&
      order.quantity == order.quantity.truncateToDouble();

  bool _hasOrderStatusMismatch(OrderResponse order) {
    final filledQuantity = order.filledQuantity;
    if (filledQuantity == null) return order.status == 'FILLED';
    const tolerance = 0.00000001;
    return switch (order.status) {
      'PENDING' => filledQuantity > tolerance,
      'PARTIALLY_FILLED' =>
        filledQuantity <= tolerance ||
            filledQuantity >= order.quantity - tolerance,
      'FILLED' => (filledQuantity - order.quantity).abs() > tolerance,
      _ => false,
    };
  }

  bool _needsOrderStatusVerification(OrderResponse order) =>
      order.status == 'UNKNOWN' || _hasOrderStatusMismatch(order);

  Future<void> _cancelTopVisibleOpenOrder() async {
    if (!_ensureTradingAccount()) return;
    if (_ordersState.isLoading) {
      _showNotice('订单仍在加载，暂不能撤单');
      return;
    }
    if (_ordersState.hasError) {
      _showNotice('订单读取失败，无法确定撤单目标');
      return;
    }

    for (final order in _visibleOrders) {
      if (_isCancellableOrder(order) &&
          !_cancellingOrderIds.contains(order.id)) {
        await _cancelOrder(order);
        return;
      }
    }
    _showNotice('当前订单列表没有可撤销的未完成订单');
  }

  Future<void> _closeAllPositions() async {
    if (_isSubmitting ||
        _isClosingAllPositions ||
        !_ensureTradingAccount(showNotice: _showPositionsNotice)) {
      return;
    }
    final clientOperationId = List<int>.generate(
      16,
      (_) => _secureRandom.nextInt(256),
    ).map((byte) => byte.toRadixString(16).padLeft(2, '0')).join();
    setState(() => _isClosingAllPositions = true);
    var isSubmittingClose = false;
    try {
      final repository = ref.read(tradeRepositoryProvider);
      var preview = await repository.previewCloseAllPositions(
        clientOperationId: clientOperationId,
      );
      if (!mounted) return;
      if (preview.conflicts.isNotEmpty) {
        final conflicts = preview.conflicts;
        if (conflicts.any((conflict) => !conflict.cancellable)) {
          await _showCloseAllConflictBlockers(conflicts);
          if (!mounted) return;
          _showPositionsNotice('同标的挂单无法安全核验，未执行撤单或平仓，请先核对订单状态。');
          return;
        }
        final confirmedCancellation = await _confirmAction(
          title: '一键平仓需先处理同标的挂单',
          details: conflicts.map(_closeConflictLine).join('\n'),
          actionLabel: '确认撤销 ${conflicts.length} 笔挂单并重新预览',
          actionColor: AppColors.warning,
        );
        if (!confirmedCancellation || !mounted) return;
        if (_isSubmitting) {
          _showPositionsNotice('其他交易仍在处理中，请稍后重新预览平仓');
          return;
        }
        setState(() => _isSubmitting = true);
        isSubmittingClose = true;
        final cancellation = await repository.cancelCloseAllConflicts(
          clientOperationId: preview.clientOperationId,
          snapshotFingerprint: preview.snapshotFingerprint,
          conflictFingerprint: preview.conflictFingerprint,
        );
        if (cancellation.clientOperationId != preview.clientOperationId) {
          throw const FormatException('撤单响应批次编号不匹配');
        }
        if (!mounted) return;
        _invalidateTradingData();
        if (!cancellation.allTerminal) {
          await _showCloseAllConflictCancellationResults(cancellation.results);
          if (!mounted) return;
          _showPositionsNotice('撤单结果未确认或仍有订单未结束，已停止平仓；请核对订单状态，不要重复操作。');
          return;
        }

        preview = await repository.previewCloseAllPositions(
          clientOperationId: preview.clientOperationId,
        );
        if (!mounted) return;
        if (preview.conflicts.isNotEmpty) {
          await _showCloseAllConflictBlockers(preview.conflicts);
          if (!mounted) return;
          _showPositionsNotice('刷新后仍有同标的挂单，已停止平仓，请重新核对订单。');
          return;
        }
        setState(() => _isSubmitting = false);
        isSubmittingClose = false;
      }
      if (preview.orders.isEmpty) {
        _showPositionsNotice('当前账户没有可平仓持仓');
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
        actionColor: AppColors.loss,
      );
      if (!confirmed || !mounted) return;

      if (_isSubmitting) {
        _showPositionsNotice('其他交易仍在处理中，请稍后重新预览平仓');
        return;
      }
      setState(() => _isSubmitting = true);
      isSubmittingClose = true;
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
                        '${_closeResultStatus(result.status)}',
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
      if (!mounted) return;
      _showPositionsNotice(
        execution.allAccepted
            ? '已提交 ${execution.results.length} 笔平仓订单，最终成交状态尚待核对'
            : '平仓结果需核对，请查看操作结果',
      );
    } on DioException catch (exception) {
      _recheckAccountBindingAfterNotFound(exception);
      if (!mounted) return;
      _showPositionsNotice(
        _responseMessage(exception, '交易结果尚未确认，请核对订单状态，不要重复操作。'),
      );
    } on FormatException catch (exception) {
      if (!mounted) return;
      _showPositionsNotice('平仓响应无法核对：${exception.message}');
    } finally {
      if (mounted) {
        setState(() {
          _isClosingAllPositions = false;
          if (isSubmittingClose) _isSubmitting = false;
        });
      }
    }
  }

  String _closeConflictLine(CloseOrderConflict conflict) {
    final status = _closeConflictStatus(conflict.status);
    final action = conflict.cancellable ? '' : ' · 无法自动处理';
    return '${conflict.symbol} ${conflict.side} ${conflict.quantity} · $status$action';
  }

  String _closeConflictStatus(String status) => switch (status) {
    'PENDING' => '未成交',
    'PARTIALLY_FILLED' => '部分成交',
    'UNKNOWN' => '结果待核对',
    'FILLED' => '已成交',
    'CANCELLED' => '已取消',
    'REJECTED' => '已拒绝',
    'EXPIRED' => '已过期',
    'NOT_SUBMITTED' => '未提交',
    _ => '状态未知',
  };

  Future<void> _showCloseAllConflictBlockers(
    List<CloseOrderConflict> conflicts,
  ) async {
    await showDialog<void>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('无法安全自动处理同标的挂单'),
        content: SizedBox(
          width: 460,
          child: ListView(
            shrinkWrap: true,
            children: [
              ...conflicts.map(
                (conflict) => Padding(
                  padding: const EdgeInsets.symmetric(vertical: 4),
                  child: Text(_closeConflictLine(conflict)),
                ),
              ),
              const SizedBox(height: 8),
              const Text('未执行撤单或平仓，请先在订单列表核对订单状态。'),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext),
            child: const Text('关闭'),
          ),
        ],
      ),
    );
  }

  Future<void> _showCloseAllConflictCancellationResults(
    List<CloseOrderConflictCancellationResult> results,
  ) async {
    await showDialog<void>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('撤单结果需核对'),
        content: SizedBox(
          width: 460,
          child: ListView(
            shrinkWrap: true,
            children: [
              ...results.map(
                (result) => Padding(
                  padding: const EdgeInsets.symmetric(vertical: 4),
                  child: Text(
                    '${result.symbol} ${result.side} '
                    '${result.quantity} · ${_closeConflictStatus(result.status)}',
                  ),
                ),
              ),
              const SizedBox(height: 8),
              const Text('平仓未继续。请核对订单状态，不要重复操作。'),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext),
            child: const Text('关闭'),
          ),
        ],
      ),
    );
  }

  String _closeResultStatus(String status) => switch (status) {
    'ACCEPTED' => '订单已受理（未确认成交）',
    'REJECTED' => '未受理',
    'UNKNOWN' => '结果待核对',
    'NOT_SUBMITTED' => '未提交',
    _ => '状态未知',
  };

  void _invalidateTradingData() {
    if (!_isAccountBound(ref.read(currentAccountBoundProvider))) return;
    ref
      ..invalidate(ordersProvider)
      ..invalidate(positionsProvider)
      ..invalidate(realtimePortfolioSnapshotProvider)
      ..invalidate(assetViewProvider)
      ..invalidate(portfolioSyncStatusProvider)
      ..invalidate(watchlistProvider)
      ..invalidate(marketQuotesProvider);
  }

  Future<void> _refreshAll() async {
    try {
      final accountBound = await ref.read(currentAccountBoundProvider.future);
      if (!accountBound) return;
      ref
        ..invalidate(ordersProvider)
        ..invalidate(positionsProvider)
        ..invalidate(assetViewProvider)
        ..invalidate(portfolioSyncStatusProvider)
        ..invalidate(watchlistProvider)
        ..invalidate(marketQuotesProvider);
      await Future.wait([
        ref.read(ordersProvider.future),
        ref.read(positionsProvider.future),
        ref.read(assetViewProvider.future),
        ref.read(portfolioSyncStatusProvider.future),
        ref.read(watchlistProvider.future),
      ]);
    } on NetworkUnavailableException {
      // The app shell displays connection status persistently.
    } on ReadConnectionExhaustedException {
      // The app shell displays connection status persistently.
    } on DioException catch (exception) {
      if (mounted) _showNotice(_responseMessage(exception, '刷新失败，请稍后重试'));
    }
  }

  MarketQuote? _quoteFor(String symbol) {
    final liveQuote = _liveQuoteFor(symbol);
    final watchlistQuote =
        (_watchlistState.valueOrNull ?? const <WatchlistItem>[])
            .where((item) => item.symbol.toUpperCase() == symbol.toUpperCase())
            .firstOrNull;
    if (liveQuote == null && watchlistQuote == null) return null;
    return MarketQuote(
      symbol: symbol,
      lastPrice: liveQuote?.lastPrice ?? watchlistQuote?.lastPrice,
      previousClose: liveQuote?.previousClose,
      bidPrice: liveQuote?.bidPrice ?? watchlistQuote?.bidPrice,
      askPrice: liveQuote?.askPrice ?? watchlistQuote?.askPrice,
      timestamp: liveQuote?.timestamp,
    );
  }

  MarketQuote? _liveQuoteFor(String symbol) =>
      _quotesState.valueOrNull?[symbol.toUpperCase()];

  @override
  Widget build(BuildContext context) {
    final accountStatus = ref.watch(currentAccountBoundProvider);
    final accountBound = _isAccountBound(accountStatus);
    if (accountBound) {
      ref.listen(realtimePortfolioSnapshotProvider, (previous, current) {
        if (current.positions != null &&
            previous?.positions != current.positions) {
          ref.invalidate(assetViewProvider);
        }
      });
      ref.listen(portfolioSyncStatusProvider, (previous, next) {
        final previousStatus = previous?.valueOrNull;
        final currentStatus = next.valueOrNull;
        if (currentStatus == null) return;
        final orderSyncCompleted =
            previousStatus?.orders.isRunning == true &&
            !currentStatus.orders.isRunning;
        final initialSnapshotAvailable =
            previousStatus == null &&
            !currentStatus.isRunning &&
            (currentStatus.orders.lastSuccessAt != null ||
                currentStatus.positions.lastSuccessAt != null);
        final isTastytrade =
            currentStatus.brokerName.toUpperCase() == 'TASTYTRADE';
        if (!isTastytrade && (orderSyncCompleted || initialSnapshotAvailable)) {
          ref.invalidate(ordersProvider);
        }
      });
      ref.listen(ordersProvider, (previous, next) {
        if (next.isLoading || next.hasError || !next.hasValue) return;
        _reconcilePendingOrderReplacements(
          next.valueOrNull ?? const <OrderResponse>[],
        );
      });
      _ordersState = ref.watch(ordersProvider);
      _positionsState = ref.watch(livePositionsProvider);
      _assetViewState = ref.watch(assetViewProvider);
    } else if (_isAccountUnbound(accountStatus)) {
      _ordersState = const AsyncData<List<OrderResponse>>([]);
      _positionsState = const AsyncData<List<PositionResponse>>([]);
      _assetViewState = const AsyncData<List<AssetViewResponse>>([]);
    }
    _watchlistState = ref.watch(watchlistProvider);
    _quotesState = ref.watch(marketQuotesProvider);
    final formState = ref.watch(tradeFormProvider);
    final orderEntryBlocked =
        _isSubmitting || formState.isLoading || !accountBound;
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
        child: Focus(
          autofocus: true,
          onKeyEvent: (_, event) =>
              _handleOrderKeyboardShortcut(event, accountBound: accountBound),
          child: LayoutBuilder(
            builder: (context, constraints) {
              final isMobile = constraints.maxWidth < 800;
              return Padding(
                padding: EdgeInsets.all(isMobile ? 2 : 0),
                child: isMobile
                    ? _buildMobileLayout(
                        orderEntryBlocked: orderEntryBlocked,
                        accountStatus: accountStatus,
                      )
                    : _buildDesktopLayout(
                        orderEntryBlocked: orderEntryBlocked,
                        accountStatus: accountStatus,
                      ),
              );
            },
          ),
        ),
      ),
    );
  }

  Widget _buildDesktopLayout({
    required bool orderEntryBlocked,
    required AsyncValue<bool> accountStatus,
  }) {
    final accountBound = _isAccountBound(accountStatus);
    return Row(
      children: [
        Expanded(flex: 16, child: _watchlistPanel()),
        const SizedBox(width: 2),
        Expanded(
          flex: 84,
          child: Column(
            children: [
              Expanded(
                flex: 64,
                child: Row(
                  children: [
                    Expanded(
                      flex: 68,
                      child: _buildOrdersPanel(accountBound: accountBound),
                    ),
                    const SizedBox(width: 2),
                    Expanded(
                      flex: 32,
                      child: Column(
                        children: [
                          Expanded(
                            flex: 50,
                            child: _buildOrderTicket(
                              orderEntryBlocked: orderEntryBlocked,
                              accountStatus: accountStatus,
                            ),
                          ),
                          const SizedBox(height: 2),
                          Expanded(
                            flex: 50,
                            child: _changeOrderPanel(
                              accountBound: accountBound,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 2),
              Expanded(
                flex: 46,
                child: _buildPositionsPanel(accountBound: accountBound),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildMobileLayout({
    required bool orderEntryBlocked,
    required AsyncValue<bool> accountStatus,
  }) {
    final accountBound = _isAccountBound(accountStatus);
    return RefreshIndicator(
      onRefresh: _refreshAll,
      child: ListView(
        children: [
          SizedBox(height: 250, child: _watchlistPanel()),
          const SizedBox(height: 2),
          SizedBox(
            height: 360,
            child: _ordersPanel(accountBound: accountBound),
          ),
          const SizedBox(height: 2),
          SizedBox(
            height: 310,
            child: _orderTicketPanel(
              orderEntryBlocked: orderEntryBlocked,
              accountStatus: accountStatus,
            ),
          ),
          const SizedBox(height: 2),
          SizedBox(
            height: 230,
            child: _changeOrderPanel(accountBound: accountBound),
          ),
          const SizedBox(height: 2),
          SizedBox(
            height: 330,
            child: _positionsPanel(accountBound: accountBound),
          ),
        ],
      ),
    );
  }

  Widget _watchlistPanel() => LayoutBuilder(
    builder: (context, constraints) {
      final searchWidth = (constraints.maxWidth - 80)
          .clamp(80.0, 144.0)
          .toDouble();
      return _TradePanel(
        title: '自选股',
        trailing: _watchlistSearchField(width: searchWidth),
        child: _buildWatchlist(),
      );
    },
  );

  KeyEventResult _handleOrderKeyboardShortcut(
    KeyEvent event, {
    required bool accountBound,
  }) {
    if (event is! KeyDownEvent ||
        event.logicalKey != LogicalKeyboardKey.escape) {
      return KeyEventResult.ignored;
    }
    final focusedContext = FocusManager.instance.primaryFocus?.context;
    final isEditingText =
        focusedContext != null &&
        (focusedContext.widget is EditableText ||
            focusedContext.widget is TextField ||
            focusedContext.findAncestorWidgetOfExactType<EditableText>() !=
                null);
    if (isEditingText || _isOrderFilterMenuOpen) {
      return KeyEventResult.ignored;
    }
    if (!accountBound) return KeyEventResult.handled;
    if (HardwareKeyboard.instance.isShiftPressed) {
      unawaited(_cancelAllOrders());
    } else {
      unawaited(_cancelTopVisibleOpenOrder());
    }
    return KeyEventResult.handled;
  }

  Widget _ordersPanel({required bool accountBound}) => _TradePanel(
    title: '订单一览',
    titleAction: _keyboardShortcutHelpButton(
      'orders-shortcuts-help-button',
      tooltip: '订单操作说明',
      onPressed: _showOrderKeyboardShortcutHelp,
    ),
    trailing: _orderPanelActions(accountBound: accountBound),
    child: Column(
      children: [
        Expanded(
          child: _buildOrdersTable(
            accountBound: accountBound,
            unavailableMessage: _ordersUnavailableMessage(
              accountBound: accountBound,
            ),
          ),
        ),
        if (_inlineNotices['orders'] case final notice?) ...[
          const SizedBox(height: 6),
          _inlineTradeNotice(notice, key: 'bulk-cancel-notice'),
        ],
      ],
    ),
  );

  bool _hasConfirmedOrderSnapshot({required bool accountBound}) =>
      accountBound &&
      _ordersState.hasValue &&
      !_ordersState.isLoading &&
      !_ordersState.hasError;

  String? _ordersUnavailableMessage({required bool accountBound}) {
    if (!accountBound) return null;
    if (_ordersState.isLoading) return '正在加载订单';
    if (_ordersState.hasError) return '订单数据暂不可用，请检查连接后重试';
    return null;
  }

  Widget _orderTicketPanel({
    required bool orderEntryBlocked,
    required AsyncValue<bool> accountStatus,
  }) => _buildOrderTicket(
    orderEntryBlocked: orderEntryBlocked,
    accountStatus: accountStatus,
  );

  Widget _changeOrderPanel({required bool accountBound}) => _TradePanel(
    title: '更改订单',
    titleAction: _keyboardShortcutHelpButton(
      'modify-order-help-button',
      tooltip: '改单说明',
      onPressed: _showModifyOrderHelp,
    ),
    contentPadding: const EdgeInsets.fromLTRB(8, 14, 8, 0),
    child: _buildChangeOrder(accountBound: accountBound),
  );

  Widget _positionsPanel({required bool accountBound}) => LayoutBuilder(
    builder: (context, constraints) {
      final hasPositionSnapshot = _positionsState.valueOrNull != null;
      final positionNotice = _inlineNotices['positions'];
      final warningWidth = (constraints.maxWidth - 250)
          .clamp(0.0, 500.0)
          .toDouble();
      return _TradePanel(
        title: '在仓一览',
        titleAction: _keyboardShortcutHelpButton(
          'positions-help-button',
          tooltip: '在仓一览说明',
          onPressed: _showPositionsHelp,
        ),
        trailing: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            ConstrainedBox(
              constraints: BoxConstraints(maxWidth: warningWidth),
              child: _closeAllPositionsWarning(),
            ),
            const SizedBox(width: 8),
            _keyboardShortcutHelpButton(
              'close-all-positions-help-button',
              tooltip: AppLocalizations.of(context).closeAllPositionsHelpTitle,
              onPressed: _showCloseAllPositionsHelp,
            ),
            const SizedBox(width: 4),
            FilledButton.icon(
              key: const ValueKey('close-all-positions-button'),
              onPressed:
                  _isSubmitting ||
                      _isClosingAllPositions ||
                      !accountBound ||
                      !hasPositionSnapshot
                  ? null
                  : _closeAllPositions,
              icon: const Icon(Icons.warning_amber_rounded, size: 16),
              label: const Text('一键平仓'),
              style: FilledButton.styleFrom(
                backgroundColor: _closeAllButtonBackground,
                foregroundColor: AppColors.warning,
                minimumSize: const Size(112, 34),
                padding: const EdgeInsets.symmetric(horizontal: 12),
                side: BorderSide(
                  color: AppColors.warning.withValues(alpha: 0.65),
                ),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(5),
                ),
              ).copyWith(overlayColor: appButtonInteractionOverlay),
            ),
          ],
        ),
        child: Column(
          children: [
            Expanded(child: _buildPositionsTable(accountBound: accountBound)),
            if (positionNotice case final notice?) ...[
              const SizedBox(height: 6),
              _inlineTradeNotice(notice, key: 'close-all-positions-notice'),
            ],
          ],
        ),
      );
    },
  );

  Widget _closeAllPositionsWarning() => Container(
    key: const ValueKey('close-all-positions-warning'),
    padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 5),
    decoration: BoxDecoration(
      color: AppColors.warning.withValues(alpha: 0.10),
      border: Border.all(color: AppColors.warning.withValues(alpha: 0.4)),
      borderRadius: BorderRadius.circular(4),
    ),
    child: const Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(Icons.warning_amber_rounded, color: AppColors.warning, size: 14),
        SizedBox(width: 6),
        Flexible(
          child: Text(
            '一键平仓会关闭全部持仓，请核对后确认。',
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(color: AppColors.warning, fontSize: 10),
          ),
        ),
      ],
    ),
  );

  Widget _buildOrdersPanel({required bool accountBound}) =>
      _ordersPanel(accountBound: accountBound);

  Widget _buildOrderTicket({
    required bool orderEntryBlocked,
    required AsyncValue<bool> accountStatus,
  }) => _TradePanel(
    title: '快速下单',
    titleAction: _keyboardShortcutHelpButton(
      'quick-order-shortcuts-help-button',
      tooltip: '快速下单说明',
      onPressed: _showQuickOrderKeyboardShortcutHelp,
    ),
    trailing: _accountTradeStatus(
      accountStatus,
      connectionNotice: ref.watch(connectionNoticeProvider),
    ),
    contentPadding: const EdgeInsets.fromLTRB(8, 14, 8, 0),
    child: SingleChildScrollView(
      key: const ValueKey('quick-order-content-scroll'),
      primary: false,
      child: _buildTicket(
        orderEntryBlocked: orderEntryBlocked,
        accountBound: _isAccountBound(accountStatus),
      ),
    ),
  );

  Widget? _accountTradeStatus(
    AsyncValue<bool> accountStatus, {
    required ConnectionNotice? connectionNotice,
  }) {
    if (connectionNotice != null || _isAccountBound(accountStatus)) return null;

    final isLoading = accountStatus.isLoading;
    final color = isLoading ? AppColors.warning : AppColors.loss;
    final message = isLoading
        ? '正在确认账户'
        : _isAccountUnbound(accountStatus)
        ? '未绑定交易账户，交易不可用'
        : '账户状态未确认 · 交易已禁用';

    return Tooltip(
      message: message,
      child: Container(
        key: const ValueKey('trade-account-unavailable'),
        constraints: const BoxConstraints(maxWidth: 205),
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 5),
        decoration: BoxDecoration(
          color: color.withValues(alpha: 0.14),
          border: Border.all(color: color.withValues(alpha: 0.7)),
          borderRadius: BorderRadius.circular(4),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(
              isLoading ? Icons.hourglass_top_rounded : Icons.block_rounded,
              color: color,
              size: 14,
            ),
            const SizedBox(width: 5),
            Flexible(
              child: Text(
                message,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: color,
                  fontSize: 10,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildPositionsPanel({required bool accountBound}) =>
      _positionsPanel(accountBound: accountBound);

  Widget _buildWatchlist() {
    final searchResults = _watchlistFilter.isEmpty
        ? const AsyncValue.data(<StockSuggestion>[])
        : ref.watch(stockSearchProvider(_watchlistFilter));
    final watchlistItems = _watchlistState.valueOrNull;
    return Column(
      children: [
        if (_watchlistFilter.isEmpty)
          Container(
            key: const ValueKey('watchlist-list-header'),
            height: 34,
            padding: const EdgeInsets.symmetric(horizontal: 8),
            decoration: const BoxDecoration(
              border: Border(bottom: BorderSide(color: AppColors.border)),
            ),
            child: const Row(
              children: [
                Expanded(
                  flex: 5,
                  child: Text(
                    '股票代码',
                    maxLines: 1,
                    softWrap: false,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 11,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
                SizedBox(width: 4),
                Expanded(
                  flex: 4,
                  child: Text(
                    '最新价',
                    maxLines: 1,
                    softWrap: false,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.right,
                    style: TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 11,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
                SizedBox(width: 8),
                Expanded(
                  flex: 4,
                  child: Text(
                    '涨跌幅',
                    maxLines: 1,
                    softWrap: false,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.right,
                    style: TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 11,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
              ],
            ),
          ),
        Expanded(
          child: _watchlistFilter.isNotEmpty
              ? _buildStockSearchResults(searchResults)
              : _buildWatchlistContent(watchlistItems),
        ),
      ],
    );
  }

  Widget _watchlistSearchField({required double width}) => SizedBox(
    width: width,
    height: 32,
    child: TextField(
      key: const ValueKey('watchlist-search-input'),
      controller: _watchlistSearch,
      style: const TextStyle(color: AppColors.textPrimary, fontSize: 13),
      decoration: InputDecoration(
        hintText: '股票代码',
        isDense: true,
        filled: true,
        fillColor: AppColors.inputBackground,
        border: OutlineInputBorder(
          borderRadius: BorderRadius.circular(4),
          borderSide: const BorderSide(color: AppColors.inputBorder),
        ),
        enabledBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(4),
          borderSide: const BorderSide(color: AppColors.inputBorder),
        ),
        focusedBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(4),
          borderSide: const BorderSide(color: AppColors.accent, width: 1.5),
        ),
        prefixIcon: const Icon(Icons.search, size: 16),
        prefixIconConstraints: const BoxConstraints.tightFor(
          width: 30,
          height: 30,
        ),
        suffixIcon: _watchlistFilter.isEmpty
            ? null
            : IconButton(
                key: const ValueKey('watchlist-search-clear'),
                tooltip: '清除搜索',
                onPressed: _watchlistSearch.clear,
                icon: const Icon(Icons.clear, size: 16),
                visualDensity: VisualDensity.compact,
                padding: EdgeInsets.zero,
                constraints: const BoxConstraints.tightFor(
                  width: 28,
                  height: 28,
                ),
              ),
        contentPadding: const EdgeInsets.symmetric(horizontal: 6, vertical: 6),
      ),
    ),
  );

  Widget _buildWatchlistContent(List<WatchlistItem>? items) {
    if (items != null) return _buildWatchlistItems(items);
    return const SizedBox.shrink();
  }

  Widget _buildWatchlistItems(List<WatchlistItem> items) {
    if (items.isEmpty) return const SizedBox.shrink();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Expanded(
          child: ListView.builder(
            itemCount: items.length,
            itemBuilder: (context, index) {
              final quote = items[index];
              final marketQuote = _quoteFor(quote.symbol);
              final selected = quote.symbol == _selectedSymbol;
              final companyName = quote.companyName.trim();
              final latestPrice = marketQuote?.lastPrice ?? quote.lastPrice;
              final previousClose = marketQuote?.previousClose;
              final liveChangePercent =
                  latestPrice != null &&
                      latestPrice.isFinite &&
                      latestPrice > 0 &&
                      previousClose != null &&
                      previousClose.isFinite &&
                      previousClose > 0
                  ? ((latestPrice - previousClose) / previousClose) * 100
                  : null;
              final changePercent =
                  liveChangePercent ?? quote.changePercent ?? 0;
              final hasLatestPrice =
                  latestPrice != null &&
                  latestPrice.isFinite &&
                  latestPrice > 0;
              final changeColor = changePercent == 0
                  ? AppColors.textSecondary
                  : changePercent > 0
                  ? AppColors.loss
                  : AppColors.gain;
              final changeBackgroundColor = changePercent == 0
                  ? AppColors.quoteMetricBackground
                  : changeColor.withValues(alpha: 0.16);
              return InkWell(
                onTap: () => _selectQuote(quote),
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 8,
                    vertical: 6,
                  ),
                  decoration: BoxDecoration(
                    color: selected
                        ? AppColors.accent.withValues(alpha: 0.12)
                        : Colors.transparent,
                    border: Border(
                      left: BorderSide(
                        color: selected ? AppColors.accent : Colors.transparent,
                        width: 2,
                      ),
                      bottom: const BorderSide(color: AppColors.border),
                    ),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Expanded(
                            flex: 5,
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  quote.symbol,
                                  maxLines: 1,
                                  softWrap: false,
                                  overflow: TextOverflow.ellipsis,
                                  style: const TextStyle(
                                    color: AppColors.textPrimary,
                                    fontSize: 12,
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                                if (companyName.isNotEmpty) ...[
                                  const SizedBox(height: 2),
                                  Text(
                                    companyName,
                                    maxLines: 1,
                                    softWrap: false,
                                    overflow: TextOverflow.ellipsis,
                                    style: const TextStyle(
                                      color: AppColors.textSecondary,
                                      fontSize: 10,
                                    ),
                                  ),
                                ],
                              ],
                            ),
                          ),
                          const SizedBox(width: 4),
                          Expanded(
                            flex: 4,
                            child: Text(
                              key: ValueKey(
                                'watchlist-last-price-${quote.symbol}',
                              ),
                              hasLatestPrice
                                  ? latestPrice.toStringAsFixed(2)
                                  : '—',
                              textAlign: TextAlign.right,
                              style: TextStyle(
                                color: changeColor,
                                fontSize: 12,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                          ),
                          const SizedBox(width: 8),
                          Expanded(
                            flex: 4,
                            child: Container(
                              key: ValueKey('watchlist-change-${quote.symbol}'),
                              height: 20,
                              alignment: Alignment.center,
                              decoration: BoxDecoration(
                                color: changeBackgroundColor,
                                borderRadius: BorderRadius.circular(3),
                              ),
                              child: Text(
                                '${changePercent > 0 ? '+' : ''}${changePercent.toStringAsFixed(2)}%',
                                maxLines: 1,
                                style: TextStyle(
                                  color: changePercent == 0
                                      ? AppColors.textSecondary
                                      : changeColor,
                                  fontSize: 10,
                                  fontWeight: FontWeight.w600,
                                ),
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
          ),
        ),
      ],
    );
  }

  Widget _buildStockSearchResults(
    AsyncValue<List<StockSuggestion>> searchResults,
  ) {
    return searchResults.when(
      loading: () => const SizedBox.shrink(),
      error: (_, _) => const SizedBox.shrink(),
      data: (items) {
        if (items.isEmpty) return const SizedBox.shrink();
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

  Widget _buildOrdersTable({
    required bool accountBound,
    required String? unavailableMessage,
  }) {
    final orders = _visibleOrders;
    final table = DataTable2(
      key: const ValueKey('orders-table'),
      fixedTopRows: 1,
      isVerticalScrollBarVisible: true,
      isHorizontalScrollBarVisible: false,
      scrollController: _ordersScrollController,
      headingRowHeight: 32,
      dataRowHeight: 34,
      horizontalMargin: 2,
      columnSpacing: 0,
      smRatio: 0.5,
      lmRatio: 2.0,
      dividerThickness: 0.5,
      border: const TableBorder(
        horizontalInside: BorderSide(color: AppColors.border, width: 0.5),
      ),
      headingTextStyle: const TextStyle(
        color: AppColors.textSecondary,
        fontSize: 12,
        fontWeight: FontWeight.w600,
      ),
      dataTextStyle: const TextStyle(
        color: AppColors.textPrimary,
        fontSize: 12,
        fontFeatures: [FontFeature.tabularFigures()],
      ),
      columns: const [
        DataColumn2(label: Center(child: Text('操作')), fixedWidth: 64),
        DataColumn2(
          label: Center(child: Text('代码')),
          fixedWidth: 42,
          minWidth: 42,
        ),
        DataColumn2(
          label: Center(child: Text('价格')),
          numeric: true,
          fixedWidth: 90,
        ),
        DataColumn2(
          label: Center(child: Text('数量')),
          numeric: true,
          fixedWidth: 68,
        ),
        DataColumn2(
          label: Center(child: Text('已成交')),
          numeric: true,
          fixedWidth: 68,
        ),
        DataColumn2(
          label: Center(child: Text('类型')),
          fixedWidth: 32,
          minWidth: 32,
        ),
        DataColumn2(
          label: Center(child: Text('方向')),
          fixedWidth: 32,
          minWidth: 32,
        ),
        DataColumn2(label: Center(child: Text('状态')), fixedWidth: 64),
        DataColumn2(
          label: Center(child: Text('详细')),
          size: ColumnSize.L,
        ),
      ],
      rows: orders.asMap().entries.map((entry) {
        final rowIndex = entry.key;
        final order = entry.value;
        final isMarketOrder = (order.orderType ?? '').toUpperCase() == 'MARKET';
        final hasFilledMarketPrice =
            isMarketOrder &&
            (order.filledQuantity ?? 0) > 0 &&
            (order.price ?? 0) > 0;
        final price = isMarketOrder
            ? hasFilledMarketPrice
                  ? order.price!.toStringAsFixed(2)
                  : '—'
            : order.price?.toStringAsFixed(2) ?? '—';
        final orderType = switch (order.orderType?.toUpperCase()) {
          'MARKET' => '市价',
          'LIMIT' => '限价',
          _ => '—',
        };
        final isCancelling = _cancellingOrderIds.contains(order.id);
        final canEdit =
            accountBound &&
            !_isSubmitting &&
            !isCancelling &&
            _isEditableOrder(order);
        final canCancel =
            accountBound && !isCancelling && _isCancellableOrder(order);
        final pendingReplacement = _replacementForOrder(order);
        final needsStatusVerification =
            _needsOrderStatusVerification(order) || pendingReplacement != null;
        final operation = SizedBox(
          width: 64,
          child: needsStatusVerification
              ? Tooltip(
                  message: _orderStatusVerificationHint(),
                  child: const SizedBox(
                    width: 26,
                    height: 26,
                    child: Center(
                      child: Icon(
                        Icons.sync,
                        size: 14,
                        color: AppColors.warning,
                      ),
                    ),
                  ),
                )
              : _isEditableOrder(order) || _isCancellableOrder(order)
              ? Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    if (_isEditableOrder(order))
                      _compactOrderAction(
                        key: ValueKey('edit-order-action-${order.id}'),
                        tooltip: '改单',
                        icon: Icons.edit_outlined,
                        onPressed: canEdit ? () => _editOrder(order) : null,
                      ),
                    if (_isEditableOrder(order) && _isCancellableOrder(order))
                      const SizedBox(width: 2),
                    if (_isCancellableOrder(order))
                      _compactOrderAction(
                        key: ValueKey('cancel-order-action-${order.id}'),
                        tooltip: '撤单',
                        icon: Icons.cancel_outlined,
                        onPressed: canCancel ? () => _cancelOrder(order) : null,
                      ),
                  ],
                )
              : const SizedBox.shrink(),
        );
        return DataRow(
          color: WidgetStatePropertyAll(
            rowIndex.isEven ? const Color(0xFF1D1E20) : null,
          ),
          cells: [
            _orderDataCell(order, operation, canEdit: false),
            _orderDataCell(order, Text(order.symbol), canEdit: canEdit),
            _orderDataCell(
              order,
              Text(price, key: ValueKey('order-price-${order.id}')),
              canEdit: canEdit,
            ),
            _orderDataCell(
              order,
              Text(_formatQuantity(order.quantity)),
              canEdit: canEdit,
            ),
            _orderDataCell(
              order,
              Text(
                order.filledQuantity == null
                    ? '—'
                    : _formatQuantity(order.filledQuantity!),
              ),
              canEdit: canEdit,
            ),
            _orderDataCell(
              order,
              Text(orderType, key: ValueKey('order-type-${order.id}')),
              canEdit: canEdit,
            ),
            _orderDataCell(
              order,
              Text(
                order.side == 'BUY' ? '买入' : '卖出',
                style: TextStyle(
                  color: order.side == 'BUY' ? AppColors.gain : AppColors.loss,
                ),
              ),
              canEdit: canEdit,
            ),
            _orderDataCell(
              order,
              _statusChip(
                order.status,
                needsVerification: _hasOrderStatusMismatch(order),
              ),
              canEdit: canEdit,
            ),
            _orderDataCell(
              order,
              _orderFailureReason(order),
              canEdit: false,
              alignment: Alignment.centerLeft,
            ),
          ],
        );
      }).toList(),
    );
    return Stack(
      fit: StackFit.expand,
      children: [
        table,
        if (orders.isEmpty && unavailableMessage != null)
          Positioned.fill(
            top: 40,
            child: Center(
              child: Text(
                unavailableMessage,
                style: const TextStyle(color: AppColors.textSecondary),
              ),
            ),
          ),
      ],
    );
  }

  DataCell _orderDataCell(
    OrderResponse order,
    Widget child, {
    required bool canEdit,
    Alignment alignment = Alignment.center,
  }) {
    return DataCell(
      Align(alignment: alignment, child: child),
      onDoubleTap: canEdit ? () => _editOrder(order) : null,
    );
  }

  Widget _orderFailureReason(OrderResponse order) {
    final isUnconfirmed = order.status == 'UNKNOWN';
    final text = isUnconfirmed
        ? '订单结果尚未确认，系统正在自动更新'
        : order.failureReasonDetail?.trim() ?? '';
    if (text.isEmpty) return const SizedBox.shrink();
    return Tooltip(
      message: text,
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 240),
        child: Text(
          text,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
            color: isUnconfirmed ? AppColors.warning : AppColors.loss,
            fontSize: 12,
          ),
        ),
      ),
    );
  }

  Widget _orderPanelActions({required bool accountBound}) {
    final orders = _todayOrders;
    final hasOrderSnapshot = _hasConfirmedOrderSnapshot(
      accountBound: accountBound,
    );
    final hasOrderData = accountBound && _ordersState.hasValue;
    final hasCancellableOrders = orders.any(
      (order) =>
          _isCancellableOrder(order) && !_cancellingOrderIds.contains(order.id),
    );
    final cancelledCount = orders
        .where((order) => order.status == 'CANCELLED')
        .length;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        OrderCountSummary(
          orderCount: hasOrderData ? orders.length : null,
          cancelledCount: hasOrderData ? cancelledCount : null,
        ),
        Container(
          key: const ValueKey('order-filter-divider'),
          width: 1,
          height: 16,
          margin: const EdgeInsets.symmetric(horizontal: 5),
          color: AppColors.border,
        ),
        const SizedBox(width: 20),
        MenuAnchor(
          onOpen: () => setState(() => _isOrderFilterMenuOpen = true),
          onClose: () {
            if (_isOrderFilterMenuOpen) {
              setState(() => _isOrderFilterMenuOpen = false);
            }
          },
          style: MenuStyle(
            backgroundColor: const WidgetStatePropertyAll(AppColors.cardBg),
            elevation: const WidgetStatePropertyAll(8),
            padding: const WidgetStatePropertyAll(
              EdgeInsets.symmetric(vertical: 4),
            ),
            shape: WidgetStatePropertyAll(
              RoundedRectangleBorder(borderRadius: BorderRadius.circular(5)),
            ),
          ),
          menuChildren: [
            for (final (value, label) in const [
              ('OPEN', '未完成/失败'),
              ('ALL', '全部'),
              ('FILLED', '已成交'),
              ('REJECTED', '失败'),
              ('CANCELLED', '已撤销'),
              ('UNKNOWN', '结果待确认'),
            ])
              MenuItemButton(
                key: ValueKey('order-filter-option-$value'),
                onPressed: hasOrderSnapshot
                    ? () {
                        setState(() {
                          _orderFilter = value;
                          _isOrderFilterMenuOpen = false;
                        });
                      }
                    : null,
                style: ButtonStyle(
                  minimumSize: const WidgetStatePropertyAll(Size(148, 48)),
                  backgroundColor: WidgetStateProperty.resolveWith((states) {
                    if (_orderFilter == value) {
                      return AppColors.accent.withValues(alpha: 0.12);
                    }
                    return null;
                  }),
                ),
                trailingIcon: _orderFilter == value
                    ? const Icon(Icons.check, size: 16, color: AppColors.accent)
                    : null,
                child: Text(label, style: const TextStyle(fontSize: 10)),
              ),
          ],
          builder: (context, controller, child) => TextButton(
            key: const ValueKey('order-filter-dropdown'),
            onPressed: hasOrderSnapshot
                ? () =>
                      controller.isOpen ? controller.close() : controller.open()
                : null,
            style: TextButton.styleFrom(
              foregroundColor: _isOrderFilterMenuOpen
                  ? AppColors.accent
                  : AppColors.textPrimary,
              backgroundColor: _isOrderFilterMenuOpen
                  ? AppColors.accent.withValues(alpha: 0.12)
                  : Colors.transparent,
              padding: const EdgeInsets.symmetric(horizontal: 8),
              minimumSize: const Size(88, 34),
            ).copyWith(overlayColor: appButtonInteractionOverlay),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Text(switch (_orderFilter) {
                  'OPEN' => '未完成/失败',
                  'FILLED' => '已成交',
                  'REJECTED' => '失败',
                  'CANCELLED' => '已撤销',
                  'UNKNOWN' => '结果待确认',
                  _ => '全部',
                }),
                const SizedBox(width: 8),
                AnimatedRotation(
                  turns: _isOrderFilterMenuOpen ? 0.5 : 0,
                  duration: const Duration(milliseconds: 150),
                  child: const Icon(
                    Icons.keyboard_arrow_down_rounded,
                    size: 16,
                    color: AppColors.textSecondary,
                  ),
                ),
              ],
            ),
          ),
        ),
        Tooltip(
          message: !accountBound
              ? _isAccountUnbound(ref.read(currentAccountBoundProvider))
                    ? '未绑定交易账户，暂不可撤单'
                    : '账户状态未确认，暂不可撤单'
              : !hasOrderSnapshot
              ? '订单数据暂不可用，暂不可撤单'
              : '按 Esc 撤销列表中最上方的未完成订单；按 Shift+Esc 撤销当日全部未完成订单',
          child: FilledButton.icon(
            key: const ValueKey('cancel-all-orders-button'),
            onPressed:
                _isCancellingAllOrders ||
                    !accountBound ||
                    !hasOrderSnapshot ||
                    !hasCancellableOrders
                ? null
                : _cancelAllOrders,
            icon: const Icon(Icons.cancel_outlined, size: 16),
            label: const Text('一键撤单'),
            style: FilledButton.styleFrom(
              backgroundColor: AppColors.loss,
              foregroundColor: AppColors.textPrimary,
              padding: const EdgeInsets.symmetric(horizontal: 8),
              minimumSize: const Size(112, 34),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(4),
              ),
            ).copyWith(overlayColor: appButtonInteractionOverlay),
          ),
        ),
      ],
    );
  }

  Widget _buildTicket({
    required bool orderEntryBlocked,
    required bool accountBound,
  }) {
    final quoteSymbol = _symbolController.text.trim().toUpperCase();
    final quote = _liveQuoteFor(quoteSymbol);
    final hasSelectedSymbol = quoteSymbol.isNotEmpty;
    _initializeLimitPricesFromQuote();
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
                onChanged: _onTradeSymbolChanged,
                capitalization: TextCapitalization.characters,
                enabled: accountBound,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _quoteActionColumn(
                label: 'ASK',
                value: hasSelectedSymbol
                    ? quote?.askPrice?.toStringAsFixed(2) ?? ''
                    : '',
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
                label: 'BID',
                value: hasSelectedSymbol
                    ? quote?.bidPrice?.toStringAsFixed(2) ?? ''
                    : '',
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
                    enabled: accountBound,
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
                onPriceChanged: (_) => _buyLimitEdited = true,
                orderEntryBlocked: orderEntryBlocked,
                inputEnabled: accountBound,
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
                onPriceChanged: (_) => _sellLimitEdited = true,
                orderEntryBlocked: orderEntryBlocked,
                inputEnabled: accountBound,
              ),
            ),
          ],
        ),
        if (_inlineNotices['quick-order'] case final notice?) ...[
          const SizedBox(height: 8),
          _inlineTradeNotice(notice, key: 'quick-order-notice'),
        ],
      ],
    );
  }

  Widget _buildChangeOrder({required bool accountBound}) {
    final hasEditingOrder = _editingOrder?.symbol.trim().isNotEmpty ?? false;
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
                enabled: accountBound,
                height: 36,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _ticketInput(
                label: '金额',
                controller: _modifyPriceController,
                key: const ValueKey('modify-order-price-input'),
                decimal: true,
                readOnly: !hasEditingOrder,
                enabled: accountBound,
                height: 36,
              ),
            ),
          ],
        ),
        const SizedBox(height: 9),
        _ticketInput(
          label: '数量',
          controller: _modifyQuantityController,
          key: const ValueKey('modify-order-quantity-input'),
          numeric: true,
          readOnly: !hasEditingOrder,
          enabled: accountBound,
          height: 36,
        ),
        const SizedBox(height: 16),
        Row(
          children: [
            Expanded(
              child: SizedBox(
                height: 26,
                child: FilledButton(
                  key: const ValueKey('replace-order-button'),
                  onPressed: accountBound && _canReplaceEditingOrder
                      ? _replaceOrder
                      : null,
                  style: FilledButton.styleFrom(
                    backgroundColor: AppColors.accent,
                    foregroundColor: AppColors.textPrimary,
                    padding: const EdgeInsets.symmetric(horizontal: 8),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(4),
                    ),
                  ).copyWith(overlayColor: appButtonInteractionOverlay),
                  child: const Text('更改订单'),
                ),
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: SizedBox(
                height: 26,
                child: OutlinedButton(
                  key: const ValueKey('cancel-edit-order-button'),
                  onPressed: _editingOrder != null && !_isSubmitting
                      ? _clearOrderEdit
                      : null,
                  style: OutlinedButton.styleFrom(
                    foregroundColor: AppColors.textSecondary,
                    padding: const EdgeInsets.symmetric(horizontal: 8),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(4),
                    ),
                  ).copyWith(overlayColor: appButtonInteractionOverlay),
                  child: const Text('取消'),
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
        if (_inlineNotices['modify-order'] case final notice?)
          _inlineTradeNotice(notice, key: 'modify-order-notice'),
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
    ValueChanged<String>? onPriceChanged,
    required bool orderEntryBlocked,
    required bool inputEnabled,
  }) {
    return Column(
      children: [
        _ticketInput(
          label: '限价',
          controller: controller,
          key: inputKey,
          decimal: true,
          onChanged: onPriceChanged,
          enabled: inputEnabled,
        ),
        const SizedBox(height: 5),
        _quickOrderButton(
          actionLabel: actionLabel,
          side: side,
          type: 'LIMIT',
          orderEntryBlocked: orderEntryBlocked,
        ),
      ],
    );
  }

  Widget _quoteValue(String label, String value, Color color) {
    return SizedBox(
      height: 36,
      child: InputDecorator(
        decoration: _ticketInputDecoration(label: label, readOnly: true),
        child: Align(
          alignment: Alignment.centerRight,
          child: Text(
            key: ValueKey('quote-value-$label'),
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
    double height = 36,
    String? suffix,
    bool decimal = false,
    bool numeric = false,
    bool readOnly = false,
    bool enabled = true,
    ValueChanged<String>? onSubmitted,
    ValueChanged<String>? onChanged,
    TextCapitalization capitalization = TextCapitalization.none,
  }) {
    return SizedBox(
      height: height,
      child: Focus(
        onFocusChange: (_) => setState(() {}),
        onKeyEvent: (_, event) => _handleTicketInputKey(
          controller,
          event,
          numeric: numeric,
          decimal: decimal,
          readOnly: readOnly || !enabled,
          onChanged: onChanged,
        ),
        child: Builder(
          builder: (context) => InputDecorator(
            isFocused: !readOnly && Focus.of(context).hasFocus,
            decoration: _ticketInputDecoration(
              label: label,
              suffix: suffix,
              readOnly: readOnly,
              height: height,
            ),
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
                onChanged: onChanged,
                enabled: enabled,
                readOnly: readOnly || !enabled,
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
                      disabledBorder: InputBorder.none,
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
    bool readOnly = false,
    double height = 36,
  }) {
    final isEditable = !readOnly;
    final borderColor = isEditable
        ? AppColors.inputBorder
        : AppColors.disabledInputBorder;
    return InputDecoration(
      enabled: true,
      filled: true,
      fillColor: isEditable
          ? AppColors.inputBackground
          : AppColors.disabledInputBackground,
      labelText: label,
      suffixText: suffix,
      floatingLabelBehavior: FloatingLabelBehavior.always,
      isDense: true,
      constraints: BoxConstraints.tightFor(height: height),
      contentPadding: const EdgeInsets.symmetric(horizontal: 9, vertical: 2),
      border: _ticketFieldBorder(borderColor),
      enabledBorder: _ticketFieldBorder(borderColor),
      focusedBorder: _ticketFieldBorder(
        isEditable ? AppColors.accent : AppColors.disabledInputBorder,
        width: isEditable ? 1.5 : 1,
      ),
      errorBorder: _ticketFieldBorder(AppColors.loss),
      focusedErrorBorder: _ticketFieldBorder(AppColors.loss),
      disabledBorder: _ticketFieldBorder(AppColors.disabledInputBorder),
    );
  }

  OutlineInputBorder _ticketFieldBorder(Color color, {double width = 1}) =>
      OutlineInputBorder(
        borderRadius: BorderRadius.circular(4),
        borderSide: BorderSide(color: color, width: width),
      );

  Widget _quickOrderButton({
    required String actionLabel,
    required String side,
    required String type,
    required bool orderEntryBlocked,
  }) {
    final buttonColor = side == 'BUY' ? AppColors.loss : AppColors.gain;
    return SizedBox(
      width: double.infinity,
      height: 24,
      child: FilledButton(
        onPressed: orderEntryBlocked || _symbolController.text.trim().isEmpty
            ? null
            : () => _runQuickAction(side, type),
        style: FilledButton.styleFrom(
          backgroundColor: buttonColor,
          foregroundColor: AppColors.textPrimary,
          padding: const EdgeInsets.symmetric(horizontal: 6),
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(4)),
        ).copyWith(overlayColor: appButtonInteractionOverlay),
        child: Text(
          actionLabel,
          maxLines: 1,
          style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w600),
        ),
      ),
    );
  }

  Widget _buildPositionsTable({required bool accountBound}) {
    final positions = _positionRows;
    final hasPositionData = accountBound && _positionsState.hasValue;
    final assetViews = accountBound && _assetViewState.hasValue
        ? _assetViewState.valueOrNull
        : null;
    final holdingProfit = accountBound && positions.isEmpty
        ? 0.0
        : hasPositionData
        ? positions.fold<double>(
            0,
            (total, position) => total + position.unrealizedPnl,
          )
        : null;
    final totalShares =
        assetViews != null &&
            assetViews.every((asset) => asset.totalQuantity != null)
        ? assetViews.fold<double>(
            0,
            (total, asset) => total + asset.totalQuantity!,
          )
        : null;
    final realizedProfit =
        assetViews != null &&
            assetViews.every((asset) => asset.realizedPnl != null)
        ? assetViews.fold<double>(
            0,
            (total, asset) => total + asset.realizedPnl!,
          )
        : null;
    final totalProfit =
        assetViews != null &&
            assetViews.every((asset) => asset.totalPnl != null)
        ? assetViews.fold<double>(0, (total, asset) => total + asset.totalPnl!)
        : null;
    return LayoutBuilder(
      builder: (context, constraints) {
        final compact = constraints.maxWidth < 700;
        final summary = _positionsSummary(
          holdingProfit: holdingProfit,
          realizedProfit: realizedProfit,
          totalProfit: totalProfit,
          totalShares: totalShares,
          compact: compact,
        );
        if (compact) {
          return Column(
            children: [
              SizedBox(height: 88, child: summary),
              const Divider(height: 8, color: AppColors.border),
              Expanded(
                child: _buildPositionsDataTable(accountBound: accountBound),
              ),
            ],
          );
        }
        return Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: SizedBox(
                height: constraints.maxHeight,
                child: _buildPositionsDataTable(accountBound: accountBound),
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
    );
  }

  Widget _buildPositionsDataTable({required bool accountBound}) {
    final positions = _positionRows;
    final hasPositionSnapshot =
        accountBound &&
        _positionsState.hasValue &&
        !_positionsState.isLoading &&
        !_positionsState.hasError;
    final unavailableMessage = !accountBound
        ? null
        : _positionsState.isLoading
        ? '正在加载持仓'
        : _positionsState.hasError
        ? '持仓数据暂不可用'
        : null;
    final emptyMessage = hasPositionSnapshot ? '暂无持仓' : unavailableMessage;
    final table = DataTable2(
      key: const ValueKey('positions-table'),
      fixedTopRows: 1,
      isVerticalScrollBarVisible: true,
      isHorizontalScrollBarVisible: true,
      minWidth: 828,
      scrollController: _positionsScrollController,
      headingRowHeight: 32,
      dataRowHeight: 34,
      horizontalMargin: 2,
      columnSpacing: 2,
      dividerThickness: 0.5,
      border: const TableBorder(
        horizontalInside: BorderSide(color: AppColors.border, width: 0.5),
      ),
      headingTextStyle: const TextStyle(
        color: AppColors.textSecondary,
        fontSize: 12,
        fontWeight: FontWeight.w600,
      ),
      dataTextStyle: const TextStyle(
        color: AppColors.textPrimary,
        fontSize: 12,
        fontFeatures: [FontFeature.tabularFigures()],
      ),
      columns: const [
        DataColumn2(label: Text('股票代码'), fixedWidth: 60),
        DataColumn2(label: Text('方向'), fixedWidth: 32, minWidth: 32),
        DataColumn2(label: Text('持仓股数'), numeric: true, fixedWidth: 72),
        DataColumn2(label: Text('平均成本价'), numeric: true, fixedWidth: 88),
        DataColumn2(label: Text('现价'), numeric: true, fixedWidth: 88),
        DataColumn2(label: Text('市值'), numeric: true, fixedWidth: 138),
        DataColumn2(label: Text('持仓盈亏'), numeric: true, size: ColumnSize.M),
        DataColumn2(label: Text('已实现盈亏'), numeric: true, size: ColumnSize.M),
        DataColumn2(label: Text('总净利'), numeric: true, size: ColumnSize.M),
        DataColumn2(label: Text('今日成交股数'), numeric: true, size: ColumnSize.M),
      ],
      rows: positions.asMap().entries.map((entry) {
        final rowIndex = entry.key;
        final position = entry.value;
        return DataRow(
          color: WidgetStatePropertyAll(
            rowIndex.isEven ? const Color(0xFF1D1E20) : null,
          ),
          cells: [
            DataCell(Text(position.symbol)),
            DataCell(
              Text(
                position.quantity < 0 ? '空' : '多',
                style: TextStyle(
                  color: position.quantity < 0
                      ? AppColors.loss
                      : AppColors.gain,
                  fontSize: 12,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ),
            DataCell(Text(_formatQuantity(position.quantity.abs()))),
            DataCell(Text(position.averageCost.toStringAsFixed(2))),
            DataCell(Text(position.currentPrice?.toStringAsFixed(2) ?? '—')),
            DataCell(Text(position.marketValue?.toStringAsFixed(2) ?? '—')),
            DataCell(
              _pnlCell(
                position.unrealizedPnl,
                rate: position.unrealizedPnlRate,
              ),
            ),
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
    );
    return Stack(
      fit: StackFit.expand,
      children: [
        table,
        if (positions.isEmpty && emptyMessage != null)
          Positioned.fill(
            top: 40,
            child: Center(
              child: Text(
                emptyMessage,
                style: const TextStyle(color: AppColors.textSecondary),
              ),
            ),
          ),
      ],
    );
  }

  Widget _positionsSummary({
    required double? holdingProfit,
    required double? realizedProfit,
    required double? totalProfit,
    required double? totalShares,
    required bool compact,
  }) {
    final holdingColor = (holdingProfit ?? 0) >= 0
        ? AppColors.gain
        : AppColors.loss;
    final realizedColor = (realizedProfit ?? 0) >= 0
        ? AppColors.gain
        : AppColors.loss;
    final totalColor = (totalProfit ?? 0) >= 0
        ? AppColors.gain
        : AppColors.loss;
    final holdingText = holdingProfit == null
        ? '0.00'
        : '${holdingProfit >= 0 ? '+' : ''}${holdingProfit.toStringAsFixed(2)}';
    final realizedText = realizedProfit == null
        ? '0.00'
        : '${realizedProfit >= 0 ? '+' : ''}${realizedProfit.toStringAsFixed(2)}';
    final totalText = totalProfit == null
        ? '0.00'
        : '${totalProfit >= 0 ? '+' : ''}${totalProfit.toStringAsFixed(2)}';
    final metrics = [
      ('持仓盈亏', holdingText, holdingColor),
      ('已实现盈亏', realizedText, realizedColor),
      ('总净利', totalText, totalColor),
      (
        '今日成交股数',
        totalShares == null ? '0' : _formatQuantity(totalShares),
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
          ? Column(
              children: [
                Expanded(child: _compactSummaryRow(metrics, 0)),
                Expanded(child: _compactSummaryRow(metrics, 2)),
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

  Widget _compactSummaryRow(List<(String, String, Color)> metrics, int start) {
    return Row(
      children: [
        for (var index = start; index < start + 2; index++) ...[
          if (index > start) const SizedBox(width: 8),
          Expanded(
            child: _compactSummaryMetric(
              metrics[index].$1,
              metrics[index].$2,
              metrics[index].$3,
            ),
          ),
        ],
      ],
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
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 10),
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

  Widget _pnlCell(double? value, {double? rate}) {
    final color = value == null
        ? AppColors.textSecondary
        : value >= 0
        ? AppColors.gain
        : AppColors.loss;
    final amount = value == null
        ? '—'
        : '${value >= 0 ? '+' : ''}${value.toStringAsFixed(2)}';
    final amountText = Text(
      amount,
      maxLines: 1,
      softWrap: false,
      overflow: TextOverflow.ellipsis,
      style: TextStyle(color: color, fontSize: 12),
    );
    if (rate == null) return amountText;

    final percent = rate * 100;
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.end,
      children: [
        amountText,
        Text(
          '(${percent >= 0 ? '+' : ''}${percent.toStringAsFixed(2)}%)',
          maxLines: 1,
          softWrap: false,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(color: color, fontSize: 10),
        ),
      ],
    );
  }

  String _formatQuantity(double value) {
    final text = value.toStringAsFixed(4);
    return text.replaceFirst(RegExp(r'\.?0+$'), '');
  }

  String _orderStatusVerificationHint() => '订单状态正在更新，请稍后查看。';

  Widget _statusChip(String status, {bool needsVerification = false}) {
    if (needsVerification) {
      return const Tooltip(
        message: '订单信息不一致，系统正在更新，请稍后查看。',
        child: Text(
          '状态更新中',
          maxLines: 1,
          softWrap: false,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(color: AppColors.warning, fontSize: 11),
        ),
      );
    }
    final (label, color) = switch (status) {
      'PENDING' => ('待成交', AppColors.warning),
      'PARTIALLY_FILLED' => ('部分成交', AppColors.accent),
      'FILLED' => ('已成交', AppColors.gain),
      'REJECTED' => ('失败', AppColors.loss),
      'CANCELLED' => ('已撤销', AppColors.textSecondary),
      'EXPIRED' => ('已过期', AppColors.textSecondary),
      'UNKNOWN' => ('结果待确认', AppColors.warning),
      _ => ('未知', AppColors.textSecondary),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 2),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.1),
        borderRadius: BorderRadius.circular(2),
      ),
      child: Text(
        label,
        maxLines: 1,
        softWrap: false,
        overflow: TextOverflow.ellipsis,
        style: TextStyle(color: color, fontSize: 11),
      ),
    );
  }

  Widget _compactOrderAction({
    required Key key,
    required String tooltip,
    required IconData icon,
    required VoidCallback? onPressed,
  }) => Tooltip(
    message: tooltip,
    child: Semantics(
      button: true,
      enabled: onPressed != null,
      label: tooltip,
      child: InkWell(
        key: key,
        onTap: onPressed,
        borderRadius: BorderRadius.circular(4),
        child: SizedBox(
          width: 28,
          height: 28,
          child: Center(child: Icon(icon, size: 16)),
        ),
      ),
    ),
  );
}

class _HelpSection {
  const _HelpSection({
    required this.title,
    this.icon,
    this.description,
    this.steps = const [],
    this.shortcuts = const [],
  });

  final String title;
  final IconData? icon;
  final String? description;
  final List<String> steps;
  final List<_HelpShortcut> shortcuts;
}

class _HelpShortcut {
  const _HelpShortcut(this.keyLabel, this.description);

  final String keyLabel;
  final String description;
}

class _TradingHelpDialog extends StatelessWidget {
  const _TradingHelpDialog({required this.title, required this.sections});

  static const _background = Color(0xFF141A24);
  static const _border = Color(0xFF293747);
  static const _sectionBackground = Color(0xFF1B2431);

  final String title;
  final List<_HelpSection> sections;

  @override
  Widget build(BuildContext context) {
    return Dialog(
      backgroundColor: _background,
      insetPadding: const EdgeInsets.symmetric(horizontal: 24, vertical: 24),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(6),
        side: const BorderSide(color: _border),
      ),
      child: SizedBox(
        width: 380,
        child: ConstrainedBox(
          constraints: BoxConstraints(
            maxHeight: MediaQuery.sizeOf(context).height * 0.72,
          ),
          child: Padding(
            padding: const EdgeInsets.fromLTRB(16, 10, 16, 12),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Row(
                  children: [
                    const Icon(Icons.help, color: AppColors.accent, size: 18),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        title,
                        style: const TextStyle(
                          color: AppColors.textPrimary,
                          fontSize: 16,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                    IconButton(
                      tooltip: '关闭',
                      onPressed: () => Navigator.pop(context),
                      icon: const Icon(Icons.close, size: 18),
                      visualDensity: VisualDensity.compact,
                      constraints: const BoxConstraints.tightFor(
                        width: 32,
                        height: 32,
                      ),
                      padding: EdgeInsets.zero,
                      color: AppColors.textSecondary,
                    ),
                  ],
                ),
                const Divider(height: 10, color: _border),
                Flexible(
                  child: SingleChildScrollView(
                    padding: const EdgeInsets.only(top: 10),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: sections
                          .map((section) => _buildSection(section))
                          .toList(),
                    ),
                  ),
                ),
                Align(
                  alignment: Alignment.centerRight,
                  child: TextButton(
                    onPressed: () => Navigator.pop(context),
                    style: TextButton.styleFrom(
                      foregroundColor: Colors.white,
                      backgroundColor: AppColors.accent,
                      minimumSize: const Size(64, 32),
                      padding: const EdgeInsets.symmetric(horizontal: 12),
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(4),
                      ),
                    ),
                    child: const Text('知道了', style: TextStyle(fontSize: 13)),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildSection(_HelpSection section) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              if (section.icon case final icon?) ...[
                Icon(icon, size: 15, color: AppColors.textSecondary),
                const SizedBox(width: 6),
              ],
              Text(
                section.title,
                style: const TextStyle(
                  color: AppColors.textPrimary,
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ],
          ),
          if (section.description case final description?) ...[
            const SizedBox(height: 5),
            Text(
              description,
              style: const TextStyle(
                color: AppColors.textSecondary,
                fontSize: 12,
              ),
            ),
          ],
          if (section.steps.isNotEmpty) ...[
            const SizedBox(height: 8),
            DecoratedBox(
              decoration: BoxDecoration(
                color: _sectionBackground,
                borderRadius: BorderRadius.circular(5),
                border: Border.all(color: _border, width: 0.7),
              ),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 11,
                  vertical: 9,
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    for (var index = 0; index < section.steps.length; index++)
                      Padding(
                        padding: EdgeInsets.only(
                          bottom: index == section.steps.length - 1 ? 0 : 6,
                        ),
                        child: Row(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            SizedBox(
                              width: 16,
                              child: Text(
                                '${index + 1}.',
                                style: const TextStyle(
                                  color: AppColors.textSecondary,
                                  fontSize: 12,
                                ),
                              ),
                            ),
                            Expanded(
                              child: Text(
                                section.steps[index],
                                style: const TextStyle(
                                  color: AppColors.textSecondary,
                                  fontSize: 12,
                                  height: 1.4,
                                ),
                              ),
                            ),
                          ],
                        ),
                      ),
                  ],
                ),
              ),
            ),
          ],
          if (section.shortcuts.isNotEmpty) ...[
            const SizedBox(height: 9),
            for (var index = 0; index < section.shortcuts.length; index += 2)
              Padding(
                padding: EdgeInsets.only(
                  bottom: index + 2 < section.shortcuts.length ? 7 : 0,
                ),
                child: Row(
                  children: [
                    Expanded(child: _buildShortcut(section.shortcuts[index])),
                    const SizedBox(width: 6),
                    Expanded(
                      child: index + 1 < section.shortcuts.length
                          ? _buildShortcut(section.shortcuts[index + 1])
                          : const SizedBox.shrink(),
                    ),
                  ],
                ),
              ),
          ],
        ],
      ),
    );
  }

  Widget _buildShortcut(_HelpShortcut shortcut) => Row(
    children: [
      Container(
        width: 23,
        height: 23,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: _sectionBackground,
          borderRadius: BorderRadius.circular(4),
          border: Border.all(color: _border),
        ),
        child: Text(
          shortcut.keyLabel,
          style: const TextStyle(color: AppColors.textPrimary, fontSize: 12),
        ),
      ),
      const SizedBox(width: 5),
      Expanded(
        child: Text(
          shortcut.description,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 12),
        ),
      ),
    ],
  );
}

class _OrderConfirmationDialog extends StatelessWidget {
  const _OrderConfirmationDialog({
    required this.symbol,
    required this.companyName,
    required this.exchange,
    required this.side,
    required this.quantity,
    required this.orderType,
    required this.price,
    required this.validity,
    required this.referencePrice,
    required this.estimatedAmount,
  });

  final String symbol;
  final String companyName;
  final String exchange;
  final String side;
  final int quantity;
  final String orderType;
  final double? price;
  final String validity;
  final double? referencePrice;
  final double? estimatedAmount;

  bool get _isBuy => side == 'BUY';
  Color get _sideColor => _isBuy ? AppColors.gain : AppColors.loss;
  String get _sideLabel => _isBuy ? '买入' : '卖出';
  String get _orderTypeLabel => orderType == 'MARKET' ? '市价单' : '限价单';
  String get _actionLabel => _isBuy ? '确认买入' : '确认卖出';

  @override
  Widget build(BuildContext context) {
    final stockLabel = [
      if (companyName.isNotEmpty) companyName,
      '($symbol)',
    ].join(' ');
    final subtitle = [
      if (companyName.isNotEmpty) companyName,
      if (exchange.isNotEmpty) exchange,
    ].join(' · ');
    final estimateFormatter = NumberFormat.currency(
      symbol: '\$',
      decimalDigits: 2,
    );

    return Dialog(
      backgroundColor: Colors.transparent,
      insetPadding: const EdgeInsets.all(24),
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 380),
        child: Container(
          decoration: BoxDecoration(
            color: const Color(0xFF111A27),
            border: Border.all(color: const Color(0xFF26384B)),
            borderRadius: BorderRadius.circular(7),
            boxShadow: const [
              BoxShadow(
                color: Color(0x66000000),
                blurRadius: 28,
                offset: Offset(0, 12),
              ),
            ],
          ),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(7),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(height: 3, color: _sideColor),
                Flexible(
                  child: SingleChildScrollView(
                    padding: const EdgeInsets.fromLTRB(16, 12, 16, 14),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Row(
                          children: [
                            Expanded(
                              child: Text(
                                '确认提交订单',
                                style: const TextStyle(
                                  color: AppColors.textPrimary,
                                  fontSize: 16,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ),
                            _sideBadge(
                              '${_orderTypeLabel.replaceFirst('单', '')}$_sideLabel',
                            ),
                            const SizedBox(width: 6),
                            IconButton(
                              tooltip: '关闭',
                              visualDensity: VisualDensity.compact,
                              onPressed: () => Navigator.pop(context, false),
                              icon: const Icon(Icons.close, size: 18),
                              color: AppColors.textSecondary,
                              constraints: const BoxConstraints.tightFor(
                                width: 28,
                                height: 28,
                              ),
                              padding: EdgeInsets.zero,
                            ),
                          ],
                        ),
                        const SizedBox(height: 10),
                        Container(
                          width: double.infinity,
                          padding: const EdgeInsets.all(11),
                          decoration: BoxDecoration(
                            color: const Color(0xFF172333),
                            border: Border.all(color: const Color(0xFF26384B)),
                            borderRadius: BorderRadius.circular(5),
                          ),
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
                                        fontSize: 16,
                                        fontWeight: FontWeight.w700,
                                      ),
                                    ),
                                    const SizedBox(height: 3),
                                    Text(
                                      subtitle.isEmpty ? symbol : subtitle,
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      style: const TextStyle(
                                        color: AppColors.textSecondary,
                                        fontSize: 11,
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              const SizedBox(width: 8),
                              _sideBadge('$_sideLabel ($side)'),
                            ],
                          ),
                        ),
                        const SizedBox(height: 10),
                        Container(
                          width: double.infinity,
                          padding: const EdgeInsets.fromLTRB(11, 8, 11, 10),
                          decoration: BoxDecoration(
                            color: const Color(0xFF151F2C),
                            border: Border.all(color: const Color(0xFF26384B)),
                            borderRadius: BorderRadius.circular(5),
                          ),
                          child: Column(
                            children: [
                              _detailRow('股票', stockLabel),
                              if (exchange.isNotEmpty)
                                _detailRow('交易所', exchange),
                              _detailRow('方向', '$_sideLabel ($side)'),
                              _detailRow('数量', '$quantity 股'),
                              _detailRow('订单类型', _orderTypeLabel),
                              _detailRow(
                                '价格',
                                price == null
                                    ? '市价'
                                    : '${price!.toStringAsFixed(2)} USD',
                              ),
                              _detailRow('有效期', validity),
                              const Padding(
                                padding: EdgeInsets.symmetric(vertical: 7),
                                child: Divider(
                                  height: 1,
                                  color: Color(0xFF293747),
                                ),
                              ),
                              Row(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Expanded(
                                    child: Column(
                                      crossAxisAlignment:
                                          CrossAxisAlignment.start,
                                      children: [
                                        Text(
                                          orderType == 'MARKET'
                                              ? '参考金额'
                                              : '预估金额',
                                          style: const TextStyle(
                                            color: AppColors.textSecondary,
                                            fontSize: 11,
                                          ),
                                        ),
                                        if (orderType == 'MARKET')
                                          const Padding(
                                            padding: EdgeInsets.only(top: 3),
                                            child: Text(
                                              '市价单以实际成交价为准',
                                              style: TextStyle(
                                                color: AppColors.textSecondary,
                                                fontSize: 9,
                                              ),
                                            ),
                                          ),
                                      ],
                                    ),
                                  ),
                                  Column(
                                    crossAxisAlignment: CrossAxisAlignment.end,
                                    children: [
                                      Text(
                                        estimatedAmount == null
                                            ? '—'
                                            : estimateFormatter.format(
                                                estimatedAmount,
                                              ),
                                        style: const TextStyle(
                                          color: AppColors.textPrimary,
                                          fontSize: 16,
                                          fontWeight: FontWeight.w700,
                                          fontFeatures: [
                                            FontFeature.tabularFigures(),
                                          ],
                                        ),
                                      ),
                                      if (referencePrice != null)
                                        Text(
                                          '($quantity × ${referencePrice!.toStringAsFixed(2)} USD)',
                                          style: const TextStyle(
                                            color: AppColors.textSecondary,
                                            fontSize: 9,
                                          ),
                                        ),
                                    ],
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
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 0, 16, 14),
                  child: Row(
                    children: [
                      Expanded(
                        child: OutlinedButton(
                          onPressed: () => Navigator.pop(context, false),
                          style: OutlinedButton.styleFrom(
                            foregroundColor: AppColors.textSecondary,
                            side: const BorderSide(color: Color(0xFF293747)),
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(4),
                            ),
                            minimumSize: const Size.fromHeight(34),
                          ).copyWith(overlayColor: appButtonInteractionOverlay),
                          child: const Text('返回'),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: FilledButton(
                          key: const ValueKey('confirm-order-submit'),
                          onPressed: () => Navigator.pop(context, true),
                          style: FilledButton.styleFrom(
                            backgroundColor: _sideColor,
                            foregroundColor: Colors.white,
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(4),
                            ),
                            minimumSize: const Size.fromHeight(34),
                          ).copyWith(overlayColor: appButtonInteractionOverlay),
                          child: Text(_actionLabel),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _sideBadge(String label) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 3),
    decoration: BoxDecoration(
      color: _sideColor.withValues(alpha: 0.13),
      borderRadius: BorderRadius.circular(3),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          width: 5,
          height: 5,
          decoration: BoxDecoration(color: _sideColor, shape: BoxShape.circle),
        ),
        const SizedBox(width: 4),
        Text(
          label,
          style: TextStyle(
            color: _sideColor,
            fontSize: 10,
            fontWeight: FontWeight.w500,
          ),
        ),
      ],
    ),
  );

  Widget _detailRow(String label, String value) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 4),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        SizedBox(
          width: 66,
          child: Text(
            label,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 11,
            ),
          ),
        ),
        Expanded(
          child: Text(
            value,
            textAlign: TextAlign.right,
            style: const TextStyle(color: AppColors.textPrimary, fontSize: 11),
          ),
        ),
      ],
    ),
  );
}

class _PendingOrderReplacement {
  _PendingOrderReplacement({
    required this.externalOrderIds,
    required this.verificationOrderId,
  });

  final Set<String> externalOrderIds;
  final String verificationOrderId;
}

class _TradeActionConfirmationDialog extends StatelessWidget {
  const _TradeActionConfirmationDialog({
    required this.title,
    required this.details,
    required this.actionLabel,
    required this.actionColor,
  });

  final String title;
  final String details;
  final String actionLabel;
  final Color actionColor;

  @override
  Widget build(BuildContext context) {
    return Dialog(
      backgroundColor: Colors.transparent,
      insetPadding: const EdgeInsets.all(24),
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 380),
        child: Container(
          decoration: BoxDecoration(
            color: const Color(0xFF111A27),
            border: Border.all(color: const Color(0xFF26384B)),
            borderRadius: BorderRadius.circular(7),
            boxShadow: const [
              BoxShadow(
                color: Color(0x66000000),
                blurRadius: 28,
                offset: Offset(0, 12),
              ),
            ],
          ),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(7),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(height: 3, color: actionColor),
                Flexible(
                  child: SingleChildScrollView(
                    padding: const EdgeInsets.fromLTRB(16, 12, 16, 14),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            Expanded(
                              child: Text(
                                title,
                                style: const TextStyle(
                                  color: AppColors.textPrimary,
                                  fontSize: 16,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ),
                            IconButton(
                              tooltip: '关闭',
                              visualDensity: VisualDensity.compact,
                              onPressed: () => Navigator.pop(context, false),
                              icon: const Icon(Icons.close, size: 18),
                              color: AppColors.textSecondary,
                              constraints: const BoxConstraints.tightFor(
                                width: 28,
                                height: 28,
                              ),
                              padding: EdgeInsets.zero,
                            ),
                          ],
                        ),
                        const SizedBox(height: 10),
                        Container(
                          width: double.infinity,
                          padding: const EdgeInsets.all(11),
                          decoration: BoxDecoration(
                            color: const Color(0xFF151F2C),
                            border: Border.all(color: const Color(0xFF26384B)),
                            borderRadius: BorderRadius.circular(5),
                          ),
                          child: SelectableText(
                            details,
                            style: const TextStyle(
                              color: AppColors.textSecondary,
                              fontSize: 12,
                              height: 1.6,
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 0, 16, 14),
                  child: Row(
                    children: [
                      Expanded(
                        child: OutlinedButton(
                          onPressed: () => Navigator.pop(context, false),
                          style: OutlinedButton.styleFrom(
                            foregroundColor: AppColors.textSecondary,
                            side: const BorderSide(color: Color(0xFF293747)),
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(4),
                            ),
                            minimumSize: const Size.fromHeight(34),
                          ).copyWith(overlayColor: appButtonInteractionOverlay),
                          child: const Text('返回'),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: FilledButton(
                          onPressed: () => Navigator.pop(context, true),
                          style: FilledButton.styleFrom(
                            backgroundColor: actionColor,
                            foregroundColor: Colors.white,
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(4),
                            ),
                            minimumSize: const Size.fromHeight(34),
                          ).copyWith(overlayColor: appButtonInteractionOverlay),
                          child: Text(actionLabel),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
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
    this.titleAction,
    this.trailing,
    this.contentPadding = const EdgeInsets.all(8),
  });

  final String title;
  final Widget child;
  final Widget? titleAction;
  final Widget? trailing;
  final EdgeInsets contentPadding;

  @override
  Widget build(BuildContext context) {
    return Container(
      key: ValueKey('trade-panel-$title'),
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
                    child: Row(
                      children: [
                        Flexible(
                          child: Text(
                            title,
                            style: const TextStyle(
                              color: AppColors.textPrimary,
                              fontSize: 15,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
                        if (titleAction != null) titleAction!,
                      ],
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

class OrderCountSummary extends StatelessWidget {
  const OrderCountSummary({
    super.key,
    required this.orderCount,
    required this.cancelledCount,
  });

  final int? orderCount;
  final int? cancelledCount;

  static const _countWidth = 42.0;
  static const _countStyle = TextStyle(
    fontSize: 13,
    fontWeight: FontWeight.w700,
  );

  double _widthForCount(BuildContext context, String value) {
    if (value.length <= 5) return _countWidth;

    final painter = TextPainter(
      text: TextSpan(text: value, style: _countStyle),
      textDirection: Directionality.of(context),
    )..layout();
    return painter.width > _countWidth ? painter.width : _countWidth;
  }

  @override
  Widget build(BuildContext context) {
    final orderCountText = orderCount?.toString() ?? '0';
    final cancelledCountText = cancelledCount?.toString() ?? '0';
    return Container(
      key: const ValueKey('order-count-summary'),
      padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 3),
      decoration: BoxDecoration(
        color: AppColors.secondaryBg,
        borderRadius: BorderRadius.circular(4),
        border: Border.all(color: AppColors.accent.withValues(alpha: 0.35)),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          const Text(
            '订单',
            style: TextStyle(color: AppColors.accent, fontSize: 13),
          ),
          const SizedBox(width: 4),
          SizedBox(
            width: _widthForCount(context, orderCountText),
            child: Text(
              orderCountText,
              key: const ValueKey('order-count-value'),
              textAlign: TextAlign.right,
              style: _countStyle.copyWith(color: AppColors.accent),
            ),
          ),
          Container(
            key: const ValueKey('order-count-divider'),
            width: 1,
            height: 14,
            margin: const EdgeInsets.symmetric(horizontal: 7),
            color: AppColors.border,
          ),
          const Text(
            '撤单',
            style: TextStyle(color: AppColors.warning, fontSize: 13),
          ),
          const SizedBox(width: 4),
          SizedBox(
            width: _widthForCount(context, cancelledCountText),
            child: Text(
              cancelledCountText,
              key: const ValueKey('cancelled-order-count-value'),
              textAlign: TextAlign.right,
              style: _countStyle.copyWith(color: AppColors.warning),
            ),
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
    required this.marketValue,
    required this.unrealizedPnl,
    required this.unrealizedPnlRate,
    this.realizedPnl,
    this.totalPnl,
    this.totalQuantity,
  });

  final String symbol;
  final double quantity;
  final double averageCost;
  final double? currentPrice;
  final double? marketValue;
  final double unrealizedPnl;
  final double unrealizedPnlRate;
  final double? realizedPnl;
  final double? totalPnl;
  final double? totalQuantity;
}
