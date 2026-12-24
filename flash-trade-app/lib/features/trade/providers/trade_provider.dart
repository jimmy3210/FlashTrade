import 'dart:async';
import 'dart:convert';
import 'dart:math';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:web_socket_channel/web_socket_channel.dart';

import '../../../core/constants/api_constants.dart';
import '../../../core/network/api_interceptor.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/network/read_retry.dart';
import '../../../core/network/user_error_message.dart';
import '../../../core/storage/secure_storage.dart';
import '../../auth/providers/user_session_provider.dart';
import '../data/trade_repository.dart';
import '../domain/current_account_summary.dart';
import '../domain/order_validity_window.dart';
import '../domain/trade_form_state.dart';

final tradeRepositoryProvider = Provider<TradeRepository>((ref) {
  return TradeRepository(DioClient.instance.dio);
});

final currentAccountBindingRecoveryProvider = StateProvider<bool>((ref) {
  ref.watch(userSessionGenerationProvider);
  return false;
});

final currentBrokerAccountIdProvider = FutureProvider.autoDispose<int?>((
  ref,
) async {
  ref.watch(userSessionGenerationProvider);
  return readWithConnectionRetry(
    ref,
    key: 'current-trade-account',
    request: () => ref.read(tradeRepositoryProvider).getCurrentAccountId(),
  );
});

final currentAccountBoundProvider = FutureProvider.autoDispose<bool>((
  ref,
) async {
  ref.watch(userSessionGenerationProvider);
  var disposed = false;
  ref.onDispose(() => disposed = true);
  final recoveryActive = ref.read(currentAccountBindingRecoveryProvider);

  void scheduleRecoveryCheck() {
    final timer = Timer(
      const Duration(seconds: 30),
      () => ref.invalidate(currentBrokerAccountIdProvider),
    );
    ref.onDispose(timer.cancel);
  }

  try {
    final isBound =
        await ref.watch(currentBrokerAccountIdProvider.future) != null;
    if (isBound) {
      ref.read(currentAccountBindingRecoveryProvider.notifier).state = false;
    } else if (recoveryActive && !disposed) {
      scheduleRecoveryCheck();
    }
    return isBound;
  } catch (error, stackTrace) {
    if (recoveryActive && !disposed) scheduleRecoveryCheck();
    Error.throwWithStackTrace(error, stackTrace);
  }
});

class CurrentAccountNotBoundException implements Exception {
  const CurrentAccountNotBoundException();
}

final currentAccountSummaryProvider =
    FutureProvider.autoDispose<CurrentAccountSummary>((ref) async {
      ref.watch(userSessionGenerationProvider);
      if (!await ref.watch(currentAccountBoundProvider.future)) {
        throw const CurrentAccountNotBoundException();
      }
      return readWithConnectionRetry(
        ref,
        key: 'current-account-summary',
        request: () =>
            ref.read(tradeRepositoryProvider).getCurrentAccountSummary(),
      );
    });

final currentAccountSummaryUpdatesProvider = Provider.autoDispose<void>((ref) {
  listenForNetworkAvailability(ref);
  ref.watch(userSessionGenerationProvider);
  final brokerAccountId = ref.watch(currentBrokerAccountIdProvider).valueOrNull;
  if (brokerAccountId == null) return;

  final updates = _CurrentAccountSummaryUpdates(ref);
  ref.onDispose(updates.dispose);
  unawaited(updates.connect());
});

class _CurrentAccountSummaryUpdates {
  _CurrentAccountSummaryUpdates(this.ref);

  final Ref ref;
  WebSocketChannel? _channel;
  StreamSubscription<dynamic>? _subscription;
  Timer? _reconnectTimer;
  Timer? _connectionStableTimer;
  Timer? _heartbeatTimer;
  int _reconnectAttempt = 0;
  bool _disposed = false;
  bool _connected = false;
  int _subscriptionIndex = 0;

