import 'dart:async';
import 'dart:convert';

import 'package:data_table_2/data_table_2.dart';
import 'package:dio/dio.dart';
import 'package:flash_trade_app/core/constants/app_colors.dart';
import 'package:flash_trade_app/core/constants/api_constants.dart';
import 'package:flash_trade_app/core/network/read_retry.dart';
import 'package:flash_trade_app/core/theme/app_button_styles.dart';
import 'package:flash_trade_app/features/orders/data/orders_repository.dart';
import 'package:flash_trade_app/features/orders/domain/models.dart';
import 'package:flash_trade_app/features/orders/providers/orders_provider.dart';
import 'package:flash_trade_app/features/portfolio/data/portfolio_repository.dart';
import 'package:flash_trade_app/features/portfolio/domain/models.dart';
import 'package:flash_trade_app/features/portfolio/providers/portfolio_provider.dart';
import 'package:flash_trade_app/features/portfolio/providers/live_portfolio_provider.dart';
import 'package:flash_trade_app/features/stock/domain/stock_suggestion.dart';
import 'package:flash_trade_app/features/stock/providers/stock_provider.dart';
import 'package:flash_trade_app/features/trade/data/trade_repository.dart';
import 'package:flash_trade_app/features/trade/presentation/quick_trade_workspace_screen.dart';
import 'package:flash_trade_app/features/trade/providers/trade_provider.dart';
import 'package:flash_trade_app/features/watchlist/domain/market_quote.dart';
import 'package:flash_trade_app/features/watchlist/domain/watchlist_item.dart';
import 'package:flash_trade_app/features/watchlist/data/watchlist_repository.dart';
import 'package:flash_trade_app/l10n/app_localizations.dart';
import 'package:flash_trade_app/features/watchlist/providers/watchlist_provider.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

Future<void> _doubleTap(WidgetTester tester, Finder finder) async {
  await tester.ensureVisible(finder);
  final position = tester.getCenter(finder);
  await tester.tapAt(position);
  await tester.pump(const Duration(milliseconds: 100));
  await tester.tapAt(position);
  await tester.pumpAndSettle();
}

