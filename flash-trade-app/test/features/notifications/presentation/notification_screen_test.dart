import 'package:dio/dio.dart';
import 'package:flash_trade_app/features/notifications/data/notification_repository.dart';
import 'package:flash_trade_app/features/notifications/presentation/notification_screen.dart';
import 'package:flash_trade_app/features/notifications/providers/notification_provider.dart';
import 'package:flash_trade_app/l10n/app_localizations.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('empty inbox shows only the notification title row', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          notificationRepositoryProvider.overrideWithValue(
            _EmptyNotificationRepository(),
          ),
        ],
        child: const MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: Locale('zh'),
          home: NotificationDialog(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('消息通知'), findsOneWidget);
    expect(find.text('仅显示最近 7 天的通知。'), findsNothing);
    expect(find.text('最近 7 天没有通知。'), findsNothing);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });
}

class _EmptyNotificationRepository extends NotificationRepository {
  _EmptyNotificationRepository() : super(Dio());

  @override
  Future<NotificationInbox> getInbox() async =>
      const NotificationInbox(items: [], unreadCount: 0);
}
