import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/storage/secure_storage.dart';
import '../data/auth_repository.dart';
import '../domain/auth_state.dart';
import 'user_session_provider.dart';

enum LogoutResult { completed, serverRevocationUnconfirmed }

final authRepositoryProvider = Provider<AuthRepository>((ref) {
  return AuthRepository(DioClient.instance.dio);
});

final currentProfileProvider = FutureProvider<TraderProfile>((ref) async {
  ref.watch(userSessionGenerationProvider);
  return ref.read(authRepositoryProvider).getTraderProfile();
});

class AuthNotifier extends AsyncNotifier<AuthState> {
  @override
  Future<AuthState> build() async {
    final token = await SecureStorageService.getAccessToken();
    if (token == null) {
      ref.read(activeUsernameProvider.notifier).state = null;
      return const AuthUnauthenticated();
    }

    var activeUsername = await SecureStorageService.getActiveUsername();
    final subject = _subjectFromAccessToken(token);
    if (subject != null &&
        subject.trim().toLowerCase() != activeUsername?.trim().toLowerCase()) {
      await SecureStorageService.saveActiveUsername(subject);
      activeUsername = subject;
    }
    ref.read(activeUsernameProvider.notifier).state = activeUsername;
    return AuthAuthenticated(token);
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
      ref.read(activeUsernameProvider.notifier).state = username
          .trim()
          .toLowerCase();
      ref.read(userSessionGenerationProvider.notifier).state++;
      return AuthAuthenticated(response.accessToken);
    });
  }

  Future<void> changePassword({
    required String currentPassword,
    required String newPassword,
  }) async {
    final response = await ref
        .read(authRepositoryProvider)
        .changePassword(
          currentPassword: currentPassword,
          newPassword: newPassword,
        );
    await SecureStorageService.saveTokens(
      accessToken: response.accessToken,
      refreshToken: response.refreshToken,
    );
    ref.read(userSessionGenerationProvider.notifier).state++;
    state = AsyncData(AuthAuthenticated(response.accessToken));
  }

  Future<void> changeDisplayName(String username) async {
    await ref.read(authRepositoryProvider).updateDisplayName(username);
    ref.invalidate(currentProfileProvider);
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
          ref.read(activeUsernameProvider.notifier).state = null;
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
