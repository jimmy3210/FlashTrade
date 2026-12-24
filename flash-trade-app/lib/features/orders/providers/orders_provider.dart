import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/network/read_retry.dart';
import '../../auth/providers/user_session_provider.dart';
import '../../trade/providers/trade_provider.dart';
import '../data/orders_repository.dart';
import '../domain/models.dart';

final ordersRepositoryProvider = Provider<OrdersRepository>((ref) {
  return OrdersRepository(DioClient.instance.dio);
});

final ordersProvider = FutureProvider.autoDispose<List<OrderResponse>>((
  ref,
) async {
  ref.watch(userSessionGenerationProvider);
  final brokerAccountId = await ref.watch(
    currentBrokerAccountIdProvider.future,
  );
  if (brokerAccountId == null) return const [];
  return readWithConnectionRetry(
    ref,
    key: 'orders',
    request: () => ref.read(ordersRepositoryProvider).getOrders(),
  );
});

final tradesProvider = FutureProvider<List<TradeResponse>>((ref) {
  ref.watch(userSessionGenerationProvider);
  ref.watch(currentBrokerAccountIdProvider);
  return readWithConnectionRetry(
    ref,
    key: 'trades',
    request: () => ref.read(ordersRepositoryProvider).getTrades(),
  );
});