void main() {
  test('account data providers skip their endpoints when unbound', () async {
    final adapter = _TradingAdapter()..currentAccountBound = false;
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;
    final container = ProviderContainer(
      overrides: [
        tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
        ordersRepositoryProvider.overrideWithValue(OrdersRepository(dio)),
        portfolioRepositoryProvider.overrideWithValue(PortfolioRepository(dio)),
      ],
    );
    addTearDown(container.dispose);

    await Future.wait([
      container.read(ordersProvider.future),
      container.read(positionsProvider.future),
      container.read(assetViewProvider.future),
    ]);
    await expectLater(
      container.read(portfolioSyncStatusProvider.future),
      throwsA(isA<CurrentAccountNotBoundException>()),
    );

    expect(adapter.requests.map((request) => request.path).toSet(), {
      ApiConstants.currentAccount,
    });
  });

  testWidgets('filters to only orders whose result needs checking', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        orders: [
          _order(symbol: 'IBM', externalOrderId: 'pending-order'),
          _unknownOrder(symbol: 'WIMI', externalOrderId: 'unknown-order'),
          _rejectedOrder(),
          _filledOrder(),
        ],
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('order-filter-dropdown')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('order-filter-option-UNKNOWN')));
    await tester.pumpAndSettle();

    final ordersTable = find.byKey(const ValueKey('orders-table'));
    expect(
      find.descendant(of: ordersTable, matching: find.text('WIMI')),
      findsOneWidget,
    );
    for (final symbol in const ['IBM', 'NVDA', 'GOOG']) {
      expect(
        find.descendant(of: ordersTable, matching: find.text(symbol)),
        findsNothing,
      );
    }
    final pendingVerificationStatus = find.descendant(
      of: ordersTable,
      matching: find.text('结果待确认'),
    );
    expect(pendingVerificationStatus, findsOneWidget);
    final statusLabel = tester.widget<Text>(pendingVerificationStatus);
    expect(statusLabel.maxLines, 1);
    expect(statusLabel.softWrap, isFalse);
  });

  test('keeps previous orders while a refresh is loading', () async {
    final initialOrders = Completer<List<OrderResponse>>();
    final refreshedOrders = Completer<List<OrderResponse>>();
    var loadCount = 0;
    final container = ProviderContainer(
      overrides: [
        ordersProvider.overrideWith((ref) {
          loadCount++;
          return loadCount == 1 ? initialOrders.future : refreshedOrders.future;
        }),
      ],
    );
    addTearDown(container.dispose);
    final subscription = container.listen(ordersProvider, (_, _) {});
    addTearDown(subscription.close);

    initialOrders.complete([_order()]);
    await container.read(ordersProvider.future);
    expect(container.read(ordersProvider).valueOrNull?.single.symbol, 'AAPL');

    container.invalidate(ordersProvider);
    await Future<void>.delayed(Duration.zero);
    final refreshing = container.read(ordersProvider);
    expect(refreshing.isLoading, isTrue);
    expect(refreshing.valueOrNull?.single.symbol, 'AAPL');

    refreshedOrders.complete([_order(symbol: 'MSFT')]);
    await container.read(ordersProvider.future);
    await Future<void>.delayed(Duration.zero);
    expect(container.read(ordersProvider).valueOrNull?.single.symbol, 'MSFT');
  });

  test('keeps the previous positions while a refresh is loading', () async {
    final initialPositions = Completer<List<PositionResponse>>();
    final refreshedPositions = Completer<List<PositionResponse>>();
    var loadCount = 0;
    final container = ProviderContainer(
      overrides: [
        currentBrokerAccountIdProvider.overrideWith((ref) async => 42),
        realtimePortfolioSnapshotProvider.overrideWith(
          (ref) => const RealtimePortfolioSnapshot(brokerAccountId: 42),
        ),
        positionsProvider.overrideWith((ref) {
          loadCount++;
          return loadCount == 1
              ? initialPositions.future
              : refreshedPositions.future;
        }),
      ],
    );
    addTearDown(container.dispose);
    final subscription = container.listen(livePositionsProvider, (_, _) {});
    addTearDown(subscription.close);

    await container.read(currentBrokerAccountIdProvider.future);
    expect(container.read(livePositionsProvider).isLoading, isTrue);
    initialPositions.complete([_position()]);
    await container.read(positionsProvider.future);
    await Future<void>.delayed(Duration.zero);
    expect(
      container.read(livePositionsProvider).valueOrNull?.single.symbol,
      'AAPL',
    );

    container.invalidate(positionsProvider);
    await Future<void>.delayed(Duration.zero);
    final refreshing = container.read(livePositionsProvider);
    expect(refreshing.isLoading, isTrue);
    expect(refreshing.valueOrNull?.single.symbol, 'AAPL');

    refreshedPositions.complete([_position(), _secondPosition()]);
    await container.read(positionsProvider.future);
    await Future<void>.delayed(Duration.zero);
    expect(container.read(livePositionsProvider).valueOrNull, hasLength(2));
  });

  testWidgets('shows clear interaction states for the order filter menu', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    final filter = find.byKey(const ValueKey('order-filter-dropdown'));
    final filterButton = tester.widget<TextButton>(filter);
    expect(filterButton.onPressed, isNotNull);
    expect(
      filterButton.style?.backgroundColor?.resolve({}),
      Colors.transparent,
    );
    final overlayColor = filterButton.style!.overlayColor!;
    expect(
      overlayColor.resolve({WidgetState.hovered}),
      AppColors.accent.withValues(alpha: 0.16),
    );
    expect(
      overlayColor.resolve({WidgetState.pressed}),
      Colors.white.withValues(alpha: 0.2),
    );
    expect(
      overlayColor.resolve({WidgetState.focused}),
      AppColors.accent.withValues(alpha: 0.24),
    );
    expect(
      overlayColor.resolve({WidgetState.hovered}),
      isNot(overlayColor.resolve({WidgetState.pressed})),
    );
    expect(
      appButtonInteractionOverlay.resolve({WidgetState.focused}),
      overlayColor.resolve({WidgetState.focused}),
    );

    await tester.tap(filter);
    await tester.pumpAndSettle();
    expect(
      find.byKey(const ValueKey('order-filter-option-FILLED')),
      findsOneWidget,
    );
    expect(
      tester
          .widget<MenuItemButton>(
            find.byKey(const ValueKey('order-filter-option-ALL')),
          )
          .style
          ?.minimumSize
          ?.resolve({}),
      const Size(148, 48),
    );
    expect(
      tester.widget<TextButton>(filter).style?.backgroundColor?.resolve({}),
      AppColors.accent.withValues(alpha: 0.12),
    );

    await tester.tap(find.byKey(const ValueKey('order-filter-option-FILLED')));
    await tester.pumpAndSettle();
    expect(
      find.descendant(of: filter, matching: find.text('已成交')),
      findsOneWidget,
    );
    expect(
      tester.widget<TextButton>(filter).style?.backgroundColor?.resolve({}),
      Colors.transparent,
    );
    final cancelAllButton = tester.widget<FilledButton>(
      find.byKey(const ValueKey('cancel-all-orders-button')),
    );
    expect(cancelAllButton.onPressed, isNotNull);
    expect(cancelAllButton.style?.backgroundColor?.resolve({}), AppColors.loss);
    expect(
      cancelAllButton.style?.minimumSize?.resolve({}),
      const Size(112, 34),
    );
  });

  testWidgets('narrows the watchlist and preserves trade-panel proportions', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    Rect panelRect(String title) =>
        tester.getRect(find.byKey(ValueKey('trade-panel-$title')));

    final watchlist = panelRect('自选股');
    final orders = panelRect('订单一览');
    final orderEntry = panelRect('快速下单');
    final modifyOrder = panelRect('更改订单');
    final positions = panelRect('在仓一览');
    final searchField = tester.getRect(
      find.byKey(const ValueKey('watchlist-search-input')),
    );

    expect(searchField.width, greaterThan(120));
    expect(searchField.width, lessThan(150));
    expect(searchField.right, closeTo(watchlist.right - 6, 0.1));
    expect(
      watchlist.width / (watchlist.width + orders.width + orderEntry.width),
      closeTo(0.16, 0.01),
    );
    expect(orders.left - watchlist.right, closeTo(2, 0.1));
    expect(orderEntry.left - orders.right, closeTo(2, 0.1));
    expect(
      orderEntry.width / (orders.width + orderEntry.width),
      closeTo(0.32, 0.01),
    );
    expect(modifyOrder.top - orderEntry.bottom, closeTo(2, 0.1));
    expect(positions.top - orders.bottom, closeTo(2, 0.1));
  });

  testWidgets('distinguishes editable fields from read-only fields', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    InputDecoration decorationFor(Finder descendant, String label) {
      final decorators = tester.widgetList<InputDecorator>(
        find.ancestor(of: descendant, matching: find.byType(InputDecorator)),
      );
      return decorators
          .map((decorator) => decorator.decoration)
          .firstWhere((decoration) => decoration.labelText == label);
    }

    final editableDecoration = decorationFor(
      find.byKey(const ValueKey('trade-quantity-input')),
      '数量',
    );
    final readOnlyDecoration = decorationFor(
      find.byKey(const ValueKey('modify-order-price-input')),
      '金额',
    );

    expect(editableDecoration.fillColor, AppColors.inputBackground);
    expect(readOnlyDecoration.fillColor, AppColors.disabledInputBackground);
    expect(
      (editableDecoration.enabledBorder! as OutlineInputBorder)
          .borderSide
          .color,
      AppColors.inputBorder,
    );
    expect(
      (editableDecoration.focusedBorder! as OutlineInputBorder)
          .borderSide
          .color,
      AppColors.accent,
    );
    expect(
      (readOnlyDecoration.enabledBorder! as OutlineInputBorder)
          .borderSide
          .color,
      AppColors.disabledInputBorder,
    );
  });

  testWidgets('keeps the normal input appearance when the account is offline', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    InputDecoration symbolDecoration() => tester
        .widgetList<InputDecorator>(
          find.ancestor(
            of: find.byKey(const ValueKey('trade-symbol-input')),
            matching: find.byType(InputDecorator),
          ),
        )
        .map((decorator) => decorator.decoration)
        .firstWhere((decoration) => decoration.labelText == '代码');

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();
    final onlineDecoration = symbolDecoration();

    await tester.pumpWidget(
      KeyedSubtree(
        key: UniqueKey(),
        child: _workspace(_TradingAdapter(), accountBound: false),
      ),
    );
    await tester.pumpAndSettle();

    final offlineField = tester.widget<TextField>(
      find.byKey(const ValueKey('trade-symbol-input')),
    );
    final offlineDecoration = symbolDecoration();
    expect(offlineField.enabled, isFalse);
    expect(offlineField.decoration?.disabledBorder, InputBorder.none);
    expect(offlineDecoration.enabled, isTrue);
    expect(offlineDecoration.fillColor, onlineDecoration.fillColor);
    expect(
      (offlineDecoration.enabledBorder! as OutlineInputBorder).borderSide.color,
      (onlineDecoration.enabledBorder! as OutlineInputBorder).borderSide.color,
    );
  });

  testWidgets('renders account data without prototype or simulation notices', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(
        adapter,
        orders: [_order(filledQuantity: 3, status: 'PARTIALLY_FILLED')],
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('AAPL'), findsWidgets);
    expect(find.text('苹果公司'), findsOneWidget);
    expect(find.text('98.00'), findsOneWidget);
    expect(find.text('3'), findsOneWidget);
    expect(find.text('+50.00'), findsWidgets);
    expect(find.text('已实现盈亏'), findsNWidgets(2));
    expect(find.textContaining('模拟'), findsNothing);
    expect(find.textContaining('不连接后台'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('keeps the existing order table when refresh fails silently', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final pendingRefresh = Completer<List<OrderResponse>>();
    var orderLoadCount = 0;

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        ordersLoader: (loadCount) {
          orderLoadCount = loadCount;
          return loadCount == 1
              ? Future.value([_order(symbol: 'ZXQ')])
              : pendingRefresh.future;
        },
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('ZXQ'), findsOneWidget);

    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
    );
    container.invalidate(ordersProvider);
    unawaited(container.read(ordersProvider.future));
    await tester.pump();

    expect(orderLoadCount, 2);
    expect(find.byKey(const ValueKey('orders-table')), findsOneWidget);
    expect(find.text('ZXQ'), findsOneWidget);

    pendingRefresh.completeError(StateError('refresh failed'));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('orders-table')), findsOneWidget);
    expect(find.text('ZXQ'), findsOneWidget);
    expect(find.text('订单更新失败，当前显示上次数据'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('keeps summary values while account snapshots refresh', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final pendingOrders = Completer<List<OrderResponse>>();
    final pendingPositions = Completer<List<PositionResponse>>();
    final pendingAssetViews = Completer<List<AssetViewResponse>>();

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        orders: [
          _order(id: 'pending'),
          _order(id: 'filled', status: 'FILLED'),
          _order(id: 'cancelled', status: 'CANCELLED'),
        ],
        ordersLoader: (loadCount) => loadCount == 1
            ? Future.value([
                _order(id: 'pending'),
                _order(id: 'filled', status: 'FILLED'),
                _order(id: 'cancelled', status: 'CANCELLED'),
              ])
            : pendingOrders.future,
        positionsLoader: (loadCount) => loadCount == 1
            ? Future.value([_position()])
            : pendingPositions.future,
        assetViewsLoader: (loadCount) => loadCount == 1
            ? Future.value([
                const AssetViewResponse(
                  symbol: 'AAPL',
                  marketValue: 1000,
                  unrealizedPnl: 50,
                  currentPrice: 100,
                  quantity: 10,
                  costValue: 950,
                  averageCost: 95,
                  realizedPnl: 5,
                  totalPnl: 55,
                  totalQuantity: 12,
                ),
              ])
            : pendingAssetViews.future,
      ),
    );
    await tester.pumpAndSettle();

    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
    );
    final orderCount = find.byKey(const ValueKey('order-count-value'));
    final cancelledCount = find.byKey(
      const ValueKey('cancelled-order-count-value'),
    );
    final positionsSummary = find.byKey(const ValueKey('positions-summary'));
    expect(tester.widget<Text>(orderCount).data, '3');
    expect(tester.widget<Text>(cancelledCount).data, '1');
    expect(
      find.descendant(of: positionsSummary, matching: find.text('+50.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsSummary, matching: find.text('+5.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsSummary, matching: find.text('+55.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsSummary, matching: find.text('12')),
      findsOneWidget,
    );

    container
      ..invalidate(ordersProvider)
      ..invalidate(positionsProvider)
      ..invalidate(assetViewProvider);
    unawaited(container.read(ordersProvider.future));
    unawaited(container.read(positionsProvider.future));
    unawaited(container.read(assetViewProvider.future));
    await tester.pump();

    expect(tester.widget<Text>(orderCount).data, '3');
    expect(tester.widget<Text>(cancelledCount).data, '1');
    expect(
      find.descendant(of: positionsSummary, matching: find.text('+50.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsSummary, matching: find.text('+5.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsSummary, matching: find.text('+55.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsSummary, matching: find.text('12')),
      findsOneWidget,
    );

    pendingOrders.complete([_order(symbol: 'MSFT')]);
    pendingPositions.complete([_secondPosition()]);
    pendingAssetViews.complete(const []);
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'keeps order and position column headings fixed while scrolling',
    (tester) async {
      void expectNoHorizontalOverflow(Finder table) {
        final horizontalScrollables = find
            .descendant(of: table, matching: find.byType(Scrollable))
            .evaluate()
            .where((element) {
              final widget = element.widget;
              return widget is Scrollable &&
                  (widget.axisDirection == AxisDirection.left ||
                      widget.axisDirection == AxisDirection.right);
            });
        expect(horizontalScrollables, isNotEmpty);
        for (final element in horizontalScrollables) {
          final position = tester
              .state<ScrollableState>(find.byWidget(element.widget))
              .position;
          expect(position.maxScrollExtent, closeTo(0, 0.01));
        }
      }

      await tester.binding.setSurfaceSize(const Size(1280, 900));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final orders = List.generate(
        24,
        (index) => _order(id: 'row-$index', symbol: 'SYM$index'),
      );

      await tester.pumpWidget(
        _workspace(
          _TradingAdapter(),
          orders: orders,
          positions: List.generate(
            24,
            (index) => PositionResponse(
              symbol: 'POS$index',
              quantity: 10,
              averageCost: 95,
              currentPrice: 100,
              marketValue: 1000,
              unrealizedPnl: 50,
              brokerName: 'TASTYTRADE',
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      final ordersTable = find.byKey(const ValueKey('orders-table'));
      final orderTableWidget = tester.widget<DataTable2>(ordersTable);
      expect(
        [0, 1, 2, 3, 4, 5, 6, 7].every(
          (index) => orderTableWidget.columns[index].label is Center,
        ),
        isTrue,
      );
      final firstOrderCells = orderTableWidget.rows.first.cells;
      for (final index in [0, 1, 2, 3, 4, 5, 6, 7]) {
        expect(
          (firstOrderCells[index].child as Align).alignment,
          Alignment.center,
        );
      }
      expect(
        (firstOrderCells[8].child as Align).alignment,
        Alignment.centerLeft,
      );
      expect(orderTableWidget.headingRowHeight, 32);
      expect(orderTableWidget.dataRowHeight, 34);
      expect(orderTableWidget.border?.horizontalInside.color, AppColors.border);
      expect(orderTableWidget.border?.verticalInside, BorderSide.none);
      expect(
        orderTableWidget.dataTextStyle?.fontFeatures,
        contains(const FontFeature.tabularFigures()),
      );
      expect(
        orderTableWidget.columns
            .map((column) => (column as DataColumn2).fixedWidth)
            .toList(),
        [64, 42, 90, 68, 68, 32, 32, 64, null],
      );
      expect(orderTableWidget.columnSpacing, 0);
      expect(orderTableWidget.smRatio, 0.5);
      expect(orderTableWidget.lmRatio, 2.0);
      expect((orderTableWidget.columns.last as DataColumn2).size, ColumnSize.L);
      expect(
        orderTableWidget.rows[0].color?.resolve(const {}),
        const Color(0xFF1D1E20),
      );
      expect(orderTableWidget.rows[1].color?.resolve(const {}), isNull);
      final orderHeading = find.descendant(
        of: ordersTable,
        matching: find.text('代码'),
      );
      final orderHeadingTop = tester.getTopLeft(orderHeading).dy;
      final firstOrderRow = find.descendant(
        of: ordersTable,
        matching: find.text('SYM0'),
      );
      final secondOrderRow = find.descendant(
        of: ordersTable,
        matching: find.text('SYM1'),
      );
      expect(
        tester.getCenter(secondOrderRow).dy -
            tester.getCenter(firstOrderRow).dy,
        closeTo(34, 0.1),
      );
      final firstOrderRowTop = tester.getTopLeft(firstOrderRow).dy;
      await tester.drag(ordersTable, const Offset(0, -300));
      await tester.pumpAndSettle();
      expect(tester.getTopLeft(orderHeading).dy, orderHeadingTop);
      expect(tester.getTopLeft(firstOrderRow).dy, lessThan(firstOrderRowTop));
      expectNoHorizontalOverflow(ordersTable);

      final positionsTable = find.byKey(const ValueKey('positions-table'));
      final positionTableWidget = tester.widget<DataTable2>(positionsTable);
      expect(positionTableWidget.headingRowHeight, 32);
      expect(positionTableWidget.dataRowHeight, 34);
      expect(
        positionTableWidget.border?.horizontalInside.color,
        AppColors.border,
      );
      expect(positionTableWidget.border?.verticalInside, BorderSide.none);
      expect(
        positionTableWidget.dataTextStyle?.fontFeatures,
        contains(const FontFeature.tabularFigures()),
      );
      expect(
        positionTableWidget.columns
            .map((column) => (column as DataColumn2).fixedWidth)
            .toList(),
        [60, 32, 72, 88, 88, 138, null, null, null, null],
      );
      expect(positionTableWidget.columnSpacing, 2);
      expect(
        positionTableWidget.rows[0].color?.resolve(const {}),
        const Color(0xFF1D1E20),
      );
      expect(positionTableWidget.rows[1].color?.resolve(const {}), isNull);
      final sharesHeading = find.descendant(
        of: positionsTable,
        matching: find.text('持仓股数'),
      );
      final sharesHeadingStyle = DefaultTextStyle.of(
        tester.element(sharesHeading),
      ).style;
      final sharesHeadingPainter = TextPainter(
        text: TextSpan(text: '持仓股数', style: sharesHeadingStyle),
        textDirection: TextDirection.ltr,
      )..layout();
      expect(
        tester.getSize(sharesHeading).width,
        greaterThanOrEqualTo(sharesHeadingPainter.width),
      );
      final positionHeading = find.descendant(
        of: positionsTable,
        matching: find.text('股票代码'),
      );
      final positionHeadingTop = tester.getTopLeft(positionHeading).dy;
      final firstPositionRow = find.descendant(
        of: positionsTable,
        matching: find.text('POS0'),
      );
      final secondPositionRow = find.descendant(
        of: positionsTable,
        matching: find.text('POS1'),
      );
      expect(
        tester.getCenter(secondPositionRow).dy -
            tester.getCenter(firstPositionRow).dy,
        closeTo(34, 0.1),
      );
      final firstPositionRowTop = tester.getTopLeft(firstPositionRow).dy;
      await tester.drag(positionsTable, const Offset(0, -300));
      await tester.pumpAndSettle();
      expect(tester.getTopLeft(positionHeading).dy, positionHeadingTop);
      expect(
        tester.getTopLeft(firstPositionRow).dy,
        lessThan(firstPositionRowTop),
      );
      expectNoHorizontalOverflow(positionsTable);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('blocks new orders and warns when no broker account is bound', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(
        adapter,
        accountBound: false,
        watchlistLoader: (_) async => [],
      ),
    );
    await tester.pumpAndSettle();

    expect(
      find.byKey(const ValueKey('trade-account-unavailable')),
      findsOneWidget,
    );
    expect(find.text('未绑定交易账户，交易不可用'), findsOneWidget);
    final marketBuy = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, '市价买'),
    );
    expect(marketBuy.onPressed, isNull);
    for (final inputKey in const [
      ValueKey('trade-symbol-input'),
      ValueKey('trade-quantity-input'),
      ValueKey('trade-buy-limit-input'),
      ValueKey('trade-sell-limit-input'),
    ]) {
      final input = tester.widget<TextField>(find.byKey(inputKey));
      expect(input.enabled, isFalse);
      expect(input.readOnly, isTrue);
    }

    final cancelAllButton = tester.widget<FilledButton>(
      find.byKey(const ValueKey('cancel-all-orders-button')),
    );
    expect(cancelAllButton.onPressed, isNull);
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('order-count-value'))).data,
      '0',
    );
    expect(
      tester
          .widget<Text>(
            find.byKey(const ValueKey('cancelled-order-count-value')),
          )
          .data,
      '0',
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-ASK'))).data,
      '',
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-BID'))).data,
      '',
    );
    expect(
      find.byKey(const ValueKey('close-all-positions-button')),
      findsOneWidget,
    );
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const ValueKey('close-all-positions-button')),
          )
          .onPressed,
      isNull,
    );
    expect(find.byTooltip('撤单'), findsNothing);

    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.sendKeyDownEvent(LogicalKeyboardKey.shiftLeft);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.shiftLeft);
    await tester.pumpAndSettle();
    expect(find.byType(AlertDialog), findsNothing);
    expect(adapter.requests, isEmpty);
    expect(tester.takeException(), isNull);
  });

  testWidgets('blocks new orders when account status cannot be confirmed', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        accountError: StateError('offline'),
        watchlistLoader: (_) async => [],
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('账户状态未确认 · 交易已禁用'), findsOneWidget);
    expect(find.text('账户状态未确认，订单暂不可用'), findsNothing);
    expect(find.text('账户状态未确认，持仓数据不可用'), findsNothing);
    final positionsSummary = find.byKey(const ValueKey('positions-summary'));
    expect(
      find.descendant(of: positionsSummary, matching: find.text('0.00')),
      findsNWidgets(3),
    );
    expect(
      find.descendant(of: positionsSummary, matching: find.text('0')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsSummary, matching: find.text('—')),
      findsNothing,
    );
    final cancelAllButton = tester.widget<FilledButton>(
      find.byKey(const ValueKey('cancel-all-orders-button')),
    );
    expect(cancelAllButton.onPressed, isNull);
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('order-count-value'))).data,
      '0',
    );
    expect(
      tester
          .widget<Text>(
            find.byKey(const ValueKey('cancelled-order-count-value')),
          )
          .data,
      '0',
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-ASK'))).data,
      '',
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-BID'))).data,
      '',
    );
    final marketBuy = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, '市价买'),
    );
    expect(marketBuy.onPressed, isNull);
    expect(tester.takeException(), isNull);
  });

  testWidgets('keeps ticket quotes blank when no live quote is available', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        watchlistLoader: (_) async => const [
          WatchlistItem(
            symbol: 'AAPL',
            companyName: '苹果公司',
            exchange: 'NASDAQ',
            active: true,
          ),
        ],
        marketQuotes: const {},
      ),
    );
    await tester.pumpAndSettle();

    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-ASK'))).data,
      '',
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-BID'))).data,
      '',
    );
    expect(
      tester
          .widget<Text>(find.byKey(const ValueKey('watchlist-last-price-AAPL')))
          .data,
      '—',
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('updates ticket quotes for a newly entered symbol', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-ASK'))).data,
      '100.10',
    );
    await tester.enterText(
      find.byKey(const ValueKey('trade-symbol-input')),
      'MSFT',
    );
    await tester.pumpAndSettle();

    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-ASK'))).data,
      '',
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-BID'))).data,
      '',
    );
    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
    );
    expect(container.read(selectedSymbolProvider), 'MSFT');
    final quotes =
        container.read(marketQuotesProvider.notifier)
            as _TestMarketQuotesNotifier;
    quotes.updateQuote(
      const MarketQuote(symbol: 'MSFT', bidPrice: 199.9, askPrice: 200.1),
    );
    await tester.pumpAndSettle();

    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-ASK'))).data,
      '200.10',
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('quote-value-BID'))).data,
      '199.90',
    );
  });

  testWidgets('hides realtime positions after the current account changes', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final brokerAccountId = StateProvider<int?>((ref) => 1);

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        brokerAccountIdState: brokerAccountId,
        positions: const [
          PositionResponse(
            symbol: 'AAPL',
            quantity: 1,
            averageCost: 100,
            currentPrice: 100,
            marketValue: 100,
            unrealizedPnl: 0,
            brokerName: 'TASTYTRADE',
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();

    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
    );
    container
        .read(realtimePortfolioSnapshotProvider.notifier)
        .state = RealtimePortfolioSnapshot(
      brokerAccountId: 1,
      positions: const [
        PositionResponse(
          symbol: 'WIMI',
          quantity: 1,
          averageCost: 2.49,
          currentPrice: 2.17,
          marketValue: 2.17,
          unrealizedPnl: -0.32,
          brokerName: 'TASTYTRADE',
        ),
      ],
    );
    await tester.pumpAndSettle();
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('positions-table')),
        matching: find.text('WIMI'),
      ),
      findsOneWidget,
    );

    container.read(brokerAccountId.notifier).state = 2;
    await tester.pumpAndSettle();

    final positionsTable = find.byKey(const ValueKey('positions-table'));
    expect(
      find.descendant(of: positionsTable, matching: find.text('WIMI')),
      findsNothing,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('AAPL')),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('hides account warning while connection notice is displayed', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        accountError: StateError('offline'),
        connectionNotice: ConnectionNotice.networkUnavailable,
      ),
    );
    await tester.pumpAndSettle();

    expect(
      find.byKey(const ValueKey('trade-account-unavailable')),
      findsNothing,
    );
    final marketBuy = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, '市价买'),
    );
    expect(marketBuy.onPressed, isNull);
    expect(tester.takeException(), isNull);
  });

  testWidgets('does not poll while the account remains bound', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(adapter, checkAccountBindingViaApi: true),
    );
    await tester.pumpAndSettle();

    expect(adapter.accountStatusReads, 1);
    expect(
      find.byKey(const ValueKey('trade-account-unavailable')),
      findsNothing,
    );

    await tester.pump(const Duration(seconds: 90));
    await tester.pumpAndSettle();

    expect(adapter.accountStatusReads, 1);
    expect(tester.takeException(), isNull);
  });

  testWidgets('does not load account data while unbound', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    var orderLoads = 0;
    var positionLoads = 0;
    var syncStatusLoads = 0;

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        accountBound: false,
        onOrdersLoaded: () => orderLoads++,
        onPositionsLoaded: () => positionLoads++,
        onSyncStatusLoaded: () => syncStatusLoads++,
      ),
    );
    await tester.pumpAndSettle();

    expect(orderLoads, 0);
    expect(positionLoads, 0);
    expect(syncStatusLoads, 0);
    expect(find.text('未绑定交易账户，交易不可用'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'polls after an order reports an unbound account and stops when rebound',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 900));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final adapter = _TradingAdapter()..unbindOnNextOrder = true;
      var orderLoads = 0;

      await tester.pumpWidget(
        _workspace(
          adapter,
          checkAccountBindingViaApi: true,
          orders: const [],
          onOrdersLoaded: () => orderLoads++,
        ),
      );
      await tester.pumpAndSettle();

      expect(adapter.accountStatusReads, 1);
      expect(orderLoads, 1);
      expect(
        find.byKey(const ValueKey('trade-account-unavailable')),
        findsNothing,
      );

      await tester.ensureVisible(find.text('更改订单').first);
      await tester.enterText(
        find.byKey(const ValueKey('trade-quantity-input')),
        '2',
      );
      await tester.tap(find.text('市价买'));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const ValueKey('confirm-order-submit')));
      await tester.pumpAndSettle();

      expect(adapter.accountStatusReads, 2);
      expect(orderLoads, 1);
      expect(find.text('未绑定交易账户，交易不可用'), findsOneWidget);

      adapter.currentAccountBound = true;
      await tester.pump(const Duration(seconds: 30));
      await tester.pumpAndSettle();

      expect(adapter.accountStatusReads, 3);
      expect(orderLoads, greaterThan(1));
      expect(
        find.byKey(const ValueKey('trade-account-unavailable')),
        findsNothing,
      );
      expect(
        tester
            .widget<TextField>(
              find.byKey(const ValueKey('trade-quantity-input')),
            )
            .enabled,
        isTrue,
      );
      await tester.pump(const Duration(seconds: 60));
      await tester.pumpAndSettle();
      expect(adapter.accountStatusReads, 3);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('keeps watchlist and order headers visible when empty', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        orders: const [],
        positions: const [],
        watchlistLoader: (_) async => const [],
        syncStatus: const PortfolioSyncStatusResponse(
          brokerName: 'TASTYTRADE',
          orders: PortfolioSyncState(status: 'SUCCESS'),
          positions: PortfolioSyncState(status: 'SUCCESS'),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final watchlistPanel = find.byKey(const ValueKey('trade-panel-自选股'));
    expect(find.text('自选股'), findsOneWidget);
    expect(
      find.descendant(
        of: watchlistPanel,
        matching: find.byKey(const ValueKey('watchlist-list-header')),
      ),
      findsOneWidget,
    );
    final watchlistHeader = find.byKey(const ValueKey('watchlist-list-header'));
    expect(
      find.descendant(of: watchlistHeader, matching: find.text('股票代码')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: watchlistHeader, matching: find.text('最新价')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: watchlistHeader, matching: find.text('涨跌幅')),
      findsOneWidget,
    );
    expect(
      find.descendant(
        of: watchlistPanel,
        matching: find.text('暂无自选股，可搜索股票代码或名称添加'),
      ),
      findsNothing,
    );
    expect(
      find.descendant(
        of: watchlistPanel,
        matching: find.byType(CircularProgressIndicator),
      ),
      findsNothing,
    );
    final ordersPanel = find.byKey(const ValueKey('trade-panel-订单一览'));
    expect(find.text('订单一览'), findsOneWidget);
    expect(
      find.descendant(
        of: ordersPanel,
        matching: find.byKey(const ValueKey('orders-table')),
      ),
      findsOneWidget,
    );
    expect(
      find.descendant(of: ordersPanel, matching: find.text('代码')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: ordersPanel, matching: find.text('操作')),
      findsOneWidget,
    );
    expect(
      find.byKey(const ValueKey('cancel-all-orders-button')),
      findsOneWidget,
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('order-count-value'))).data,
      '0',
    );
    expect(
      tester
          .widget<Text>(
            find.byKey(const ValueKey('cancelled-order-count-value')),
          )
          .data,
      '0',
    );
    expect(
      find.descendant(of: ordersPanel, matching: find.text('暂无订单')),
      findsNothing,
    );
    expect(
      find.descendant(
        of: ordersPanel,
        matching: find.byType(CircularProgressIndicator),
      ),
      findsNothing,
    );
    final positionsPanel = find.byKey(const ValueKey('trade-panel-在仓一览'));
    expect(find.text('在仓一览'), findsOneWidget);
    expect(
      find.descendant(
        of: positionsPanel,
        matching: find.byKey(const ValueKey('positions-table')),
      ),
      findsOneWidget,
    );
    expect(find.text('暂无持仓'), findsOneWidget);
    expect(
      find.descendant(
        of: positionsPanel,
        matching: find.byType(CircularProgressIndicator),
      ),
      findsNothing,
    );
    expect(
      find.byKey(const ValueKey('close-all-positions-button')),
      findsOneWidget,
    );
    final closeAllButton = tester.widget<FilledButton>(
      find.byKey(const ValueKey('close-all-positions-button')),
    );
    expect(
      closeAllButton.style?.backgroundColor?.resolve({}),
      const Color(0xFF8C4E08),
    );
    expect(
      closeAllButton.style?.foregroundColor?.resolve({}),
      AppColors.warning,
    );
    expect(
      closeAllButton.style?.side?.resolve({})?.color,
      AppColors.warning.withValues(alpha: 0.65),
    );
    for (final label in ['市价卖', '限价卖']) {
      final sellButton = tester.widget<FilledButton>(
        find.widgetWithText(FilledButton, label),
      );
      expect(sellButton.style?.backgroundColor?.resolve({}), AppColors.gain);
    }
    for (final label in ['市价买', '限价买']) {
      final buyButton = tester.widget<FilledButton>(
        find.widgetWithText(FilledButton, label),
      );
      expect(buyButton.style?.backgroundColor?.resolve({}), AppColors.loss);
    }
    expect(find.text('已实现盈亏'), findsNWidgets(2));
    expect(find.text('总净利'), findsNWidgets(2));
    expect(find.text('今日成交股数'), findsNWidgets(2));
    expect(find.text('持仓市值'), findsNothing);
    expect(find.text('持仓盈亏'), findsNWidgets(2));
    final positionsTable = find.byKey(const ValueKey('positions-table'));
    expect(
      find.descendant(of: positionsTable, matching: find.text('已实现盈亏')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('总净利')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('今日成交股数')),
      findsOneWidget,
    );
    final summary = find.byKey(const ValueKey('positions-summary'));
    expect(
      find.descendant(of: summary, matching: find.text('+0.00')),
      findsNWidgets(3),
    );
    expect(
      find.descendant(of: summary, matching: find.text('0')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('—')),
      findsNothing,
    );
    expect(
      find.descendant(
        of: positionsPanel,
        matching: find.byType(CircularProgressIndicator),
      ),
      findsNothing,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('recalculates watchlist change from live prices', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1192, 768));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        watchlistLoader: (_) async => const [
          WatchlistItem(
            symbol: 'AAPL',
            companyName: '苹果公司',
            exchange: 'NASDAQ',
            active: true,
            lastPrice: 100,
          ),
        ],
        marketQuotes: const {
          'AAPL': MarketQuote(
            symbol: 'AAPL',
            lastPrice: 102,
            previousClose: 100,
          ),
        },
      ),
    );
    await tester.pumpAndSettle();

    final changeBadge = find.byKey(const ValueKey('watchlist-change-AAPL'));
    expect(
      find.descendant(of: changeBadge, matching: find.text('+2.00%')),
      findsOneWidget,
    );

    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
    );
    final quotes =
        container.read(marketQuotesProvider.notifier)
            as _TestMarketQuotesNotifier;
    quotes.updateQuote(
      const MarketQuote(symbol: 'AAPL', lastPrice: 100, previousClose: 100),
    );
    await tester.pump();

    expect(
      find.descendant(of: changeBadge, matching: find.text('0.00%')),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('shows compact watchlist rows without bid and ask prices', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1192, 768));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        watchlistLoader: (_) async => const [
          WatchlistItem(
            symbol: 'AAPL',
            companyName: '苹果公司',
            exchange: 'NASDAQ',
            active: true,
            lastPrice: 100,
            bidPrice: 99.9,
            askPrice: 100.1,
            changePercent: 0.97,
          ),
          WatchlistItem(
            symbol: 'MSFT',
            companyName: '微软',
            exchange: 'NASDAQ',
            active: true,
            lastPrice: 400,
            changePercent: -3.2,
          ),
          WatchlistItem(
            symbol: 'JTAI',
            companyName: 'JTAI',
            exchange: 'NASDAQ',
            active: true,
            lastPrice: 0.27,
            changePercent: 0,
          ),
          WatchlistItem(
            symbol: 'TSLA',
            companyName: 'Tesla',
            exchange: 'NASDAQ',
            active: true,
            lastPrice: 300,
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();

    final watchlistPanel = find.byKey(const ValueKey('trade-panel-自选股'));
    expect(
      find.descendant(of: watchlistPanel, matching: find.text('苹果公司')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: watchlistPanel, matching: find.text('AAPL')),
      findsOneWidget,
    );
    expect(
      tester
          .getTopLeft(
            find.descendant(of: watchlistPanel, matching: find.text('AAPL')),
          )
          .dy,
      lessThan(
        tester
            .getTopLeft(
              find.descendant(of: watchlistPanel, matching: find.text('苹果公司')),
            )
            .dy,
      ),
    );
    expect(
      find.descendant(of: watchlistPanel, matching: find.text('NASDAQ')),
      findsNothing,
    );
    final watchlistHeader = find.byKey(const ValueKey('watchlist-list-header'));
    for (final label in ['股票代码', '最新价', '涨跌幅']) {
      final heading = tester.widget<Text>(
        find.descendant(of: watchlistHeader, matching: find.text(label)),
      );
      expect(heading.maxLines, 1);
      expect(heading.softWrap, isFalse);
    }
    final gainPrice = tester.widget<Text>(
      find.descendant(of: watchlistPanel, matching: find.text('100.00')),
    );
    expect(gainPrice.style?.color, AppColors.loss);
    final gainText = tester.widget<Text>(
      find.descendant(of: watchlistPanel, matching: find.text('+0.97%')),
    );
    expect(gainText.style?.color, AppColors.loss);
    expect(
      tester
          .widget<Container>(
            find.byKey(const ValueKey('watchlist-change-AAPL')),
          )
          .decoration,
      isA<BoxDecoration>().having(
        (decoration) => decoration.color,
        'background color',
        AppColors.loss.withValues(alpha: 0.16),
      ),
    );
    final lossPrice = tester.widget<Text>(
      find.descendant(of: watchlistPanel, matching: find.text('400.00')),
    );
    expect(lossPrice.style?.color, AppColors.gain);
    final lossBadge = find.byKey(const ValueKey('watchlist-change-MSFT'));
    expect(
      tester.widget<Container>(lossBadge).decoration,
      isA<BoxDecoration>().having(
        (decoration) => decoration.color,
        'background color',
        AppColors.gain.withValues(alpha: 0.16),
      ),
    );
    expect(
      tester
          .widget<Text>(
            find.descendant(of: lossBadge, matching: find.text('-3.20%')),
          )
          .style
          ?.color,
      AppColors.gain,
    );
    final zeroBadge = find.byKey(const ValueKey('watchlist-change-JTAI'));
    expect(
      find.descendant(of: zeroBadge, matching: find.text('0.00%')),
      findsOneWidget,
    );
    expect(
      tester.widget<Container>(zeroBadge).decoration,
      isA<BoxDecoration>().having(
        (decoration) => decoration.color,
        'background color',
        AppColors.quoteMetricBackground,
      ),
    );
    expect(
      tester
          .widget<Text>(
            find.descendant(of: zeroBadge, matching: find.text('0.00%')),
          )
          .style
          ?.color,
      AppColors.textSecondary,
    );
    final missingChangeBadge = find.byKey(
      const ValueKey('watchlist-change-TSLA'),
    );
    expect(
      find.descendant(of: missingChangeBadge, matching: find.text('0.00%')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: missingChangeBadge, matching: find.text('—')),
      findsNothing,
    );
    expect(
      tester
          .widget<Text>(
            find.descendant(
              of: missingChangeBadge,
              matching: find.text('0.00%'),
            ),
          )
          .style
          ?.color,
      AppColors.textSecondary,
    );
    expect(
      find.descendant(
        of: watchlistPanel,
        matching: find.text('B 99.90 · A 100.10'),
      ),
      findsNothing,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('shows the empty positions table before the first sync', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        positions: const [],
        syncStatus: const PortfolioSyncStatusResponse(
          brokerName: 'TASTYTRADE',
          orders: PortfolioSyncState(status: 'NOT_SYNCED'),
          positions: PortfolioSyncState(status: 'NOT_SYNCED'),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('在仓一览'), findsOneWidget);
    expect(find.text('暂无持仓'), findsOneWidget);
    expect(find.text('正在等待账户首次同步'), findsNothing);
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('trade-panel-在仓一览')),
        matching: find.byType(CircularProgressIndicator),
      ),
      findsNothing,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('updates positions from realtime snapshots without polling', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    var positionReads = 0;

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        positionsLoader: (_) async {
          positionReads++;
          return const [];
        },
        syncStatus: const PortfolioSyncStatusResponse(
          brokerName: 'TASTYTRADE',
          orders: PortfolioSyncState(status: 'SUCCESS'),
          positions: PortfolioSyncState(
            status: 'SUCCESS',
            lastSuccessAt: '2026-12-14T20:00:00',
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
      listen: false,
    );
    container.read(realtimePortfolioSnapshotProvider.notifier).state =
        RealtimePortfolioSnapshot(brokerAccountId: 1, positions: [_position()]);
    await tester.pumpAndSettle();

    final positionsTable = find.byKey(const ValueKey('positions-table'));
    expect(positionReads, 1);
    expect(
      find.descendant(of: positionsTable, matching: find.text('AAPL')),
      findsOneWidget,
    );
    expect(find.text('暂无持仓'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'shows the empty positions table while portfolio sync is running',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 900));
      addTearDown(() => tester.binding.setSurfaceSize(null));

      await tester.pumpWidget(
        _workspace(
          _TradingAdapter(),
          positions: const [],
          syncStatus: const PortfolioSyncStatusResponse(
            brokerName: 'TASTYTRADE',
            orders: PortfolioSyncState(status: 'NOT_SYNCED'),
            positions: PortfolioSyncState(status: 'RUNNING'),
          ),
        ),
      );
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));

      expect(find.text('在仓一览'), findsOneWidget);
      expect(find.text('暂无持仓'), findsOneWidget);
      expect(
        find.descendant(
          of: find.byKey(const ValueKey('trade-panel-在仓一览')),
          matching: find.byType(CircularProgressIndicator),
        ),
        findsNothing,
      );
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('keeps the positions table visible when the request fails', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        positionsLoader: (_) async => throw StateError('offline'),
      ),
    );
    await tester.pumpAndSettle();

    final positionsPanel = find.byKey(const ValueKey('trade-panel-在仓一览'));
    expect(find.text('在仓一览'), findsOneWidget);
    final positionsTable = find.byKey(const ValueKey('positions-table'));
    expect(
      find.descendant(of: positionsPanel, matching: positionsTable),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('已实现盈亏')),
      findsOneWidget,
    );
    expect(find.byKey(const ValueKey('positions-summary')), findsOneWidget);
    final closeAllButton = tester.widget<FilledButton>(
      find.byKey(const ValueKey('close-all-positions-button')),
    );
    expect(closeAllButton.onPressed, isNull);
    expect(
      find.byKey(const ValueKey('close-all-positions-warning')),
      findsOneWidget,
    );
    expect(find.text('暂无持仓'), findsNothing);
    expect(
      find.descendant(
        of: positionsPanel,
        matching: find.byType(CircularProgressIndicator),
      ),
      findsNothing,
    );
    expect(find.textContaining('加载失败'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('shows zero holding profit when no positions are available', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final pendingPositions = Completer<List<PositionResponse>>();

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        positionsLoader: (_) => pendingPositions.future,
        assetViews: const [],
      ),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 100));

    final summary = find.byKey(const ValueKey('positions-summary'));
    expect(find.text('正在加载持仓'), findsOneWidget);
    expect(
      find.descendant(of: summary, matching: find.text('+0.00')),
      findsNWidgets(3),
    );
    expect(
      find.descendant(of: summary, matching: find.text('0')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('—')),
      findsNothing,
    );

    pendingPositions.complete(const []);
    await tester.pumpAndSettle();

    expect(find.text('暂无持仓'), findsOneWidget);
    expect(
      find.descendant(of: summary, matching: find.text('+0.00')),
      findsNWidgets(3),
    );
    expect(
      find.descendant(of: summary, matching: find.text('0')),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('opens operation help from all trading panel titles', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    final quickOrderHelp = find.byKey(
      const ValueKey('quick-order-shortcuts-help-button'),
    );
    final ordersHelp = find.byKey(
      const ValueKey('orders-shortcuts-help-button'),
    );
    final modifyOrderHelp = find.byKey(
      const ValueKey('modify-order-help-button'),
    );
    final positionsHelp = find.byKey(const ValueKey('positions-help-button'));
    expect(quickOrderHelp, findsOneWidget);
    expect(ordersHelp, findsOneWidget);
    expect(modifyOrderHelp, findsOneWidget);
    expect(positionsHelp, findsOneWidget);

    await tester.tap(quickOrderHelp);
    await tester.pumpAndSettle();
    expect(find.text('快速下单说明'), findsOneWidget);
    expect(
      tester.getSize(find.byType(Dialog)).width,
      greaterThanOrEqualTo(380),
    );
    expect(tester.widget<Text>(find.text('快速下单说明')).style?.fontSize, 16);
    expect(tester.widget<Text>(find.text('输入股票代码与数量。')).style?.fontSize, 12);
    expect(find.text('基本操作'), findsOneWidget);
    expect(find.text('输入股票代码与数量。'), findsOneWidget);
    expect(find.text('选择市价或限价订单类型。'), findsOneWidget);
    expect(find.text('点击买入 / 卖出提交订单。'), findsOneWidget);
    expect(find.text('价格方向键快捷微调'), findsOneWidget);
    expect(find.text('编辑限价时，使用键盘方向键快速微调价格'), findsOneWidget);
    expect(find.text('增加 0.05'), findsOneWidget);
    expect(find.text('减少 0.05'), findsOneWidget);
    expect(find.text('减少 0.01'), findsOneWidget);
    expect(find.text('增加 0.01'), findsOneWidget);
    expect(find.byTooltip('关闭'), findsOneWidget);
    expect(
      tester.widget<Dialog>(find.byType(Dialog)).backgroundColor,
      const Color(0xFF141A24),
    );
    await tester.tap(find.text('知道了'));
    await tester.pumpAndSettle();

    await tester.tap(ordersHelp);
    await tester.pumpAndSettle();
    expect(find.text('订单操作说明'), findsOneWidget);
    expect(find.text('订单操作'), findsOneWidget);
    expect(find.text('点击可改单订单的改单图标，或双击订单行，可载入“更改订单”区域。'), findsOneWidget);
    expect(find.text('未在编辑输入框时，按 Esc 撤销最上方的未完成订单。'), findsOneWidget);
    expect(find.text('未在编辑输入框时，按 Shift+Esc 撤销当日全部未完成订单。'), findsOneWidget);
    expect(find.text('撤单前会显示确认信息，确认后再提交。'), findsOneWidget);
    expect(find.byTooltip('关闭'), findsOneWidget);
    await tester.tap(find.text('知道了'));
    await tester.pumpAndSettle();

    await tester.tap(modifyOrderHelp);
    await tester.pumpAndSettle();
    expect(find.text('改单说明'), findsOneWidget);
    expect(find.text('改单操作'), findsOneWidget);
    expect(find.text('点击可改单订单的改单图标，或双击订单行，将其载入此处。'), findsOneWidget);
    expect(find.text('调整限价或数量后，点击“更改订单”并确认。'), findsOneWidget);
    expect(find.text('新总数量需大于已成交股数。'), findsOneWidget);
    expect(find.text('金额键盘微调'), findsOneWidget);
    expect(find.text('增加 0.05'), findsOneWidget);
    expect(find.text('减少 0.01'), findsOneWidget);
    expect(find.byTooltip('关闭'), findsOneWidget);
    await tester.tap(find.text('知道了'));
    await tester.pumpAndSettle();

    await tester.tap(positionsHelp);
    await tester.pumpAndSettle();
    expect(find.text('在仓一览说明'), findsOneWidget);
    final positionsHelpDialog = find.byType(Dialog);
    expect(
      find.descendant(of: positionsHelpDialog, matching: find.text('当前持仓与估值')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsHelpDialog, matching: find.text('盈亏口径')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsHelpDialog, matching: find.text('业绩统计')),
      findsNothing,
    );
    expect(
      find.descendant(of: positionsHelpDialog, matching: find.text('今日成交股数')),
      findsOneWidget,
    );
    expect(
      find.descendant(
        of: positionsHelpDialog,
        matching: find.textContaining('不等于当月单月收益'),
      ),
      findsNothing,
    );
    expect(find.textContaining('系统记录'), findsNothing);
    expect(find.textContaining('当前账户持仓数据'), findsNothing);
    await tester.tap(find.text('知道了'));
    await tester.pumpAndSettle();
  });

  testWidgets('combines broker positions with system-computed PnL fields', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        positions: [
          const PositionResponse(
            symbol: 'AAPL',
            quantity: 10,
            averageCost: 95,
            currentPrice: 4.15,
            marketValue: 41.5,
            unrealizedPnl: -908.5,
          ),
          _secondPosition(),
        ],
        assetViews: const [
          AssetViewResponse(
            symbol: 'AAPL',
            marketValue: 1000,
            unrealizedPnl: 50,
            currentPrice: 100,
            quantity: 10,
            costValue: 950,
            averageCost: 95,
            realizedPnl: 5,
            totalPnl: 55,
            totalQuantity: 12,
          ),
          AssetViewResponse(
            symbol: 'MSFT',
            marketValue: 400,
            unrealizedPnl: -20,
            currentPrice: 200,
            quantity: 2,
            costValue: 420,
            averageCost: 210,
            realizedPnl: -2,
            totalPnl: -22,
            totalQuantity: 3,
          ),
          AssetViewResponse(
            symbol: 'GHOST',
            marketValue: 100,
            unrealizedPnl: 10,
            currentPrice: 100,
            quantity: 1,
            costValue: 90,
            averageCost: 90,
            realizedPnl: 0,
            totalPnl: 10,
            totalQuantity: 1,
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();

    final positionsTable = find.byKey(const ValueKey('positions-table'));
    expect(
      find.descendant(of: positionsTable, matching: find.text('100.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('1000.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('+5.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('(+5.26%)')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('(-4.76%)')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('+55.00')),
      findsOneWidget,
    );
    final summary = find.byKey(const ValueKey('positions-summary'));
    expect(
      find.descendant(of: summary, matching: find.text('持仓盈亏')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('+30.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('已实现盈亏')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('+3.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('总净利')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('+43.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('今日成交股数')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: summary, matching: find.text('16')),
      findsOneWidget,
    );
    expect(find.text('GHOST'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('shows market order type separately from its filled price', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(_TradingAdapter(), orders: [_marketFilledOrder()]),
    );
    await tester.pumpAndSettle();

    expect(
      tester
          .widget<Text>(find.byKey(const ValueKey('order-price-market-filled')))
          .data,
      '585.25',
    );
    expect(
      tester
          .widget<Text>(find.byKey(const ValueKey('order-type-market-filled')))
          .data,
      '市价',
    );
    expect(find.text('市价（585.25）'), findsNothing);
  });

  testWidgets('shows market orders as market and does not offer edits', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        orders: [_order(orderType: 'MARKET', price: 0)],
      ),
    );
    await tester.pumpAndSettle();

    final ordersTable = find.byKey(const ValueKey('orders-table'));
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('order-price-1'))).data,
      '—',
    );
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('order-type-1'))).data,
      '市价',
    );
    expect(
      find.descendant(of: ordersTable, matching: find.text('0.00')),
      findsNothing,
    );
    expect(
      find.descendant(of: ordersTable, matching: find.byTooltip('改单')),
      findsNothing,
    );
    expect(
      find.descendant(of: ordersTable, matching: find.byTooltip('撤单')),
      findsOneWidget,
    );
  });

  testWidgets('aligns order details to the left', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(_TradingAdapter(), orders: [_rejectedOrder()]),
    );
    await tester.pumpAndSettle();

    final detailText = find.text('美股开盘期间才能提交开仓市价单');
    final detailAlignment = tester.widget<Align>(
      find.ancestor(of: detailText, matching: find.byType(Align)).first,
    );
    expect(detailAlignment.alignment, Alignment.centerLeft);
  });

  testWidgets('does not offer actions for orders without a local ID', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(_TradingAdapter(), orders: [_order(id: '')]),
    );
    await tester.pumpAndSettle();

    final ordersTable = find.byKey(const ValueKey('orders-table'));
    expect(
      find.descendant(of: ordersTable, matching: find.byTooltip('改单')),
      findsNothing,
    );
    expect(
      find.descendant(of: ordersTable, matching: find.byTooltip('撤单')),
      findsNothing,
    );
  });

  testWidgets('shows short positions directly from the position snapshot', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(_TradingAdapter(), positions: [_shortPosition()]),
    );
    await tester.pumpAndSettle();

    final shortSide = tester.widget<Text>(find.text('空'));
    expect(shortSide.style?.color, AppColors.loss);
    expect(find.text('4'), findsWidgets);
    expect(tester.takeException(), isNull);
  });

  testWidgets('places the close-all warning beside its button', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    final warning = find.text('一键平仓会关闭全部持仓，请核对后确认。');
    final warningBox = find.byKey(
      const ValueKey('close-all-positions-warning'),
    );
    final button = find.byKey(const ValueKey('close-all-positions-button'));
    expect(warning, findsOneWidget);
    expect(tester.getSize(warningBox).width, lessThan(340));
    expect(find.textContaining('确认前会展示完整订单计划'), findsNothing);
    expect(tester.getCenter(warning).dx, lessThan(tester.getCenter(button).dx));
  });

  testWidgets('shows help for the close-all action', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('close-all-positions-help-button')),
    );
    await tester.pumpAndSettle();

    final helpDialog = find.byType(Dialog);
    expect(find.text('一键平仓说明'), findsOneWidget);
    expect(
      find.descendant(of: helpDialog, matching: find.text('一键平仓')),
      findsOneWidget,
    );
    expect(find.text('一键平仓时，会同时撤销相关标的的未成交订单。请核对平仓计划后再确认。'), findsOneWidget);
    expect(find.textContaining('重新读取持仓'), findsNothing);
    expect(
      tester.widget<Dialog>(helpDialog).backgroundColor,
      const Color(0xFF141A24),
    );
  });

  testWidgets('updates position values from the live quote', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        assetViews: const [
          AssetViewResponse(
            symbol: 'AAPL',
            marketValue: 1000,
            unrealizedPnl: 50,
            currentPrice: 100,
            quantity: 10,
            costValue: 950,
            averageCost: 95,
            realizedPnl: 0,
            totalPnl: 50,
            totalQuantity: 10,
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();

    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
    );
    final quotes =
        container.read(marketQuotesProvider.notifier)
            as _TestMarketQuotesNotifier;
    quotes.updateQuote(const MarketQuote(symbol: 'AAPL', lastPrice: 110));
    await tester.pump();

    final positionsTable = find.byKey(const ValueKey('positions-table'));
    expect(
      find.descendant(of: positionsTable, matching: find.text('110.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('1100.00')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('+150.00')),
      findsWidgets,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('100.00')),
      findsNothing,
    );
    expect(
      find.descendant(of: positionsTable, matching: find.text('+50.00')),
      findsNothing,
    );
  });

  testWidgets('shows all order states by default, including rejected orders', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        orders: [
          _order(),
          _partialOrder(),
          _filledOrder(),
          _cancelledOrder(),
          _order(id: 'expired', symbol: 'TSLA', status: 'EXPIRED'),
          _rejectedOrder(),
        ],
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('失败'), findsOneWidget);
    expect(find.text('全部'), findsOneWidget);
    expect(find.text('待成交'), findsOneWidget);
    expect(find.text('部分成交'), findsOneWidget);
    expect(find.text('已成交'), findsWidgets);
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('orders-table')),
        matching: find.text('已成'),
      ),
      findsNothing,
    );
    expect(find.text('已撤销'), findsOneWidget);
    expect(find.text('已过期'), findsOneWidget);
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('orders-table')),
        matching: find.text('详细'),
      ),
      findsOneWidget,
    );
    expect(find.text('美股开盘期间才能提交开仓市价单'), findsOneWidget);
    expect(find.byTooltip('美股开盘期间才能提交开仓市价单'), findsOneWidget);
    expect(find.textContaining('订单结果尚未确认'), findsNothing);
    expect(find.text('来源'), findsNothing);
    expect(find.text('TASTYTRADE'), findsNothing);
    expect(
      find.byKey(const ValueKey('position-effect-selector')),
      findsNothing,
    );
  });

  testWidgets('refreshes the asset view after a realtime position update', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    var assetViewLoadCount = 0;
    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        onAssetViewLoaded: () => assetViewLoadCount++,
      ),
    );
    await tester.pumpAndSettle();
    expect(assetViewLoadCount, 1);

    final context = tester.element(find.byType(QuickTradeWorkspaceScreen));
    final container = ProviderScope.containerOf(context);
    container.read(realtimePortfolioSnapshotProvider.notifier).state =
        RealtimePortfolioSnapshot(brokerAccountId: 1, positions: [_position()]);
    await tester.pumpAndSettle();

    expect(assetViewLoadCount, 2);
  });

  testWidgets(
    'flags contradictory fill data for automatic status verification',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 900));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final adapter = _TradingAdapter();

      await tester.pumpWidget(
        _workspace(adapter, orders: [_order(quantity: 10, filledQuantity: 10)]),
      );
      await tester.pumpAndSettle();

      expect(find.text('状态更新中'), findsOneWidget);
      expect(find.byTooltip('撤单'), findsNothing);
      expect(find.byTooltip('订单信息不一致，系统正在更新，请稍后查看。'), findsOneWidget);
      expect(find.byTooltip('核对状态'), findsNothing);
      expect(adapter.requests, isEmpty);
    },
  );

  testWidgets('formats whole order quantities without decimal places', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        orders: [_order(quantity: 63100, filledQuantity: 0)],
      ),
    );
    await tester.pumpAndSettle();

    final ordersTable = find.byKey(const ValueKey('orders-table'));
    expect(
      find.descendant(of: ordersTable, matching: find.text('63100')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: ordersTable, matching: find.text('63100.0')),
      findsNothing,
    );
    expect(
      find.descendant(of: ordersTable, matching: find.text('0.0')),
      findsNothing,
    );
  });

  testWidgets('shows maximum price and quantity values in one line', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1192, 768));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        orders: [
          _order(
            quantity: 99999,
            filledQuantity: 99999,
            price: 9999.99,
            status: 'FILLED',
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();

    final ordersTable = find.byKey(const ValueKey('orders-table'));
    final price = find.descendant(
      of: ordersTable,
      matching: find.text('9999.99'),
    );
    final quantities = find.descendant(
      of: ordersTable,
      matching: find.text('99999'),
    );
    expect(price, findsOneWidget);
    expect(quantities, findsNWidgets(2));
    for (final text in [price, quantities.first, quantities.last]) {
      final paragraph = tester.renderObject<RenderParagraph>(text);
      final textPainter = TextPainter(
        text: paragraph.text,
        textDirection: paragraph.textDirection,
        textScaler: paragraph.textScaler,
      )..layout();
      expect(textPainter.computeLineMetrics(), hasLength(1));
      expect(
        paragraph.size.width,
        greaterThanOrEqualTo(textPainter.width),
        reason:
            '${paragraph.text.toPlainText()}: '
            'available=${paragraph.size.width}, required=${textPainter.width}',
      );
    }
    expect(tester.takeException(), isNull);
  });

  testWidgets('keeps large position values readable in the compact table', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        positions: const [
          PositionResponse(
            symbol: 'MAX',
            quantity: 99999,
            averageCost: 9999.99,
            currentPrice: 9999.99,
            marketValue: 999999.99,
            unrealizedPnl: -999999.99,
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();

    final positionsTable = find.byKey(const ValueKey('positions-table'));
    for (final value in ['99999', '9999.99', '999999.99']) {
      final matches = find.descendant(
        of: positionsTable,
        matching: find.text(value),
      );
      expect(matches, findsWidgets);
      for (final element in matches.evaluate()) {
        final paragraph = element.renderObject! as RenderParagraph;
        final painter = TextPainter(
          text: paragraph.text,
          textDirection: paragraph.textDirection,
          textScaler: paragraph.textScaler,
        )..layout();
        expect(painter.computeLineMetrics(), hasLength(1));
        expect(paragraph.size.width, greaterThanOrEqualTo(painter.width));
      }
    }
    expect(tester.takeException(), isNull);
  });

  testWidgets('includes orders across timezone day boundaries', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final now = DateTime.now();
    final timezoneBoundaryOrderTime = now.hour < 14
        ? DateTime(now.year, now.month, now.day - 1, 23, now.minute)
        : DateTime(now.year, now.month, now.day + 1, 0, now.minute);

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        orders: [
          _rejectedOrder(),
          OrderResponse(
            id: 'legacy-rejected-order',
            externalOrderId: 'legacy-rejected-order',
            symbol: 'TSLA',
            side: 'BUY',
            quantity: 1,
            status: 'REJECTED',
            createdAt: DateTime.now().toIso8601String(),
          ),
          _order(
            id: 'timezone-boundary-order',
            symbol: 'EDGE',
            createdAt: timezoneBoundaryOrderTime.toIso8601String(),
          ),
          _order(
            id: 'old-order',
            symbol: 'OLD',
            createdAt: DateTime.now()
                .subtract(const Duration(days: 1))
                .toIso8601String(),
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();

    final orderCountValue = tester.widget<Text>(
      find.byKey(const ValueKey('order-count-value')),
    );
    final cancelledCountValue = tester.widget<Text>(
      find.byKey(const ValueKey('cancelled-order-count-value')),
    );
    expect(orderCountValue.data, '3');
    expect(orderCountValue.style?.color, AppColors.accent);
    expect(cancelledCountValue.data, '0');
    expect(cancelledCountValue.style?.color, AppColors.warning);
    expect(tester.widget<Text>(find.text('订单')).style?.color, AppColors.accent);
    final orderSummary = find.byKey(const ValueKey('order-count-summary'));
    expect(
      tester
          .widget<Text>(
            find.descendant(of: orderSummary, matching: find.text('撤单')),
          )
          .style
          ?.color,
      AppColors.warning,
    );
    final orderSummaryDecoration =
        tester.widget<Container>(orderSummary).decoration! as BoxDecoration;
    expect(orderSummaryDecoration.borderRadius, BorderRadius.circular(4));
    expect(
      orderSummaryDecoration.border!.top.color,
      AppColors.accent.withValues(alpha: 0.35),
    );
    expect(orderCountValue.style?.fontSize, 13);
    expect(find.text('详细'), findsOneWidget);
    expect(find.text('MSFT'), findsOneWidget);
    expect(find.text('EDGE'), findsOneWidget);
    expect(find.text('OLD'), findsNothing);
    expect(find.text('美股开盘期间才能提交开仓市价单'), findsOneWidget);
    expect(find.byTooltip('美股开盘期间才能提交开仓市价单'), findsOneWidget);
    expect(find.text('MARKET_CLOSED_OPENING_MARKET_ORDER'), findsNothing);
    expect(find.text('拒绝原因暂不可用'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('order counts reserve five digits and expand beyond five', (
    tester,
  ) async {
    Widget preview({required int orders, required int cancellations}) =>
        MaterialApp(
          home: Scaffold(
            body: Center(
              child: SizedBox(
                width: 510,
                child: Row(
                  children: [
                    const Expanded(child: Text('订单一览')),
                    OrderCountSummary(
                      orderCount: orders,
                      cancelledCount: cancellations,
                    ),
                    const SizedBox(width: 8),
                    Container(
                      key: const ValueKey('nearby-order-control'),
                      width: 100,
                      height: 32,
                      color: AppColors.cardBg,
                    ),
                  ],
                ),
              ),
            ),
          ),
        );

    await tester.pumpWidget(preview(orders: 0, cancellations: 0));
    final fiveDigitWidth = tester
        .getSize(find.byKey(const ValueKey('order-count-summary')))
        .width;

    await tester.pumpWidget(preview(orders: 99999, cancellations: 99999));
    await tester.pumpAndSettle();

    final summary = find.byKey(const ValueKey('order-count-summary'));
    final nearbyControl = find.byKey(const ValueKey('nearby-order-control'));
    expect(tester.getSize(summary).width, fiveDigitWidth);
    expect(
      tester.getRect(summary).right,
      lessThanOrEqualTo(tester.getRect(nearbyControl).left),
    );
    expect(find.text('99999'), findsNWidgets(2));
    expect(tester.takeException(), isNull);

    await tester.pumpWidget(preview(orders: 100000, cancellations: 100000));
    await tester.pumpAndSettle();
    expect(tester.getSize(summary).width, greaterThan(fiveDigitWidth));
    expect(
      tester.getRect(summary).right,
      lessThanOrEqualTo(tester.getRect(nearbyControl).left),
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('keeps watchlist search available when there are no matches', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    final searchField = find.byKey(const ValueKey('watchlist-search-input'));
    final searchDecoration = tester.widget<TextField>(searchField).decoration!;
    expect(searchDecoration.hintText, '股票代码');
    expect(searchDecoration.fillColor, AppColors.inputBackground);
    expect(
      tester.getTopLeft(searchField).dx,
      greaterThan(tester.getTopRight(find.text('自选股')).dx),
    );
    expect(
      tester.getCenter(searchField).dy,
      closeTo(tester.getCenter(find.text('自选股')).dy, 3),
    );
    final searchBorder =
        tester.widget<TextField>(searchField).decoration!.enabledBorder
            as OutlineInputBorder;
    expect(searchBorder.borderRadius, BorderRadius.circular(4));
    await tester.enterText(searchField, 'MSFT');
    await tester.pumpAndSettle();

    expect(searchField, findsOneWidget);
    expect(find.text('没有找到匹配“MSFT”的股票'), findsNothing);
    expect(
      find.byKey(const ValueKey('watchlist-search-clear')),
      findsOneWidget,
    );

    await tester.tap(find.byKey(const ValueKey('watchlist-search-clear')));
    await tester.pumpAndSettle();

    expect(searchField, findsOneWidget);
    expect(find.text('苹果公司'), findsOneWidget);
  });

  testWidgets('defaults quantity to 100 when the selected symbol changes', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    final quantityField = find.byKey(const ValueKey('trade-quantity-input'));
    final symbolField = find.byKey(const ValueKey('trade-symbol-input'));
    expect(tester.widget<TextField>(quantityField).controller!.text, '100');

    await tester.enterText(quantityField, '25');
    await tester.enterText(symbolField, 'MSFT');
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();
    expect(tester.widget<TextField>(quantityField).controller!.text, '100');

    await tester.enterText(quantityField, '42');
    await tester.tap(find.text('苹果公司'));
    await tester.pumpAndSettle();
    expect(tester.widget<TextField>(quantityField).controller!.text, '100');
  });

  testWidgets('seeds limit prices and applies legacy arrow-key behavior', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_workspace(_TradingAdapter()));
    await tester.pumpAndSettle();

    final buyPriceField = find.byKey(const ValueKey('trade-buy-limit-input'));
    final buyPriceController = tester
        .widget<TextField>(buyPriceField)
        .controller!;
    expect(buyPriceController.text, '100.10');
    expect(
      tester
          .widget<TextField>(
            find.byKey(const ValueKey('trade-sell-limit-input')),
          )
          .controller!
          .text,
      '99.90',
    );

    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
    );
    final quotes =
        container.read(marketQuotesProvider.notifier)
            as _TestMarketQuotesNotifier;
    quotes.updateQuote(
      const MarketQuote(symbol: 'AAPL', bidPrice: 199.9, askPrice: 200.1),
    );
    await tester.pump();
    expect(buyPriceController.text, '100.10');

    await tester.tap(buyPriceField);
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowUp);
    expect(buyPriceController.text, '100.15');
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
    expect(buyPriceController.text, '100.10');
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowLeft);
    expect(buyPriceController.text, '100.09');
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowRight);
    expect(buyPriceController.text, '100.10');

    final quantityField = find.byKey(const ValueKey('trade-quantity-input'));
    final quantityController = tester
        .widget<TextField>(quantityField)
        .controller!;
    await tester.enterText(quantityField, '123');
    quantityController.selection = const TextSelection.collapsed(offset: 2);
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowUp);
    expect(quantityController.selection.extentOffset, 1);
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
    expect(quantityController.selection.extentOffset, 2);
    expect(quantityController.text, '123');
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
    expect(
      tester
          .widget<TextField>(
            find.byKey(const ValueKey('watchlist-search-input')),
          )
          .controller
          ?.text,
      isEmpty,
    );
    expect(find.text('Microsoft Corporation'), findsNothing);
  });

  testWidgets('keeps the previous watchlist when its refresh fails', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();
    var watchlistReads = 0;

    await tester.pumpWidget(
      _workspace(
        adapter,
        stockSearchResults: const [
          StockSuggestion(
            symbol: 'AIB',
            companyName: 'AIB Group',
            exchange: 'US',
            active: true,
          ),
        ],
        watchlistLoader: (loadCount) async {
          watchlistReads++;
          if (loadCount == 1) return [_watchlistItem()];
          throw StateError('watchlist unavailable');
        },
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('AAPL'), findsWidgets);

    await tester.enterText(
      find.byKey(const ValueKey('watchlist-search-input')),
      'AIB',
    );
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('watchlist-add-AIB')));
    await tester.pumpAndSettle();
    expect(find.text('AAPL'), findsWidgets);
    expect(find.text('自选股加载失败，请刷新重试'), findsNothing);
    expect(find.text('AIB Group'), findsNothing);
    expect(watchlistReads, 2);
    expect(adapter.requests.single.method, 'POST');
    expect(tester.takeException(), isNull);
  });

  testWidgets('does not expose local watchlist backup status', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        watchlistLoader: (_) async => [
          const WatchlistItem(
            symbol: 'AAPL',
            companyName: '苹果公司',
            exchange: 'NASDAQ',
            active: true,
            source: 'LOCAL_BACKUP',
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('暂时不可用'), findsNothing);
    expect(find.textContaining('本地备份'), findsNothing);
    expect(
      find.byKey(const ValueKey('watchlist-local-backup-notice')),
      findsNothing,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets('keeps only the watchlist title when loading fails', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _workspace(
        _TradingAdapter(),
        watchlistLoader: (loadCount) async {
          if (loadCount == 1) throw StateError('watchlist unavailable');
          return [_watchlistItem()];
        },
      ),
    );
    await tester.pumpAndSettle();

    final watchlistPanel = find.byKey(const ValueKey('trade-panel-自选股'));
    expect(find.text('自选股'), findsOneWidget);
    expect(find.text('自选股加载失败，请刷新重试'), findsNothing);
    expect(find.byKey(const ValueKey('watchlist-retry-button')), findsNothing);
    expect(
      find.descendant(
        of: watchlistPanel,
        matching: find.byType(CircularProgressIndicator),
      ),
      findsNothing,
    );
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'shows automatic verification for an unconfirmed order without an ID',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 900));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final adapter = _TradingAdapter();
      var orderReads = 0;

      await tester.pumpWidget(
        _workspace(
          adapter,
          orders: [_unknownOrder()],
          onOrdersLoaded: () => orderReads++,
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('结果待确认'), findsOneWidget);
      expect(find.text('订单结果尚未确认，系统正在自动更新'), findsOneWidget);
      expect(find.byTooltip('订单结果尚未确认，系统正在自动更新'), findsOneWidget);
      expect(find.text('结果未确认'), findsNothing);
      expect(find.textContaining('我已核对券商订单'), findsNothing);
      expect(find.byTooltip('订单状态正在更新，请稍后查看。'), findsOneWidget);
      expect(find.byTooltip('核对状态'), findsNothing);
      expect(orderReads, 1);
      expect(adapter.requests, isEmpty);
    },
  );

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
      await tester.enterText(
        find.byKey(const ValueKey('trade-buy-limit-input')),
        '100.25',
      );
      await tester.enterText(
        find.byKey(const ValueKey('trade-sell-limit-input')),
        '99.75',
      );
      await tester.tap(find.text('限价买'));
      await tester.pumpAndSettle();

      expect(find.text('确认提交订单'), findsOneWidget);
      expect(adapter.requests, isEmpty);
      expect(find.text('AAPL'), findsWidgets);
      expect(find.text('苹果公司 · NASDAQ'), findsOneWidget);
      expect(find.text('限价买入'), findsOneWidget);
      expect(find.text('买入 (BUY)'), findsWidgets);
      expect(find.text('100.25 USD'), findsOneWidget);
      expect(find.text('盘中有效'), findsOneWidget);
      expect(find.text(r'$200.50'), findsOneWidget);
      expect(find.text('确认买入'), findsOneWidget);

      await tester.tap(find.byKey(const ValueKey('confirm-order-submit')));
      await tester.pumpAndSettle();

      expect(adapter.requests, hasLength(1));
      expect(adapter.requests.single.path, ApiConstants.placeOrder);
      expect(adapter.requests.single.method, 'POST');
      expect(adapter.requestBody(0), containsPair('symbol', 'AAPL'));
      expect(adapter.requestBody(0), containsPair('side', 'BUY'));
      expect(adapter.requestBody(0), containsPair('orderType', 'LIMIT'));
      expect(adapter.requestBody(0).containsKey('positionEffect'), isFalse);
      expect(adapter.requestBody(0), containsPair('quantity', 2));
      expect(adapter.requestBody(0), containsPair('limitPrice', 100.25));
      expect(find.textContaining('订单请求已提交'), findsOneWidget);
      expect(find.byKey(const ValueKey('quick-order-notice')), findsOneWidget);
      expect(find.byType(SnackBar), findsNothing);
      expect(
        tester
            .widget<TextField>(
              find.byKey(const ValueKey('trade-quantity-input')),
            )
            .controller!
            .text,
        isEmpty,
      );
      expect(
        tester
            .widget<TextField>(
              find.byKey(const ValueKey('trade-sell-limit-input')),
            )
            .controller!
            .text,
        '99.75',
      );
    },
  );

  testWidgets('uses ask for market buys and bid for market sells', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    final adapter = _TradingAdapter();
    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('更改订单').first);

    expect(
      tester.getRect(find.widgetWithText(FilledButton, '市价买')).left,
      lessThan(tester.getRect(find.widgetWithText(FilledButton, '市价卖')).left),
    );
    expect(
      tester.getRect(find.widgetWithText(FilledButton, '限价买')).left,
      lessThan(tester.getRect(find.widgetWithText(FilledButton, '限价卖')).left),
    );
    expect(
      tester.getRect(find.text('ASK')).left,
      lessThan(tester.getRect(find.text('BID')).left),
    );

    await tester.tap(find.widgetWithText(FilledButton, '市价买'));
    await tester.pumpAndSettle();
    expect(find.text('买入 (BUY)'), findsWidgets);
    expect(find.text('(100 × 100.10 USD)'), findsOneWidget);
    await tester.tap(find.text('返回'));
    await tester.pumpAndSettle();

    await tester.tap(find.widgetWithText(FilledButton, '市价卖'));
    await tester.pumpAndSettle();
    expect(find.text('卖出 (SELL)'), findsWidgets);
    expect(find.text('(100 × 99.90 USD)'), findsOneWidget);
    expect(adapter.requests, isEmpty);
    await tester.tap(find.text('返回'));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });

  testWidgets('does not confirm an order when its validity is unavailable', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter()..orderValidityValue = 'UNAVAILABLE';

    await tester.pumpWidget(_workspace(adapter, orders: const []));
    await tester.pumpAndSettle();

    await tester.ensureVisible(find.text('更改订单').first);
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('trade-quantity-input')),
      '2',
    );
    await tester.enterText(
      find.byKey(const ValueKey('trade-buy-limit-input')),
      '100.25',
    );
    await tester.tap(find.text('限价买'));
    await tester.pumpAndSettle();

    expect(find.text('确认提交订单'), findsNothing);
    expect(find.text('当前不在支持的下单时段，请稍后再试'), findsOneWidget);
    expect(find.byKey(const ValueKey('quick-order-notice')), findsOneWidget);
    expect(find.byType(SnackBar), findsNothing);
    expect(adapter.requests, isEmpty);
    await tester.pump(const Duration(seconds: 4));
    expect(find.byKey(const ValueKey('quick-order-notice')), findsNothing);
  });

  testWidgets('scrolls quick-order feedback in a short desktop viewport', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1192, 768));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter()..orderValidityValue = 'UNAVAILABLE';

    await tester.pumpWidget(_workspace(adapter, orders: const []));
    await tester.pumpAndSettle();

    await tester.enterText(
      find.byKey(const ValueKey('trade-quantity-input')),
      '2',
    );
    await tester.enterText(
      find.byKey(const ValueKey('trade-buy-limit-input')),
      '100.25',
    );
    await tester.ensureVisible(find.text('限价买'));
    await tester.tap(find.text('限价买'));
    await tester.pumpAndSettle();

    expect(find.byKey(const ValueKey('quick-order-notice')), findsOneWidget);
    final contentScroll = find.byKey(
      const ValueKey('quick-order-content-scroll'),
    );
    final scrollable = find.descendant(
      of: contentScroll,
      matching: find.byWidgetPredicate(
        (widget) =>
            widget is Scrollable &&
            (widget.axisDirection == AxisDirection.down ||
                widget.axisDirection == AxisDirection.up),
      ),
    );
    expect(scrollable, findsOneWidget);
    final scrollPosition = tester.state<ScrollableState>(scrollable).position;
    expect(scrollPosition.maxScrollExtent, greaterThan(0));

    await tester.drag(contentScroll, const Offset(0, -80));
    await tester.pumpAndSettle();
    expect(scrollPosition.pixels, greaterThan(0));
    expect(tester.takeException(), isNull);
  });

  testWidgets('submits a confirmed cancel request for the selected order', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(
        adapter,
        orders: [_order(filledQuantity: 3, status: 'PARTIALLY_FILLED')],
      ),
    );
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
    expect(find.byType(Dialog), findsOneWidget);
    expect(find.byType(AlertDialog), findsNothing);
    expect(adapter.requests, isEmpty);
    await tester.tap(find.text('确认撤单').last);
    await tester.pumpAndSettle();

    expect(adapter.requests, hasLength(1));
    expect(adapter.requests.single.method, 'DELETE');
    expect(adapter.requests.single.path, '${ApiConstants.placeOrder}/1');
  });

  testWidgets('keeps the order snapshot when a cancel target is not found', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter()..failCancellations = true;
    var orderLoadCount = 0;

    await tester.pumpWidget(
      _workspace(
        adapter,
        checkAccountBindingViaApi: true,
        orders: [_order(symbol: 'WIMI')],
        onOrdersLoaded: () => orderLoadCount++,
      ),
    );
    await tester.pumpAndSettle();
    final initialOrderLoadCount = orderLoadCount;
    final initialAccountStatusReads = adapter.accountStatusReads;

    final cancelButton = find.descendant(
      of: find.byTooltip('撤单'),
      matching: find.byType(InkWell),
    );
    tester.widget<InkWell>(cancelButton).onTap!();
    await tester.pumpAndSettle();
    await tester.tap(find.text('确认撤单').last);
    await tester.pumpAndSettle();

    expect(orderLoadCount, initialOrderLoadCount);
    expect(adapter.accountStatusReads, initialAccountStatusReads);
    expect(find.text('WIMI'), findsOneWidget);
    expect(find.text('正在加载订单'), findsNothing);
  });

  testWidgets('keeps trade controls available while cancellation is pending', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();
    final cancelGate = Completer<void>();
    adapter.cancellationGate = cancelGate;

    await tester.pumpWidget(
      _workspace(
        adapter,
        orders: [_order(filledQuantity: 3, status: 'PARTIALLY_FILLED')],
      ),
    );
    await tester.pumpAndSettle();

    final cancelButton = find.descendant(
      of: find.byTooltip('撤单'),
      matching: find.byType(InkWell),
    );
    await tester.ensureVisible(cancelButton);
    tester.widget<InkWell>(cancelButton).onTap!();
    await tester.pumpAndSettle();
    await tester.tap(find.text('确认撤单').last);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));

    expect(
      adapter.requests.where((request) => request.method == 'DELETE'),
      hasLength(1),
    );
    final pendingCancelButton = find.descendant(
      of: find.byTooltip('撤单'),
      matching: find.byType(InkWell),
    );
    expect(tester.widget<InkWell>(pendingCancelButton).onTap, isNull);
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('orders-table')),
        matching: find.byType(CircularProgressIndicator),
      ),
      findsNothing,
    );
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('orders-table')),
        matching: find.text('撤单'),
      ),
      findsNothing,
    );
    final limitBuyButton = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, '限价买').first,
    );
    expect(limitBuyButton.onPressed, isNotNull);

    cancelGate.complete();
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });

  testWidgets('does not offer bulk cancellation for awaiting orders', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(
        adapter,
        orders: [_unknownOrder(externalOrderId: 'external-unconfirmed-order')],
      ),
    );
    await tester.pumpAndSettle();

    final cancelAllButton = tester.widget<FilledButton>(
      find.byKey(const ValueKey('cancel-all-orders-button')),
    );
    expect(find.text('结果待确认'), findsOneWidget);
    expect(cancelAllButton.onPressed, isNull);
    expect(
      adapter.requests.where((request) => request.method == 'DELETE'),
      isEmpty,
    );
  });

  testWidgets('Escape confirms cancellation of the top visible open order', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(adapter, orders: [_filledOrder(), _partialOrder(), _order()]),
    );
    await tester.pumpAndSettle();
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pumpAndSettle();

    expect(find.text('确认撤单'), findsWidgets);
    final details = tester.widget<SelectableText>(
      find.descendant(
        of: find.byType(Dialog),
        matching: find.byType(SelectableText),
      ),
    );
    expect(details.data, startsWith('NVDA BUY'));
    expect(adapter.requests, isEmpty);

    await tester.tap(find.text('确认撤单').last);
    await tester.pumpAndSettle();

    expect(adapter.requests.single.method, 'DELETE');
    expect(adapter.requests.single.path, '${ApiConstants.placeOrder}/4');
  });

  testWidgets('Shift+Escape confirms one-click cancellation', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(adapter, orders: [_order(), _partialOrder(), _filledOrder()]),
    );
    await tester.pumpAndSettle();
    await tester.sendKeyDownEvent(LogicalKeyboardKey.shiftLeft);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.shiftLeft);
    await tester.pumpAndSettle();

    expect(find.text('批量撤单确认'), findsOneWidget);
    expect(adapter.requests, isEmpty);
    await tester.tap(find.text('确认一键撤单'));
    await tester.pumpAndSettle();

    final cancelRequests = adapter.requests
        .where((request) => request.method == 'DELETE')
        .toList();
    expect(cancelRequests, hasLength(2));
    expect(cancelRequests.map((request) => request.path), [
      '${ApiConstants.placeOrder}/1',
      '${ApiConstants.placeOrder}/4',
    ]);
    expect(find.textContaining('已提交 2/2 笔撤单请求'), findsOneWidget);
    expect(find.byKey(const ValueKey('bulk-cancel-notice')), findsOneWidget);
    expect(find.byType(SnackBar), findsNothing);
    await tester.pump(const Duration(seconds: 4));
    expect(find.byKey(const ValueKey('bulk-cancel-notice')), findsNothing);
  });

  testWidgets('Escape does not cancel orders while editing a trade input', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('trade-quantity-input')));
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pumpAndSettle();

    expect(find.text('确认撤单'), findsNothing);
    expect(find.text('批量撤单确认'), findsNothing);
    expect(adapter.requests, isEmpty);
  });

  testWidgets(
    'shows one-click cancel and submits each open order after confirm',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 900));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final adapter = _TradingAdapter();

      await tester.pumpWidget(
        _workspace(
          adapter,
          orders: [
            _order(),
            _partialOrder(),
            _filledOrder(),
            _cancelledOrder(),
            _rejectedOrder(),
            _unknownOrder(),
          ],
        ),
      );
      await tester.pumpAndSettle();

      final cancelAllButton = find.byKey(
        const ValueKey('cancel-all-orders-button'),
      );
      expect(cancelAllButton, findsOneWidget);
      expect(find.text('一键撤单'), findsOneWidget);
      expect(find.text('刷新数据'), findsNothing);

      await tester.tap(cancelAllButton);
      await tester.pumpAndSettle();
      expect(find.text('批量撤单确认'), findsOneWidget);
      expect(adapter.requests, isEmpty);

      await tester.tap(find.text('确认一键撤单'));
      await tester.pumpAndSettle();

      final cancelRequests = adapter.requests
          .where((request) => request.method == 'DELETE')
          .toList();
      expect(cancelRequests, hasLength(2));
      expect(cancelRequests.map((request) => request.path), [
        '${ApiConstants.placeOrder}/1',
        '${ApiConstants.placeOrder}/4',
      ]);
      expect(find.textContaining('已提交 2/2 笔撤单请求'), findsOneWidget);
      expect(find.byKey(const ValueKey('bulk-cancel-notice')), findsOneWidget);
      expect(find.byType(SnackBar), findsNothing);
    },
  );

  testWidgets('requires a loaded order and cancel clears the modify form', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();

    expect(find.byTooltip('改单说明'), findsOneWidget);
    expect(find.byKey(const ValueKey('order-edit-hint')), findsNothing);
    expect(find.text('提示：双击订单载入；新总数量需大于已成交数量'), findsNothing);

    final priceField = find.byKey(const ValueKey('modify-order-price-input'));
    final quantityField = find.byKey(
      const ValueKey('modify-order-quantity-input'),
    );
    final cancelButton = find.byKey(const ValueKey('cancel-edit-order-button'));
    expect(tester.widget<TextField>(priceField).readOnly, isTrue);
    expect(tester.widget<TextField>(quantityField).readOnly, isTrue);
    expect(tester.widget<OutlinedButton>(cancelButton).onPressed, isNull);

    final editOrderButton = find.byKey(const ValueKey('edit-order-action-1'));
    expect(editOrderButton, findsOneWidget);
    expect(tester.getSize(editOrderButton), const Size(28, 28));
    expect(tester.widget<InkWell>(editOrderButton).onTap, isNotNull);
    await tester.ensureVisible(editOrderButton);
    await tester.tap(editOrderButton);
    await tester.pumpAndSettle();

    expect(find.text('已载入订单信息；可调整限价和数量'), findsOneWidget);
    expect(tester.widget<TextField>(priceField).readOnly, isFalse);
    expect(tester.widget<TextField>(quantityField).readOnly, isFalse);
    expect(tester.widget<TextField>(quantityField).controller!.text, '10');
    await tester.enterText(quantityField, '8');
    await tester.tap(cancelButton);
    await tester.pumpAndSettle();

    expect(tester.widget<TextField>(priceField).readOnly, isTrue);
    expect(tester.widget<TextField>(quantityField).readOnly, isTrue);
    expect(tester.widget<TextField>(priceField).controller!.text, isEmpty);
    expect(tester.widget<TextField>(quantityField).controller!.text, isEmpty);
    expect(tester.widget<OutlinedButton>(cancelButton).onPressed, isNull);
    expect(adapter.requests, isEmpty);
  });

  testWidgets('rejects a replacement quantity at or below filled shares', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();

    await tester.pumpWidget(
      _workspace(
        adapter,
        orders: [_order(filledQuantity: 3, status: 'PARTIALLY_FILLED')],
      ),
    );
    await tester.pumpAndSettle();
    final orderRow = find.descendant(
      of: find.byKey(const ValueKey('orders-table')),
      matching: find.text('AAPL'),
    );
    await _doubleTap(tester, orderRow);
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('modify-order-quantity-input')),
      '3',
    );

    tester
        .widget<FilledButton>(
          find.byKey(const ValueKey('replace-order-button')),
        )
        .onPressed!();
    await tester.pumpAndSettle();

    expect(find.text('改单后的总数量必须大于已成交数量，订单未发送'), findsOneWidget);
    expect(find.byKey(const ValueKey('modify-order-notice')), findsOneWidget);
    expect(find.byType(SnackBar), findsNothing);
    expect(find.text('确认改单'), findsNothing);
    expect(adapter.requests, isEmpty);
  });

  testWidgets('clears the form after replacement and unlocks after sync', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter();
    await tester.pumpWidget(
      _workspace(
        adapter,
        ordersLoader: (loadCount) async => [
          _order(status: loadCount == 2 ? 'UNKNOWN' : 'PENDING'),
        ],
      ),
    );

    await tester.pumpAndSettle();
    final orderRow = find.descendant(
      of: find.byKey(const ValueKey('orders-table')),
      matching: find.text('AAPL'),
    );
    await _doubleTap(tester, orderRow);
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('modify-order-price-input')),
      '99.50',
    );
    await tester.enterText(
      find.byKey(const ValueKey('modify-order-quantity-input')),
      '8',
    );
    final replaceActionButton = find.byKey(
      const ValueKey('replace-order-button'),
    );
    tester.widget<FilledButton>(replaceActionButton).onPressed!();
    await tester.pumpAndSettle();

    expect(find.text('确认改单'), findsWidgets);
    expect(find.byType(Dialog), findsOneWidget);
    expect(find.byType(AlertDialog), findsNothing);
    expect(find.textContaining('新总数量 8 股'), findsOneWidget);
    expect(adapter.requests, isEmpty);
    await tester.tap(find.text('确认改单').last);
    await tester.pumpAndSettle();

    expect(adapter.requests, hasLength(1));
    expect(adapter.requests.single.method, 'PUT');
    expect(adapter.requests.single.path, '${ApiConstants.placeOrder}/1');
    expect(adapter.requestBody(0), containsPair('symbol', 'AAPL'));
    expect(adapter.requestBody(0), containsPair('side', 'BUY'));
    expect(adapter.requestBody(0), containsPair('positionEffect', 'OPEN'));
    expect(adapter.requestBody(0), containsPair('quantity', 8));
    expect(adapter.requestBody(0), containsPair('limitPrice', 99.5));
    expect(find.text('改单已提交'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('replacement-result-notice')),
      findsNothing,
    );
    expect(
      tester
          .widget<TextField>(
            find.byKey(const ValueKey('modify-order-price-input')),
          )
          .controller!
          .text,
      isEmpty,
    );
    expect(
      tester
          .widget<TextField>(
            find.byKey(const ValueKey('modify-order-quantity-input')),
          )
          .controller!
          .text,
      isEmpty,
    );
    final changeOrderPanel = find.byKey(const ValueKey('trade-panel-更改订单'));
    expect(
      find.descendant(
        of: changeOrderPanel,
        matching: find.byType(SingleChildScrollView),
      ),
      findsNothing,
    );
    expect(find.byType(SnackBar), findsNothing);
    expect(find.byTooltip('订单状态正在更新，请稍后查看。'), findsOneWidget);
    expect(find.byTooltip('核对状态'), findsNothing);
    final container = ProviderScope.containerOf(
      tester.element(find.byType(QuickTradeWorkspaceScreen)),
    );
    container.invalidate(ordersProvider);
    await tester.pumpAndSettle();

    expect(
      adapter.requests.where(
        (request) =>
            request.path.endsWith('/status') && request.method == 'GET',
      ),
      isEmpty,
    );
    expect(find.byTooltip('改单'), findsOneWidget);
    expect(find.byTooltip('撤单'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('edit-order-action-1')));
    await tester.pumpAndSettle();
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const ValueKey('replace-order-button')),
          )
          .onPressed,
      isNotNull,
    );
  });

  testWidgets('refreshes the order list when replacement is unconfirmed', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter()..failReplacements = true;
    var orderProviderLoads = 0;

    await tester.pumpWidget(
      _workspace(adapter, onOrdersLoaded: () => orderProviderLoads++),
    );
    await tester.pumpAndSettle();
    final orderRow = find.descendant(
      of: find.byKey(const ValueKey('orders-table')),
      matching: find.text('AAPL'),
    );
    await _doubleTap(tester, orderRow);
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('modify-order-price-input')),
      '99.50',
    );
    tester
        .widget<FilledButton>(find.widgetWithText(FilledButton, '更改订单'))
        .onPressed!();
    await tester.pumpAndSettle();
    await tester.tap(find.text('确认改单').last);
    await tester.pumpAndSettle();

    expect(find.text('改单结果尚未确认，请勿重复提交。'), findsOneWidget);
    expect(find.textContaining('mock unavailable'), findsNothing);
    expect(find.byKey(const ValueKey('modify-order-notice')), findsOneWidget);
    expect(find.byType(SnackBar), findsNothing);
    expect(orderProviderLoads, greaterThan(1));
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
    expect(find.textContaining('订单已受理（未确认成交）'), findsOneWidget);

    await tester.tap(find.text('关闭'));
    await tester.pumpAndSettle();
    expect(
      tester
          .widget<FilledButton>(find.widgetWithText(FilledButton, '市价买'))
          .onPressed,
      isNotNull,
    );
    expect(find.text('已提交 1 笔平仓订单，最终成交状态尚待核对'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('close-all-positions-notice')),
      findsOneWidget,
    );
    expect(find.byType(SnackBar), findsNothing);
    await tester.pump(const Duration(seconds: 4));
    expect(
      find.byKey(const ValueKey('close-all-positions-notice')),
      findsNothing,
    );
  });

  testWidgets('cancels same-symbol orders, refreshes, then asks to close', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter()
      ..closeAllConflicts = [
        {
          'symbol': 'AAPL',
          'side': 'BUY',
          'quantity': 10,
          'status': 'PENDING',
          'cancellable': true,
        },
      ];

    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('close-all-positions-button')));
    await tester.pumpAndSettle();

    expect(find.text('确认撤销 1 笔挂单并重新预览'), findsOneWidget);
    await tester.tap(find.text('确认撤销 1 笔挂单并重新预览'));
    await tester.pumpAndSettle();

    expect(adapter.requests.map((request) => request.path).toList(), [
      ApiConstants.closeAllPositionsPreview,
      ApiConstants.closeAllPositionsCancelConflicts,
      ApiConstants.closeAllPositionsPreview,
    ]);
    expect(find.text('确认提交 1 笔平仓订单'), findsOneWidget);
    await tester.tap(find.text('确认提交 1 笔平仓订单'));
    await tester.pumpAndSettle();

    expect(adapter.requests.last.path, ApiConstants.closeAllPositions);
    expect(find.text('平仓订单已提交'), findsOneWidget);
  });

  testWidgets('stops when a same-symbol cancellation is unconfirmed', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter()
      ..closeAllConflicts = [
        {
          'symbol': 'AAPL',
          'side': 'BUY',
          'quantity': 10,
          'status': 'PENDING',
          'cancellable': true,
        },
      ]
      ..closeAllConflictCancellationTerminal = false;

    await tester.pumpWidget(_workspace(adapter));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('close-all-positions-button')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('确认撤销 1 笔挂单并重新预览'));
    await tester.pumpAndSettle();

    expect(find.text('撤单结果需核对'), findsOneWidget);
    expect(find.textContaining('结果待核对'), findsOneWidget);
    await tester.tap(find.text('关闭').last);
    await tester.pumpAndSettle();

    expect(adapter.requests.map((request) => request.path).toList(), [
      ApiConstants.closeAllPositionsPreview,
      ApiConstants.closeAllPositionsCancelConflicts,
    ]);
    expect(find.textContaining('不要重复操作'), findsOneWidget);
  });

  testWidgets('keeps quick trading enabled when no positions can be closed', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final adapter = _TradingAdapter()..emptyCloseAllPreview = true;
    final previewGate = Completer<void>();
    adapter.closeAllPreviewGate = previewGate;

    await tester.pumpWidget(_workspace(adapter, positions: const []));
    await tester.pumpAndSettle();

    final marketBuy = find.widgetWithText(FilledButton, '市价买');
    expect(tester.widget<FilledButton>(marketBuy).onPressed, isNotNull);
    await tester.tap(find.byKey(const ValueKey('close-all-positions-button')));
    await tester.pump();
    expect(tester.widget<FilledButton>(marketBuy).onPressed, isNotNull);
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const ValueKey('close-all-positions-button')),
          )
          .onPressed,
      isNull,
    );

    previewGate.complete();
    await tester.pumpAndSettle();

    expect(find.text('当前账户没有可平仓持仓'), findsOneWidget);
    expect(tester.widget<FilledButton>(marketBuy).onPressed, isNotNull);
    expect(tester.takeException(), isNull);
  });
}

