import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flash_trade_app/core/constants/api_constants.dart';
import 'package:flash_trade_app/features/trade/data/trade_repository.dart';
import 'package:flash_trade_app/features/trade/providers/trade_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

void main() {
  test('placeOrder sends the explicit position effect', () async {
    final adapter = _RecordingAdapter();
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;

    await TradeRepository(dio).placeOrder(
      symbol: 'AAPL',
      side: 'SELL',
      positionEffect: 'OPEN',
      orderType: 'MARKET',
      quantity: 1,
      clientOrderId: 'client-order-1',
    );

    expect(adapter.requestOptions?.method, 'POST');
    expect(adapter.requestOptions?.path, ApiConstants.placeOrder);
    expect(adapter.requestOptions?.data, {
      'symbol': 'AAPL',
      'side': 'SELL',
      'positionEffect': 'OPEN',
      'orderType': 'MARKET',
      'quantity': 1,
      'clientOrderId': 'client-order-1',
    });
  });

  test(
    'placeOrder preserves close intent for short-position cover orders',
    () async {
      final adapter = _RecordingAdapter();
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      await TradeRepository(dio).placeOrder(
        symbol: 'AAPL',
        side: 'BUY',
        positionEffect: 'CLOSE',
        orderType: 'MARKET',
        quantity: 1,
        clientOrderId: 'client-order-2',
      );

      expect(adapter.requestOptions?.data, {
        'symbol': 'AAPL',
        'side': 'BUY',
        'positionEffect': 'CLOSE',
        'orderType': 'MARKET',
        'quantity': 1,
        'clientOrderId': 'client-order-2',
      });
    },
  );

  test(
    'placeOrder maps the limit price to the backend request field',
    () async {
      final adapter = _RecordingAdapter();
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      await TradeRepository(dio).placeOrder(
        symbol: 'AAPL',
        side: 'BUY',
        positionEffect: 'OPEN',
        orderType: 'LIMIT',
        quantity: 1,
        clientOrderId: 'client-order-limit',
        price: 185.5,
      );

      expect(adapter.requestOptions?.data, {
        'symbol': 'AAPL',
        'side': 'BUY',
        'positionEffect': 'OPEN',
        'orderType': 'LIMIT',
        'quantity': 1,
        'clientOrderId': 'client-order-limit',
        'limitPrice': 185.5,
      });
    },
  );

  test('an unconfirmed order blocks resubmission until reconciled', () async {
    final adapter = _FailOnceAdapter();
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;
    final pendingOrderStore = _MemoryPendingOrderStore();
    final container = ProviderContainer(
      overrides: [
        tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
        pendingOrderStoreProvider.overrideWithValue(pendingOrderStore),
      ],
    );
    addTearDown(container.dispose);

    final notifier = container.read(tradeFormProvider.notifier);
    await notifier.ready;
    notifier
      ..setSymbol('AAPL')
      ..setPositionEffect('OPEN')
      ..setQuantity('1');

    expect(await notifier.submitOrder(), isFalse);
    expect(container.read(tradeFormProvider).hasUnconfirmedOrder, isTrue);
    expect(await notifier.submitOrder(), isFalse);
    expect(adapter.clientOrderIds, hasLength(1));
    expect(
      pendingOrderStore.pendingOrderIds['trader-1'],
      adapter.clientOrderIds.single,
    );

    expect(await notifier.confirmPendingOrderReconciled(), isTrue);
    notifier
      ..setSymbol('AAPL')
      ..setPositionEffect('OPEN')
      ..setQuantity('1');
    expect(await notifier.submitOrder(), isTrue);
    expect(adapter.clientOrderIds, hasLength(2));
    expect(adapter.clientOrderIds.last, isNot(adapter.clientOrderIds.first));
    expect(pendingOrderStore.pendingOrderIds, isEmpty);
  });

  test(
    'a persisted unconfirmed order blocks submission after provider recreation',
    () async {
      final pendingOrderStore = _MemoryPendingOrderStore()
        ..pendingOrderIds['trader-1'] = 'client-order-from-before-restart';
      final adapter = _RecordingAdapter();
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;
      final container = ProviderContainer(
        overrides: [
          tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
          pendingOrderStoreProvider.overrideWithValue(pendingOrderStore),
        ],
      );
      addTearDown(container.dispose);

      final notifier = container.read(tradeFormProvider.notifier);
      await notifier.ready;
      notifier
        ..setSymbol('AAPL')
        ..setPositionEffect('OPEN')
        ..setQuantity('1');

      expect(container.read(tradeFormProvider).hasUnconfirmedOrder, isTrue);
      expect(await notifier.submitOrder(), isFalse);
      expect(adapter.requestOptions, isNull);

      expect(await notifier.confirmPendingOrderReconciled(), isTrue);
      notifier
        ..setSymbol('AAPL')
        ..setPositionEffect('OPEN')
        ..setQuantity('1');
      expect(await notifier.submitOrder(), isTrue);
      expect(
        adapter.requestOptions?.data['clientOrderId'],
        isNot('client-order-from-before-restart'),
      );
    },
  );
}

class _MemoryPendingOrderStore implements PendingOrderStore {
  final Map<String, String> pendingOrderIds = {};

  @override
  Future<String?> getActiveUsername() async => 'trader-1';

  @override
  Future<String?> read(String username) async => pendingOrderIds[username];

  @override
  Future<void> write(String username, String clientOrderId) async {
    pendingOrderIds[username] = clientOrderId;
  }

  @override
  Future<void> clear(String username) async {
    pendingOrderIds.remove(username);
  }
}

class _RecordingAdapter implements HttpClientAdapter {
  RequestOptions? requestOptions;

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requestOptions = options;
    return ResponseBody.fromString('', 200);
  }

  @override
  void close({bool force = false}) {}
}

class _FailOnceAdapter extends _RecordingAdapter {
  final List<String> clientOrderIds = [];

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    final data = options.data as Map<String, dynamic>;
    clientOrderIds.add(data['clientOrderId'] as String);
    if (clientOrderIds.length == 1) {
      return ResponseBody.fromString(
        '{"message":"result not confirmed"}',
        503,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType],
        },
      );
    }
    return ResponseBody.fromString('', 200);
  }
}
