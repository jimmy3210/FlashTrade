import 'package:flash_trade_app/features/performance/domain/models.dart';
import 'package:flash_trade_app/features/performance/presentation/performance_dialog.dart';
import 'package:flash_trade_app/features/performance/providers/performance_provider.dart';
import 'package:flash_trade_app/l10n/app_localizations.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('defaults to this month and exposes only three months', (
    tester,
  ) async {
    final now = DateTime.now();
    final report = PerformanceReport(
      from: DateTime(now.year, now.month),
      to: DateTime(now.year, now.month, now.day),
      dailySnapshots: [
        DailyPnlSnapshot(
          snapshotDate: DateTime(now.year, now.month, 1),
          totalPnl: 1234.5,
          totalRealizedPnl: 700,
          totalMarketValue: 12000,
        ),
      ],
    );

    await tester.pumpWidget(_createApp(report));
    await tester.pumpAndSettle();

    final monthPicker = tester.widget<DropdownButton<int>>(
      find.byType(DropdownButton<int>),
    );
    expect(monthPicker.value, 0);
    expect(monthPicker.items, hasLength(3));
    expect(find.text('业绩查询'), findsOneWidget);
    expect(find.text('+1,234.50'), findsOneWidget);
  });

  testWidgets('shows only the report title when the selected month is empty', (
    tester,
  ) async {
    await tester.pumpWidget(
      _createApp(
        PerformanceReport(
          from: DateTime(2026, 12, 1),
          to: DateTime(2026, 12, 1),
          dailySnapshots: const [],
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('业绩查询'), findsOneWidget);
    expect(find.text('所选月份暂无业绩数据。'), findsNothing);
    expect(find.text('日期'), findsNothing);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });

  testWidgets('shows only the report title when loading fails', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          performanceRangeProvider.overrideWith(
            (ref, month) async => throw StateError('internal query details'),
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

    expect(find.text('业绩查询'), findsOneWidget);
    expect(find.text('业绩数据加载失败，请稍后重试。'), findsNothing);
    expect(find.textContaining('internal query details'), findsNothing);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });
}

Widget _createApp(PerformanceReport report) {
  return ProviderScope(
    overrides: [
      performanceRangeProvider.overrideWith((ref, month) async => report),
    ],
    child: const MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: Locale('zh'),
      home: PerformanceDialog(),
    ),
  );
}