Widget _workspace(
  _TradingAdapter adapter, {
  bool accountBound = true,
  bool checkAccountBindingViaApi = false,
  Object? accountError,
  ConnectionNotice? connectionNotice,
  List<OrderResponse>? orders,
  List<PositionResponse>? positions,
  List<AssetViewResponse>? assetViews,
  List<StockSuggestion> stockSearchResults = const [],
  Future<List<WatchlistItem>> Function(int loadCount)? watchlistLoader,
  Future<List<OrderResponse>> Function(int loadCount)? ordersLoader,
  Future<List<PositionResponse>> Function(int loadCount)? positionsLoader,
  Future<List<AssetViewResponse>> Function(int loadCount)? assetViewsLoader,
  Map<String, MarketQuote>? marketQuotes,
  StateProvider<int?>? brokerAccountIdState,
  void Function()? onOrdersLoaded,
  void Function()? onPositionsLoaded,
  void Function()? onAssetViewLoaded,
  void Function()? onSyncStatusLoaded,
  PortfolioSyncStatusResponse? syncStatus,
}) {
  adapter.currentAccountBound = accountBound;
  final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
  dio.httpClientAdapter = adapter;
  var watchlistLoadCount = 0;
  var orderLoadCount = 0;
  var positionLoadCount = 0;
  var assetViewLoadCount = 0;
  return ProviderScope(
    overrides: [
      connectionNoticeProvider.overrideWith((ref) => connectionNotice),
      tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
      currentBrokerAccountIdProvider.overrideWith((ref) async {
        if (brokerAccountIdState != null) {
          return ref.watch(brokerAccountIdState);
        }
        if (accountError != null) throw accountError;
        if (!checkAccountBindingViaApi) return accountBound ? 1 : null;
        return ref.read(tradeRepositoryProvider).getCurrentAccountId();
      }),
      ordersRepositoryProvider.overrideWithValue(OrdersRepository(dio)),
      watchlistRepositoryProvider.overrideWithValue(WatchlistRepository(dio)),
      ordersProvider.overrideWith((ref) {
        orderLoadCount++;
        onOrdersLoaded?.call();
        return ordersLoader?.call(orderLoadCount) ??
            Future.value(orders ?? [_order()]);
      }),
      positionsProvider.overrideWith((ref) async {
        positionLoadCount++;
        onPositionsLoaded?.call();
        return positionsLoader?.call(positionLoadCount) ??
            Future.value(positions ?? [_position()]);
      }),
      assetViewProvider.overrideWith((ref) async {
        assetViewLoadCount++;
        onAssetViewLoaded?.call();
        return assetViewsLoader?.call(assetViewLoadCount) ??
            assetViews ??
            const <AssetViewResponse>[];
      }),
      portfolioSyncStatusProvider.overrideWith((ref) async {
        onSyncStatusLoaded?.call();
        return syncStatus ??
            const PortfolioSyncStatusResponse(
              brokerName: 'TASTYTRADE',
              orders: PortfolioSyncState(status: 'NOT_SYNCED'),
              positions: PortfolioSyncState(status: 'NOT_SYNCED'),
            );
      }),
      watchlistProvider.overrideWith((ref) async {
        watchlistLoadCount++;
        return watchlistLoader?.call(watchlistLoadCount) ?? [_watchlistItem()];
      }),
      stockSearchProvider.overrideWith(
        (ref, query) async => stockSearchResults,
      ),
      marketQuotesProvider.overrideWith(
        () => _TestMarketQuotesNotifier(initialQuotes: marketQuotes),
      ),
    ],
    child: MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: const Locale('zh'),
      home: const QuickTradeWorkspaceScreen(),
    ),
  );
}