  Future<void> connect() async {
    if (_disposed || _channel != null) return;
    try {
      final token = await SecureStorageService.getAccessToken();
      if (_disposed || token == null || token.isEmpty) return;

      final baseUri = Uri.parse(ApiConstants.baseUrl);
      final socketUri = Uri(
        scheme: baseUri.scheme == 'https' ? 'wss' : 'ws',
        host: baseUri.host,
        port: baseUri.hasPort ? baseUri.port : null,
        path: '/ws/native',
      );
      final channel = WebSocketChannel.connect(socketUri);
      _channel = channel;
      _subscription = channel.stream.listen(
        _handleFrame,
        onError: (_) => _handleDisconnect(),
        onDone: _handleDisconnect,
      );
      channel.sink.add(
        'CONNECT\n'
        'accept-version:1.2\n'
        'heart-beat:10000,10000\n'
        'Authorization:Bearer $token\n'
        '\n\x00',
      );
    } catch (_) {
      _handleDisconnect();
    }
  }

  void _handleFrame(dynamic event) {
    final frame = event.toString();
    if (frame.startsWith('CONNECTED')) {
      _connected = true;
      _connectionStableTimer?.cancel();
      _connectionStableTimer = Timer(const Duration(seconds: 30), () {
        _reconnectAttempt = 0;
      });
      _heartbeatTimer?.cancel();
      _heartbeatTimer = Timer.periodic(const Duration(seconds: 10), (_) {
        if (_connected) _channel?.sink.add('\n');
      });
      _channel?.sink.add(
        'SUBSCRIBE\n'
        'id:account-summary-${_subscriptionIndex++}\n'
        'destination:/user/queue/account-summary\n'
        '\n\x00',
      );
      ref.invalidate(currentAccountSummaryProvider);
      ref.invalidate(currentOrderValidityWindowProvider);
      return;
    }
    if (frame.startsWith('ERROR')) {
      _handleDisconnect();
      return;
    }
    if (!_connected || !frame.startsWith('MESSAGE')) return;

    final separator = frame.indexOf('\n\n');
    if (separator < 0) return;
    final payload = frame
        .substring(separator + 2)
        .replaceAll('\x00', '')
        .trim();
    if (payload.isEmpty) return;
    try {
      final decoded = jsonDecode(payload);
      if (decoded is Map) {
        switch (decoded['type']) {
          case 'ACCOUNT_SUMMARY_UPDATED':
            ref.invalidate(currentAccountSummaryProvider);
            break;
          case 'MARKET_STATUS_UPDATED':
            ref.invalidate(currentOrderValidityWindowProvider);
            break;
        }
      }
    } on FormatException {
      // Ignore malformed STOMP payloads.
    }
  }

  void _handleDisconnect() {
    if (_disposed || _reconnectTimer != null) return;
    _connected = false;
    _heartbeatTimer?.cancel();
    _heartbeatTimer = null;
    _connectionStableTimer?.cancel();
    _connectionStableTimer = null;
    final oldSubscription = _subscription;
    final oldChannel = _channel;
    _subscription = null;
    _channel = null;
    unawaited(oldSubscription?.cancel());
    unawaited(oldChannel?.sink.close());
    _scheduleReconnect();
  }

  void _scheduleReconnect() {
    if (_disposed ||
        _reconnectTimer != null ||
        ref.read(networkAvailabilityProvider).valueOrNull == false) {
      return;
    }
    final delayIndex = min(_reconnectAttempt, _reconnectDelays.length - 1);
    _reconnectAttempt++;
    _reconnectTimer = Timer(_reconnectDelays[delayIndex], () {
      _reconnectTimer = null;
      if (ref.read(networkAvailabilityProvider).valueOrNull == false) return;
      unawaited(connect());
    });
  }

