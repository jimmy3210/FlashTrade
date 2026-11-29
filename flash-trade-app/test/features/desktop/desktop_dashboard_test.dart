import 'dart:convert';

import 'package:flash_trade_app/app.dart';
import 'package:flash_trade_app/core/constants/api_constants.dart';
import 'package:flash_trade_app/features/desktop/desktop_dashboard.dart';
import 'package:flash_trade_app/features/orders/providers/orders_provider.dart';
import 'package:flash_trade_app/features/portfolio/domain/models.dart';
import 'package:flash_trade_app/features/portfolio/providers/portfolio_provider.dart';
import 'package:flash_trade_app/features/trade/data/trade_repository.dart';
import 'package:flash_trade_app/features/trade/providers/trade_provider.dart';
import 'package:flash_trade_app/features/watchlist/providers/watchlist_provider.dart';
import 'package:flash_trade_app/l10n/app_localizations.dart';
import 'package:dio/dio.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

void main() {
  testWidgets('window controls are available from the app root', (
    tester,
  ) async {
    final calls = <String>[];
    var isMaximized = false;
    const windowManagerChannel = MethodChannel('window_manager');
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      windowManagerChannel,
      (call) async {
        calls.add(call.method);
        switch (call.method) {
          case 'isMaximized':
            return isMaximized;
          case 'maximize':
            isMaximized = true;
            return null;
          case 'unmaximize':
            isMaximized = false;
            return null;
        }
        return null;
      },
    );
    addTearDown(
      () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        windowManagerChannel,
        null,
      ),
    );
    const storageChannel = MethodChannel(
      'plugins.it_nomads.com/flutter_secure_storage',
    );
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      storageChannel,
      (_) async => null,
    );
    addTearDown(
      () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        storageChannel,
        null,
      ),
    );

    await tester.pumpWidget(const ProviderScope(child: FlashTradeApp()));
    await tester.pump();

    expect(find.byTooltip('最小化'), findsOneWidget);
    expect(find.byTooltip('最大化'), findsOneWidget);
    expect(find.byTooltip('关闭'), findsOneWidget);
    expect(find.byIcon(Icons.crop_square), findsOneWidget);
    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await mouse.addPointer();
    await mouse.moveTo(tester.getCenter(find.byTooltip('最大化')));
    await tester.pump(const Duration(milliseconds: 300));
    final tooltipRect = tester.getRect(find.text('最大化'));
    expect(tooltipRect.top, greaterThan(34));
    expect(tooltipRect.bottom, lessThan(110));
    await mouse.removePointer();

    await tester.tap(find.byTooltip('最小化'));
    await tester.pump();
    expect(calls, contains('minimize'));

    await tester.tap(find.byTooltip('最大化'));
    await tester.pump();
    expect(calls, contains('maximize'));
    expect(find.byTooltip('恢复'), findsOneWidget);
    expect(find.byIcon(Icons.filter_none), findsOneWidget);

    await tester.tap(find.byTooltip('恢复'));
    await tester.pump();
    expect(calls, contains('unmaximize'));
    expect(find.byTooltip('最大化'), findsOneWidget);
    expect(find.byIcon(Icons.crop_square), findsOneWidget);

    await tester.tap(find.byTooltip('关闭'));
    await tester.pump();
    expect(calls, contains('close'));

    await tester.pump(const Duration(milliseconds: 1500));
    await tester.pump();
    expect(find.byTooltip('最小化'), findsOneWidget);
    expect(find.byTooltip('最大化'), findsOneWidget);
    expect(find.byTooltip('关闭'), findsOneWidget);
  }, variant: const TargetPlatformVariant({TargetPlatform.windows}));

  testWidgets(
    'desktop header has a draggable area without intercepting search input',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 800));
      addTearDown(() => tester.binding.setSurfaceSize(null));

      final calls = <String>[];
      const windowManagerChannel = MethodChannel('window_manager');
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        windowManagerChannel,
        (call) async {
          calls.add(call.method);
          return false;
        },
      );
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          windowManagerChannel,
          null,
        ),
      );

      await tester.pumpWidget(
        MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: const MainShell(
            location: '/home/dashboard',
            child: SizedBox.shrink(),
          ),
        ),
      );
      await tester.pump();

      final dragArea = find.byKey(const Key('desktop-window-drag-area'));
      expect(tester.getSize(dragArea).width, greaterThan(0));
      final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
      await mouse.addPointer();
      await mouse.down(tester.getCenter(dragArea));
      await tester.pump();
      expect(calls, contains('startDragging'));
      await mouse.up();

      final callsBeforeSearch = calls.length;
      await tester.tap(find.byType(TextField));
      expect(calls.length, callsBeforeSearch);
      await mouse.removePointer();
    },
    variant: const TargetPlatformVariant({TargetPlatform.windows}),
  );

  testWidgets('desktop dashboard can navigate to quick trade', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    const windowManagerChannel = MethodChannel('window_manager');
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      windowManagerChannel,
      (call) async => false,
    );
    addTearDown(
      () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        windowManagerChannel,
        null,
      ),
    );

    final router = GoRouter(
      initialLocation: '/home/dashboard',
      routes: [
        GoRoute(
          path: '/home/dashboard',
          builder: (context, state) => MainShell(
            location: state.uri.path,
            child: const SizedBox.shrink(),
          ),
        ),
        GoRoute(
          path: '/home/quick-trade',
          builder: (context, state) =>
              const Scaffold(body: Text('QUICK_TRADE_ROUTE')),
        ),
      ],
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          assetViewProvider.overrideWith((ref) async => []),
          positionsProvider.overrideWith((ref) async => []),
          ordersProvider.overrideWith((ref) async => []),
          portfolioSyncStatusProvider.overrideWith(
            (ref) async => const PortfolioSyncStatusResponse(
              brokerName: 'TASTYTRADE',
              orders: PortfolioSyncState(status: 'NOT_SYNCED'),
              positions: PortfolioSyncState(status: 'NOT_SYNCED'),
            ),
          ),
          watchlistProvider.overrideWith((ref) async => []),
        ],
        child: MaterialApp.router(
          routerConfig: router,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
        ),
      ),
    );
    await tester.pump();

    await tester.tap(find.byIcon(Icons.bolt_outlined).last);
    await tester.pumpAndSettle();

    expect(find.text('QUICK_TRADE_ROUTE'), findsOneWidget);
  });

  testWidgets(
    'close-all requires review confirmation before submitting orders',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 800));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final adapter = _CloseAllAdapter();
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
            assetViewProvider.overrideWith((ref) async => []),
            positionsProvider.overrideWith(
              (ref) async => [
                const PositionResponse(
                  symbol: 'AAPL',
                  quantity: 10,
                  averageCost: 100,
                  currentPrice: 110,
                  marketValue: 1100,
                  unrealizedPnl: 100,
                ),
              ],
            ),
            ordersProvider.overrideWith((ref) async => []),
            portfolioSyncStatusProvider.overrideWith(
              (ref) async => const PortfolioSyncStatusResponse(
                brokerName: 'TASTYTRADE',
                orders: PortfolioSyncState(status: 'NOT_SYNCED'),
                positions: PortfolioSyncState(status: 'NOT_SYNCED'),
              ),
            ),
            watchlistProvider.overrideWith((ref) async => []),
          ],
          child: MaterialApp(
            home: const DesktopDashboard(),
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            locale: const Locale('zh'),
          ),
        ),
      );
      await tester.pumpAndSettle();

      await tester.tap(find.text('一键平仓'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 400));

      expect(adapter.requests, hasLength(1));
      expect(
        adapter.requests.single.path,
        ApiConstants.closeAllPositionsPreview,
      );
      expect(find.text('AAPL · 平仓 SELL 10 · 市价 / DAY'), findsOneWidget);
      expect(find.text('确认提交 1 笔平仓订单'), findsOneWidget);

      await tester.tap(find.text('确认提交 1 笔平仓订单'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 400));

      expect(adapter.requests, hasLength(2));
      expect(adapter.requests.last.path, ApiConstants.closeAllPositions);
      expect(
        adapter.requests.last.data['snapshotFingerprint'],
        List.filled(64, 'a').join(),
      );
      expect(find.textContaining('券商已受理（未确认成交）'), findsOneWidget);
    },
  );
}

class _CloseAllAdapter implements HttpClientAdapter {
  final List<RequestOptions> requests = [];

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requests.add(options);
    final requestData = options.data as Map<String, dynamic>;
    final operationId = requestData['clientOperationId'] as String;
    final response = options.path == ApiConstants.closeAllPositionsPreview
        ? {
            'clientOperationId': operationId,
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
          }
        : {
            'clientOperationId': operationId,
            'allAccepted': true,
            'results': [
              {
                'symbol': 'AAPL',
                'side': 'SELL',
                'positionEffect': 'CLOSE',
                'quantity': 10,
                'status': 'ACCEPTED',
                'externalOrderId': 'external-order-1',
                'message': 'accepted',
              },
            ],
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
