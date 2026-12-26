import 'package:dio/dio.dart';
import 'package:flash_trade_app/features/notifications/data/notification_repository.dart';
import 'package:flash_trade_app/features/notifications/presentation/notification_screen.dart';
import 'package:flash_trade_app/features/notifications/providers/notification_provider.dart';
import 'package:flash_trade_app/l10n/app_localizations.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('older inbox records without a type remain campaign notifications', () {
    final notification = UserNotification.fromJson({
      'id': 1,
      'title': 'Regular notification',
      'content': 'Regular content',
      'deliveredAt': '2026-12-20T20:36:00Z',
      'readAt': null,
    });

    expect(notification.type, NotificationType.campaign);
  });

  testWidgets('empty inbox shows an explicit empty state', (tester) async {
    await tester.binding.setSurfaceSize(const Size(942, 600));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(_createApp(_MemoryNotificationRepository.empty()));
    await tester.pumpAndSettle();

    expect(find.text('消息通知'), findsOneWidget);
    expect(find.text('最近 7 天没有通知。'), findsOneWidget);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });

  testWidgets('shows unread count and a single-column notification feed', (
    tester,
  ) async {
    final repository = _MemoryNotificationRepository.withUnread();
    await tester.pumpWidget(_createApp(repository));
    await tester.pumpAndSettle();

    expect(find.text('消息通知'), findsOneWidget);
    expect(find.text('1 未读'), findsOneWidget);
    expect(find.text('限价买入已成交'), findsOneWidget);
    expect(find.text('5 股 @ 339.55 USD，成交金额 \$1,697.75'), findsOneWidget);
    expect(find.byType(VerticalDivider), findsNothing);
    expect(find.text('订单成交'), findsNothing);
  });

  testWidgets('opens notification details and marks it read on request', (
    tester,
  ) async {
    final repository = _MemoryNotificationRepository.withUnread();
    await tester.pumpWidget(_createApp(repository));
    await tester.pumpAndSettle();

    await tester.tap(find.text('限价买入已成交'));
    await tester.pumpAndSettle();

    expect(find.text('标记已读'), findsOneWidget);
    await tester.tap(find.text('标记已读'));
    await tester.pumpAndSettle();

    expect(repository.markedReadId, 17);
    expect(find.text('1 未读'), findsNothing);
    expect(find.text('限价买入已成交'), findsOneWidget);
  });

  testWidgets('localizes broker incident notices without provider details', (
    tester,
  ) async {
    final outage = UserNotification(
      id: 21,
      title: 'TASTYTRADE LIVE account-123',
      content: 'provider error 503',
      type: NotificationType.brokerApiUnavailable,
      deliveredAt: DateTime(2026, 12, 20, 20, 36),
      readAt: null,
    );
    final recovered = UserNotification(
      id: 22,
      title: 'TASTYTRADE LIVE account-123',
      content: 'provider recovered',
      type: NotificationType.brokerApiRecovered,
      deliveredAt: DateTime(2026, 12, 20, 20, 37),
      readAt: null,
    );
    final repository = _MemoryNotificationRepository(
      NotificationInbox(items: [outage, recovered], unreadCount: 2),
    );
    await tester.pumpWidget(_createApp(repository));
    await tester.pumpAndSettle();

    expect(find.text('服务暂时不可用'), findsOneWidget);
    expect(find.text('服务已恢复'), findsOneWidget);
    expect(find.textContaining('TASTYTRADE'), findsNothing);
    expect(find.textContaining('LIVE'), findsNothing);
    expect(find.textContaining('account-123'), findsNothing);
    expect(find.textContaining('503'), findsNothing);
  });
}

Widget _createApp(NotificationRepository repository) {
  return ProviderScope(
    overrides: [notificationRepositoryProvider.overrideWithValue(repository)],
    child: const MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: Locale('zh'),
      home: NotificationDialog(),
    ),
  );
}

class _MemoryNotificationRepository extends NotificationRepository {
  _MemoryNotificationRepository(this.inbox) : super(Dio());

  factory _MemoryNotificationRepository.empty() =>
      _MemoryNotificationRepository(
        const NotificationInbox(items: [], unreadCount: 0),
      );

  factory _MemoryNotificationRepository.withUnread() =>
      _MemoryNotificationRepository(
        NotificationInbox(items: [_unreadNotification], unreadCount: 1),
      );

  NotificationInbox inbox;
  int? markedReadId;

  @override
  Future<NotificationInbox> getInbox() async => inbox;

  @override
  Future<void> markRead(int id) async {
    markedReadId = id;
    inbox = NotificationInbox(
      items: inbox.items
          .map(
            (notification) => notification.id == id
                ? UserNotification(
                    id: notification.id,
                    title: notification.title,
                    content: notification.content,
                    deliveredAt: notification.deliveredAt,
                    readAt: DateTime.now(),
                  )
                : notification,
          )
          .toList(growable: false),
      unreadCount: inbox.unreadCount - 1,
    );
  }
}

final _unreadNotification = UserNotification(
  id: 17,
  title: '限价买入已成交',
  content: '5 股 @ 339.55 USD，成交金额 \$1,697.75',
  deliveredAt: DateTime(2026, 12, 20, 20, 36),
  readAt: null,
);
