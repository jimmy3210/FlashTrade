import 'dart:async';
import 'dart:convert';
import 'dart:math';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:web_socket_channel/web_socket_channel.dart';

import '../../../core/constants/api_constants.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/network/read_retry.dart';
import '../../../core/storage/secure_storage.dart';
import '../../auth/providers/user_session_provider.dart';
import '../../orders/providers/orders_provider.dart';
import '../../portfolio/domain/models.dart';
import '../../portfolio/providers/portfolio_provider.dart';
import '../../trade/providers/trade_provider.dart';
import '../data/watchlist_repository.dart';
import '../domain/market_quote.dart';
import '../domain/watchlist_item.dart';

final watchlistRepositoryProvider = Provider<WatchlistRepository>((ref) {
  return WatchlistRepository(DioClient.instance.dio);
});

final watchlistProvider = FutureProvider<List<WatchlistItem>>((ref) {
  ref.watch(userSessionGenerationProvider);
  ref.watch(currentBrokerAccountIdProvider);
  return readWithConnectionRetry(
    ref,
    key: 'watchlist',
    request: () => ref.read(watchlistRepositoryProvider).getWatchlist(),
  );
});

final marketQuotesProvider =
    AsyncNotifierProvider.autoDispose<
      MarketQuotesNotifier,
      Map<String, MarketQuote>
    >(MarketQuotesNotifier.new);

