import 'dart:convert';

import 'package:flutter_secure_storage/flutter_secure_storage.dart';

class SecureStorageService {
  SecureStorageService._();

  static const FlutterSecureStorage _storage = FlutterSecureStorage(
    aOptions: AndroidOptions(encryptedSharedPreferences: true),
  );
  static Future<void> _mutationQueue = Future<void>.value();

  static const String _accessTokenKey = 'flash_trade_access_token';
  static const String _refreshTokenKey = 'flash_trade_refresh_token';
  static const String _rememberedUsernameKey =
      'flash_trade_remembered_username';
  static const String _activeUsernameKey = 'flash_trade_active_username';
  static const String _pendingOrderKeyPrefix = 'flash_trade_pending_order_';

  static Future<void> saveActiveUsername(String username) => _serializeMutation(
    () => _storage.write(
      key: _activeUsernameKey,
      value: username.trim().toLowerCase(),
    ),
  );

  static Future<String?> getActiveUsername() =>
      _storage.read(key: _activeUsernameKey);

  static Future<void> clearActiveUsername() =>
      _serializeMutation(() => _storage.delete(key: _activeUsernameKey));

  static Future<void> savePendingOrderId({
    required String username,
    required String clientOrderId,
  }) => _serializeMutation(
    () => _storage.write(key: _pendingOrderKey(username), value: clientOrderId),
  );

  static Future<String?> getPendingOrderId(String username) =>
      _storage.read(key: _pendingOrderKey(username));

  static Future<void> clearPendingOrderId(String username) =>
      _serializeMutation(
        () => _storage.delete(key: _pendingOrderKey(username)),
      );

  static String _pendingOrderKey(String username) {
    final normalizedUsername = username.trim().toLowerCase();
    if (normalizedUsername.isEmpty) {
      throw ArgumentError.value(username, 'username', 'must not be empty');
    }
    final encodedUsername = base64Url
        .encode(utf8.encode(normalizedUsername))
        .replaceAll('=', '');
    return '$_pendingOrderKeyPrefix$encodedUsername';
  }

  static Future<void> saveRememberedUsername(String username) =>
      _serializeMutation(
        () => _storage.write(key: _rememberedUsernameKey, value: username),
      );

  static Future<String?> getRememberedUsername() =>
      _storage.read(key: _rememberedUsernameKey);

  static Future<void> clearRememberedUsername() =>
      _serializeMutation(() => _storage.delete(key: _rememberedUsernameKey));

  static Future<void> saveTokens({
    required String accessToken,
    required String refreshToken,
  }) async {
    await _serializeMutation(() async {
      await _storage.write(key: _accessTokenKey, value: accessToken);
      await _storage.write(key: _refreshTokenKey, value: refreshToken);
    });
  }

  static Future<String?> getAccessToken() =>
      _storage.read(key: _accessTokenKey);

  static Future<String?> getRefreshToken() =>
      _storage.read(key: _refreshTokenKey);

  static Future<void> clearTokens() async {
    await _serializeMutation(() async {
      await _storage.delete(key: _accessTokenKey);
      await _storage.delete(key: _refreshTokenKey);
    });
  }

  static Future<void> _serializeMutation(Future<void> Function() mutation) {
    final operation = _mutationQueue.then((_) => mutation());
    _mutationQueue = operation.then<void>(
      (_) {},
      onError: (Object _, StackTrace _) {},
    );
    return operation;
  }
}
