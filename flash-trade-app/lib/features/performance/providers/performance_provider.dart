import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/network/dio_client.dart';
import '../../../core/network/read_retry.dart';
import '../../auth/providers/user_session_provider.dart';
import '../data/performance_repository.dart';
import '../domain/models.dart';

final performanceRepositoryProvider = Provider<PerformanceRepository>((ref) {
  return PerformanceRepository(DioClient.instance.dio);
});

final performanceRangeProvider = FutureProvider.family<PerformanceReport, int>((
  ref,
  monthsAgo,
) {
  ref.watch(userSessionGenerationProvider);
  final key = 'performance-$monthsAgo';
  return readWithConnectionRetry(
    ref,
    key: key,
    request: () =>
        ref.read(performanceRepositoryProvider).getMonthlyReport(monthsAgo),
  );
});

final performanceDateRangeProvider =
    FutureProvider.family<PerformanceReport, ({DateTime from, DateTime to})>((
      ref,
      range,
    ) {
      ref.watch(userSessionGenerationProvider);
      final key =
          'performance-range-${range.from.toIso8601String()}-${range.to.toIso8601String()}';
      return readWithConnectionRetry(
        ref,
        key: key,
        request: () => ref
            .read(performanceRepositoryProvider)
            .getRangeReport(from: range.from, to: range.to),
      );
    });
