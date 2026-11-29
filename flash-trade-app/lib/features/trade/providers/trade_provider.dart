import 'dart:math';

import 'package:dio/dio.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/network/dio_client.dart';
import '../../../core/storage/secure_storage.dart';
import '../data/trade_repository.dart';
import '../domain/trade_form_state.dart';

final tradeRepositoryProvider = Provider<TradeRepository>((ref) {
  return TradeRepository(DioClient.instance.dio);
});

abstract interface class PendingOrderStore {
  Future<String?> getActiveUsername();
  Future<String?> read(String username);
  Future<void> write(String username, String clientOrderId);
  Future<void> clear(String username);
}

class SecurePendingOrderStore implements PendingOrderStore {
  @override
  Future<String?> getActiveUsername() =>
      SecureStorageService.getActiveUsername();

  @override
  Future<String?> read(String username) =>
      SecureStorageService.getPendingOrderId(username);

  @override
  Future<void> write(String username, String clientOrderId) =>
      SecureStorageService.savePendingOrderId(
        username: username,
        clientOrderId: clientOrderId,
      );

  @override
  Future<void> clear(String username) =>
      SecureStorageService.clearPendingOrderId(username);
}

final pendingOrderStoreProvider = Provider<PendingOrderStore>(
  (ref) => SecurePendingOrderStore(),
);

/// 銘柄プリセット用プロバイダー（ポートフォリオ画面からタップ時に設定）
final selectedSymbolProvider = StateProvider<String>((ref) => '');

class TradeFormNotifier extends StateNotifier<TradeFormState> {
  TradeFormNotifier(Ref ref)
    : _ref = ref,
      _pendingOrderStore = ref.read(pendingOrderStoreProvider),
      super(const TradeFormState(isRestoringPendingOrder: true)) {
    _pendingOrderRecovery = _restorePendingOrder();
  }

  final Ref _ref;
  final PendingOrderStore _pendingOrderStore;
  static final Random _secureRandom = Random.secure();
  static const _definitiveRejectionStatusCodes = {400, 401, 403, 404, 422, 429};
  String? _pendingClientOrderId;
  String? _pendingOrderUsername;
  late Future<void> _pendingOrderRecovery;

  Future<void> get ready => _pendingOrderRecovery;

  void setSymbol(String v) => state = state.copyWith(symbol: v.toUpperCase());
  void setSide(String v) => state = state.copyWith(side: v);
  void setOrderType(String v) => state = state.copyWith(orderType: v);
  void setQuantity(String v) => state = state.copyWith(quantity: v);
  void setPrice(String v) => state = state.copyWith(price: v);

  Future<bool> submitOrder() async {
    await _pendingOrderRecovery;
    if (state.isLoading) return false;
    if (state.hasUnconfirmedOrder ||
        state.pendingOrderStorageUnavailable ||
        state.isRestoringPendingOrder) {
      state = state.copyWith(errorMessage: '前次下单结果尚未核实，请先查询券商订单状态');
      return false;
    }

    final form = state;
    final username = _pendingOrderUsername;
    if (username == null) {
      state = state.copyWith(
        pendingOrderStorageUnavailable: true,
        errorMessage: '无法确认当前登录用户，未发送订单；请重新登录后重试',
      );
      return false;
    }

    final int quantity;
    final double? price;
    try {
      quantity = int.parse(form.quantity);
      price = form.orderType == 'LIMIT' ? double.parse(form.price) : null;
    } on FormatException {
      state = state.copyWith(isLoading: false, errorMessage: '请输入有效的数量和价格');
      return false;
    }

    final clientOrderId = _clientOrderIdFor();
    state = form.copyWith(isLoading: true, errorMessage: null);
    try {
      await _pendingOrderStore.write(username, clientOrderId);
    } on PlatformException {
      _setPendingOrderStorageUnavailable('无法安全保存订单恢复记录，订单未发送；请重试恢复状态');
      return false;
    } on MissingPluginException {
      _setPendingOrderStorageUnavailable('安全存储不可用，订单未发送；请重试恢复状态');
      return false;
    }

    state = state.copyWith(hasUnconfirmedOrder: true);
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
      final response = exception.response?.data;
      final responseMessage = response is Map ? response['message'] : null;
      final errorMessage =
          responseMessage is String && responseMessage.isNotEmpty
          ? responseMessage
          : '订单未被接受，请检查输入或账户状态后重试';
      if (_definitiveRejectionStatusCodes.contains(
        exception.response?.statusCode,
      )) {
        try {
          await _pendingOrderStore.clear(username);
        } on PlatformException {
          _setPendingOrderStorageUnavailable('订单已被拒绝，但无法清除本地待核标记；请恢复安全存储后重试');
          return false;
        } on MissingPluginException {
          _setPendingOrderStorageUnavailable('订单已被拒绝，但安全存储不可用；请恢复后重试');
          return false;
        }
        _pendingClientOrderId = null;
        state = form.copyWith(
          isLoading: false,
          hasUnconfirmedOrder: false,
          pendingOrderStorageUnavailable: false,
          errorMessage: errorMessage,
        );
        return false;
      }
      state = form.copyWith(
        isLoading: false,
        hasUnconfirmedOrder: true,
        errorMessage: responseMessage is String && responseMessage.isNotEmpty
            ? responseMessage
            : '提交结果未确认，请核对订单状态后再操作',
      );
      return false;
    }

