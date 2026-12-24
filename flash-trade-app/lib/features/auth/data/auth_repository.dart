import 'package:dio/dio.dart';
import '../../../core/constants/api_constants.dart';

class LoginResponse {
  const LoginResponse({required this.accessToken, required this.refreshToken});

  final String accessToken;
  final String refreshToken;

  factory LoginResponse.fromJson(Map<String, dynamic> json) => LoginResponse(
    accessToken: json['accessToken'] as String,
    refreshToken: json['refreshToken'] as String,
  );
}

class TraderProfile {
  const TraderProfile({required this.userId, required this.username});

  final String userId;
  final String username;

  factory TraderProfile.fromJson(Map<String, dynamic> json) => TraderProfile(
    userId: json['userId'] as String,
    username: json['username'] as String,
  );
}

class AuthRepository {
  const AuthRepository(this._dio);
  final Dio _dio;

  Future<LoginResponse> login(String userId, String password) async {
    final response = await _dio.post(
      ApiConstants.login,
      data: {'userId': userId, 'password': password},
    );
    final data = response.data;
    if (data is! Map<String, dynamic>) {
      throw StateError('Unexpected login response format');
    }
    return LoginResponse.fromJson(data);
  }

  Future<TraderProfile> getTraderProfile() async {
    final response = await _dio.get(ApiConstants.traderProfile);
    final data = response.data;
    if (data is! Map<String, dynamic>) {
      throw StateError('Unexpected profile response format');
    }
    return TraderProfile.fromJson(data);
  }

  Future<void> updateDisplayName(String username) async {
    await _dio.patch(ApiConstants.traderProfile, data: {'username': username});
  }

  Future<LoginResponse> changePassword({
    required String currentPassword,
    required String newPassword,
  }) async {
    final response = await _dio.post(
      ApiConstants.changePassword,
      data: {'currentPassword': currentPassword, 'newPassword': newPassword},
    );
    final data = response.data;
    if (data is! Map<String, dynamic>) {
      throw StateError('Unexpected password change response format');
    }
    return LoginResponse.fromJson(data);
  }

  Future<void> logout({String? refreshToken}) async {
    await _dio.post(
      ApiConstants.logout,
      data: refreshToken == null ? null : {'refreshToken': refreshToken},
    );
  }
}
