import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flash_trade_app/core/constants/api_constants.dart';
import 'package:flash_trade_app/features/orders/data/orders_repository.dart';
import 'package:flash_trade_app/features/orders/domain/models.dart';
import 'package:flash_trade_app/features/orders/providers/orders_provider.dart';
import 'package:flash_trade_app/features/portfolio/domain/models.dart';
import 'package:flash_trade_app/features/portfolio/providers/portfolio_provider.dart';
import 'package:flash_trade_app/features/stock/domain/stock_suggestion.dart';
import 'package:flash_trade_app/features/stock/providers/stock_provider.dart';
import 'package:flash_trade_app/features/trade/data/trade_repository.dart';
import 'package:flash_trade_app/features/trade/presentation/quick_trade_workspace_screen.dart';
import 'package:flash_trade_app/features/trade/providers/trade_provider.dart';
import 'package:flash_trade_app/features/watchlist/domain/market_quote.dart';
import 'package:flash_trade_app/features/watchlist/domain/watchlist_item.dart';
import 'package:flash_trade_app/features/watchlist/data/watchlist_repository.dart';
import 'package:flash_trade_app/features/watchlist/providers/watchlist_provider.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('renders account data without prototype or simulation notices', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();

    expect(find.text('AAPL'), findsWidgets);
    expect(find.text('苹果公司'), findsOneWidget);
    expect(find.text('98.00'), findsOneWidget);
    expect(find.text('3.0'), findsOneWidget);
    expect(find.text('+50.00'), findsWidgets);
    expect(find.text('+10.00'), findsWidgets);
    expect(find.textContaining('模拟'), findsNothing);
    expect(find.textContaining('不连接后台'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('shows rejected orders in the default list as failures', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(_TradingAdapter(), orders: [_rejectedOrder()]),
    );
    await tester.pumpAndSettle();

    expect(find.text('失败'), findsOneWidget);
    expect(find.text('未完成/失败'), findsOneWidget);
    expect(find.textContaining('订单结果尚未确认'), findsNothing);
    expect(find.byKey(const ValueKey('position-effect-selector')), findsNothing);
  });

  testWidgets('keeps watchlist search available when there are no matches', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    final searchField = find.byKey(const ValueKey('watchlist-search-input'));
    await tester.enterText(searchField, 'MSFT');
    await tester.pumpAndSettle();

    expect(searchField, findsOneWidget);
    expect(find.text('没有找到匹配“MSFT”的股票'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('watchlist-search-clear')),
      findsOneWidget,
    );

    await tester.tap(find.byKey(const ValueKey('watchlist-search-clear')));
    await tester.pumpAndSettle();

    expect(searchField, findsOneWidget);
    expect(find.text('苹果公司'), findsOneWidget);
  });

  testWidgets('adds a searched stock to the watchlist through the API', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(
        adapter,
        stockSearchResults: const [
          StockSuggestion(
            symbol: 'MSFT',
            companyName: 'Microsoft Corporation',
            exchange: 'NASDAQ',
            active: true,
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('watchlist-search-input')),
      'MSFT',
    );
    await tester.pumpAndSettle();

    expect(find.text('Microsoft Corporation'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('watchlist-add-MSFT')));
    await tester.pumpAndSettle();

    expect(adapter.requests, hasLength(1));
    expect(adapter.requests.single.method, 'POST');
    expect(adapter.requests.single.path, ApiConstants.watchlist);
    expect(adapter.requestBody(0), containsPair('symbol', 'MSFT'));
    expect(find.text('MSFT 已添加到自选股'), findsOneWidget);
  });

  testWidgets('shows a safe recovery action for an unconfirmed order', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        pendingOrderId: 'client-order-from-before-restart',
      ),
    );
    await tester.pumpAndSettle();

    expect(find.textContaining('订单结果尚未确认'), findsOneWidget);
    final resolveButton = find.byKey(
      const ValueKey('resolve-unconfirmed-order'),
    );
    expect(resolveButton, findsOneWidget);

    await tester.tap(resolveButton);
    await tester.pumpAndSettle();
    expect(find.text('确认订单状态已核实'), findsOneWidget);

    await tester.tap(find.text('我已核对，解除保护'));
    await tester.pumpAndSettle();

    expect(resolveButton, findsNothing);
    expect(find.byKey(const ValueKey('position-effect-selector')), findsNothing);
  });

  testWidgets(
    'submits a confirmed order and lets the backend infer position effect',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 900));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final adapter = _TradingAdapter();

      await tester.pumpWidget(_workspace(adapter, orders: const []));
      await tester.pumpAndSettle();

      await tester.ensureVisible(find.text('更改订单').first);
      await tester.pumpAndSettle();
      await tester.enterText(
        find.byKey(const ValueKey('trade-quantity-input')),
        '2',
      );
      await tester.tap(find.text('市价买'));
      await tester.pumpAndSettle();

      expect(find.text('确认提交订单'), findsOneWidget);
      expect(adapter.requests, isEmpty);
      await tester.tap(find.text('确认提交'));
      await tester.pumpAndSettle();

      expect(adapter.requests, hasLength(1));
      expect(adapter.requests.single.path, ApiConstants.placeOrder);
      expect(adapter.requests.single.method, 'POST');
      expect(adapter.requestBody(0), containsPair('symbol', 'AAPL'));
      expect(adapter.requestBody(0), containsPair('side', 'BUY'));
      expect(adapter.requestBody(0).containsKey('positionEffect'), isFalse);
      expect(adapter.requestBody(0), containsPair('quantity', 2));
      expect(find.textContaining('订单请求已提交'), findsOneWidget);
    },
  );

  testWidgets('submits a confirmed cancel request for the selected order', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();
    final cancelButton = find.descendant(
      of: find.byTooltip('撤单'),
      matching: find.byType(InkWell),
    );
    await tester.ensureVisible(cancelButton);
    await tester.pumpAndSettle();
    tester.widget<InkWell>(cancelButton).onTap!();
    await tester.pumpAndSettle();

    expect(find.text('确认撤单'), findsWidgets);
    expect(adapter.requests, isEmpty);
    await tester.tap(find.text('确认撤单').last);
    await tester.pumpAndSettle();

    expect(adapter.requests, hasLength(1));
    expect(adapter.requests.single.method, 'DELETE');
    expect(
      adapter.requests.single.path,
      '${ApiConstants.placeOrder}/external-order-1',
    );
  });

  testWidgets('submits a confirmed price replacement without changing intent', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();
    final replaceButton = find.descendant(
      of: find.byTooltip('改单'),
      matching: find.byType(InkWell),
    );
    await tester.ensureVisible(replaceButton);
    await tester.pumpAndSettle();
    tester.widget<InkWell>(replaceButton).onTap!();
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('modify-order-price-input')),
      '99.50',
    );
    final replaceActionButton = find.widgetWithText(FilledButton, '更改订单');
    tester.widget<FilledButton>(replaceActionButton).onPressed!();
    await tester.pumpAndSettle();

    expect(find.text('确认改单'), findsWidgets);
    expect(adapter.requests, isEmpty);
    await tester.tap(find.text('确认改单').last);
    await tester.pumpAndSettle();

    expect(adapter.requests, hasLength(1));
    expect(adapter.requests.single.method, 'PUT');
    expect(
      adapter.requests.single.path,
      '${ApiConstants.placeOrder}/external-order-1',
    );
    expect(adapter.requestBody(0), containsPair('symbol', 'AAPL'));
    expect(adapter.requestBody(0), containsPair('side', 'BUY'));
    expect(adapter.requestBody(0), containsPair('positionEffect', 'OPEN'));
    expect(adapter.requestBody(0), containsPair('quantity', 10));
    expect(adapter.requestBody(0), containsPair('limitPrice', 99.5));
  });

  testWidgets('previews all positions before submitting close orders', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('close-all-positions-button')));
    await tester.pumpAndSettle();

    expect(adapter.requests, hasLength(1));
    expect(adapter.requests.single.path, ApiConstants.closeAllPositionsPreview);
    expect(find.text('AAPL SELL CLOSE 10 · MARKET/DAY'), findsOneWidget);
    expect(find.text('确认提交 1 笔平仓订单'), findsOneWidget);

    await tester.tap(find.text('确认提交 1 笔平仓订单'));
    await tester.pumpAndSettle();

    expect(adapter.requests, hasLength(2));
    expect(adapter.requests.last.path, ApiConstants.closeAllPositions);
    expect(
      adapter.requestBody(1)['snapshotFingerprint'],
      List.filled(64, 'a').join(),
    );
    expect(find.text('平仓订单已提交'), findsOneWidget);
    expect(find.textContaining('券商已受理（未确认成交）'), findsOneWidget);
  });
}

