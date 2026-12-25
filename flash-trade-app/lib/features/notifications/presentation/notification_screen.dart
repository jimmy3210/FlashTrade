import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/constants/app_colors.dart';
import '../../../l10n/app_localizations.dart';
import '../data/notification_repository.dart';
import '../providers/notification_provider.dart';

Future<void> showNotificationDialog(BuildContext context) {
  return showDialog<void>(
    context: context,
    builder: (_) => const NotificationDialog(),
  );
}

class NotificationDialog extends ConsumerStatefulWidget {
  const NotificationDialog({super.key});

  @override
  ConsumerState<NotificationDialog> createState() => _NotificationDialogState();
}

class _NotificationDialogState extends ConsumerState<NotificationDialog> {
  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final inbox = ref.watch(notificationInboxProvider);
    final unreadCount = inbox.asData?.value.unreadCount ?? 0;
    final screenSize = MediaQuery.sizeOf(context);
    final width = math.max(280.0, math.min(900.0, screenSize.width * 0.74));
    final height = math.max(240.0, math.min(560.0, screenSize.height * 0.73));

    return Dialog(
      insetPadding: const EdgeInsets.all(16),
      backgroundColor: AppColors.cardBg,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(5),
        side: const BorderSide(color: AppColors.border),
      ),
      child: SizedBox(
        width: width,
        height: height,
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(18, 8, 8, 8),
              child: Row(
                children: [
                  const Icon(
                    Icons.notifications_none,
                    color: AppColors.textSecondary,
                    size: 19,
                  ),
                  const SizedBox(width: 8),
                  Text(
                    l10n.notificationsTitle,
                    style: Theme.of(context).textTheme.titleMedium?.copyWith(
                      color: AppColors.textPrimary,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  if (unreadCount > 0) ...[
                    const SizedBox(width: 8),
                    _unreadCountBadge(unreadCount, l10n),
                  ],
                  const Spacer(),
                  if (unreadCount > 0)
                    TextButton(
                      onPressed: () => _markAllRead(context),
                      style: TextButton.styleFrom(
                        foregroundColor: AppColors.accent,
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(4),
                        ),
                      ),
                      child: Text(l10n.notificationsMarkAllRead),
                    ),
                  IconButton(
                    tooltip: l10n.notificationsRefresh,
                    onPressed: () =>
                        ref.read(notificationInboxProvider.notifier).refresh(),
                    icon: const Icon(Icons.refresh, size: 18),
                  ),
                  IconButton(
                    tooltip: l10n.notificationsClose,
                    onPressed: () => Navigator.of(context).pop(),
                    icon: const Icon(Icons.close, size: 18),
                  ),
                ],
              ),
            ),
            const Divider(height: 1, color: AppColors.border),
            Expanded(
              child: inbox.when(
                loading: () => const Center(
                  child: CircularProgressIndicator(strokeWidth: 2),
                ),
                error: (_, _) => _errorState(context, l10n),
                data: (data) => data.items.isEmpty
                    ? _emptyState(l10n)
                    : _buildInbox(context, data.items),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _unreadCountBadge(int count, AppLocalizations l10n) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: AppColors.accent.withValues(alpha: 0.16),
        borderRadius: BorderRadius.circular(10),
      ),
      child: Text(
        '$count ${l10n.notificationsUnread}',
        style: const TextStyle(
          color: AppColors.accent,
          fontSize: 10,
          fontWeight: FontWeight.w600,
        ),
      ),
    );
  }

  Widget _buildInbox(BuildContext context, List<UserNotification> items) {
    return Container(
      color: AppColors.inputBackground,
      child: ListView.separated(
        padding: const EdgeInsets.fromLTRB(18, 8, 18, 12),
        itemCount: items.length,
        separatorBuilder: (_, _) =>
            const Divider(height: 1, color: AppColors.border),
        itemBuilder: (context, index) {
          final notification = items[index];
          return _NotificationListTile(
            notification: notification,
            title: _notificationTitle(context, notification),
            content: _notificationContent(context, notification),
            onTap: () => _showDetails(context, notification),
          );
        },
      ),
    );
  }

  String _notificationTitle(BuildContext context, UserNotification notification) {
    final l10n = AppLocalizations.of(context);
    return switch (notification.type) {
      NotificationType.brokerApiUnavailable =>
        l10n.notificationsBrokerUnavailableTitle,
      NotificationType.brokerApiRecovered =>
        l10n.notificationsBrokerRecoveredTitle,
      NotificationType.campaign => notification.title,
    };
  }

  String _notificationContent(
    BuildContext context,
    UserNotification notification,
  ) {
    final l10n = AppLocalizations.of(context);
    return switch (notification.type) {
      NotificationType.brokerApiUnavailable =>
        l10n.notificationsBrokerUnavailableContent,
      NotificationType.brokerApiRecovered =>
        l10n.notificationsBrokerRecoveredContent,
      NotificationType.campaign => notification.content,
    };
  }

  Widget _emptyState(AppLocalizations l10n) {
    return Center(
      child: Text(
        l10n.notificationsEmpty,
        style: const TextStyle(color: AppColors.textSecondary),
      ),
    );
  }

