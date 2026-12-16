import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/network/read_retry.dart';
import '../../auth/providers/user_session_provider.dart';
import '../../trade/providers/trade_provider.dart';
import '../data/portfolio_repository.dart';
import '../domain/models.dart';

final portfolioRepositoryProvider = Provider<PortfolioRepository>((ref) {
  return PortfolioRepository(DioClient.instance.dio);
});

final positionsProvider = FutureProvider.autoDispose<List<PositionResponse>>((
  ref,
) async {
  ref.watch(userSessionGenerationProvider);
  if (!await ref.watch(currentAccountBoundProvider.future)) {
    return const [];
  }
  return readWithConnectionRetry(
    ref,
    key: 'positions',
    request: () => ref.read(portfolioRepositoryProvider).getPositions(),
  );
});

final assetViewProvider = FutureProvider.autoDispose<List<AssetViewResponse>>((
  ref,
) async {
  ref.watch(userSessionGenerationProvider);
  if (!await ref.watch(currentAccountBoundProvider.future)) {
    return const [];
  }
  return readWithConnectionRetry(
    ref,
    key: 'assetView',
    request: () => ref.read(portfolioRepositoryProvider).getAssetView(),
  );
});

class RealtimePortfolioSnapshot {
  const RealtimePortfolioSnapshot({this.positions});

  final List<PositionResponse>? positions;

  RealtimePortfolioSnapshot copyWith({List<PositionResponse>? positions}) =>
      RealtimePortfolioSnapshot(positions: positions ?? this.positions);
}

final realtimePortfolioSnapshotProvider =
    StateProvider.autoDispose<RealtimePortfolioSnapshot>((ref) {
      ref.watch(userSessionGenerationProvider);
      ref.watch(currentAccountBoundProvider);
      return const RealtimePortfolioSnapshot();
    });

final portfolioSyncStatusProvider =
    FutureProvider.autoDispose<PortfolioSyncStatusResponse>((ref) async {
      ref.watch(userSessionGenerationProvider);
      if (!await ref.watch(currentAccountBoundProvider.future)) {
        throw const CurrentAccountNotBoundException();
      }
      final status = await readWithConnectionRetry(
        ref,
        key: 'portfolioSyncStatus',
        request: () => ref.read(portfolioRepositoryProvider).getSyncStatus(),
      );
      return status;
    });
