import 'package:dio/dio.dart';
import 'package:flash_trade_app/features/auth/data/auth_repository.dart';
import 'package:flash_trade_app/features/auth/providers/auth_provider.dart';
import 'package:flash_trade_app/features/settings/presentation/settings_screen.dart';
import 'package:flash_trade_app/l10n/app_localizations.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  Widget createApp() => ProviderScope(
    overrides: [
      currentProfileProvider.overrideWith(
        (ref) async =>
            const TraderProfile(userId: 'trader-login-id', username: '交易用户'),
      ),
    ],
    child: const MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: Locale('zh'),
      home: SettingsDialog(),
    ),
  );

  testWidgets('password form validates required fields before submission', (
    tester,
  ) async {
    await tester.pumpWidget(createApp());

    await tester.pumpAndSettle();

    expect(find.byType(TextFormField), findsOneWidget);
    await tester.tap(find.text('修改密码'));
    await tester.pumpAndSettle();

    expect(find.byType(TextFormField), findsNWidgets(3));
    await tester.ensureVisible(find.text('保存新密码'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('保存新密码'));
    await tester.pumpAndSettle();

    expect(find.text('请输入当前密码。'), findsOneWidget);
    expect(find.text('请输入新密码。'), findsOneWidget);
    expect(find.text('请再次输入新密码。'), findsOneWidget);
  });

  testWidgets('profile shows an editable username without internal login ID', (
    tester,
  ) async {
    await tester.pumpWidget(createApp());
    await tester.pumpAndSettle();

    expect(find.byType(TextFormField), findsOneWidget);
    expect(find.text('交易用户'), findsOneWidget);
    expect(find.text('用户名'), findsOneWidget);
    expect(find.text('trader-login-id'), findsNothing);
    expect(find.text('登录 ID'), findsNothing);
    expect(find.textContaining('不可修改'), findsNothing);
  });

  testWidgets('password form rejects mismatched confirmation', (tester) async {
    await tester.pumpWidget(createApp());
    await tester.pumpAndSettle();

    await tester.tap(find.text('修改密码'));
    await tester.pumpAndSettle();

    final fields = find.byType(TextFormField);
    await tester.ensureVisible(fields.at(0));
    await tester.enterText(fields.at(0), 'old-password');
    await tester.ensureVisible(fields.at(1));
    await tester.enterText(fields.at(1), 'new-password');
    await tester.ensureVisible(fields.at(2));
    await tester.enterText(fields.at(2), 'different-password');
    await tester.ensureVisible(find.text('保存新密码'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('保存新密码'));
    await tester.pumpAndSettle();

    expect(find.text('两次输入的新密码不一致。'), findsOneWidget);
  });

  testWidgets('profile load error leaves only the section title', (
    tester,
  ) async {
    final requestOptions = RequestOptions(path: '/api/v1/auth/profile');
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          currentProfileProvider.overrideWith((ref) async {
            throw DioException(
              requestOptions: requestOptions,
              response: Response(
                requestOptions: requestOptions,
                statusCode: 404,
              ),
            );
          }),
        ],
        child: const MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: Locale('zh'),
          home: SettingsDialog(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('用户信息'), findsNWidgets(2));
    expect(find.text('无法加载用户资料，请检查网络后重试。'), findsNothing);
    expect(find.text('重试'), findsNothing);
    expect(find.textContaining('HTTP'), findsNothing);
    expect(find.textContaining('traceId'), findsNothing);
    expect(find.textContaining('code='), findsNothing);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });
}