    try {
      await _pendingOrderStore.clear(username);
    } on PlatformException {
      _setPendingOrderStorageUnavailable('订单请求已确认，但无法清除本地待核对标记；请核对订单列表后重试');
      return true;
    } on MissingPluginException {
      _setPendingOrderStorageUnavailable('订单请求已确认，但安全存储不可用；请核对订单列表后重试');
      return true;
    }

    _pendingClientOrderId = null;
    state = const TradeFormState();
    return true;
  }

  Future<void> refreshPendingOrder() async {
    _pendingOrderRecovery = _restorePendingOrder();
    await _pendingOrderRecovery;
  }

  Future<void> _restorePendingOrder() async {
    state = state.copyWith(
      isRestoringPendingOrder: true,
      pendingOrderStorageUnavailable: false,
      errorMessage: null,
    );
    try {
      final username = await _pendingOrderStore.getActiveUsername();
      if (username == null || username.trim().isEmpty) {
        throw StateError('No active username is available');
      }
      final clientOrderId = await _pendingOrderStore.read(username);
      _pendingOrderUsername = username;
      _pendingClientOrderId = clientOrderId;
      state = state.copyWith(
        isRestoringPendingOrder: false,
        hasUnconfirmedOrder: clientOrderId != null,
        pendingOrderStorageUnavailable: false,
        errorMessage: clientOrderId == null ? null : '检测到尚待核对的下单请求；请先检查券商订单状态',
      );
    } on PlatformException {
      _setPendingOrderStorageUnavailable();
    } on MissingPluginException {
      _setPendingOrderStorageUnavailable();
    } on StateError {
      _pendingOrderUsername = null;
      _pendingClientOrderId = null;
      state = state.copyWith(
        isRestoringPendingOrder: false,
        hasUnconfirmedOrder: false,
        pendingOrderStorageUnavailable: true,
        errorMessage: '无法确认当前登录用户，请重新登录后恢复下单',
      );
    }
  }

  Future<bool> confirmPendingOrderReconciled() async {
    await refreshPendingOrder();
    final username = _pendingOrderUsername;
    if (username == null || !state.hasUnconfirmedOrder) {
      return !state.pendingOrderStorageUnavailable;
    }
    try {
      await _pendingOrderStore.clear(username);
    } on PlatformException {
      _setPendingOrderStorageUnavailable();
      return false;
    } on MissingPluginException {
      _setPendingOrderStorageUnavailable();
      return false;
    }
    _pendingClientOrderId = null;
    state = const TradeFormState();
    return true;
  }

  void _setPendingOrderStorageUnavailable([String? message]) {
    state = state.copyWith(
      isLoading: false,
      isRestoringPendingOrder: false,
      hasUnconfirmedOrder: true,
      pendingOrderStorageUnavailable: true,
      errorMessage: message ?? '无法读取安全存储中的待核对订单记录，为避免重复下单已暂停提交',
    );
  }

  void reset() {
    if (state.hasUnconfirmedOrder ||
        state.pendingOrderStorageUnavailable ||
        state.isRestoringPendingOrder) {
      return;
    }
    _pendingClientOrderId = null;
    state = const TradeFormState();
  }

  String _clientOrderIdFor() {
    _pendingClientOrderId ??= List<int>.generate(
      16,
      (_) => _secureRandom.nextInt(256),
    ).map((byte) => byte.toRadixString(16).padLeft(2, '0')).join();
    return _pendingClientOrderId!;
  }
}

final tradeFormProvider =
    StateNotifierProvider<TradeFormNotifier, TradeFormState>(
      (ref) => TradeFormNotifier(ref),
    );
