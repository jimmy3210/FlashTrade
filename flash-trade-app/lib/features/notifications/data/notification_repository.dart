import 'package:dio/dio.dart';

import '../../../core/constants/api_constants.dart';

class UserNotification {
  const UserNotification({
    required this.id,
    required this.title,
    required this.content,
    required this.deliveredAt,
    required this.readAt,
  });

  final int id;
  final String title;
  final String content;
  final DateTime deliveredAt;
  final DateTime? readAt;

  bool get isRead => readAt != null;

  factory UserNotification.fromJson(Map<String, dynamic> json) {
    final id = json['id'];
    final title = json['title'];
    final content = json['content'];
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