Widget _workspace(
  _TradingAdapter adapter, {
  List<OrderResponse>? orders,
  List<StockSuggestion> stockSearchResults = const [],
  String? pendingOrderId,
}) {
  final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
  dio.httpClientAdapter = adapter;
  return ProviderScope(
    overrides: [
      tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
      ordersRepositoryProvider.overrideWithValue(OrdersRepository(dio)),
      watchlistRepositoryProvider.overrideWithValue(WatchlistRepository(dio)),
      pendingOrderStoreProvider.overrideWithValue(
        _MemoryPendingOrderStore(pendingOrderId: pendingOrderId),
      ),
      ordersProvider.overrideWith((ref) async => orders ?? [_order()]),
      positionsProvider.overrideWith((ref) async => [_position()]),
      assetViewProvider.overrideWith((ref) async => [_assetView()]),
      watchlistProvider.overrideWith((ref) async => [_watchlistItem()]),
      stockSearchProvider.overrideWith(
        (ref, query) async => stockSearchResults,
      ),
      marketQuotesProvider.overrideWith(_TestMarketQuotesNotifier.new),
    ],
    child: const MaterialApp(home: QuickTradeWorkspaceScreen()),
  );
}

OrderResponse _order() => const OrderResponse(
  id: '1',
  externalOrderId: 'external-order-1',
  symbol: 'AAPL',
  side: 'BUY',
  positionEffect: 'OPEN',
  orderType: 'LIMIT',
  timeInForce: 'DAY',
  brokerName: 'TASTYTRADE',
  quantity: 10,
  filledQuantity: 3,
  price: 98,
  status: 'PENDING',
  createdAt: '2026-11-28T10:00:00',
);

