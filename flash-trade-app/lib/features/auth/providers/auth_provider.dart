import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/storage/secure_storage.dart';
import '../data/auth_repository.dart';
import '../domain/auth_state.dart';

enum LogoutResult { completed, serverRevocationUnconfirmed }

final authRepositoryProvider = Provider<AuthRepository>((ref) {
  return AuthRepository(DioClient.instance.dio);
});

class AuthNotifier extends AsyncNotifier<AuthState> {
  @override
  Future<AuthState> build() async {
    final token = await SecureStorageService.getAccessToken();
    if (token != null) {
      final activeUsername = await SecureStorageService.getActiveUsername();
      final subject = _subjectFromAccessToken(token);
      if (subject != null &&
          subject.trim().toLowerCase() !=
              activeUsername?.trim().toLowerCase()) {
        await SecureStorageService.saveActiveUsername(subject);
      }
      return AuthAuthenticated(token);
    }
    return const AuthUnauthenticated();
  }

  Future<void> login(String username, String password) async {
    state = const AsyncLoading();

    state = await AsyncValue.guard(() async {
      final repo = ref.read(authRepositoryProvider);
      final response = await repo.login(username, password);
      await SecureStorageService.saveTokens(
        accessToken: response.accessToken,
        refreshToken: response.refreshToken,
      );
      await SecureStorageService.saveActiveUsername(username);
      return AuthAuthenticated(response.accessToken);
    });
  }

  Future<LogoutResult> logout() async {
    var result = LogoutResult.completed;
    try {
      final refreshToken = await SecureStorageService.getRefreshToken();
      await ref.read(authRepositoryProvider).logout(refreshToken: refreshToken);
    } on DioException {
      result = LogoutResult.serverRevocationUnconfirmed;
    } finally {
      try {
        await SecureStorageService.clearTokens();
      } finally {
        try {
          await SecureStorageService.clearActiveUsername();
        } finally {
          state = const AsyncData(AuthUnauthenticated());
        }
      }
    }
    return result;
  }

  String? _subjectFromAccessToken(String token) {
    final segments = token.split('.');
    if (segments.length != 3) return null;
    try {
      final payload = jsonDecode(
        utf8.decode(base64Url.decode(base64Url.normalize(segments[1]))),
      );
      if (payload is Map && payload['sub'] is String) {
        final subject = (payload['sub'] as String).trim();
        return subject.isEmpty ? null : subject;
      }
    } on FormatException {
      return null;
    }
    return null;
  }
}

final authProvider = AsyncNotifierProvider<AuthNotifier, AuthState>(
  AuthNotifier.new,
);
