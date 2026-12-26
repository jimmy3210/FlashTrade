import 'package:dio/dio.dart';

import '../../../core/constants/api_constants.dart';

enum NotificationType {
  campaign,
  brokerApiUnavailable,
  brokerApiRecovered,
}

class UserNotification {
  const UserNotification({
    required this.id,
    required this.title,
    required this.content,
    this.type = NotificationType.campaign,
    required this.deliveredAt,
    required this.readAt,
  });

  final int id;
  final String title;
  final String content;
  final NotificationType type;
  final DateTime deliveredAt;
  final DateTime? readAt;

  bool get isRead => readAt != null;

  factory UserNotification.fromJson(Map<String, dynamic> json) {
    final id = json['id'];
    final title = json['title'];
    final content = json['content'];
    final type = switch (json['type']) {
      'BROKER_API_UNAVAILABLE' => NotificationType.brokerApiUnavailable,
      'BROKER_API_RECOVERED' => NotificationType.brokerApiRecovered,
      _ => NotificationType.campaign,
    };
    final deliveredAt = json['deliveredAt'];
    final readAt = json['readAt'];
    if (id is! int ||
        title is! String ||
        content is! String ||
        deliveredAt is! String ||
        (readAt != null && readAt is! String)) {
      throw const FormatException('Invalid notification response');
    }
    return UserNotification(
      id: id,
      title: title,
      content: content,
      type: type,
      deliveredAt: DateTime.parse(deliveredAt).toLocal(),
      readAt: readAt == null
          ? null
          : DateTime.parse(readAt as String).toLocal(),
    );
  }
}

class NotificationInbox {
  const NotificationInbox({required this.items, required this.unreadCount});

  final List<UserNotification> items;
  final int unreadCount;

  factory NotificationInbox.fromJson(Map<String, dynamic> json) {
    final rawItems = json['items'];
    final unreadCount = json['unreadCount'];
    if (rawItems is! List || unreadCount is! int) {
      throw const FormatException('Invalid notification inbox response');
    }
    return NotificationInbox(
      items: rawItems
          .map((item) {
            if (item is! Map<String, dynamic>) {
              throw const FormatException('Invalid notification record');
            }
            return UserNotification.fromJson(item);
          })
          .toList(growable: false),
      unreadCount: unreadCount,
    );
  }
}

class NotificationRepository {
  const NotificationRepository(this._dio);

  final Dio _dio;

  Future<NotificationInbox> getInbox() async {
    final response = await _dio.get(
      ApiConstants.notifications,
      queryParameters: const {'limit': 100},
    );
    if (response.data is! Map<String, dynamic>) {
      throw StateError('Unexpected notification inbox response format');
    }
    return NotificationInbox.fromJson(response.data as Map<String, dynamic>);
  }

  Future<void> markRead(int id) async {
    await _dio.post('${ApiConstants.notifications}/$id/read');
  }

  Future<void> markAllRead() async {
    await _dio.post('${ApiConstants.notifications}/read-all');
  }
}