  void dispose() {
    _disposed = true;
    _reconnectTimer?.cancel();
    _connectionStableTimer?.cancel();
    _heartbeatTimer?.cancel();
    unawaited(_subscription?.cancel());
    unawaited(_channel?.sink.close());
    _subscription = null;
    _channel = null;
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

final currentOrderValidityWindowProvider =
    FutureProvider.autoDispose<OrderValidityWindow>((ref) async {
      ref.watch(userSessionGenerationProvider);
      if (!await ref.watch(currentAccountBoundProvider.future)) {
        throw const CurrentAccountNotBoundException();
      }
      return readWithConnectionRetry(
        ref,
        key: 'current-account-order-validity',
        request: () =>
            ref.read(tradeRepositoryProvider).getCurrentOrderValidityWindow(),
      );
    });

void recheckCurrentAccountAfterNotFound(
  DioException exception, {
  required void Function() recheck,
}) {
  if (exception.response?.statusCode != 404) return;
  recheck();
}

/// 銘柄プリセット用プロバイダー（ポートフォリオ画面からタップ時に設定）
final selectedSymbolProvider = StateProvider<String>((ref) {
  ref.watch(userSessionGenerationProvider);
  return '';
});

class TradeFormNotifier extends StateNotifier<TradeFormState> {
  TradeFormNotifier(Ref ref) : _ref = ref, super(const TradeFormState());

  final Ref _ref;
  static final Random _secureRandom = Random.secure();
  static const _definitiveRejectionStatusCodes = {400, 401, 403, 404, 422, 429};

  void setSymbol(String v) => state = state.copyWith(symbol: v.toUpperCase());
  void setSide(String v) => state = state.copyWith(side: v);
  void setOrderType(String v) => state = state.copyWith(orderType: v);
  void setQuantity(String v) => state = state.copyWith(quantity: v);
  void setPrice(String v) => state = state.copyWith(price: v);

  Future<bool> submitOrder() async {
    if (state.isLoading) return false;

    final form = state;
    final int quantity;
    final double? price;
    try {
      quantity = int.parse(form.quantity);
      price = form.orderType == 'LIMIT' ? double.parse(form.price) : null;
    } on FormatException {
      state = state.copyWith(isLoading: false, errorMessage: '请输入有效的数量和价格');
      return false;
    }

    final clientOrderId = _newClientOrderId();
    state = form.copyWith(isLoading: true, errorMessage: null);
    try {
      final repo = _ref.read(tradeRepositoryProvider);
      await repo.placeOrder(
        symbol: form.symbol,
        side: form.side,
        orderType: form.orderType,
        quantity: quantity,
        clientOrderId: clientOrderId,
        price: price,
      );
    } on DioException catch (exception) {
      recheckCurrentAccountAfterNotFound(
        exception,
        recheck: () {
          _ref.read(currentAccountBindingRecoveryProvider.notifier).state =
              true;
          _ref.invalidate(currentBrokerAccountIdProvider);
        },
      );
      final response = exception.response?.data;
      final apiError = ApiError.tryParse(response);
      final responseMessage =
          apiError?.message ?? (response is Map ? response['message'] : null);
      final errorMessage =
          responseMessage is String && responseMessage.isNotEmpty
          ? sanitizeProviderMessage(
              responseMessage,
              fallback: apiErrorFallback(apiError?.code ?? ''),
            )
          : '订单未被接受，请检查输入或账户状态后重试';
      if (apiError?.code == 'ORDER_RESULT_UNCONFIRMED') {
        state = form.copyWith(isLoading: false, errorMessage: errorMessage);
        return false;
      }
      if (_definitiveRejectionStatusCodes.contains(
        exception.response?.statusCode,
      )) {
        state = form.copyWith(isLoading: false, errorMessage: errorMessage);
        return false;
      }
      state = form.copyWith(
        isLoading: false,
        errorMessage: '订单提交结果尚未确认，请勿重复提交。',
      );
      return false;
    }

    state = const TradeFormState();
    return true;
  }

  void reset() => state = const TradeFormState();

  String _newClientOrderId() {
    return List<int>.generate(
      16,
      (_) => _secureRandom.nextInt(256),
    ).map((byte) => byte.toRadixString(16).padLeft(2, '0')).join();
  }
}

final tradeFormProvider =
    StateNotifierProvider<TradeFormNotifier, TradeFormState>((ref) {
      ref.watch(userSessionGenerationProvider);
      return TradeFormNotifier(ref);
    });
