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
  int? _selectedNotificationId;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final inbox = ref.watch(notificationInboxProvider);
    final unreadCount = inbox.asData?.value.unreadCount ?? 0;
    final screenSize = MediaQuery.of(context).size;
    final width = math.max(280.0, math.min(1000.0, screenSize.width - 32));
    final height = math.max(240.0, math.min(680.0, screenSize.height - 32));

    return Dialog(
      insetPadding: const EdgeInsets.all(16),
      backgroundColor: AppColors.primaryBg,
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
              padding: const EdgeInsets.fromLTRB(18, 12, 8, 12),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      l10n.notificationsTitle,
                      style: Theme.of(context).textTheme.titleLarge,
                    ),
                  ),
                  if (unreadCount > 0) ...[
                    TextButton(
                      onPressed: () => _markAllRead(context),
                      style: TextButton.styleFrom(
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(4),
                        ),
                      ),
                      child: Text(l10n.notificationsMarkAllRead),
                    ),
                  ],
                  IconButton(
                    tooltip: l10n.notificationsRefresh,
                    onPressed: () =>
                        ref.read(notificationInboxProvider.notifier).refresh(),
                    icon: const Icon(Icons.refresh),
                  ),
                  IconButton(
                    tooltip: l10n.notificationsClose,
                    onPressed: () => Navigator.of(context).pop(),
                    icon: const Icon(Icons.close),
                  ),
                ],
              ),
            ),
            const Divider(height: 1, color: AppColors.border),
            Expanded(
              child: inbox.when(
                loading: () => const SizedBox.shrink(),
                error: (_, _) => const SizedBox.shrink(),
                data: (data) => data.items.isEmpty
                    ? const SizedBox.shrink()
                    : _buildInbox(context, data, height),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildInbox(
    BuildContext context,
    NotificationInbox inbox,
    double dialogHeight,
  ) {
    final screenWidth = MediaQuery.of(context).size.width;
    final isCompact = screenWidth < 720;
    final selected = inbox.items.isEmpty
        ? null
        : _findSelectedNotification(inbox.items);
    final list = _buildNotificationList(context, inbox.items, selected);
    final detail = selected == null
        ? Center(
            child: Text(
              AppLocalizations.of(context).notificationsEmpty,
              style: const TextStyle(color: AppColors.textSecondary),
            ),
          )
        : _NotificationDetail(
            notification: selected,
            onMarkRead: selected.isRead
                ? null
                : () => _markRead(context, selected),
          );

    if (isCompact) {
      return Column(
        children: [
          SizedBox(height: math.min(220.0, dialogHeight * 0.32), child: list),
          const Divider(height: 1, color: AppColors.border),
          Expanded(child: detail),
        ],
      );
    }

    return Row(
      children: [
        SizedBox(width: 320, child: list),
        const VerticalDivider(width: 1, color: AppColors.border),
        Expanded(child: detail),
      ],
    );
  }

  Widget _buildNotificationList(
    BuildContext context,
    List<UserNotification> notifications,
    UserNotification? selected,
  ) {
    final l10n = AppLocalizations.of(context);
    return Container(
      color: AppColors.cardBg,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 10),
            child: Text(
              l10n.notificationsRecentHint,
              style: const TextStyle(
                color: AppColors.textSecondary,
                fontSize: 12,
              ),
            ),
          ),
          Expanded(
            child: ListView.separated(
              padding: const EdgeInsets.fromLTRB(10, 0, 10, 12),
              itemCount: notifications.length,
              separatorBuilder: (_, _) => const SizedBox(height: 4),
              itemBuilder: (context, index) {
                final notification = notifications[index];
                return _NotificationListTile(
                  notification: notification,
                  isSelected: notification.id == selected?.id,
                  onTap: () =>
                      setState(() => _selectedNotificationId = notification.id),
                );
              },
            ),
          ),
        ],
      ),
    );
  }

  UserNotification _findSelectedNotification(
    List<UserNotification> notifications,
  ) {
    for (final notification in notifications) {
      if (notification.id == _selectedNotificationId) return notification;
    }
    _selectedNotificationId = notifications.first.id;
    return notifications.first;
  }

  Future<void> _markRead(
    BuildContext context,
    UserNotification notification,
  ) async {
    try {
      await ref
          .read(notificationInboxProvider.notifier)
          .markRead(notification.id);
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
    required this.isSelected,
    required this.onTap,
  });

  final UserNotification notification;
  final bool isSelected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final localizations = MaterialLocalizations.of(context);
    final time = notification.deliveredAt;
    final timeLabel = localizations.formatTimeOfDay(
      TimeOfDay.fromDateTime(time),
    );

    return Material(
      color: isSelected ? AppColors.primaryBg : Colors.transparent,
      borderRadius: BorderRadius.circular(4),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(4),
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 10),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(4),
            border: Border.all(
              color: isSelected ? AppColors.accent : Colors.transparent,
            ),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Icon(
                    notification.isRead
                        ? Icons.mark_email_read_outlined
                        : Icons.mark_email_unread_outlined,
                    size: 18,
                    color: notification.isRead
                        ? AppColors.textSecondary
                        : AppColors.accent,
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      notification.title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontWeight: notification.isRead
                            ? FontWeight.w500
                            : FontWeight.w700,
                      ),
                    ),
                  ),
                  const SizedBox(width: 6),
                  Text(
                    timeLabel,
                    style: const TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 11,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 5),
              Row(
                children: [
                  Expanded(
                    child: Text(
                      notification.content,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: AppColors.textSecondary,
                        fontSize: 12,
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
                      fontSize: 11,
                    ),
                  ),
                ],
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
    required this.onMarkRead,
  });

  final UserNotification notification;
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
      padding: const EdgeInsets.fromLTRB(24, 22, 24, 16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(
                child: Text(
                  notification.title,
                  style: Theme.of(
                    context,
                  ).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w600),
                ),
              ),
              const SizedBox(width: 12),
              Text(
                notification.isRead
                    ? l10n.notificationsRead
                    : l10n.notificationsUnread,
                style: TextStyle(
                  color: notification.isRead
                      ? AppColors.textSecondary
                      : AppColors.accent,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            deliveredLabel,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
          const Divider(height: 28, color: AppColors.border),
          Expanded(
            child: SingleChildScrollView(
              child: SelectableText(
                notification.content,
                style: const TextStyle(height: 1.6),
              ),
            ),
          ),
          if (onMarkRead != null) ...[
            const SizedBox(height: 12),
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
