import 'dart:async';
import 'dart:convert';

import 'package:flash_trade_app/app.dart';
import 'package:flash_trade_app/core/constants/app_colors.dart';
import 'package:flash_trade_app/core/constants/api_constants.dart';
import 'package:flash_trade_app/core/network/read_retry.dart';
import 'package:flash_trade_app/features/desktop/desktop_dashboard.dart';
import 'package:flash_trade_app/features/auth/data/auth_repository.dart';
import 'package:flash_trade_app/features/auth/providers/auth_provider.dart';
import 'package:flash_trade_app/features/auth/providers/user_session_provider.dart';
import 'package:flash_trade_app/features/orders/providers/orders_provider.dart';
import 'package:flash_trade_app/features/notifications/data/notification_repository.dart';
import 'package:flash_trade_app/features/notifications/providers/notification_provider.dart';
import 'package:flash_trade_app/features/portfolio/domain/models.dart';
import 'package:flash_trade_app/features/portfolio/providers/portfolio_provider.dart';
import 'package:flash_trade_app/features/trade/data/trade_repository.dart';
import 'package:flash_trade_app/features/trade/domain/current_account_summary.dart';
import 'package:flash_trade_app/features/trade/domain/order_validity_window.dart';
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
  testWidgets('keeps connection notice until backend requests succeed', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(600, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final connectivity = StreamController<bool>.broadcast();
    addTearDown(connectivity.close);

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          networkAvailabilityProvider.overrideWith(
            (ref) => connectivity.stream,
          ),
        ],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: const MainShell(
            location: '/home/dashboard',
            child: SizedBox.shrink(),
          ),
        ),
      ),
    );
    final container = ProviderScope.containerOf(
      tester.element(find.byType(MainShell)),
      listen: false,
    );
    final networkSubscription = container.listen(
      networkAvailabilityProvider,
      (_, _) {},
    );
    addTearDown(networkSubscription.close);
    container.read(connectionNoticeProvider.notifier).state =
        ConnectionNotice.serverUnavailable;
    await tester.pump();
    expect(find.text('仍无法连接服务器，请检查网络或联系管理员。'), findsOneWidget);

    await tester.pump(const Duration(minutes: 1));
    expect(find.text('仍无法连接服务器，请检查网络或联系管理员。'), findsOneWidget);
    expect(find.byType(SnackBar), findsNothing);

    connectivity.add(false);
    await tester.pumpAndSettle();
    expect(container.read(networkAvailabilityProvider).valueOrNull, isFalse);
    expect(find.text('仍无法连接服务器，请检查网络或联系管理员。'), findsOneWidget);
    expect(find.text('未检测到网络连接，请连接网络后重试。'), findsNothing);

    connectivity.add(true);
    await tester.pumpAndSettle();

    expect(find.text('仍无法连接服务器，请检查网络或联系管理员。'), findsOneWidget);

    container.read(connectionNoticeProvider.notifier).state = null;
    await tester.pump();
    expect(find.text('仍无法连接服务器，请检查网络或联系管理员。'), findsNothing);
    expect(tester.takeException(), isNull);
  });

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

    final theme = tester.widget<MaterialApp>(find.byType(MaterialApp)).theme!;
    expect(
      (theme.cardTheme.shape! as RoundedRectangleBorder).borderRadius,
      BorderRadius.circular(5),
    );
    expect(
      (theme.inputDecorationTheme.border! as OutlineInputBorder).borderRadius,
      BorderRadius.circular(4),
    );
    expect(theme.inputDecorationTheme.fillColor, AppColors.inputBackground);
    expect(
      (theme.inputDecorationTheme.disabledBorder! as OutlineInputBorder)
          .borderSide
          .color,
      AppColors.disabledInputBorder,
    );
    expect(find.byTooltip('最小化'), findsOneWidget);
    expect(find.byTooltip('最大化'), findsOneWidget);
    expect(find.byTooltip('关闭'), findsOneWidget);
    expect(find.byIcon(Icons.crop_square), findsOneWidget);
    final closeButton = find.byTooltip('关闭');
    final closeIcon = find.descendant(
      of: closeButton,
      matching: find.byIcon(Icons.close),
    );
    final closeBackground = find.byKey(const ValueKey('window-control-关闭'));
    expect(tester.widget<Icon>(closeIcon).color, AppColors.textSecondary);
    expect(
      (tester.widget<AnimatedContainer>(closeBackground).decoration!
              as BoxDecoration)
          .color,
      Colors.transparent,
    );

    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await mouse.addPointer();
    await mouse.moveTo(tester.getCenter(find.byTooltip('最大化')));
    await tester.pump(const Duration(milliseconds: 300));
    final tooltipRect = tester.getRect(find.text('最大化'));
    expect(tooltipRect.top, greaterThan(34));
    expect(tooltipRect.bottom, lessThan(110));
    await mouse.moveTo(tester.getCenter(closeButton));
    await tester.pump(const Duration(milliseconds: 150));
    expect(tester.widget<Icon>(closeIcon).color, AppColors.textPrimary);
    expect(
      (tester.widget<AnimatedContainer>(closeBackground).decoration!
              as BoxDecoration)
          .color,
      AppColors.loss,
    );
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

  testWidgets('does not treat DAY validity as an open market status', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    const windowManagerChannel = MethodChannel('window_manager');
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      windowManagerChannel,
      (_) async => false,
    );
    addTearDown(
      () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        windowManagerChannel,
        null,
      ),
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          activeUsernameProvider.overrideWith((ref) => 'test-trader'),
          currentAccountBoundProvider.overrideWith((ref) async => true),
          currentAccountSummaryUpdatesProvider.overrideWith((ref) {}),
          currentAccountSummaryProvider.overrideWith(
            (ref) async => const CurrentAccountSummary(
              cashBalance: null,
              buyingPower: null,
            ),
          ),
          currentOrderValidityWindowProvider.overrideWith(
            (ref) async => OrderValidityWindow.day,
          ),
          currentProfileProvider.overrideWith(
            (ref) async => const TraderProfile(
              userId: 'test-trader',
              username: 'test-trader',
            ),
          ),
          notificationRepositoryProvider.overrideWithValue(
            _FakeNotificationRepository(),
          ),
        ],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: const MainShell(
            location: '/home/dashboard',
            child: SizedBox.shrink(),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final headerStatus = find.byKey(const ValueKey('desktop-header-status'));
    expect(
      find.descendant(of: headerStatus, matching: find.text('未知')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: headerStatus, matching: find.text('盘中')),
      findsNothing,
    );
  });

  testWidgets(
    'desktop header uses available space for dragging without stock search',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 800));
      addTearDown(() => tester.binding.setSurfaceSize(null));

      final calls = <String>[];
      var accountSummary = const CurrentAccountSummary(
        cashBalance: 12345.6,
        buyingPower: 65432.1,
      );
      var accountSummaryFails = false;
      var marketWindowFails = false;
      var marketWindow = OrderValidityWindow.regular;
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
        ProviderScope(
          overrides: [
            activeUsernameProvider.overrideWith((ref) => 'test-trader'),
            currentAccountBoundProvider.overrideWith((ref) async => true),
            currentAccountSummaryUpdatesProvider.overrideWith((ref) {}),
            currentAccountSummaryProvider.overrideWith((ref) async {
              if (accountSummaryFails) throw StateError('summary unavailable');
              return accountSummary;
            }),
            currentOrderValidityWindowProvider.overrideWith((ref) async {
              if (marketWindowFails) throw StateError('market unavailable');
              return marketWindow;
            }),
            currentProfileProvider.overrideWith(
              (ref) async => const TraderProfile(
                userId: 'test-trader',
                username: 'test-trader',
              ),
            ),
            notificationRepositoryProvider.overrideWithValue(
              _FakeNotificationRepository(),
            ),
          ],
          child: MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            locale: const Locale('zh'),
            home: const MainShell(
              location: '/home/dashboard',
              child: SizedBox.shrink(),
            ),
          ),
        ),
      );
      await tester.pump();

      final headerStatus = find.byKey(const ValueKey('desktop-header-status'));
      final headerStatusDecoration =
          tester.widget<Container>(headerStatus).decoration! as BoxDecoration;
      expect(headerStatusDecoration.borderRadius, BorderRadius.circular(4));
      final marketLabel = find.descendant(
        of: headerStatus,
        matching: find.text('市场'),
      );
      expect(tester.widget<Text>(marketLabel).style?.fontSize, 12);
      expect(tester.widget<Text>(marketLabel).style?.color, AppColors.market);
      final buyingPowerLabel = find.descendant(
        of: headerStatus,
        matching: find.text('购买力'),
      );
      final cashLabel = find.descendant(
        of: headerStatus,
        matching: find.text('现金'),
      );
      expect(
        tester.widget<Text>(buyingPowerLabel).style?.color,
        AppColors.accent,
      );
      expect(tester.widget<Text>(cashLabel).style?.color, AppColors.gain);
      final notificationsButton = find
          .ancestor(
            of: find.byIcon(Icons.notifications_outlined),
            matching: find.byType(IconButton),
          )
          .first;
      final refreshButton = find
          .ancestor(
            of: find.byIcon(Icons.refresh),
            matching: find.byType(IconButton),
          )
          .first;
      expect(tester.getSize(notificationsButton), const Size(34, 34));
      expect(tester.getSize(refreshButton), const Size(34, 34));
      final headerValues = tester
          .widgetList<Text>(
            find.descendant(of: headerStatus, matching: find.byType(Text)),
          )
          .where((text) => text.style?.fontSize == 14)
          .toList();
      expect(headerValues.map((text) => text.data), [
        '盘中',
        '65,432.10',
        '12,345.60',
      ]);
      expect(headerValues[0].style?.color, AppColors.gain);
      expect(headerValues[1].style?.color, AppColors.accent);
      expect(headerValues[2].style?.color, AppColors.gain);
      final buyingPowerCard = tester.widget<Container>(
        find.byKey(const ValueKey('desktop-header-buying-power')),
      );
      final buyingPowerCardDecoration =
          buyingPowerCard.decoration! as BoxDecoration;
      expect(
        buyingPowerCardDecoration.color,
        AppColors.accent.withValues(alpha: 0.1),
      );
      final cashCard = tester.widget<Container>(
        find.byKey(const ValueKey('desktop-header-cash')),
      );
      final cashCardDecoration = cashCard.decoration! as BoxDecoration;
      expect(cashCardDecoration.color, AppColors.gain.withValues(alpha: 0.1));
      final marketCard = find.byKey(const ValueKey('desktop-header-market'));
      expect(
        tester.getSize(marketCard),
        tester.getSize(
          find.byKey(const ValueKey('desktop-header-buying-power')),
        ),
      );
      expect(
        tester.getSize(marketCard),
        tester.getSize(find.byKey(const ValueKey('desktop-header-cash'))),
      );
      final marketCardDecoration =
          tester.widget<Container>(marketCard).decoration! as BoxDecoration;
      expect(
        marketCardDecoration.color,
        AppColors.market.withValues(alpha: 0.1),
      );

      accountSummary = const CurrentAccountSummary(
        cashBalance: null,
        buyingPower: null,
      );
      await tester.tap(refreshButton);
      await tester.pumpAndSettle();
      final unavailableValues = tester
          .widgetList<Text>(
            find.descendant(of: headerStatus, matching: find.byType(Text)),
          )
          .where((text) => text.style?.fontSize == 14)
          .toList();
      expect(unavailableValues.map((text) => text.data), ['盘中']);
      expect(find.text('购买力'), findsOneWidget);
      expect(find.text('现金'), findsOneWidget);

      accountSummary = const CurrentAccountSummary(
        cashBalance: null,
        buyingPower: null,
        syncStatus: 'RUNNING',
        isStale: true,
      );
      await tester.tap(refreshButton);
      await tester.pumpAndSettle();
      final syncingValues = tester
          .widgetList<Text>(
            find.descendant(of: headerStatus, matching: find.byType(Text)),
          )
          .where((text) => text.style?.fontSize == 14)
          .toList();
      expect(syncingValues.map((text) => text.data), ['盘中']);
      expect(
        find.descendant(of: headerStatus, matching: find.text('同步中')),
        findsNothing,
      );

      accountSummary = CurrentAccountSummary(
        cashBalance: 12345.6,
        buyingPower: 65432.1,
        lastUpdatedAt: DateTime(2026, 12, 13, 9, 45),
        syncStatus: 'FAILED',
        isStale: true,
        sourceEnvironment: 'LIVE',
      );
      await tester.tap(refreshButton);
      await tester.pumpAndSettle();
      expect(find.text('· 延迟'), findsNothing);
      expect(
        find.byTooltip('数据延迟，显示最近一次成功同步\n最近同步 09:45:00\n券商生产账户数据'),
        findsNWidgets(2),
      );

      marketWindow = OrderValidityWindow.unavailable;
      await tester.tap(refreshButton);
      await tester.pumpAndSettle();
      expect(
        find.descendant(of: headerStatus, matching: find.text('休市')),
        findsOneWidget,
      );

      accountSummaryFails = true;
      marketWindowFails = true;
      await tester.tap(refreshButton);
      await tester.pumpAndSettle();
      final failedValues = tester
          .widgetList<Text>(
            find.descendant(of: headerStatus, matching: find.byType(Text)),
          )
          .where((text) => text.style?.fontSize == 14)
          .toList();
      expect(failedValues, isEmpty);
      expect(
        find.descendant(of: headerStatus, matching: find.text('不可用')),
        findsNothing,
      );
      expect(
        find.descendant(of: headerStatus, matching: find.text('同步中')),
        findsNothing,
      );

      expect(find.text('test-trader'), findsOneWidget);
      expect(find.byKey(const ValueKey('desktop-user-mascot')), findsOneWidget);
      expect(find.byIcon(Icons.account_circle_outlined), findsNothing);
      final usernameBadge = tester.widget<Container>(
        find.byKey(const ValueKey('desktop-username-badge')),
      );
      final usernameBadgeDecoration =
          usernameBadge.decoration! as BoxDecoration;
      expect(
        usernameBadgeDecoration.color,
        AppColors.accent.withValues(alpha: 0.12),
      );

      final dragArea = find.byKey(const Key('desktop-window-drag-area'));
      expect(tester.getSize(dragArea).width, greaterThan(0));
      expect(find.text('搜索股票代码'), findsNothing);
      final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
      await mouse.addPointer();
      await mouse.down(tester.getCenter(dragArea));
      await tester.pump();
      expect(calls, contains('startDragging'));
      await mouse.up();

      await mouse.removePointer();

      await tester.tap(find.byTooltip('消息通知'));
      await tester.pumpAndSettle();

      expect(find.byType(Dialog), findsOneWidget);
      expect(find.text('交易风险提醒'), findsNWidgets(2));
      expect(find.text('请核对当前订单状态。'), findsNWidgets(2));
      expect(find.byTooltip('关闭通知'), findsOneWidget);
    },
    variant: const TargetPlatformVariant({TargetPlatform.windows}),
  );

  testWidgets(
    'desktop sidebar moves settings above logout and refreshes data',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 800));
      addTearDown(() => tester.binding.setSurfaceSize(null));

      var orderReads = 0;
      var positionReads = 0;
      var accountReads = 0;
      var watchlistReads = 0;
      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            activeUsernameProvider.overrideWith((ref) => 'test-trader'),
            ordersProvider.overrideWith((ref) async {
              await ref.watch(currentAccountBoundProvider.future);
              orderReads++;
              return [];
            }),
            positionsProvider.overrideWith((ref) async {
              await ref.watch(currentAccountBoundProvider.future);
              positionReads++;
              return [];
            }),
            currentAccountBoundProvider.overrideWith((ref) async {
              accountReads++;
              return true;
            }),
            watchlistProvider.overrideWith((ref) async {
              watchlistReads++;
              return [];
            }),
          ],
          child: MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            locale: const Locale('zh'),
            home: MainShell(
              location: '/home/dashboard',
              child: Consumer(
                builder: (context, ref, _) {
                  final orders = ref.watch(ordersProvider);
                  final positions = ref.watch(positionsProvider);
                  final accountStatus = ref.watch(currentAccountBoundProvider);
                  final watchlist = ref.watch(watchlistProvider);
                  final isLoading =
                      orders.isLoading ||
                      positions.isLoading ||
                      accountStatus.isLoading ||
                      watchlist.isLoading;
                  return SizedBox(key: ValueKey(isLoading));
                },
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.byTooltip('设置'), findsOneWidget);
      expect(find.byTooltip('刷新'), findsOneWidget);
      expect(
        tester.getCenter(find.byTooltip('设置')).dy,
        lessThan(tester.getCenter(find.byIcon(Icons.logout)).dy),
      );
      expect(orderReads, 1);
      expect(positionReads, 1);
      expect(accountReads, 1);
      expect(watchlistReads, 1);

      await tester.tap(find.byTooltip('刷新'));
      await tester.pumpAndSettle();

      expect(orderReads, 2);
      expect(positionReads, 2);
      expect(accountReads, 2);
      expect(watchlistReads, 2);
    },
  );

  testWidgets('refresh while unbound only rechecks account binding', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    var accountReads = 0;
    var orderReads = 0;
    var positionReads = 0;

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          currentAccountBoundProvider.overrideWith((ref) async {
            accountReads++;
            return false;
          }),
          ordersProvider.overrideWith((ref) async {
            orderReads++;
            return [];
          }),
          positionsProvider.overrideWith((ref) async {
            positionReads++;
            return [];
          }),
        ],
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: MainShell(
            location: '/home/dashboard',
            child: Consumer(
              builder: (context, ref, _) {
                ref.watch(currentAccountBoundProvider);
                return const SizedBox.shrink();
              },
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(accountReads, 1);
    await tester.tap(find.byTooltip('刷新'));
    await tester.pumpAndSettle();

    expect(accountReads, 2);
    expect(orderReads, 0);
    expect(positionReads, 0);
    expect(tester.takeException(), isNull);
  });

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
          builder: (context, state) => MainShell(
            location: state.uri.path,
            child: const Scaffold(body: Text('QUICK_TRADE_ROUTE')),
          ),
        ),
      ],
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          activeUsernameProvider.overrideWith((ref) => 'test-trader'),
          currentProfileProvider.overrideWith(
            (ref) async => const TraderProfile(
              userId: 'test-trader',
              username: 'test-trader',
            ),
          ),
          notificationRepositoryProvider.overrideWithValue(
            _FakeNotificationRepository(),
          ),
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

    await tester.tap(find.byTooltip('设置'));
    await tester.pumpAndSettle();

    expect(find.byType(Dialog), findsOneWidget);
    expect(find.byTooltip('关闭设置'), findsOneWidget);
  });

  testWidgets('keeps data panel titles without empty-state indicators', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          activeUsernameProvider.overrideWith((ref) => 'test-trader'),
          currentAccountBoundProvider.overrideWith((ref) async => true),
          positionsProvider.overrideWith((ref) async => []),
          ordersProvider.overrideWith((ref) async => []),
          portfolioSyncStatusProvider.overrideWith(
            (ref) async => const PortfolioSyncStatusResponse(
              brokerName: 'TASTYTRADE',
              orders: PortfolioSyncState(status: 'FAILED'),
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

    expect(find.text('订单'), findsWidgets);
    expect(find.textContaining('同步失败'), findsNothing);
    expect(find.text('暂无持仓'), findsNothing);
    expect(find.text('暂无未完成订单'), findsNothing);
    expect(find.text('暂无订单'), findsNothing);
    expect(find.text('暂无自选股'), findsNothing);
    expect(find.text('行情图表数据尚未接入'), findsNothing);
    expect(find.byType(CircularProgressIndicator), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'shows unavailable server status without fabricated market data',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 800));
      addTearDown(() => tester.binding.setSurfaceSize(null));

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            currentAccountBoundProvider.overrideWith((ref) async {
              throw StateError('offline');
            }),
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

      expect(find.text('指数行情暂无数据'), findsOneWidget);
      expect(find.text('仍无法连接服务器，请检查网络或联系管理员。'), findsOneWidget);
      expect(find.text('已连接'), findsNothing);
      expect(find.text('34,620'), findsNothing);
      expect(find.text('4,215'), findsNothing);
      expect(find.text('13,888'), findsNothing);
      expect(find.textContaining('数据更新时间'), findsNothing);
      expect(tester.takeException(), isNull);
    },
  );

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
            currentAccountBoundProvider.overrideWith((ref) async => true),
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
      expect(find.textContaining('已受理（未确认成交）'), findsOneWidget);
    },
  );
}

class _FakeNotificationRepository extends NotificationRepository {
  _FakeNotificationRepository() : super(Dio());

  @override
  Future<NotificationInbox> getInbox() async => NotificationInbox(
    items: [
      UserNotification(
        id: 1,
        title: '交易风险提醒',
        content: '请核对当前订单状态。',
        deliveredAt: DateTime(2026, 11, 30, 12),
        readAt: null,
      ),
    ],
    unreadCount: 1,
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
