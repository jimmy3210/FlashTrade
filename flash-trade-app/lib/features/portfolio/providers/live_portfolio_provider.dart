import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../trade/providers/trade_provider.dart';
import '../domain/models.dart';
import 'portfolio_provider.dart';

final livePositionsProvider =
    Provider.autoDispose<AsyncValue<List<PositionResponse>>>((ref) {
      final brokerAccount = ref.watch(currentBrokerAccountIdProvider);
      if (brokerAccount.isLoading) {
        return const AsyncLoading<List<PositionResponse>>();
      }
      if (brokerAccount.hasError) {
        return AsyncError<List<PositionResponse>>(
          brokerAccount.error!,
          brokerAccount.stackTrace!,
        );
      }
      final brokerAccountId = brokerAccount.valueOrNull;
      if (brokerAccountId == null) {
        return const AsyncData<List<PositionResponse>>([]);
      }
      final pushedSnapshot = ref.watch(realtimePortfolioSnapshotProvider);
      final pushedPositions = pushedSnapshot.brokerAccountId == brokerAccountId
          ? pushedSnapshot.positions
          : null;
      if (pushedPositions != null) {
        return AsyncData(pushedPositions);
      }

      final positions = ref.watch(positionsProvider);
      if (positions.hasValue) return positions;
      if (positions.hasError) {
        return AsyncError<List<PositionResponse>>(
          positions.error!,
          positions.stackTrace!,
        );
      }
      return positions;
    });