class MarketQuotesNotifier
    extends AutoDisposeAsyncNotifier<Map<String, MarketQuote>> {
  WebSocketChannel? _channel;
  Timer? _reconnectTimer;
  Timer? _connectionStableTimer;
  int _reconnectAttempt = 0;
  int? _activeBrokerAccountId;
  final Map<String, MarketQuote> _quotes = {};

  @override
  Future<Map<String, MarketQuote>> build() async {
    listenForNetworkAvailability(ref);

    ref.watch(userSessionGenerationProvider);
    final brokerAccountId = await ref.watch(
      currentBrokerAccountIdProvider.future,
    );
    final accountChanged = _activeBrokerAccountId != brokerAccountId;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    _connectionStableTimer?.cancel();
    _connectionStableTimer = null;
    await _channel?.sink.close();
    _channel = null;
    if (accountChanged) _quotes.clear();
    _activeBrokerAccountId = brokerAccountId;
    if (brokerAccountId == null) return _quotes;
    final selectedSymbol = ref
        .watch(selectedSymbolProvider)
        .trim()
        .toUpperCase();
    final positions = ref.watch(positionsProvider);
    final items = await ref.watch(watchlistProvider.future);
    final heldPositions = positions.valueOrNull ?? const <PositionResponse>[];
    final symbols = marketSymbolsForSubscription(
      watchlistSymbols: items.map((item) => item.symbol),
      positionSymbols: heldPositions.map((position) => position.symbol),
      selectedSymbol: selectedSymbol,
    );
    if (symbols.isEmpty) {
      final orders = await ref.read(ordersProvider.future);
      final hasOrdersAwaitingUpdate = orders.any(
        (order) => const {
          'PENDING',
          'PARTIALLY_FILLED',
          'UNKNOWN',
        }.contains(order.status),
      );
      if (!hasOrdersAwaitingUpdate) return _quotes;
    }

    final baseUri = Uri.parse(ApiConstants.baseUrl);
    final scheme = baseUri.scheme == 'https' ? 'wss' : 'ws';
    final socketUri = Uri(
      scheme: scheme,
      host: baseUri.host,
      port: baseUri.hasPort ? baseUri.port : null,
      path: '/ws/native',
    );

    final token = await SecureStorageService.getAccessToken();
    _channel = WebSocketChannel.connect(socketUri);
    ref.onDispose(() async {
      _reconnectTimer?.cancel();
      _reconnectTimer = null;
      _connectionStableTimer?.cancel();
      _connectionStableTimer = null;
      await _channel?.sink.close();
      _channel = null;
    });

    final connectFrame =
        'CONNECT\n'
        'accept-version:1.2\n'
        'heart-beat:10000,10000\n'
        '${token == null ? '' : 'Authorization:Bearer $token\n'}'
        '\n\x00';
    _channel!.sink.add(connectFrame);

    var connected = false;
    var subscriptionIndex = 0;
    _channel!.stream.listen(
      (event) {
        final frame = event.toString();
        if (frame.startsWith('CONNECTED')) {
          connected = true;
          ref.read(connectionNoticeProvider.notifier).state = null;
          _connectionStableTimer?.cancel();
          _connectionStableTimer = Timer(const Duration(seconds: 30), () {
            _reconnectAttempt = 0;
          });
          _channel!.sink.add(
            'SUBSCRIBE\n'
            'id:sub-${subscriptionIndex++}\n'
            'destination:/user/queue/orders\n'
            '\n\x00',
          );
          if (ref.read(currentBrokerAccountIdProvider).valueOrNull ==
              brokerAccountId) {
            ref.invalidate(ordersProvider);
          }
          _channel!.sink.add(
            'SUBSCRIBE\n'
            'id:sub-${subscriptionIndex++}\n'
            'destination:/user/queue/positions\n'
            '\n\x00',
          );
          for (final symbol in symbols) {
            final destination = '/user/queue/market/$symbol';
            _channel!.sink.add(
              'SUBSCRIBE\n'
              'id:sub-${subscriptionIndex++}\n'
              'destination:$destination\n'
              '\n\x00',
            );
          }
          return;
        }
        if (!connected || !frame.startsWith('MESSAGE')) return;

        final separator = frame.indexOf('\n\n');
        if (separator < 0) return;
        final payload = frame
            .substring(separator + 2)
            .replaceAll('\x00', '')
            .trim();
        if (payload.isEmpty) return;
        if (ref.read(currentBrokerAccountIdProvider).valueOrNull !=
            brokerAccountId) {
          return;
        }
        try {
          final decoded = jsonDecode(payload) as Map<String, dynamic>;
          if (decoded['type'] == 'ORDERS_UPDATED') {
            ref.invalidate(ordersProvider);
            return;
          }
          if (decoded['type'] == 'POSITION_UPDATE') {
            final data = decoded['data'];
            final pushedAccountId = decoded['brokerAccountId'];
            if (pushedAccountId is num &&
                pushedAccountId.toInt() != brokerAccountId) {
              ref.invalidate(currentBrokerAccountIdProvider);
              return;
            }
            if (pushedAccountId != brokerAccountId || data is! List) {
              return;
            }
            if (ref.read(currentBrokerAccountIdProvider).valueOrNull !=
                brokerAccountId) {
              return;
            }
            final positions = data
                .map(
                  (item) => PositionResponse.fromJson(
                    Map<String, dynamic>.from(item as Map),
                  ),
                )
                .toList(growable: false);
            final current = ref.read(realtimePortfolioSnapshotProvider);
            ref.read(realtimePortfolioSnapshotProvider.notifier).state = current
                .copyWith(
                  brokerAccountId: brokerAccountId,
                  positions: positions,
                );
            return;
          }
          final quote = MarketQuote.fromJson(decoded);
          if (quote.symbol.isEmpty) return;
          _quotes[quote.symbol.toUpperCase()] = quote;
          state = AsyncData(Map<String, MarketQuote>.from(_quotes));
        } catch (_) {
          // Ignore malformed/non-market STOMP frames.
        }
      },
      onError: (_) {
        _handleStreamDisconnect('Market stream unavailable');
      },
      onDone: () {
        if (!state.isRefreshing) {
          _handleStreamDisconnect('Market stream disconnected');
        }
      },
    );

    return _quotes;
  }

  void _handleStreamDisconnect(String message) {
    if (_reconnectTimer != null) return;
    _connectionStableTimer?.cancel();
    if (_reconnectAttempt >= _reconnectDelays.length) {
      ref.read(connectionNoticeProvider.notifier).state =
          ConnectionNotice.serverUnavailable;
      state = AsyncError(
        ReadConnectionExhaustedException(StateError(message)),
        StackTrace.current,
      );
    } else {
      state = AsyncError(message, StackTrace.current);
    }
    _scheduleReconnect();
  }

  void _scheduleReconnect() {
    if (_reconnectTimer != null ||
        ref.read(networkAvailabilityProvider).valueOrNull == false) {
      return;
    }
    final delayIndex = min(_reconnectAttempt, _reconnectDelays.length - 1);
    _reconnectAttempt++;
    _reconnectTimer = Timer(_reconnectDelays[delayIndex], () {
      _reconnectTimer = null;
      if (ref.read(networkAvailabilityProvider).valueOrNull == false) return;
      ref.invalidateSelf();
    });
  }

  static const _reconnectDelays = [
    Duration(milliseconds: 1500),
    Duration(seconds: 3),
    Duration(seconds: 6),
    Duration(seconds: 12),
    Duration(seconds: 24),
    Duration(seconds: 30),
  ];
}
