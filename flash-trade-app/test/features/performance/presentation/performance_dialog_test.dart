import 'package:flash_trade_app/features/performance/domain/models.dart';
import 'package:flash_trade_app/features/performance/presentation/performance_dialog.dart';
import 'package:flash_trade_app/features/performance/providers/performance_provider.dart';
import 'package:flash_trade_app/l10n/app_localizations.dart';
import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('shows a three-month snapshot overview and trend', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(824, 473));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final now = DateTime.now();
    await tester.pumpWidget(_createApp(now));
    await tester.pumpAndSettle();

    expect(find.text('业绩一览'), findsOneWidget);
    expect(find.textContaining('最近3个月'), findsWidgets);
    expect(find.text('+1,234.50'), findsWidgets);
    expect(find.text('月末总盈亏走势'), findsOneWidget);
    expect(find.text('快照天数'), findsOneWidget);
    expect(find.byType(BarChart), findsOneWidget);
    expect(find.byType(DropdownButton<int>), findsNothing);
  });

  testWidgets('shows an explicit empty state when all months are empty', (
    tester,
  ) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          performanceRangeProvider.overrideWith(
            (ref, monthsAgo) async =>
                _report(DateTime.now(), monthsAgo, snapshots: const []),
          ),
        ],
        child: const MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: Locale('zh'),
          home: PerformanceDialog(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('最近三个月暂无业绩数据。'), findsOneWidget);
    expect(find.byType(BarChart), findsNothing);
  });

  testWidgets('shows a safe error state with a retry action', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          performanceRangeProvider.overrideWith(
            (ref, monthsAgo) async =>
                throw StateError('internal query details'),
          ),
        ],
        child: const MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: Locale('zh'),
          home: PerformanceDialog(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('业绩数据加载失败，请稍后重试。'), findsOneWidget);
    expect(find.textContaining('internal query details'), findsNothing);
    expect(find.text('刷新业绩'), findsOneWidget);
  });
}

Widget _createApp(DateTime now) {
  return ProviderScope(
    overrides: [
      performanceRangeProvider.overrideWith(
        (ref, monthsAgo) async => _report(now, monthsAgo),
      ),
    ],
    child: const MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: Locale('zh'),
      home: PerformanceDialog(),
    ),
  );
}

PerformanceReport _report(
  DateTime now,
  int monthsAgo, {
  List<DailyPnlSnapshot>? snapshots,
}) {
  final month = DateTime(now.year, now.month - monthsAgo);
  return PerformanceReport(
    from: month,
    to: DateTime(month.year, month.month + 1, 0),
    dailySnapshots:
        snapshots ??
        [
          DailyPnlSnapshot(
            snapshotDate: DateTime(month.year, month.month, 20),
            totalPnl: monthsAgo == 0 ? 1234.5 : -500.0 * monthsAgo,
            totalRealizedPnl: monthsAgo == 0 ? 700 : 200.0 * monthsAgo,
            totalMarketValue: monthsAgo == 0 ? 12000 : 9000.0 * monthsAgo,
          ),
        ],
  );
}
