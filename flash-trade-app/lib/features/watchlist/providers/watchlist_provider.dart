import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'dart:convert';
import 'package:web_socket_channel/web_socket_channel.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/constants/api_constants.dart';
import '../../../core/storage/secure_storage.dart';
import '../data/watchlist_repository.dart';
import '../domain/market_quote.dart';
import '../domain/watchlist_item.dart';

final watchlistRepositoryProvider = Provider<WatchlistRepository>((ref) {
  return WatchlistRepository(DioClient.instance.dio);
});

final watchlistProvider = FutureProvider<List<WatchlistItem>>((ref) {
  return ref.read(watchlistRepositoryProvider).getWatchlist();
});

final marketQuotesProvider =
    AsyncNotifierProvider<MarketQuotesNotifier, Map<String, MarketQuote>>(
      MarketQuotesNotifier.new,
    );

class MarketQuotesNotifier extends AsyncNotifier<Map<String, MarketQuote>> {
  WebSocketChannel? _channel;
  final Map<String, MarketQuote> _quotes = {};

  @override
  Future<Map<String, MarketQuote>> build() async {
    final items = await ref.watch(watchlistProvider.future);
    final symbols = items
        .map((item) => item.symbol.trim().toUpperCase())
        .where((symbol) => symbol.isNotEmpty)
        .toSet();
    if (symbols.isEmpty) return _quotes;

    final baseUri = Uri.parse(ApiConstants.baseUrl);
    final scheme = baseUri.scheme == 'https' ? 'wss' : 'ws';
    final socketUri = Uri(
      scheme: scheme,
      host: baseUri.host,
      port: baseUri.hasPort ? baseUri.port : null,
      path: '/ws/websocket',
    );

    final token = await SecureStorageService.getAccessToken();
    _channel = WebSocketChannel.connect(socketUri);
    ref.onDispose(() async {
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
          for (final symbol in symbols) {
            final destination = '/topic/market/$symbol';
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
        try {
          final decoded = jsonDecode(payload) as Map<String, dynamic>;
          final quote = MarketQuote.fromJson(decoded);
          if (quote.symbol.isEmpty) return;
          _quotes[quote.symbol.toUpperCase()] = quote;
          state = AsyncData(Map<String, MarketQuote>.from(_quotes));
        } catch (_) {
          // Ignore malformed/non-market STOMP frames.
        }
      },
      onError: (_) {
        state = const AsyncError('Market stream unavailable', StackTrace.empty);
      },
      onDone: () {
        if (!state.isRefreshing) {
          state = const AsyncError(
            'Market stream disconnected',
            StackTrace.empty,
          );
        }
      },
    );

    return _quotes;
  }
}