OrderResponse _order({
  String id = '1',
  String externalOrderId = 'external-order-1',
  String symbol = 'AAPL',
  String? createdAt,
  double quantity = 10,
  double? filledQuantity = 0,
  double? price = 98,
  String orderType = 'LIMIT',
  String status = 'PENDING',
}) => OrderResponse(
  id: id,
  externalOrderId: externalOrderId,
  symbol: symbol,
  side: 'BUY',
  positionEffect: 'OPEN',
  orderType: orderType,
  timeInForce: 'DAY',
  brokerName: 'TASTYTRADE',
  quantity: quantity,
  filledQuantity: filledQuantity,
  price: price,
  status: status,
  createdAt: createdAt ?? DateTime.now().toIso8601String(),
);

OrderResponse _marketFilledOrder() => OrderResponse(
  id: 'market-filled',
  externalOrderId: 'external-market-filled',
  symbol: 'SPY',
  side: 'SELL',
  positionEffect: 'OPEN',
  orderType: 'MARKET',
  timeInForce: 'DAY',
  brokerName: 'TASTYTRADE',
  quantity: 10,
  filledQuantity: 4,
  price: 585.25,
  status: 'PARTIALLY_FILLED',
  createdAt: DateTime.now().toIso8601String(),
);

OrderResponse _rejectedOrder() => OrderResponse(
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
  createdAt: DateTime.now().toIso8601String(),
  failureReason: 'MARKET_CLOSED_OPENING_MARKET_ORDER',
  failureReasonDetail: '美股开盘期间才能提交开仓市价单',
);

