import 'package:flutter/material.dart';

import '../../../core/constants/app_colors.dart';

class QuickTradePrototypeScreen extends StatefulWidget {
  const QuickTradePrototypeScreen({super.key});

  @override
  State<QuickTradePrototypeScreen> createState() =>
      _QuickTradePrototypeScreenState();
}

class _QuickTradePrototypeScreenState extends State<QuickTradePrototypeScreen> {
  static const _watchlist = [
    _DemoQuote('QQQ', '纳斯达克 100 ETF', 368.42, 368.39, 368.45, 0.84),
    _DemoQuote('AAPL', '苹果公司', 195.30, 195.20, 195.35, -0.31),
    _DemoQuote('SPY', '标普 500 ETF', 521.18, 521.12, 521.22, 0.47),
    _DemoQuote('NVDA', '英伟达', 903.56, 903.30, 903.82, 1.26),
  ];

  final _watchlistSearch = TextEditingController();
  final _symbolController = TextEditingController(text: 'QQQ');
  final _quantityController = TextEditingController(text: '10');
  final _buyLimitController = TextEditingController(text: '368.50');
  final _sellLimitController = TextEditingController(text: '368.35');
  final _modifySymbolController = TextEditingController();
  final _modifyPriceController = TextEditingController();
  final _modifyQuantityController = TextEditingController();
  final _ordersScrollController = ScrollController();
  final _positionsScrollController = ScrollController();
  late final List<_DemoOrder> _orders = [
    _DemoOrder(
      id: 'DEMO-1042',
      symbol: 'QQQ',
      side: 'BUY',
      type: 'LIMIT',
      price: 368.00,
      quantity: 10,
      filled: 0,
      status: 'PENDING',
    ),
    _DemoOrder(
      id: 'DEMO-1041',
      symbol: 'AAPL',
      side: 'SELL',
      type: 'LIMIT',
      price: 196.20,
      quantity: 20,
      filled: 5,
      status: 'PARTIALLY_FILLED',
    ),
    _DemoOrder(
      id: 'DEMO-1040',
      symbol: 'SPY',
      side: 'BUY',
      type: 'MARKET',
      price: 521.18,
      quantity: 5,
      filled: 5,
      status: 'FILLED',
    ),
    _DemoOrder(
      id: 'DEMO-1039',
      symbol: 'NVDA',
      side: 'BUY',
      type: 'LIMIT',
      price: 895.00,
      quantity: 2,
      filled: 0,
      status: 'CANCELLED',
    ),
    _DemoOrder(
      id: 'DEMO-1038',
      symbol: 'AAPL',
      side: 'BUY',
      type: 'LIMIT',
      price: 190.00,
      quantity: 10,
      filled: 0,
      status: 'REJECTED',
    ),
  ];
  late final List<_DemoPosition> _positions = [
    _DemoPosition(
      symbol: 'QQQ',
      side: '多仓',
      quantity: 20,
      averageCost: 360.50,
      currentPrice: 368.42,
      unrealizedPnl: 158.40,
      realizedPnl: 42.00,
      totalNetProfit: 200.40,
      totalQuantity: 25,
    ),
    _DemoPosition(
      symbol: 'AAPL',
      side: '多仓',
      quantity: 50,
      averageCost: 190.00,
      currentPrice: 195.30,
      unrealizedPnl: 265.00,
      realizedPnl: 18.50,
      totalNetProfit: 283.50,
      totalQuantity: 60,
    ),
  ];
  final List<String> _activityLogs = [
    '10:32:18  查询 QQQ 行情（模拟）',
    '10:28:05  AAPL 限价单部分成交（模拟）',
    '10:15:42  刷新订单与持仓（模拟）',
  ];

  String _selectedSymbol = 'QQQ';
  String _selectedSide = 'BUY';
  String _orderType = 'MARKET';
  String _orderFilter = 'OPEN';
  String _watchlistFilter = '';
  String? _editingOrderId;
  int _orderCount = 6;
  int _cancelCount = 1;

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

