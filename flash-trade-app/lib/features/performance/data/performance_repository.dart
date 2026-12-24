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

  Future<PerformanceReport> getRangeReport({
    required DateTime from,
    required DateTime to,
  }) async {
    final response = await _dio.get(
      ApiConstants.pnlRange,
      queryParameters: {
        'from':
            '${from.year}-${from.month.toString().padLeft(2, '0')}-${from.day.toString().padLeft(2, '0')}',
        'to':
            '${to.year}-${to.month.toString().padLeft(2, '0')}-${to.day.toString().padLeft(2, '0')}',
      },
    );
    final body = response.data;
    if (body is! Map<String, dynamic>) {
      throw const FormatException('Invalid performance range response');
    }
    return PerformanceReport.fromJson(body);
  }
}