OrderResponse _rejectedOrder() => const OrderResponse(
  id: '2',
  externalOrderId: 'external-rejected-order',
  symbol: 'MSFT',
  side: 'BUY',
  positionEffect: 'OPEN',
  orderType: 'MARKET',
  timeInForce: 'DAY',
  brokerName: 'TASTYTRADE',
  quantity: 1,
  status: 'REJECTED',
  createdAt: '2026-11-29T10:00:00',
);

PositionResponse _position() => const PositionResponse(
  symbol: 'AAPL',
  quantity: 10,
  averageCost: 95,
  currentPrice: 100,
  marketValue: 1000,
  unrealizedPnl: 50,
  brokerName: 'TASTYTRADE',
);

AssetViewResponse _assetView() => const AssetViewResponse(
  symbol: 'AAPL',
  marketValue: 1000,
  unrealizedPnl: 50,
  currentPrice: 100,
  quantity: 10,
  costValue: 950,
  averageCost: 95,
  realizedPnl: 10,
  totalPnl: 60,
  totalQuantity: 12,
);

WatchlistItem _watchlistItem() => const WatchlistItem(
  symbol: 'AAPL',
  companyName: '苹果公司',
  exchange: 'NASDAQ',
  active: true,
  lastPrice: 100,
  bidPrice: 99.9,
  askPrice: 100.1,
);

class _MemoryPendingOrderStore implements PendingOrderStore {
  _MemoryPendingOrderStore({String? pendingOrderId})
    : _pendingOrderId = pendingOrderId;

  String? _pendingOrderId;

  @override
  Future<String?> getActiveUsername() async => 'test-user';

  @override
  Future<String?> read(String username) async => _pendingOrderId;

  @override
  Future<void> write(String username, String clientOrderId) async {
    _pendingOrderId = clientOrderId;
  }

  @override
  Future<void> clear(String username) async {
    _pendingOrderId = null;
  }
}

class _TestMarketQuotesNotifier extends MarketQuotesNotifier {
  @override
  Future<Map<String, MarketQuote>> build() async => const {
    'AAPL': MarketQuote(
      symbol: 'AAPL',
      lastPrice: 100,
      bidPrice: 99.9,
      askPrice: 100.1,
    ),
  };
}

class _TradingAdapter implements HttpClientAdapter {
  final List<RequestOptions> requests = [];

  Map<String, dynamic> requestBody(int index) =>
      Map<String, dynamic>.from(requests[index].data as Map);

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requests.add(options);
    final body = options.data is Map
        ? Map<String, dynamic>.from(options.data as Map)
        : <String, dynamic>{};
    final response = switch (options.path) {
      ApiConstants.closeAllPositionsPreview => {
        'clientOperationId': body['clientOperationId'],
        'snapshotFingerprint': List.filled(64, 'a').join(),
        'orders': [
          {
            'symbol': 'AAPL',
            'side': 'SELL',
            'positionEffect': 'CLOSE',
            'quantity': 10,
            'orderType': 'MARKET',
            'timeInForce': 'DAY',
          },
        ],
      },
      ApiConstants.closeAllPositions => {
        'clientOperationId': body['clientOperationId'],
        'allAccepted': true,
        'results': [
          {
            'symbol': 'AAPL',
            'side': 'SELL',
            'positionEffect': 'CLOSE',
            'quantity': 10,
            'status': 'ACCEPTED',
            'externalOrderId': 'external-close-order-1',
            'message': 'accepted',
          },
        ],
      },
      _ => {'accepted': true},
    };
    return ResponseBody.fromString(
      jsonEncode(response),
      200,
      headers: {
        Headers.contentTypeHeader: [Headers.jsonContentType],
      },
    );
  }

  @override
  void close({bool force = false}) {}
}