  List<_DemoOrder> get _visibleOrders {
    return _orders.where((order) {
      switch (_orderFilter) {
        case 'OPEN':
          return order.status == 'PENDING' ||
              order.status == 'PARTIALLY_FILLED';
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

  List<_DemoQuote> get _visibleQuotes => _watchlist
      .where(
        (quote) =>
            quote.symbol.contains(_watchlistFilter) ||
            quote.name.toUpperCase().contains(_watchlistFilter),
      )
      .toList();

  void _selectQuote(_DemoQuote quote) {
    setState(() {
      _selectedSymbol = quote.symbol;
      _symbolController.text = quote.symbol;
      _buyLimitController.text = quote.ask.toStringAsFixed(2);
      _sellLimitController.text = quote.bid.toStringAsFixed(2);
    });
  }

  bool _applySymbolInput() {
    final symbol = _symbolController.text.trim().toUpperCase();
    for (final quote in _watchlist) {
      if (quote.symbol == symbol) {
        if (_selectedSymbol != symbol) {
          _selectQuote(quote);
        } else {
          _symbolController.text = quote.symbol;
        }
        return true;
      }
    }
    _showNotice('该原型仅提供预设标的行情');
    _symbolController.text = _selectedSymbol;
    return false;
  }

  void _runQuickAction(String side, String orderType) {
    if (!_applySymbolInput()) return;
    setState(() {
      _selectedSide = side;
      _orderType = orderType;
    });
    _simulateOrder();
  }

  Future<void> _simulateModifyOrder() async {
    final order = _editingOrder;
    if (order == null) {
      _showNotice('请先双击订单行载入改单信息');
      return;
    }
    final symbol = _modifySymbolController.text.trim().toUpperCase();
    final quantity = int.tryParse(_modifyQuantityController.text.trim());
    final price = double.tryParse(_modifyPriceController.text.trim());
    if (symbol.isEmpty) {
      _showNotice('请输入股票代码');
      return;
    }
    if (quantity == null || quantity < 1) {
      _showNotice('请输入有效数量（原型校验）');
      return;
    }
    if (price == null || price <= 0) {
      _showNotice('请输入有效金额（原型校验）');
      return;
    }

    final confirmed = await _confirmLocalAction(
      title: '确认模拟改单',
      details:
          '${order.side == 'BUY' ? '买入' : '卖出'} $symbol\n'
          '数量：$quantity\n'
          '金额：${price.toStringAsFixed(2)}',
      actionLabel: '仅本地演示',
    );
    if (!confirmed || !mounted) return;
    setState(() {
      order
        ..symbol = symbol
        ..price = price
        ..quantity = quantity
        ..status = 'PENDING';
      _editingOrderId = null;
      _activityLogs.insert(0, '本地演示  模拟改单 · $symbol × $quantity');
    });
    _showNotice('模拟改单已在本地更新，未连接后台');
  }

  _DemoOrder? get _editingOrder {
    for (final order in _orders) {
      if (order.id == _editingOrderId) return order;
    }
    return null;
  }

  void _showNotice(String message) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<bool> _confirmLocalAction({
    required String title,
    required String details,
    required String actionLabel,
  }) async {
    return await showDialog<bool>(
          context: context,
          builder: (context) => AlertDialog(
            title: Text(title),
            content: Text('$details\n\n此页面仅为 UI 原型，不会发送后台请求或真实订单。'),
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

  Future<void> _simulateOrder() async {
    final quantity = int.tryParse(_quantityController.text.trim());
    if (quantity == null || quantity < 1) {
      _showNotice('请输入有效数量（原型校验）');
      return;
    }
    final limitPriceText = _selectedSide == 'BUY'
        ? _buyLimitController.text
        : _sellLimitController.text;
    final price = _orderType == 'LIMIT'
        ? double.tryParse(limitPriceText.trim())
        : _quoteFor(_selectedSymbol).last;
    if (price == null || price <= 0) {
      _showNotice('请输入有效限价（原型校验）');
      return;
    }
    const action = '模拟下单';
    final confirmed = await _confirmLocalAction(
      title: '确认$action',
      details:
          '${_selectedSide == 'BUY' ? '买入' : '卖出'} $_selectedSymbol\n'
          '数量：$quantity\n'
          '类型：${_orderType == 'MARKET' ? '市价' : '限价 ${price.toStringAsFixed(2)}'}',
      actionLabel: '仅本地演示',
    );
    if (!confirmed || !mounted) return;

    setState(() {
      _orders.insert(
        0,
        _DemoOrder(
          id: 'DEMO-${1043 + _orders.length}',
          symbol: _selectedSymbol,
          side: _selectedSide,
          type: _orderType,
          price: price,
          quantity: quantity,
          filled: 0,
          status: 'PENDING',
        ),
      );
      _orderCount++;
      _activityLogs.insert(0, '本地演示  $action · $_selectedSymbol × $quantity');
    });
    _showNotice('$action已在本地模拟，未连接后台');
  }

  void _editOrder(_DemoOrder order) {
    setState(() {
      _editingOrderId = order.id;
      _modifySymbolController.text = order.symbol;
      _modifyPriceController.text = order.price.toStringAsFixed(2);
      _modifyQuantityController.text = order.quantity.toString();
    });
    _showNotice('已载入订单信息；提交仅更新本地演示数据');
  }

  Future<void> _cancelOrder(_DemoOrder order) async {
    final confirmed = await _confirmLocalAction(
      title: '模拟撤销订单',
      details:
          '${order.symbol} ${order.side == 'BUY' ? '买入' : '卖出'} · '
          '${order.quantity} 股 · ${order.price.toStringAsFixed(2)}',
      actionLabel: '本地标记撤销',
    );
    if (!confirmed || !mounted) return;
    setState(() {
      order.status = 'CANCELLED';
      _cancelCount++;
      _activityLogs.insert(0, '本地演示  撤销 ${order.id}');
    });
    _showNotice('订单已在本地标记为撤销；未调用后台');
  }

  Future<void> _cancelAllOrders() async {
    final openOrders = _orders
        .where(
          (order) =>
              order.status == 'PENDING' || order.status == 'PARTIALLY_FILLED',
        )
        .toList();
    if (openOrders.isEmpty) {
      _showNotice('没有可演示撤销的未完成订单');
      return;
    }
    final confirmed = await _confirmLocalAction(
      title: '模拟批量撤单',
      details: '将本地标记 ${openOrders.length} 笔未完成订单。',
      actionLabel: '本地全部撤销',
    );
    if (!confirmed || !mounted) return;
    setState(() {
      for (final order in openOrders) {
        order.status = 'CANCELLED';
      }
      _cancelCount += openOrders.length;
      _activityLogs.insert(0, '本地演示  批量撤销 ${openOrders.length} 笔订单');
    });
    _showNotice('批量撤单状态仅在本地演示中更新，未调用后台');
  }

  Future<void> _closeAllPositions() async {
    if (_positions.isEmpty) {
      _showNotice('当前没有持仓可供演示');
      return;
    }
    final confirmed = await _confirmLocalAction(
      title: '高风险：模拟一键平仓',
      details: '将对本地演示的全部 ${_positions.length} 个持仓标的执行平仓。真实交易中，一键平仓可能造成重大损失。',
      actionLabel: '仅清空演示持仓',
    );
    if (!confirmed || !mounted) return;
    setState(() {
      _positions.clear();
      _activityLogs.insert(0, '本地演示  一键平仓');
    });
    _showNotice('仅清空了本地演示持仓；未提交任何订单');
  }

  void _showActivityLog() {
    showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('最近操作记录（本地模拟）'),
        content: SizedBox(
          width: 420,
          child: ListView(
            shrinkWrap: true,
            children: _activityLogs.take(20).map((entry) {
              return Padding(
                padding: const EdgeInsets.symmetric(vertical: 7),
                child: Text(
                  entry,
                  style: const TextStyle(
                    color: AppColors.textSecondary,
                    fontSize: 13,
                  ),
                ),
              );
            }).toList(),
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
  }

  _DemoQuote _quoteFor(String symbol) =>
      _watchlist.firstWhere((quote) => quote.symbol == symbol);

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.primaryBg,
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(8),
          child: Column(
            children: [
              _prototypeNotice(),
              const SizedBox(height: 8),
              Expanded(
                child: LayoutBuilder(
                  builder: (context, constraints) {
                    if (constraints.maxWidth < 800) {
                      return _buildMobileLayout();
                    }
                    return _buildDesktopLayout();
                  },
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _prototypeNotice() {
    return Container(
      height: 36,
      padding: const EdgeInsets.symmetric(horizontal: 12),
      decoration: BoxDecoration(
        color: AppColors.warning.withValues(alpha: 0.10),
        border: Border.all(color: AppColors.warning.withValues(alpha: 0.5)),
        borderRadius: BorderRadius.circular(5),
      ),
      child: const Row(
        children: [
          Icon(Icons.science_outlined, color: AppColors.warning, size: 18),
          SizedBox(width: 8),
          Expanded(
            child: Text(
              '快速交易 UI 原型 · 模拟数据 · 不连接后台，不会提交真实订单',
              style: TextStyle(color: AppColors.warning, fontSize: 13),
              overflow: TextOverflow.ellipsis,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildDesktopLayout() {
    return Row(
      children: [
        Expanded(
          flex: 22,
          child: _PrototypePanel(title: '自选股', child: _buildWatchlist()),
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
                          Expanded(flex: 50, child: _buildOrderTicket()),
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

  Widget _buildMobileLayout() {
    return ListView(
      children: [
        SizedBox(height: 250, child: _watchlistPanel()),
        const SizedBox(height: 8),
        SizedBox(height: 360, child: _ordersPanel()),
        const SizedBox(height: 8),
        SizedBox(height: 310, child: _orderTicketPanel()),
        const SizedBox(height: 8),
        SizedBox(height: 230, child: _changeOrderPanel()),
        const SizedBox(height: 8),
        SizedBox(height: 330, child: _positionsPanel()),
      ],
    );
  }

  Widget _watchlistPanel() =>
      _PrototypePanel(title: '自选股', child: _buildWatchlist());

  Widget _ordersPanel() => _PrototypePanel(
    title: '订单一览',
    trailing: _orderPanelActions(),
    child: _buildOrdersTable(),
  );

  Widget _orderTicketPanel() => _PrototypePanel(
    title: '快速下单',
    contentPadding: const EdgeInsets.fromLTRB(8, 14, 8, 0),
    child: _buildTicket(),
  );

  Widget _changeOrderPanel() => _PrototypePanel(
    title: '更改订单',
    contentPadding: const EdgeInsets.fromLTRB(8, 14, 8, 0),
    child: _buildChangeOrder(),
  );

  Widget _positionsPanel() => _PrototypePanel(
    title: '在仓一览',
    trailing: FilledButton.icon(
      onPressed: _closeAllPositions,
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

  Widget _buildOrderTicket() => _orderTicketPanel();

  Widget _buildPositionsPanel() => _positionsPanel();

  Widget _buildWatchlist() {
    return Column(
      children: [
        TextField(
          controller: _watchlistSearch,
          style: const TextStyle(color: AppColors.textPrimary, fontSize: 14),
          decoration: const InputDecoration(
            hintText: '搜索自选股',
            isDense: true,
            prefixIcon: Icon(Icons.search, size: 18),
            contentPadding: EdgeInsets.symmetric(vertical: 10),
          ),
        ),
        const SizedBox(height: 8),
        Expanded(
          child: ListView.builder(
            itemCount: _visibleQuotes.length,
            itemBuilder: (context, index) {
              final quote = _visibleQuotes[index];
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
                            child: Text(
                              quote.symbol,
                              style: const TextStyle(
                                color: AppColors.textPrimary,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                          ),
                          Text(
                            quote.last.toStringAsFixed(2),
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
                              quote.name,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(
                                color: AppColors.textSecondary,
                                fontSize: 12,
                              ),
                            ),
                          ),
                          Text(
                            '${quote.change >= 0 ? '+' : ''}${quote.change.toStringAsFixed(2)}%',
                            style: TextStyle(
                              color: quote.change >= 0
                                  ? AppColors.gain
                                  : AppColors.loss,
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
          ),
        ),
      ],
    );
  }

  Widget _buildOrdersTable() {
    final orders = _visibleOrders;
    if (orders.isEmpty) {
      return const Center(
        child: Text('暂无模拟订单', style: TextStyle(color: AppColors.textSecondary)),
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
                  order.status == 'PENDING' ||
                  order.status == 'PARTIALLY_FILLED';
              return DataRow(
                cells: [
                  _orderDataCell(
                    order,
                    SizedBox(
                      width: 74,
                      child: Row(
                        children: [
                          _miniAction(
                            tooltip: '改单（本地模拟）',
                            icon: Icons.edit_outlined,
                            onPressed: canManage
                                ? () => _editOrder(order)
                                : null,
                          ),
                          _miniAction(
                            tooltip: '撤单（本地模拟）',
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
                    Text(order.price.toStringAsFixed(2)),
                    canManage: canManage,
                  ),
                  _orderDataCell(
                    order,
                    Text('${order.quantity}'),
                    canManage: canManage,
                  ),
                  _orderDataCell(
                    order,
                    Text('${order.filled}'),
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
    _DemoOrder order,
    Widget child, {
    required bool canManage,
  }) {
    return DataCell(
      child,
      onDoubleTap: canManage ? () => _editOrder(order) : null,
    );
  }

  Widget _orderPanelActions() {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(
          '下单 $_orderCount/1230',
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
          '撤单 $_cancelCount/350',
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
              DropdownMenuItem(value: 'OPEN', child: Text('未完成')),
              DropdownMenuItem(value: 'ALL', child: Text('全部')),
              DropdownMenuItem(value: 'FILLED', child: Text('已成交')),
              DropdownMenuItem(value: 'REJECTED', child: Text('已拒绝')),
              DropdownMenuItem(value: 'CANCELLED', child: Text('已撤销')),
            ],
            onChanged: (value) {
              if (value != null) setState(() => _orderFilter = value);
            },
          ),
        ),
        PopupMenuButton<String>(
          tooltip: '订单演示操作',
          onSelected: (value) {
            if (value == 'refresh') {
              _showNotice('演示数据为静态样例；未请求后台刷新');
            } else if (value == 'cancel') {
              _cancelAllOrders();
            } else if (value == 'performance') {
              _showNotice('业绩查询仅为 UI 设计入口，暂无真实查询功能或数据');
            } else {
              _showActivityLog();
            }
          },
          itemBuilder: (context) => const [
            PopupMenuItem(value: 'refresh', child: Text('刷新（演示）')),
            PopupMenuItem(value: 'cancel', child: Text('批量撤单（演示）')),
            PopupMenuItem(value: 'logs', child: Text('最近操作记录')),
            PopupMenuItem(value: 'performance', child: Text('业绩查询')),
          ],
        ),
      ],
    );
  }

  Widget _buildTicket() {
    final quote = _quoteFor(_selectedSymbol);
    return Column(
      children: [
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: _ticketInput(
                label: '代码',
                controller: _symbolController,
                onSubmitted: (_) => _applySymbolInput(),
                capitalization: TextCapitalization.characters,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _quoteActionColumn(
                label: 'BID',
                value: quote.bid.toStringAsFixed(2),
                actionLabel: '市价买',
                side: 'BUY',
                type: 'MARKET',
                color: AppColors.gain,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _quoteActionColumn(
                label: 'ASK',
                value: quote.ask.toStringAsFixed(2),
                actionLabel: '市价卖',
                side: 'SELL',
                type: 'MARKET',
                color: AppColors.loss,
              ),
            ),
          ],
        ),
        const SizedBox(height: 6),
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: _ticketInput(
                label: '数量',
                controller: _quantityController,
                suffix: '股',
                numeric: true,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _limitActionColumn(
                controller: _buyLimitController,
                actionLabel: '限价买',
                side: 'BUY',
                color: AppColors.gain,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _limitActionColumn(
                controller: _sellLimitController,
                actionLabel: '限价卖',
                side: 'SELL',
                color: AppColors.loss,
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
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _ticketInput(
                label: '金额',
                controller: _modifyPriceController,
                decimal: true,
              ),
            ),
          ],
        ),
        const SizedBox(height: 3),
        _ticketInput(
          label: '数量',
          controller: _modifyQuantityController,
          numeric: true,
        ),
        const SizedBox(height: 12),
        SizedBox(
          width: double.infinity,
          height: 26,
          child: FilledButton(
            onPressed: _simulateModifyOrder,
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
        const SizedBox(height: 0),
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
  }) {
    return Column(
      children: [
        _quoteValue(label, value, color),
        const SizedBox(height: 3),
        _quickOrderButton(
          actionLabel: actionLabel,
          side: side,
          type: type,
          color: color,
        ),
      ],
    );
  }

  Widget _limitActionColumn({
    required TextEditingController controller,
    required String actionLabel,
    required String side,
    required Color color,
  }) {
    return Column(
      children: [
        _ticketInput(label: '限价', controller: controller, decimal: true),
        const SizedBox(height: 3),
        _quickOrderButton(
          actionLabel: actionLabel,
          side: side,
          type: 'LIMIT',
          color: color,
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
    String? suffix,
    bool decimal = false,
    bool numeric = false,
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
                controller: controller,
                keyboardType: decimal
                    ? const TextInputType.numberWithOptions(decimal: true)
                    : numeric
                    ? TextInputType.number
                    : TextInputType.text,
                textCapitalization: capitalization,
                onSubmitted: onSubmitted,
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
  }) {
    return SizedBox(
      width: double.infinity,
      height: 24,
      child: FilledButton(
        onPressed: () => _runQuickAction(side, type),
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
    final grossProfit = _positions.fold<double>(
      0,
      (total, position) =>
          total + position.unrealizedPnl + position.realizedPnl,
    );
    final netProfit = _positions.fold<double>(
      0,
      (total, position) => total + position.totalNetProfit,
    );
    final totalShares = _positions.fold<int>(
      0,
      (total, position) => total + position.totalQuantity,
    );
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
                  '高风险：一键平仓将关闭全部持仓；原型中仅清空模拟数据。',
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
                grossProfit: grossProfit,
                netProfit: netProfit,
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
    if (_positions.isEmpty) {
      return const Center(
        child: Text('暂无模拟持仓', style: TextStyle(color: AppColors.textSecondary)),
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
            rows: _positions.map((position) {
              return DataRow(
                cells: [
                  DataCell(Text(position.symbol)),
                  DataCell(Text(position.side)),
                  DataCell(Text('${position.quantity}')),
                  DataCell(Text(position.averageCost.toStringAsFixed(2))),
                  DataCell(Text(position.currentPrice.toStringAsFixed(2))),
                  DataCell(_pnlCell(position.unrealizedPnl)),
                  DataCell(_pnlCell(position.realizedPnl)),
                  DataCell(_pnlCell(position.totalNetProfit)),
                  DataCell(Text('${position.totalQuantity}')),
                ],
              );
            }).toList(),
          ),
        ),
      ),
    );
  }

  Widget _positionsSummary({
    required double grossProfit,
    required double netProfit,
    required int totalShares,
    required bool compact,
  }) {
    final grossColor = grossProfit >= 0 ? AppColors.gain : AppColors.loss;
    final netColor = netProfit >= 0 ? AppColors.gain : AppColors.loss;
    final grossText =
        '${grossProfit >= 0 ? '+' : ''}${grossProfit.toStringAsFixed(2)}';
    final netText =
        '${netProfit >= 0 ? '+' : ''}${netProfit.toStringAsFixed(2)}';
    final metrics = [
      ('总毛利', grossText, grossColor),
      ('总净利', netText, netColor),
      ('总股数', '$totalShares', AppColors.textPrimary),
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

  Widget _pnlCell(double value) => Text(
    '${value >= 0 ? '+' : ''}${value.toStringAsFixed(2)}',
    style: TextStyle(color: value >= 0 ? AppColors.gain : AppColors.loss),
  );

  Widget _statusChip(String status) {
    final (label, color) = switch (status) {
      'PENDING' => ('未成交', AppColors.warning),
      'PARTIALLY_FILLED' => ('部分成交', AppColors.accent),
      'FILLED' => ('已成交', AppColors.gain),
      'REJECTED' => ('已拒绝', AppColors.loss),
      'CANCELLED' => ('已撤销', AppColors.textSecondary),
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

class _PrototypePanel extends StatelessWidget {
  const _PrototypePanel({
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

class _DemoQuote {
  const _DemoQuote(
    this.symbol,
    this.name,
    this.last,
    this.bid,
    this.ask,
    this.change,
  );

  final String symbol;
  final String name;
  final double last;
  final double bid;
  final double ask;
  final double change;
}

class _DemoOrder {
  _DemoOrder({
    required this.id,
    required this.symbol,
    required this.side,
    required this.type,
    required this.price,
    required this.quantity,
    required this.filled,
    required this.status,
  });

  final String id;
  String symbol;
  String side;
  String type;
  double price;
  int quantity;
  int filled;
  String status;
}

class _DemoPosition {
  const _DemoPosition({
    required this.symbol,
    required this.side,
    required this.quantity,
    required this.averageCost,
    required this.currentPrice,
    required this.unrealizedPnl,
    required this.realizedPnl,
    required this.totalNetProfit,
    required this.totalQuantity,
  });

  final String symbol;
  final String side;
  final int quantity;
  final double averageCost;
  final double currentPrice;
  final double unrealizedPnl;
  final double realizedPnl;
  final double totalNetProfit;
  final int totalQuantity;
}
