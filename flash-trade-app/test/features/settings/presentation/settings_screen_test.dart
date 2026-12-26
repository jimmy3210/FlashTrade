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

  Widget createApp({
    Future<void> Function()? onLogout,
    String userId = 'trader-login-id',
  }) => ProviderScope(
    overrides: [
      currentProfileProvider.overrideWith(
        (ref) async => TraderProfile(userId: userId, username: '交易用户'),
      ),
    ],
    child: MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: Locale('zh'),
      home: SettingsDialog(onLogout: onLogout ?? _noLogout),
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

  testWidgets('profile shows only the editable display name', (tester) async {
    await tester.binding.setSurfaceSize(const Size(900, 600));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    await tester.pumpWidget(createApp());
    await tester.pumpAndSettle();

    expect(find.byType(TextFormField), findsOneWidget);
    expect(find.text('交易用户'), findsWidgets);
    expect(find.text('用户名'), findsNothing);
    expect(find.text('trader-login-id'), findsNothing);
    expect(find.text('账户 ID:'), findsNothing);
    expect(find.text('交易账户'), findsNothing);
    expect(find.text('当前会话'), findsOneWidget);
    expect(find.text('已登录'), findsOneWidget);
  });

  testWidgets('profile offers current-session logout', (tester) async {
    var logoutRequested = false;
    await tester.pumpWidget(
      createApp(
        onLogout: () async {
          logoutRequested = true;
        },
      ),
    );
    await tester.pumpAndSettle();

    await tester.ensureVisible(find.text('退出登录'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('退出登录'));
    await tester.pumpAndSettle();

    expect(logoutRequested, isTrue);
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

  testWidgets('password form rejects a password containing the login ID', (
    tester,
  ) async {
    await tester.pumpWidget(createApp());
    await tester.pumpAndSettle();

    await tester.tap(find.text('修改密码'));
    await tester.pumpAndSettle();

    final fields = find.byType(TextFormField);
    await tester.ensureVisible(fields.at(0));
    await tester.enterText(fields.at(0), 'Old-password1!');
    await tester.ensureVisible(fields.at(1));
    await tester.enterText(fields.at(1), 'Strong-TRADER-LOGIN-ID-91!');
    await tester.ensureVisible(fields.at(2));
    await tester.enterText(fields.at(2), 'Strong-TRADER-LOGIN-ID-91!');
    await tester.ensureVisible(find.text('保存新密码'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('保存新密码'));
    await tester.pumpAndSettle();

    expect(
      find.text('密码不能与用户名或登录 ID 相同；长度至少 4 位的完整用户名或登录 ID 不能出现在密码中。'),
      findsOneWidget,
    );
  });

  testWidgets('allows a short login ID as part of a password', (tester) async {
    await tester.pumpWidget(createApp(userId: 'xy'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('修改密码'));
    await tester.pumpAndSettle();

    final fields = find.byType(TextFormField);
    const password = 'Strong-XY-password-91!';
    await tester.ensureVisible(fields.at(0));
    await tester.enterText(fields.at(0), password);
    await tester.ensureVisible(fields.at(1));
    await tester.enterText(fields.at(1), password);
    await tester.ensureVisible(fields.at(2));
    await tester.enterText(fields.at(2), password);
    await tester.ensureVisible(find.text('保存新密码'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('保存新密码'));
    await tester.pumpAndSettle();

    expect(find.text('新密码不能与当前密码相同。'), findsOneWidget);
    expect(
      find.text('密码不能与用户名或登录 ID 相同；长度至少 4 位的完整用户名或登录 ID 不能出现在密码中。'),
      findsNothing,
    );
  });

  testWidgets('profile load error shows a retry action', (tester) async {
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
          home: SettingsDialog(onLogout: _noLogout),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('用户信息'), findsOneWidget);
    expect(find.text('无法加载用户资料，请检查网络后重试。'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
    expect(find.textContaining('HTTP'), findsNothing);
    expect(find.textContaining('traceId'), findsNothing);
    expect(find.textContaining('code='), findsNothing);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });
}

Future<void> _noLogout() async {}
