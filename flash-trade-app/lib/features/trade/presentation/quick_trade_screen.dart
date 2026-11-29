import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../../core/constants/app_colors.dart';
import '../../auth/providers/auth_provider.dart';
import '../../orders/domain/models.dart';
import '../../orders/providers/orders_provider.dart';
import '../../portfolio/domain/models.dart';
import '../../portfolio/providers/portfolio_provider.dart';
import '../../watchlist/domain/market_quote.dart';
import '../../watchlist/domain/watchlist_item.dart';
import '../../watchlist/providers/watchlist_provider.dart';
import '../domain/trade_form_state.dart';
import '../providers/trade_provider.dart';

String _orderStatusLabel(String status) => switch (status) {
  'PENDING' => '未成交',
  'PARTIALLY_FILLED' => '部分成交',
  'FILLED' => '已成交',
  'REJECTED' => '失败',
  'CANCELLED' => '已撤销',
  'EXPIRED' => '已过期',
  'UNKNOWN' => '结果未确认',
  _ => status,
};

class QuickTradeScreen extends ConsumerStatefulWidget {
  const QuickTradeScreen({super.key});

  @override
  ConsumerState<QuickTradeScreen> createState() => _QuickTradeScreenState();
}

class _QuickTradeScreenState extends ConsumerState<QuickTradeScreen> {
  final _searchController = TextEditingController();
  final _quantityController = TextEditingController();
  final _priceController = TextEditingController();
  String _symbol = '';
  String _orderTab = 'OPEN';
  String _searchQuery = '';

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
    _quantityController.dispose();
    _priceController.dispose();
    super.dispose();
  }

  void _selectSymbol(String symbol) {
    setState(() {
      _symbol = symbol.toUpperCase();
      _searchController.text = _symbol;
      _searchController.selection = TextSelection.collapsed(
        offset: _searchController.text.length,
      );
    });
    ref.read(tradeFormProvider.notifier).setSymbol(_symbol);
  }

  Future<void> _submitOrder() async {
    final form = ref.read(tradeFormProvider);
    final quantity = int.tryParse(_quantityController.text);

    if (_symbol.isEmpty) {
      _showMessage('请选择股票代码', AppColors.loss);
      return;
    }
    if (quantity == null || quantity < 1) {
      _showMessage('请输入有效数量', AppColors.loss);
      return;
    }
    if (form.orderType == 'LIMIT') {
      final price = double.tryParse(_priceController.text);
      if (price == null || price <= 0) {
        _showMessage('请输入有效限价', AppColors.loss);
        return;
      }
    }

    final sideLabel = form.side == 'BUY' ? '买入' : '卖出';
    final orderLabel = form.orderType == 'MARKET'
        ? '市价'
        : '限价 ${_priceController.text}';
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        backgroundColor: AppColors.cardBg,
        title: const Text(
          '确认快速交易',
          style: TextStyle(color: AppColors.textPrimary),
        ),
        content: Text(
          '$sideLabel $_symbol\n数量：$quantity\n类型：$orderLabel\n'
          '开平仓由后端依据券商当前持仓判断；跨仓时先平仓，受理后再提交剩余部分。',
          style: const TextStyle(color: AppColors.textSecondary, height: 1.6),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text(
              '取消',
              style: TextStyle(color: AppColors.textSecondary),
            ),
          ),
          ElevatedButton(
            onPressed: () => Navigator.pop(context, true),
            style: ElevatedButton.styleFrom(
              backgroundColor: form.side == 'BUY'
                  ? AppColors.gain
                  : AppColors.loss,
            ),
            child: Text(
              '确认$sideLabel',
            ),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;

    final success = await ref.read(tradeFormProvider.notifier).submitOrder();
    if (!mounted) return;

    if (success) {
      _quantityController.clear();
      _priceController.clear();
      ref.read(tradeFormProvider.notifier).setSymbol(_symbol);
      _showMessage('订单已提交，请核对订单状态', AppColors.gain);
      ref.invalidate(ordersProvider);
      ref.invalidate(positionsProvider);
    } else {
      ref.invalidate(ordersProvider);
      final formAfterSubmit = ref.read(tradeFormProvider);
      _showMessage(
        formAfterSubmit.errorMessage ?? '提交失败，结果未确认，请勿重复提交',
        AppColors.loss,
      );
    }
  }

  Future<void> _resolvePendingOrder() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        backgroundColor: AppColors.cardBg,
        title: const Text(
          '核对未确认订单',
          style: TextStyle(color: AppColors.textPrimary),
        ),
        content: const Text(
          '请求可能已被券商接收。请先刷新订单列表，并在券商端核对该账户的订单状态。只有确认原请求已查清且不会重复执行后，才能解除下单保护。',
          style: TextStyle(color: AppColors.textSecondary, height: 1.6),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('暂不继续'),
          ),
          ElevatedButton(
            onPressed: () => Navigator.pop(context, true),
            style: ElevatedButton.styleFrom(backgroundColor: AppColors.loss),
            child: const Text('已核对，解除保护'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;

    final cleared = await ref
        .read(tradeFormProvider.notifier)
        .confirmPendingOrderReconciled();
    if (!mounted) return;

    if (!cleared) {
      final message = ref.read(tradeFormProvider).errorMessage;
      _showMessage(message ?? '无法解除下单保护，请重试读取状态', AppColors.loss);
      return;
    }

    _quantityController.clear();
    _priceController.clear();
    ref.read(tradeFormProvider.notifier).setSymbol(_symbol);
    ref.invalidate(ordersProvider);
    _showMessage('下单保护已解除，请重新核对并提交订单', AppColors.gain);
  }

  Future<void> _cancelOrder(OrderResponse order) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        backgroundColor: AppColors.cardBg,
        title: const Text(
          '取消未成交订单',
          style: TextStyle(color: AppColors.textPrimary),
        ),
        content: Text(
          '${order.symbol} ${order.side} ${order.quantity}股\n订单号：${order.externalOrderId}',
          style: const TextStyle(color: AppColors.textSecondary),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text(
              '保留',
              style: TextStyle(color: AppColors.textSecondary),
            ),
          ),
          ElevatedButton(
            onPressed: () => Navigator.pop(context, true),
            style: ElevatedButton.styleFrom(backgroundColor: AppColors.loss),
            child: const Text('确认取消'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;

    try {
      await ref
          .read(ordersRepositoryProvider)
          .cancelOrder(order.externalOrderId);
      if (!mounted) return;
      ref.invalidate(ordersProvider);
      _showMessage('取消请求已提交，请核对订单状态', AppColors.gain);
    } on DioException catch (exception) {
      if (!mounted) return;
      final response = exception.response?.data;
      final responseMessage = response is Map ? response['message'] : null;
      _showMessage(
        responseMessage is String && responseMessage.isNotEmpty
            ? responseMessage
            : '取消结果未确认，请核对订单状态后再操作',
        AppColors.loss,
      );
    }
  }

  Future<void> _replaceOrder(OrderResponse order) async {
    final orderType = (order.orderType ?? '').toUpperCase();
    if (order.brokerName != 'TASTYTRADE' ||
        !{'MARKET', 'LIMIT'}.contains(orderType) ||
        order.positionEffect == null ||
        order.quantity != order.quantity.truncateToDouble()) {
      _showMessage('该订单不支持改单', AppColors.loss);
      return;
    }

    final priceController = TextEditingController(
      text: order.price?.toString() ?? '',
    );
    var selectedOrderType = orderType;
    var selectedTimeInForce = (order.timeInForce ?? 'DAY').toUpperCase();
    const timeInForceOptions = ['DAY', 'GTC', 'IOC', 'FOK'];
    if (!timeInForceOptions.contains(selectedTimeInForce)) {
      selectedTimeInForce = 'DAY';
    }
    final sideLabel = order.side == 'BUY' ? '买入' : '卖出';
    final positionEffectLabel = order.positionEffect == 'OPEN' ? '开仓' : '平仓';

    try {
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (context) => StatefulBuilder(
          builder: (context, setDialogState) => AlertDialog(
            backgroundColor: AppColors.cardBg,
            title: const Text(
              '改单确认',
              style: TextStyle(color: AppColors.textPrimary),
            ),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    '${order.symbol} $sideLabel$positionEffectLabel '
                    '${order.quantity.toInt()}股\n订单号：${order.externalOrderId}',
                    style: const TextStyle(
                      color: AppColors.textSecondary,
                      height: 1.6,
                    ),
                  ),
                  const SizedBox(height: 12),
                  DropdownButtonFormField<String>(
                    initialValue: selectedOrderType,
                    decoration: const InputDecoration(labelText: '订单类型'),
                    items: const [
                      DropdownMenuItem(value: 'MARKET', child: Text('市价')),
                      DropdownMenuItem(value: 'LIMIT', child: Text('限价')),
                    ],
                    onChanged: (value) {
                      if (value != null) {
                        setDialogState(() => selectedOrderType = value);
                      }
                    },
                  ),
                  if (selectedOrderType == 'LIMIT')
                    TextField(
                      controller: priceController,
                      keyboardType: const TextInputType.numberWithOptions(
                        decimal: true,
                      ),
                      decoration: const InputDecoration(labelText: '限价'),
                    ),
                  DropdownButtonFormField<String>(
                    initialValue: selectedTimeInForce,
                    decoration: const InputDecoration(labelText: '有效期'),
                    items: [
                      for (final value in timeInForceOptions)
                        DropdownMenuItem(value: value, child: Text(value)),
                    ],
                    onChanged: (value) {
                      if (value != null) {
                        setDialogState(() => selectedTimeInForce = value);
                      }
                    },
                  ),
                ],
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(context, false),
                child: const Text('返回'),
              ),
              ElevatedButton(
                onPressed: () => Navigator.pop(context, true),
                style: ElevatedButton.styleFrom(
                  backgroundColor: AppColors.accent,
                ),
                child: const Text('确认改单'),
              ),
            ],
          ),
        ),
      );
      if (confirmed != true || !mounted) return;

      final limitPrice = selectedOrderType == 'LIMIT'
          ? double.tryParse(priceController.text)
          : null;
      if (selectedOrderType == 'LIMIT' &&
          (limitPrice == null || limitPrice <= 0)) {
        _showMessage('请输入有效限价，订单未发送', AppColors.loss);
        return;
      }

      await ref
          .read(ordersRepositoryProvider)
          .replaceOrder(
            order.externalOrderId,
            symbol: order.symbol,
            side: order.side,
            positionEffect: order.positionEffect!,
            orderType: selectedOrderType,
            quantity: order.quantity.toInt(),
            timeInForce: selectedTimeInForce,
            limitPrice: limitPrice,
          );
      if (!mounted) return;
      ref.invalidate(ordersProvider);
      _showMessage('改单请求已提交；最终状态尚待核对', AppColors.gain);
    } on DioException catch (exception) {
      if (!mounted) return;
      final response = exception.response?.data;
      final responseMessage = response is Map ? response['message'] : null;
      _showMessage(
        responseMessage is String && responseMessage.isNotEmpty
            ? responseMessage
            : '改单结果未确认，请核对订单状态后再操作',
        AppColors.loss,
      );
    } finally {
      priceController.dispose();
    }
  }

  Future<void> _refreshOrderStatus(OrderResponse order) async {
    try {
      await ref
          .read(ordersRepositoryProvider)
          .refreshOrderStatus(order.externalOrderId);
      if (!mounted) return;
      ref.invalidate(ordersProvider);
      _showMessage('订单状态已刷新', AppColors.gain);
    } on DioException catch (exception) {
      if (!mounted) return;
      final response = exception.response?.data;
      final responseMessage = response is Map ? response['message'] : null;
      _showMessage(
        responseMessage is String && responseMessage.isNotEmpty
            ? responseMessage
            : '状态核对失败，订单操作仍不可用',
        AppColors.loss,
      );
    }
  }

  void _showMessage(String message, Color color) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(message),
        backgroundColor: color,
        behavior: SnackBarBehavior.floating,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    ref.listen(authProvider, (previous, next) {
      ref.read(tradeFormProvider.notifier).refreshPendingOrder();
    });
    final assetAsync = ref.watch(assetViewProvider);
    final positionsAsync = ref.watch(positionsProvider);
    final ordersAsync = ref.watch(ordersProvider);
    final watchlistAsync = ref.watch(watchlistProvider);
    final marketQuotesAsync = ref.watch(marketQuotesProvider);
    final form = ref.watch(tradeFormProvider);
    final assets = assetAsync.maybeWhen(
      data: (items) => items,
      orElse: () => const <AssetViewResponse>[],
    );
    if (_symbol.isEmpty && assets.isNotEmpty) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || _symbol.isNotEmpty) return;
        _selectSymbol(assets.first.symbol);
      });
    }
    final selectedAsset = assets
        .where((item) => item.symbol == _symbol)
        .cast<AssetViewResponse?>()
        .firstWhere((item) => item != null, orElse: () => null);
    final selectedWatchlistItem = watchlistAsync.maybeWhen(
      data: (items) => items
          .where((item) => item.symbol == _symbol)
          .cast<WatchlistItem?>()
          .firstWhere((item) => item != null, orElse: () => null),
      orElse: () => null,
    );

    return Scaffold(
      backgroundColor: AppColors.primaryBg,
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, constraints) {
            if (constraints.maxWidth < 800) {
              return Column(
                children: [
                  Expanded(
                    child: RefreshIndicator(
                      onRefresh: () async {
                        ref.invalidate(assetViewProvider);
                        ref.invalidate(positionsProvider);
                        ref.invalidate(ordersProvider);
                        ref.invalidate(watchlistProvider);
                        await Future<void>.delayed(
                          const Duration(milliseconds: 300),
                        );
                      },
                      child: ListView(
                        padding: const EdgeInsets.all(10),
                        children: [
                          _OrderTicket(
                            form: form,
                            selectedAsset: selectedAsset,
                            quantityController: _quantityController,
                            priceController: _priceController,
                            searchController: _searchController,
                            onSearchSubmit: _selectSymbol,
                            onSubmit: _submitOrder,
                            onResolvePending: _resolvePendingOrder,
                            onRetryPendingOrderStorage: () => ref
                                .read(tradeFormProvider.notifier)
                                .refreshPendingOrder(),
                            compact: true,
                            bidPrice: selectedWatchlistItem?.bidPrice,
                            askPrice: selectedWatchlistItem?.askPrice,
                          ),
                          const SizedBox(width: 8),
                          _PositionsPanel(
                            positionsAsync: positionsAsync,
                            onSelect: _selectSymbol,
                            compact: true,
                          ),
                          const SizedBox(width: 8),
                          _OrdersPanel(
                            ordersAsync: ordersAsync,
                            selectedTab: _orderTab,
                            onTabChanged: (value) =>
                                setState(() => _orderTab = value),
                            onCancel: _cancelOrder,
                            onReplace: _replaceOrder,
                            onRefresh: _refreshOrderStatus,
                            compact: true,
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              );
            }

            return Row(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Flexible(
                  flex: 22,
                  child: _WatchlistPanel(
                    watchlistAsync: watchlistAsync,
                    marketQuotesAsync: marketQuotesAsync,
                    selectedSymbol: _symbol,
                    searchQuery: _searchQuery,
                    onSelect: _selectSymbol,
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  flex: 78,
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            Expanded(
                              flex: 52,
                              child: Row(
                                children: [
                                  Expanded(
                                    flex: 58,
                                    child: _OrdersPanel(
                                      ordersAsync: ordersAsync,
                                      selectedTab: _orderTab,
                                      onTabChanged: (value) =>
                                          setState(() => _orderTab = value),
                                      onCancel: _cancelOrder,
                                      onReplace: _replaceOrder,
                                      onRefresh: _refreshOrderStatus,
                                    ),
                                  ),
                                  const SizedBox(width: 8),
                                  Expanded(
                                    flex: 42,
                                    child: _OrderTicket(
                                      form: form,
                                      selectedAsset: selectedAsset,
                                      quantityController: _quantityController,
                                      priceController: _priceController,
                                      searchController: _searchController,
                                      onSearchSubmit: _selectSymbol,
                                      onSubmit: _submitOrder,
                                      onResolvePending: _resolvePendingOrder,
                                      onRetryPendingOrderStorage: () => ref
                                          .read(tradeFormProvider.notifier)
                                          .refreshPendingOrder(),
                                      bidPrice: selectedWatchlistItem?.bidPrice,
                                      askPrice: selectedWatchlistItem?.askPrice,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                            const SizedBox(height: 8),
                            Expanded(
                              flex: 48,
                              child: _PositionsPanel(
                                positionsAsync: positionsAsync,
                                onSelect: _selectSymbol,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}

class _PendingOrderNotice extends StatelessWidget {
  const _PendingOrderNotice({
    required this.message,
    this.actionLabel,
    this.onAction,
    this.secondaryLabel,
    this.onSecondaryAction,
  });

  final String message;
  final String? actionLabel;
  final VoidCallback? onAction;
  final String? secondaryLabel;
  final VoidCallback? onSecondaryAction;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(10),
      decoration: BoxDecoration(
        border: Border.all(color: AppColors.loss),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            message,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 12,
              height: 1.4,
            ),
          ),
          if (actionLabel != null || secondaryLabel != null) ...[
            const SizedBox(height: 4),
            Wrap(
              spacing: 8,
              children: [
                if (actionLabel != null)
                  TextButton(onPressed: onAction, child: Text(actionLabel!)),
                if (secondaryLabel != null)
                  TextButton(
                    onPressed: onSecondaryAction,
                    child: Text(secondaryLabel!),
                  ),
              ],
            ),
          ],
        ],
      ),
    );
  }
}

class _WatchlistPanel extends StatelessWidget {
  const _WatchlistPanel({
    required this.watchlistAsync,
    required this.marketQuotesAsync,
    required this.selectedSymbol,
    required this.searchQuery,
    required this.onSelect,
  });

  final AsyncValue<List<WatchlistItem>> watchlistAsync;
  final AsyncValue<Map<String, MarketQuote>> marketQuotesAsync;
  final String selectedSymbol;
  final String searchQuery;
  final ValueChanged<String> onSelect;

  @override
  Widget build(BuildContext context) {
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
          const Text(
            '自选股',
            style: TextStyle(
              color: AppColors.textPrimary,
              fontSize: 16,
              fontWeight: FontWeight.bold,
            ),
          ),
          const SizedBox(height: 10),
          const _QuickWatchListHeader(),
          const SizedBox(height: 8),
          Expanded(
            child: watchlistAsync.when(
              loading: () => const Center(
                child: CircularProgressIndicator(color: AppColors.accent),
              ),
              error: (_, _) => const Center(
                child: Text(
                  '自选股加载失败',
                  style: TextStyle(color: AppColors.textSecondary),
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
                          ? '没有找到匹配“$searchQuery”的股票'
                          : '暂无自选股',
                      style: const TextStyle(
                        color: AppColors.textSecondary,
                        fontSize: 12,
                      ),
                    ),
                  );
                }
                return SingleChildScrollView(
                  child: Column(
                    children: filtered
                        .map(
                          (item) => _QuickWatchListRow(
                            item: item,
                            quote: marketQuotesAsync
                                .value?[item.symbol.toUpperCase()],
                            isSelected: item.symbol == selectedSymbol,
                            onTap: () => onSelect(item.symbol),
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

class _QuickWatchListHeader extends StatelessWidget {
  const _QuickWatchListHeader();

  @override
  Widget build(BuildContext context) {
    return const Padding(
      padding: EdgeInsets.symmetric(horizontal: 8),
      child: SizedBox(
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
              ),
            ),
            Expanded(
              flex: 35,
              child: Text(
                '交易所',
                maxLines: 1,
                overflow: TextOverflow.visible,
                softWrap: false,
                textAlign: TextAlign.right,
                style: TextStyle(
                  color: AppColors.textSecondary,
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _QuickWatchListRow extends StatelessWidget {
  const _QuickWatchListRow({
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
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  color: AppColors.textPrimary,
                  fontSize: 12,
                ),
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
                    textAlign: TextAlign.right,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      color: AppColors.textPrimary,
                      fontSize: 12,
                    ),
                  ),
                  if (quote?.lastPrice != null)
                    Text(
                      quote!.lastPrice!.toStringAsFixed(2),
                      textAlign: TextAlign.right,
                      style: const TextStyle(
                        color: AppColors.accent,
                        fontSize: 11,
                        fontWeight: FontWeight.w600,
                      ),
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

class _OrderTicket extends ConsumerWidget {
  const _OrderTicket({
    required this.form,
    required this.selectedAsset,
    required this.quantityController,
    required this.priceController,
    required this.searchController,
    required this.onSearchSubmit,
    required this.onSubmit,
    required this.onResolvePending,
    required this.onRetryPendingOrderStorage,
    this.bidPrice,
    this.askPrice,
    this.compact = false,
  });

  final TradeFormState form;
  final AssetViewResponse? selectedAsset;
  final TextEditingController quantityController;
  final TextEditingController priceController;
  final TextEditingController searchController;
  final ValueChanged<String> onSearchSubmit;
  final VoidCallback onSubmit;
  final VoidCallback onResolvePending;
  final VoidCallback onRetryPendingOrderStorage;
  final double? bidPrice;
  final double? askPrice;
  final bool compact;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final currency = NumberFormat.currency(symbol: '¥', decimalDigits: 2);
    return _Panel(
      title: '快速下单',
      compact: compact,
      trailing: SizedBox(
        width: compact ? 112 : 150,
        height: 32,
        child: TextField(
          controller: searchController,
          textCapitalization: TextCapitalization.characters,
          inputFormatters: [
            FilteringTextInputFormatter.allow(RegExp(r'[A-Za-z]')),
            LengthLimitingTextInputFormatter(5),
          ],
          style: const TextStyle(color: AppColors.textPrimary, fontSize: 12),
          textAlignVertical: TextAlignVertical.center,
          decoration: const InputDecoration(
            hintText: '搜索股票代码',
            hintStyle: TextStyle(color: AppColors.textSecondary, fontSize: 12),
            prefixIcon: Icon(
              Icons.search,
              size: 16,
              color: AppColors.textSecondary,
            ),
            isDense: true,
            contentPadding: EdgeInsets.symmetric(horizontal: 8, vertical: 8),
            filled: true,
            fillColor: AppColors.secondaryBg,
          ),
          onSubmitted: (value) {
            if (value.trim().isNotEmpty) {
              onSearchSubmit(value.trim().toUpperCase());
            }
          },
        ),
      ),
      child: SingleChildScrollView(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (form.isRestoringPendingOrder) ...[
              const _PendingOrderNotice(message: '正在检查本地未确认订单记录，检查完成前暂停下单。'),
              const SizedBox(height: 10),
            ] else if (form.pendingOrderStorageUnavailable) ...[
              _PendingOrderNotice(
                message: form.errorMessage ?? '无法确认本地未确认订单状态，为避免重复下单已暂停提交。',
                actionLabel: '重试读取',
                onAction: onRetryPendingOrderStorage,
              ),
              const SizedBox(height: 10),
            ] else if (form.hasUnconfirmedOrder) ...[
              _PendingOrderNotice(
                message:
                    form.errorMessage ?? '上次请求结果未确认。请刷新订单列表并在券商端核对；核对前不能继续下单。',
                actionLabel: '已核对，继续前先解除保护',
                onAction: onResolvePending,
                secondaryLabel: '刷新订单',
                onSecondaryAction: () => ref.invalidate(ordersProvider),
              ),
              const SizedBox(height: 10),
            ],
            Row(
              children: [
                Expanded(
                  child: _SideButton(
                    label: '买入',
                    active: form.side == 'BUY',
                    color: AppColors.gain,
                    onTap: () =>
                        ref.read(tradeFormProvider.notifier).setSide('BUY'),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: _SideButton(
                    label: '卖出',
                    active: form.side == 'SELL',
                    color: AppColors.loss,
                    onTap: () =>
                        ref.read(tradeFormProvider.notifier).setSide('SELL'),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              '开平仓由后端依据券商当前持仓判断；跨仓时先平仓，受理后再提交剩余部分。',
              style: const TextStyle(
                color: AppColors.textSecondary,
                fontSize: 11,
              ),
            ),
            const SizedBox(height: 8),
            Row(
              children: [
                Expanded(
                  child: _L1Price(
                    label: '买入参考价',
                    value: askPrice,
                    color: AppColors.gain,
                    onTap: askPrice == null
                        ? null
                        : () {
                            final value = askPrice!.toStringAsFixed(2);
                            priceController.text = value;
                            ref
                                .read(tradeFormProvider.notifier)
                                .setOrderType('LIMIT');
                            ref
                                .read(tradeFormProvider.notifier)
                                .setPrice(value);
                          },
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: _L1Price(
                    label: '卖出参考价',
                    value: bidPrice,
                    color: AppColors.loss,
                    onTap: bidPrice == null
                        ? null
                        : () {
                            final value = bidPrice!.toStringAsFixed(2);
                            priceController.text = value;
                            ref
                                .read(tradeFormProvider.notifier)
                                .setOrderType('LIMIT');
                            ref
                                .read(tradeFormProvider.notifier)
                                .setPrice(value);
                          },
                  ),
                ),
              ],
            ),
            const SizedBox(height: 10),
            Row(
              children: [
                Expanded(
                  child: OutlinedButton(
                    onPressed: () => ref
                        .read(tradeFormProvider.notifier)
                        .setOrderType('MARKET'),
                    style: _segmentStyle(form.orderType == 'MARKET'),
                    child: const Text('市价'),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: OutlinedButton(
                    onPressed: () => ref
                        .read(tradeFormProvider.notifier)
                        .setOrderType('LIMIT'),
                    style: _segmentStyle(form.orderType == 'LIMIT'),
                    child: const Text('限价'),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 10),
            TextField(
              controller: quantityController,
              keyboardType: TextInputType.number,
              inputFormatters: [FilteringTextInputFormatter.digitsOnly],
              style: const TextStyle(color: AppColors.textPrimary),
              decoration: _ticketDecoration('数量'),
              onChanged: (value) =>
                  ref.read(tradeFormProvider.notifier).setQuantity(value),
            ),
            if (form.orderType == 'LIMIT') ...[
              const SizedBox(height: 10),
              TextField(
                controller: priceController,
                keyboardType: const TextInputType.numberWithOptions(
                  decimal: true,
                ),
                style: const TextStyle(color: AppColors.textPrimary),
                decoration: _ticketDecoration(
                  selectedAsset == null
                      ? '限价'
                      : '限价（参考 ${currency.format(selectedAsset!.currentPrice)}）',
                ),
                onChanged: (value) =>
                    ref.read(tradeFormProvider.notifier).setPrice(value),
              ),
            ],
            const SizedBox(height: 12),
            ElevatedButton(
              onPressed:
                  form.isLoading ||
                      form.isRestoringPendingOrder ||
                      form.hasUnconfirmedOrder ||
                      form.pendingOrderStorageUnavailable
                  ? null
                  : onSubmit,
              style: ElevatedButton.styleFrom(
                backgroundColor: form.side == 'BUY'
                    ? AppColors.gain
                    : AppColors.loss,
                minimumSize: const Size.fromHeight(44),
              ),
              child: form.isLoading || form.isRestoringPendingOrder
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(
                        strokeWidth: 2,
                        color: Colors.white,
                      ),
                    )
                  : Text(
                      form.hasUnconfirmedOrder ||
                              form.pendingOrderStorageUnavailable
                          ? '待核对订单，暂停下单'
                          : form.side == 'BUY'
                          ? '确认买入'
                          : '确认卖出',
                    ),
            ),
          ],
        ),
      ),
    );
  }

  static InputDecoration _ticketDecoration(String label) {
    return InputDecoration(
      labelText: label,
      labelStyle: const TextStyle(color: AppColors.textSecondary),
      filled: true,
      fillColor: AppColors.secondaryBg,
    );
  }

  static ButtonStyle _segmentStyle(bool active) {
    return OutlinedButton.styleFrom(
      foregroundColor: active ? AppColors.accent : AppColors.textSecondary,
      side: BorderSide(color: active ? AppColors.accent : AppColors.border),
      backgroundColor: active
          ? AppColors.accent.withValues(alpha: 0.12)
          : Colors.transparent,
    );
  }
}

class _SideButton extends StatelessWidget {
  const _SideButton({
    required this.label,
    required this.active,
    required this.color,
    required this.onTap,
  });

  final String label;
  final bool active;
  final Color color;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ElevatedButton(
      onPressed: onTap,
      style: ElevatedButton.styleFrom(
        backgroundColor: active ? color : AppColors.secondaryBg,
        foregroundColor: active ? Colors.white : AppColors.textSecondary,
        side: BorderSide(color: active ? color : AppColors.border),
        minimumSize: const Size.fromHeight(42),
      ),
      child: Text(label),
    );
  }
}

class _L1Price extends StatelessWidget {
  const _L1Price({
    required this.label,
    required this.value,
    required this.color,
    required this.onTap,
  });

  final String label;
  final double? value;
  final Color color;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final currency = NumberFormat.currency(symbol: '\$', decimalDigits: 2);
    return OutlinedButton(
      onPressed: onTap,
      style: OutlinedButton.styleFrom(
        foregroundColor: value == null ? AppColors.textSecondary : color,
        side: BorderSide(
          color: value == null
              ? AppColors.border
              : color.withValues(alpha: 0.7),
        ),
        backgroundColor: value == null
            ? Colors.transparent
            : color.withValues(alpha: 0.06),
        minimumSize: const Size.fromHeight(42),
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(label, style: const TextStyle(fontSize: 10)),
          const SizedBox(height: 2),
          Text(
            value == null ? '—' : currency.format(value),
            style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w700),
          ),
        ],
      ),
    );
  }
}

class _PositionsPanel extends StatelessWidget {
  const _PositionsPanel({
    required this.positionsAsync,
    required this.onSelect,
    this.compact = false,
  });

  final AsyncValue<List<PositionResponse>> positionsAsync;
  final ValueChanged<String> onSelect;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    return _Panel(
      title: '持仓一览',
      compact: compact,
      child: positionsAsync.when(
        loading: () => const Center(
          child: CircularProgressIndicator(color: AppColors.accent),
        ),
        error: (_, _) =>
            const _PanelEmpty(icon: Icons.error_outline, text: '在仓数据加载失败'),
        data: (positions) {
          if (positions.isEmpty) {
            return const _PanelEmpty(
              icon: Icons.inventory_2_outlined,
              text: '暂无在仓持仓',
            );
          }
          final totalShares = positions.fold<double>(
            0,
            (total, position) => total + position.quantity.abs(),
          );
          return LayoutBuilder(
            builder: (context, constraints) {
              final tableWidth = constraints.maxWidth < 900
                  ? 900.0
                  : constraints.maxWidth;
              return Column(
                children: [
                  SingleChildScrollView(
                    scrollDirection: Axis.horizontal,
                    child: SizedBox(
                      width: tableWidth,
                      child: Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 12,
                          vertical: 8,
                        ),
                        decoration: const BoxDecoration(
                          border: Border(
                            bottom: BorderSide(color: AppColors.border),
                          ),
                        ),
                        child: const Row(
                          children: [
                            Expanded(
                              flex: 14,
                              child: _PositionColumnHeader('股票代码'),
                            ),
                            Expanded(
                              flex: 8,
                              child: _PositionColumnHeader(
                                '方向',
                                textAlign: TextAlign.center,
                              ),
                            ),
                            Expanded(
                              flex: 12,
                              child: _PositionColumnHeader(
                                '持仓股数',
                                textAlign: TextAlign.right,
                              ),
                            ),
                            Expanded(
                              flex: 14,
                              child: _PositionColumnHeader(
                                '平均成本价',
                                textAlign: TextAlign.right,
                              ),
                            ),
                            Expanded(
                              flex: 10,
                              child: _PositionColumnHeader(
                                '现价',
                                textAlign: TextAlign.right,
                              ),
                            ),
                            Expanded(
                              flex: 12,
                              child: _PositionColumnHeader(
                                '持仓盈亏',
                                textAlign: TextAlign.right,
                              ),
                            ),
                            Expanded(
                              flex: 12,
                              child: _PositionColumnHeader(
                                '已实现盈亏',
                                textAlign: TextAlign.right,
                              ),
                            ),
                            Expanded(
                              flex: 10,
                              child: _PositionColumnHeader(
                                '总净利',
                                textAlign: TextAlign.right,
                              ),
                            ),
                            Expanded(
                              flex: 8,
                              child: _PositionColumnHeader(
                                '总股数',
                                textAlign: TextAlign.right,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                  Expanded(
                    child: SingleChildScrollView(
                      scrollDirection: Axis.horizontal,
                      child: SizedBox(
                        width: tableWidth,
                        child: ListView.separated(
                          itemCount: positions.length,
                          separatorBuilder: (_, _) =>
                              const Divider(height: 1, color: AppColors.border),
                          itemBuilder: (context, index) {
                            final position = positions[index];
                            final pnlColor = position.unrealizedPnl >= 0
                                ? AppColors.gain
                                : AppColors.loss;
                            final currency = NumberFormat.currency(
                              symbol: '\$',
                              decimalDigits: 2,
                            );
                            return InkWell(
                              onTap: () => onSelect(position.symbol),
                              child: Padding(
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 12,
                                  vertical: 9,
                                ),
                                child: Row(
                                  children: [
                                    Expanded(
                                      flex: 14,
                                      child: Text(
                                        position.symbol,
                                        style: const TextStyle(
                                          color: AppColors.textPrimary,
                                          fontWeight: FontWeight.w700,
                                        ),
                                      ),
                                    ),
                                    Expanded(
                                      flex: 8,
                                      child: Text(
                                        position.quantity < 0 ? '空' : '多',
                                        textAlign: TextAlign.center,
                                        style: const TextStyle(
                                          color: AppColors.textSecondary,
                                        ),
                                      ),
                                    ),
                                    Expanded(
                                      flex: 12,
                                      child: Text(
                                        position.quantity.abs().toString(),
                                        textAlign: TextAlign.right,
                                        style: const TextStyle(
                                          color: AppColors.textSecondary,
                                        ),
                                      ),
                                    ),
                                    Expanded(
                                      flex: 14,
                                      child: Text(
                                        currency.format(position.averageCost),
                                        textAlign: TextAlign.right,
                                        style: const TextStyle(
                                          color: AppColors.textSecondary,
                                        ),
                                      ),
                                    ),
                                    Expanded(
                                      flex: 10,
                                      child: Text(
                                        currency.format(position.currentPrice),
                                        textAlign: TextAlign.right,
                                        style: const TextStyle(
                                          color: AppColors.textPrimary,
                                        ),
                                      ),
                                    ),
                                    Expanded(
                                      flex: 12,
                                      child: Text(
                                        currency.format(position.unrealizedPnl),
                                        textAlign: TextAlign.right,
                                        style: TextStyle(
                                          color: pnlColor,
                                          fontWeight: FontWeight.w600,
                                        ),
                                      ),
                                    ),
                                    const Expanded(
                                      flex: 12,
                                      child: Text(
                                        '—',
                                        textAlign: TextAlign.right,
                                        style: TextStyle(
                                          color: AppColors.textSecondary,
                                        ),
                                      ),
                                    ),
                                    const Expanded(
                                      flex: 10,
                                      child: Text(
                                        '—',
                                        textAlign: TextAlign.right,
                                        style: TextStyle(
                                          color: AppColors.textSecondary,
                                        ),
                                      ),
                                    ),
                                    const Expanded(
                                      flex: 8,
                                      child: Text(
                                        '—',
                                        textAlign: TextAlign.right,
                                        style: TextStyle(
                                          color: AppColors.textSecondary,
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                            );
                          },
                        ),
                      ),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 12,
                      vertical: 6,
                    ),
                    child: Align(
                      alignment: Alignment.centerRight,
                      child: Text(
                        '总股数: ${totalShares.toStringAsFixed(totalShares.truncateToDouble() == totalShares ? 0 : 2)}',
                        style: const TextStyle(
                          color: AppColors.textSecondary,
                          fontSize: 11,
                        ),
                      ),
                    ),
                  ),
                ],
              );
            },
          );
        },
      ),
    );
  }
}

class _PositionColumnHeader extends StatelessWidget {
  const _PositionColumnHeader(this.label, {this.textAlign = TextAlign.left});

  final String label;
  final TextAlign textAlign;

  @override
  Widget build(BuildContext context) {
    return Text(
      label,
      maxLines: 1,
      overflow: TextOverflow.ellipsis,
      textAlign: textAlign,
      style: const TextStyle(
        color: AppColors.textSecondary,
        fontSize: 11,
        fontWeight: FontWeight.w600,
      ),
    );
  }
}

class _OrdersPanel extends StatelessWidget {
  const _OrdersPanel({
    required this.ordersAsync,
    required this.selectedTab,
    required this.onTabChanged,
    required this.onCancel,
    required this.onReplace,
    required this.onRefresh,
    this.compact = false,
  });

  final AsyncValue<List<OrderResponse>> ordersAsync;
  final String selectedTab;
  final ValueChanged<String> onTabChanged;
  final ValueChanged<OrderResponse> onCancel;
  final ValueChanged<OrderResponse> onReplace;
  final ValueChanged<OrderResponse> onRefresh;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    return _Panel(
      title: '订单一览',
      compact: compact,
      trailing: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          _TabChip(
            label: '未成交',
            active: selectedTab == 'OPEN',
            onTap: () => onTabChanged('OPEN'),
          ),
          const SizedBox(width: 4),
          _TabChip(
            label: '全部',
            active: selectedTab == 'ALL',
            onTap: () => onTabChanged('ALL'),
          ),
        ],
      ),
      child: Column(
        children: [
          if (!compact) const _OrderTableHeader(),
          Expanded(
            child: ordersAsync.when(
              loading: () => const Center(
                child: CircularProgressIndicator(color: AppColors.accent),
              ),
              error: (_, _) => const _PanelEmpty(
                icon: Icons.error_outline,
                text: '订单数据加载失败',
              ),
              data: (orders) {
                final filtered = selectedTab == 'OPEN'
                    ? orders
                          .where(
                            (order) =>
                                order.status == 'PENDING' ||
                                order.status == 'SUBMITTING' ||
                                order.status == 'UNKNOWN',
                          )
                          .toList()
                    : orders;
                if (filtered.isEmpty) {
                  return const _PanelEmpty(
                    icon: Icons.receipt_long_outlined,
                    text: '暂无订单',
                  );
                }
                return ListView.separated(
                  itemCount: filtered.length,
                  separatorBuilder: (_, _) =>
                      const Divider(height: 1, color: AppColors.border),
                  itemBuilder: (context, index) {
                    final order = filtered[index];
                    final canCancel =
                        order.status == 'PENDING' ||
                        order.status == 'PARTIALLY_FILLED';
                    final canReplace =
                        order.status == 'PENDING' &&
                        order.brokerName == 'TASTYTRADE' &&
                        {
                          'MARKET',
                          'LIMIT',
                        }.contains((order.orderType ?? '').toUpperCase()) &&
                        order.positionEffect != null &&
                        order.quantity == order.quantity.truncateToDouble();
                    final canRefresh = order.status == 'UNKNOWN';
                    if (!compact) {
                      return _OrderTableRow(
                        order: order,
                        canCancel: canCancel,
                        canReplace: canReplace,
                        canRefresh: canRefresh,
                        onCancel: () => onCancel(order),
                        onReplace: () => onReplace(order),
                        onRefresh: () => onRefresh(order),
                      );
                    }
                    return Padding(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 10,
                        vertical: 7,
                      ),
                      child: Row(
                        children: [
                          Expanded(
                            flex: 2,
                            child: Text(
                              order.symbol,
                              style: const TextStyle(
                                color: AppColors.textPrimary,
                                fontWeight: FontWeight.w700,
                              ),
                            ),
                          ),
                          Expanded(
                            child: Text(
                              '${order.side == 'BUY' ? '买入' : '卖出'}${order.positionEffect == null
                                  ? ''
                                  : order.positionEffect == 'OPEN'
                                  ? '开仓'
                                  : '平仓'}',
                              style: TextStyle(
                                color: order.side == 'BUY'
                                    ? AppColors.gain
                                    : AppColors.loss,
                              ),
                            ),
                          ),
                          Expanded(
                            child: Text(
                              '${order.quantity}',
                              style: const TextStyle(
                                color: AppColors.textSecondary,
                              ),
                            ),
                          ),
                          Expanded(
                            child: Text(
                              _orderStatusLabel(order.status),
                              style: const TextStyle(
                                color: AppColors.textSecondary,
                                fontSize: 11,
                              ),
                            ),
                          ),
                          if (canReplace)
                            IconButton(
                              onPressed: () => onReplace(order),
                              tooltip: '改单',
                              icon: const Icon(Icons.edit_outlined),
                              color: AppColors.accent,
                              visualDensity: VisualDensity.compact,
                            ),
                          if (canRefresh)
                            IconButton(
                              onPressed: () => onRefresh(order),
                              tooltip: '核对状态',
                              icon: const Icon(Icons.sync),
                              color: AppColors.accent,
                              visualDensity: VisualDensity.compact,
                            ),
                          if (canCancel)
                            IconButton(
                              onPressed: () => onCancel(order),
                              tooltip: '取消订单',
                              icon: const Icon(Icons.cancel_outlined),
                              color: AppColors.loss,
                              visualDensity: VisualDensity.compact,
                            ),
                        ],
                      ),
                    );
                  },
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

class _OrderTableHeader extends StatelessWidget {
  const _OrderTableHeader();

  @override
  Widget build(BuildContext context) {
    const labels = ['操作', '代码', '价格', '数量', '已成交', '方向', '状态'];
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: AppColors.border)),
      ),
      child: Row(
        children: [
          for (var index = 0; index < labels.length; index++)
            Expanded(
              flex: const [20, 14, 13, 12, 13, 14, 14][index],
              child: Text(
                labels[index],
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                textAlign: TextAlign.center,
                style: const TextStyle(
                  color: AppColors.textSecondary,
                  fontSize: 11,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
        ],
      ),
    );
  }
}

class _OrderTableRow extends StatelessWidget {
  const _OrderTableRow({
    required this.order,
    required this.canCancel,
    required this.canReplace,
    required this.canRefresh,
    required this.onCancel,
    required this.onReplace,
    required this.onRefresh,
  });

  final OrderResponse order;
  final bool canCancel;
  final bool canReplace;
  final bool canRefresh;
  final VoidCallback onCancel;
  final VoidCallback onReplace;
  final VoidCallback onRefresh;

  @override
  Widget build(BuildContext context) {
    final price = order.price == null ? '市价' : order.price!.toStringAsFixed(2);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
      child: Row(
        children: [
          Expanded(
            flex: 20,
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                if (canReplace)
                  IconButton(
                    onPressed: onReplace,
                    tooltip: '改单',
                    icon: const Icon(Icons.edit_outlined),
                    color: AppColors.accent,
                    visualDensity: VisualDensity.compact,
                    iconSize: 18,
                  ),
                if (canRefresh)
                  IconButton(
                    onPressed: onRefresh,
                    tooltip: '核对状态',
                    icon: const Icon(Icons.sync),
                    color: AppColors.accent,
                    visualDensity: VisualDensity.compact,
                    iconSize: 18,
                  ),
                if (canCancel)
                  IconButton(
                    onPressed: onCancel,
                    tooltip: '取消订单',
                    icon: const Icon(Icons.cancel_outlined),
                    color: AppColors.loss,
                    visualDensity: VisualDensity.compact,
                    iconSize: 18,
                  ),
                if (!canReplace && !canRefresh && !canCancel)
                  const Text(
                    '—',
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 11,
                    ),
                  ),
              ],
            ),
          ),
          Expanded(
            flex: 14,
            child: Text(
              order.symbol,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(
                color: AppColors.textPrimary,
                fontWeight: FontWeight.w700,
                fontSize: 11,
              ),
            ),
          ),
          Expanded(
            flex: 13,
            child: Text(
              price,
              textAlign: TextAlign.center,
              style: const TextStyle(
                color: AppColors.textSecondary,
                fontSize: 11,
              ),
            ),
          ),
          Expanded(
            flex: 12,
            child: Text(
              order.quantity.toStringAsFixed(
                order.quantity.truncateToDouble() == order.quantity ? 0 : 2,
              ),
              textAlign: TextAlign.center,
              style: const TextStyle(
                color: AppColors.textSecondary,
                fontSize: 11,
              ),
            ),
          ),
          const Expanded(
            flex: 13,
            child: Text(
              '—',
              textAlign: TextAlign.center,
              style: TextStyle(color: AppColors.textSecondary, fontSize: 11),
            ),
          ),
          Expanded(
            flex: 14,
            child: Text(
              order.side,
              textAlign: TextAlign.center,
              style: TextStyle(
                color: order.side == 'BUY' ? AppColors.gain : AppColors.loss,
                fontSize: 11,
              ),
            ),
          ),
          Expanded(
            flex: 14,
            child: Text(
              _orderStatusLabel(order.status),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(
                color: AppColors.textSecondary,
                fontSize: 10,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _Panel extends StatelessWidget {
  const _Panel({
    required this.title,
    required this.child,
    this.trailing,
    this.compact = false,
  });

  final String title;
  final Widget child;
  final Widget? trailing;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: compact ? 320 : null,
      decoration: BoxDecoration(
        color: AppColors.cardBg,
        borderRadius: BorderRadius.circular(6),
        border: Border.all(color: AppColors.border),
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Container(
            height: 42,
            padding: const EdgeInsets.symmetric(horizontal: 12),
            decoration: const BoxDecoration(
              border: Border(bottom: BorderSide(color: AppColors.border)),
            ),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    title,
                    style: const TextStyle(
                      color: AppColors.textPrimary,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
                if (trailing != null) trailing!,
              ],
            ),
          ),
          Expanded(child: child),
        ],
      ),
    );
  }
}

class _TabChip extends StatelessWidget {
  const _TabChip({
    required this.label,
    required this.active,
    required this.onTap,
  });

  final String label;
  final bool active;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(4),
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 5),
        decoration: BoxDecoration(
          color: active ? AppColors.accent : AppColors.secondaryBg,
          borderRadius: BorderRadius.circular(4),
        ),
        child: Text(
          label,
          style: TextStyle(
            color: active ? Colors.white : AppColors.textSecondary,
            fontSize: 11,
          ),
        ),
      ),
    );
  }
}

class _PanelEmpty extends StatelessWidget {
  const _PanelEmpty({required this.icon, required this.text});

  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, color: AppColors.textSecondary),
          const SizedBox(height: 8),
          Text(
            text,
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
