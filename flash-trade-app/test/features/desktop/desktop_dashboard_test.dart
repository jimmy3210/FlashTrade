import 'package:flash_trade_app/app.dart';
import 'package:flash_trade_app/features/orders/providers/orders_provider.dart';
import 'package:flash_trade_app/features/portfolio/providers/portfolio_provider.dart';
import 'package:flash_trade_app/features/watchlist/providers/watchlist_provider.dart';
import 'package:flash_trade_app/l10n/app_localizations.dart';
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
}