  Widget _errorState(BuildContext context, AppLocalizations l10n) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(
            l10n.notificationsLoadFailed,
            style: const TextStyle(color: AppColors.textSecondary),
          ),
          const SizedBox(height: 8),
          OutlinedButton(
            onPressed: () =>
                ref.read(notificationInboxProvider.notifier).refresh(),
            style: OutlinedButton.styleFrom(
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(4),
              ),
            ),
            child: Text(l10n.notificationsRetry),
          ),
        ],
      ),
    );
  }

  Future<void> _showDetails(
    BuildContext context,
    UserNotification notification,
  ) {
    final screenSize = MediaQuery.sizeOf(context);
    return showDialog<void>(
      context: context,
      builder: (detailContext) => Dialog(
        backgroundColor: AppColors.cardBg,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(5),
          side: const BorderSide(color: AppColors.border),
        ),
        child: SizedBox(
          width: math.max(280.0, math.min(600.0, screenSize.width - 48)),
          height: math.max(240.0, math.min(420.0, screenSize.height - 48)),
          child: _NotificationDetail(
            notification: notification,
            title: _notificationTitle(context, notification),
            content: _notificationContent(context, notification),
            onMarkRead: notification.isRead
                ? null
                : () => _markRead(detailContext, notification),
          ),
        ),
      ),
    );
  }

  Future<void> _markRead(
    BuildContext context,
    UserNotification notification,
  ) async {
    try {
      await ref
          .read(notificationInboxProvider.notifier)
          .markRead(notification.id);
      if (context.mounted) Navigator.of(context).pop();
    } on Object {
      if (!context.mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(AppLocalizations.of(context).notificationsActionFailed),
        ),
      );
    }
  }

  Future<void> _markAllRead(BuildContext context) async {
    try {
      await ref.read(notificationInboxProvider.notifier).markAllRead();
    } on Object {
      if (!context.mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(AppLocalizations.of(context).notificationsActionFailed),
        ),
      );
    }
  }
}

class _NotificationListTile extends StatelessWidget {
  const _NotificationListTile({
    required this.notification,
    required this.title,
    required this.content,
    required this.onTap,
  });

  final UserNotification notification;
  final String title;
  final String content;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final time = notification.deliveredAt;
    final timeLabel = MaterialLocalizations.of(
      context,
    ).formatTimeOfDay(TimeOfDay.fromDateTime(time));

    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 11),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Padding(
                padding: const EdgeInsets.only(top: 6),
                child: Icon(
                  Icons.circle,
                  size: 7,
                  color: notification.isRead
                      ? AppColors.textSecondary
                      : AppColors.accent,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            title,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: TextStyle(
                              color: AppColors.textPrimary,
                              fontSize: 13,
                              fontWeight: notification.isRead
                                  ? FontWeight.w500
                                  : FontWeight.w700,
                            ),
                          ),
                        ),
                        const SizedBox(width: 8),
                        Text(
                          notification.isRead
                              ? l10n.notificationsRead
                              : l10n.notificationsUnread,
                          style: TextStyle(
                            color: notification.isRead
                                ? AppColors.textSecondary
                                : AppColors.accent,
                            fontSize: 10,
                          ),
                        ),
                        const SizedBox(width: 12),
                        Text(
                          timeLabel,
                          style: const TextStyle(
                            color: AppColors.textSecondary,
                            fontSize: 10,
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 4),
                    Text(
                      content,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: AppColors.textSecondary,
                        fontSize: 11,
                        height: 1.35,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _NotificationDetail extends StatelessWidget {
  const _NotificationDetail({
    required this.notification,
    required this.title,
    required this.content,
    required this.onMarkRead,
  });

  final UserNotification notification;
  final String title;
  final String content;
  final VoidCallback? onMarkRead;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final localizations = MaterialLocalizations.of(context);
    final time = notification.deliveredAt;
    final deliveredLabel =
        '${localizations.formatMediumDate(time)} '
        '${localizations.formatTimeOfDay(TimeOfDay.fromDateTime(time))}';

    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 16, 16, 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  l10n.notificationsTitle,
                  style: Theme.of(context).textTheme.titleSmall?.copyWith(
                    color: AppColors.textSecondary,
                  ),
                ),
              ),
              IconButton(
                tooltip: l10n.notificationsClose,
                onPressed: () => Navigator.of(context).pop(),
                icon: const Icon(Icons.close, size: 18),
              ),
            ],
          ),
          Text(
            title,
            style: Theme.of(context).textTheme.titleMedium?.copyWith(
              color: AppColors.textPrimary,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 6),
          Text(
            deliveredLabel,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 11,
            ),
          ),
          const Divider(height: 24, color: AppColors.border),
          Expanded(
            child: SingleChildScrollView(
              child: SelectableText(
                content,
                style: const TextStyle(
                  color: AppColors.textPrimary,
                  height: 1.5,
                ),
              ),
            ),
          ),
          if (onMarkRead != null) ...[
            const SizedBox(height: 10),
            Align(
              alignment: Alignment.centerRight,
              child: OutlinedButton(
                onPressed: onMarkRead,
                style: OutlinedButton.styleFrom(
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(4),
                  ),
                ),
                child: Text(l10n.notificationsMarkRead),
              ),
            ),
          ],
        ],
      ),
    );
  }
}