OrderResponse _partialOrder() => OrderResponse(
  id: '4',
  externalOrderId: 'external-partial-order',
  symbol: 'NVDA',
  side: 'BUY',
  positionEffect: 'OPEN',
  orderType: 'MARKET',
  timeInForce: 'DAY',
  brokerName: 'TASTYTRADE',
  quantity: 10,
  filledQuantity: 4,
  status: 'PARTIALLY_FILLED',
  createdAt: DateTime.now().toIso8601String(),
);

OrderResponse _filledOrder() => OrderResponse(
  id: '5',
  externalOrderId: 'external-filled-order',
  symbol: 'GOOG',
  side: 'BUY',
  positionEffect: 'OPEN',
  orderType: 'MARKET',
  timeInForce: 'DAY',
  brokerName: 'TASTYTRADE',
  quantity: 1,
  filledQuantity: 1,
  status: 'FILLED',
  createdAt: DateTime.now().toIso8601String(),
);

OrderResponse _cancelledOrder() => OrderResponse(
  id: '6',
  externalOrderId: 'external-cancelled-order',
  symbol: 'TSLA',
  side: 'SELL',
  positionEffect: 'CLOSE',
  orderType: 'LIMIT',
  timeInForce: 'DAY',
  brokerName: 'TASTYTRADE',
  quantity: 2,
  filledQuantity: 0,
  status: 'CANCELLED',
  createdAt: DateTime.now().toIso8601String(),
);

