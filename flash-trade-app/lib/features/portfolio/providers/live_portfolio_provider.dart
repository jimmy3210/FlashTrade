import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../domain/models.dart';
import 'portfolio_provider.dart';

final livePositionsProvider =
    Provider.autoDispose<AsyncValue<List<PositionResponse>>>((ref) {
      final pushedSnapshot = ref.watch(realtimePortfolioSnapshotProvider);
      final positions = pushedSnapshot.positions == null
          ? ref.watch(positionsProvider)
          : AsyncData(pushedSnapshot.positions!);
      return positions;
    });
