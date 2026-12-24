import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/network/read_retry.dart';
import '../../auth/providers/user_session_provider.dart';
import '../data/home_repository.dart';
import '../domain/models.dart';

final homeRepositoryProvider = Provider<HomeRepository>((ref) {
  return HomeRepository(DioClient.instance.dio);
});

final dailyPnlProvider = FutureProvider<List<DailyPnlResponse>>((ref) {
  ref.watch(userSessionGenerationProvider);
  return readWithConnectionRetry(
    ref,
    key: 'dailyPnl',
    request: () => ref.read(homeRepositoryProvider).getDailyPnl(),
  );
});