OrderResponse _unknownOrder({
  String externalOrderId = '',
  String symbol = 'AAPL',
}) => OrderResponse(
  id: '3',
  externalOrderId: externalOrderId,
  symbol: symbol,
  side: 'BUY',
  positionEffect: 'OPEN',
  orderType: 'MARKET',
  timeInForce: 'DAY',
  brokerName: 'TASTYTRADE',
  quantity: 1,
  status: 'UNKNOWN',
  createdAt: DateTime.now().toIso8601String(),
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

PositionResponse _secondPosition() => const PositionResponse(
  symbol: 'MSFT',
  quantity: 2,
  averageCost: 210,
  currentPrice: 200,
  marketValue: 400,
  unrealizedPnl: -20,
  brokerName: 'TASTYTRADE',
);

PositionResponse _shortPosition() => const PositionResponse(
  symbol: 'SPY',
  quantity: -4,
  averageCost: 585.25,
  currentPrice: 585.25,
  marketValue: -2341,
  unrealizedPnl: 0,
  brokerName: 'TASTYTRADE',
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

class _TestMarketQuotesNotifier extends MarketQuotesNotifier {
  _TestMarketQuotesNotifier({Map<String, MarketQuote>? initialQuotes})
    : _initialQuotes =
          initialQuotes ??
          const {
            'AAPL': MarketQuote(
              symbol: 'AAPL',
              lastPrice: 100,
              bidPrice: 99.9,
              askPrice: 100.1,
            ),
          };

  final Map<String, MarketQuote> _initialQuotes;

  @override
  Future<Map<String, MarketQuote>> build() async => _initialQuotes;

  void updateQuote(MarketQuote quote) {
    state = AsyncData({
      ...?state.valueOrNull,
      quote.symbol.toUpperCase(): quote,
    });
  }
}

class _TradingAdapter implements HttpClientAdapter {
  final List<RequestOptions> requests = [];
  Completer<void>? cancellationGate;
  String orderValidityValue = 'REGULAR';
  bool failCancellations = false;
  bool failReplacements = false;
  bool currentAccountBound = true;
  bool unbindOnNextOrder = false;
  bool emptyCloseAllPreview = false;
  List<Map<String, dynamic>> closeAllConflicts = [];
  bool closeAllConflictCancellationTerminal = true;
  int closeAllPreviewCount = 0;
  Completer<void>? closeAllPreviewGate;
  int accountStatusReads = 0;

  Map<String, dynamic> requestBody(int index) =>
      Map<String, dynamic>.from(requests[index].data as Map);

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    if (options.path == ApiConstants.currentOrderValidity) {
      return ResponseBody.fromString(
        jsonEncode({'data': orderValidityValue}),
        200,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType],
        },
      );
    }
    requests.add(options);
    final gate = cancellationGate;
    if (options.method == 'DELETE' && gate != null) {
      await gate.future;
    }
    if (options.path == ApiConstants.closeAllPositionsPreview) {
      closeAllPreviewCount++;
      await closeAllPreviewGate?.future;
    }
    if (options.path == ApiConstants.currentAccount) {
      accountStatusReads++;
      if (!currentAccountBound) {
        return _resourceNotFoundResponse();
      }
      return ResponseBody.fromString(
        jsonEncode({
          'data': {'id': 1},
        }),
        200,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType],
        },
      );
    }
    if (options.path == ApiConstants.placeOrder &&
        options.method == 'POST' &&
        unbindOnNextOrder) {
      unbindOnNextOrder = false;
      currentAccountBound = false;
      return _resourceNotFoundResponse();
    }
    if (failCancellations && options.method == 'DELETE') {
      return _resourceNotFoundResponse();
    }
    if (failReplacements && options.method == 'PUT') {
      return ResponseBody.fromString(
        jsonEncode({'message': 'mock unavailable'}),
        503,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType],
        },
      );
    }
    if (options.method == 'PUT') {
      return ResponseBody.fromString(
        jsonEncode({'id': 1}),
        200,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType],
        },
      );
    }
    final body = options.data is Map
        ? Map<String, dynamic>.from(options.data as Map)
        : <String, dynamic>{};
    final response = switch (options.path) {
      ApiConstants.closeAllPositionsPreview => {
        'clientOperationId': body['clientOperationId'],
        'snapshotFingerprint': List.filled(64, 'a').join(),
        'conflictFingerprint': List.filled(64, 'b').join(),
        'orders': closeAllPreviewCount == 1 && closeAllConflicts.isNotEmpty
            ? <Map<String, dynamic>>[]
            : emptyCloseAllPreview
            ? <Map<String, dynamic>>[]
            : [
                {
                  'symbol': 'AAPL',
                  'side': 'SELL',
                  'positionEffect': 'CLOSE',
                  'quantity': 10,
                  'orderType': 'MARKET',
                  'timeInForce': 'DAY',
                },
              ],
        'conflicts': closeAllPreviewCount == 1
            ? closeAllConflicts
            : <Map<String, dynamic>>[],
      },
      ApiConstants.closeAllPositionsCancelConflicts => {
        'clientOperationId': body['clientOperationId'],
        'allTerminal': closeAllConflictCancellationTerminal,
        'results': closeAllConflicts
            .map(
              (conflict) => {
                'symbol': conflict['symbol'],
                'side': conflict['side'],
                'quantity': conflict['quantity'],
                'status': closeAllConflictCancellationTerminal
                    ? 'CANCELLED'
                    : 'UNKNOWN',
              },
            )
            .toList(),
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

  ResponseBody _resourceNotFoundResponse() => ResponseBody.fromString(
    jsonEncode({
      'code': 'RESOURCE_NOT_FOUND',
      'message': 'Not found',
      'data': {'fieldErrors': [], 'traceId': 'test'},
    }),
    404,
    headers: {
      Headers.contentTypeHeader: [Headers.jsonContentType],
    },
  );
}
