import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/network/dio_client.dart';
import '../../auth/providers/user_session_provider.dart';
import '../data/notification_repository.dart';

final notificationRepositoryProvider = Provider<NotificationRepository>((ref) {
  return NotificationRepository(DioClient.instance.dio);
});

class NotificationInboxNotifier extends AsyncNotifier<NotificationInbox> {
  Timer? _pollTimer;
  bool _refreshing = false;

  @override
  Future<NotificationInbox> build() {
    ref.watch(userSessionGenerationProvider);
    _pollTimer?.cancel();
    _pollTimer = Timer.periodic(
      const Duration(seconds: 30),
      (_) => unawaited(refresh()),
    );
    ref.onDispose(() => _pollTimer?.cancel());
    return ref.read(notificationRepositoryProvider).getInbox();
  }

  Future<void> refresh() async {
    if (_refreshing) return;
    _refreshing = true;
    try {
      state = AsyncData(
        await ref.read(notificationRepositoryProvider).getInbox(),
      );
    } catch (error, stackTrace) {
      state = AsyncError(error, stackTrace);
    } finally {
      _refreshing = false;
    }
  }

  Future<void> markRead(int id) async {
    await ref.read(notificationRepositoryProvider).markRead(id);
    await refresh();
  }

  Future<void> markAllRead() async {
    await ref.read(notificationRepositoryProvider).markAllRead();
    await refresh();
  }
}

final notificationInboxProvider =
    AsyncNotifierProvider<NotificationInboxNotifier, NotificationInbox>(
      NotificationInboxNotifier.new,
    );
