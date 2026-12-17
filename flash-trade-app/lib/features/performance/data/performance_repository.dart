import 'package:dio/dio.dart';

import '../../../core/constants/api_constants.dart';
import '../domain/models.dart';

class PerformanceRepository {
  const PerformanceRepository(this._dio);

  final Dio _dio;

  Future<PerformanceReport> getMonthlyReport(int monthsAgo) async {
    final response = await _dio.get(
      ApiConstants.pnlMonth,
      queryParameters: {'months_ago': monthsAgo},
    );
    final body = response.data;
    if (body is! Map<String, dynamic>) {
      throw const FormatException('Invalid performance response');
    }
    return PerformanceReport.fromJson(body);
  }
}
