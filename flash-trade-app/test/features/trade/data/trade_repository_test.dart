import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flash_trade_app/core/constants/api_constants.dart';
import 'package:flash_trade_app/features/trade/data/trade_repository.dart';
import 'package:flash_trade_app/features/trade/domain/order_validity_window.dart';
import 'package:flash_trade_app/features/trade/providers/trade_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

void main() {
  test(
    'current account summary parses balances from the authorized endpoint',
    () async {
      final adapter = _JsonRecordingAdapter({
        'data': {
          'cashBalance': 12345.6,
          'buyingPower': 65432.1,
          'netLiquidatingValue': 98765.4,
          'lastUpdatedAt': '2026-12-13T09:45:00',
          'syncStatus': 'SUCCESS',
          'stale': false,
          'sourceEnvironment': 'LIVE',
        },
      });
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      final summary = await TradeRepository(dio).getCurrentAccountSummary();

      expect(summary.cashBalance, 12345.6);
      expect(summary.buyingPower, 65432.1);
      expect(summary.lastUpdatedAt, DateTime(2026, 12, 13, 9, 45));
      expect(summary.syncStatus, 'SUCCESS');
      expect(summary.isStale, isFalse);
      expect(summary.sourceEnvironment, 'LIVE');
      expect(adapter.requestOptions?.method, 'GET');
      expect(adapter.requestOptions?.path, ApiConstants.currentAccountSummary);
    },
  );

  test(
    'current account summary does not treat missing values as zero',
    () async {
      final adapter = _JsonRecordingAdapter({
        'data': {'cashBalance': null, 'buyingPower': null},
      });
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      final summary = await TradeRepository(dio).getCurrentAccountSummary();

      expect(summary.cashBalance, isNull);
      expect(summary.buyingPower, isNull);
    },
  );

  test(
    'account header providers do not read broker data when unbound',
    () async {
      final adapter = _JsonRecordingAdapter({});
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;
      final container = ProviderContainer(
        overrides: [
          currentAccountBoundProvider.overrideWith((ref) async => false),
          tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
        ],
      );
      addTearDown(container.dispose);

      await expectLater(
        container.read(currentAccountSummaryProvider.future),
        throwsA(isA<CurrentAccountNotBoundException>()),
      );
      await expectLater(
        container.read(currentOrderValidityWindowProvider.future),
        throwsA(isA<CurrentAccountNotBoundException>()),
      );

      expect(adapter.requestOptions, isNull);
    },
  );

  test('current order validity parses the backend window', () async {
    final adapter = _JsonRecordingAdapter({'data': 'REGULAR'});
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;

    final window = await TradeRepository(dio).getCurrentOrderValidityWindow();

    expect(window, OrderValidityWindow.regular);
    expect(adapter.requestOptions?.method, 'GET');
    expect(adapter.requestOptions?.path, ApiConstants.currentOrderValidity);
  });

  test('current order validity recognizes the overnight window', () async {
    final adapter = _JsonRecordingAdapter({'data': 'OVERNIGHT'});
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;

    final window = await TradeRepository(dio).getCurrentOrderValidityWindow();

    expect(window, OrderValidityWindow.overnight);
  });

  test(
    'close-all preview sends an operation id and parses broker orders',
    () async {
      final adapter = _JsonRecordingAdapter({
        'clientOperationId': 'a1b2c3d4e5f6478899aabbccddeeff00',
        'snapshotFingerprint': List.filled(64, 'a').join(),
        'conflictFingerprint': List.filled(64, 'b').join(),
        'orders': [
          {
            'symbol': 'AAPL',
            'side': 'SELL',
            'positionEffect': 'CLOSE',
            'quantity': 2,
            'orderType': 'MARKET',
            'timeInForce': 'DAY',
          },
        ],
        'conflicts': [],
      });
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      final preview = await TradeRepository(dio).previewCloseAllPositions(
        clientOperationId: 'a1b2c3d4e5f6478899aabbccddeeff00',
      );

      expect(adapter.requestOptions?.method, 'POST');
      expect(
        adapter.requestOptions?.path,
        ApiConstants.closeAllPositionsPreview,
      );
      expect(adapter.requestOptions?.data, {
        'clientOperationId': 'a1b2c3d4e5f6478899aabbccddeeff00',
      });
      expect(preview.orders.single.symbol, 'AAPL');
      expect(preview.orders.single.quantity, 2);
      expect(preview.conflictFingerprint, List.filled(64, 'b').join());
    },
  );

  test(
    'close-all conflict cancellation sends both preview fingerprints',
    () async {
      final adapter = _JsonRecordingAdapter({
        'clientOperationId': 'a1b2c3d4e5f6478899aabbccddeeff00',
        'allTerminal': true,
        'results': [
          {
            'symbol': 'AAPL',
            'side': 'BUY',
            'quantity': 2,
            'status': 'CANCELLED',
          },
        ],
      });
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      final result = await TradeRepository(dio).cancelCloseAllConflicts(
        clientOperationId: 'a1b2c3d4e5f6478899aabbccddeeff00',
        snapshotFingerprint: List.filled(64, 'a').join(),
        conflictFingerprint: List.filled(64, 'b').join(),
      );

      expect(
        adapter.requestOptions?.path,
        ApiConstants.closeAllPositionsCancelConflicts,
      );
      expect(adapter.requestOptions?.data, {
        'clientOperationId': 'a1b2c3d4e5f6478899aabbccddeeff00',
        'snapshotFingerprint': List.filled(64, 'a').join(),
        'conflictFingerprint': List.filled(64, 'b').join(),
      });
      expect(result.allTerminal, isTrue);
      expect(result.results.single.status, 'CANCELLED');
    },
  );

  test(
    'close-all execute sends the confirmed fingerprint and parses outcomes',
    () async {
      final adapter = _JsonRecordingAdapter({
        'clientOperationId': 'a1b2c3d4e5f6478899aabbccddeeff00',
        'allAccepted': false,
        'results': [
          {
            'symbol': 'AAPL',
            'side': 'SELL',
            'positionEffect': 'CLOSE',
            'quantity': 2,
            'status': 'UNKNOWN',
            'externalOrderId': null,
            'message': 'Check broker orders',
          },
        ],
      });
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      final result = await TradeRepository(dio).executeCloseAllPositions(
        clientOperationId: 'a1b2c3d4e5f6478899aabbccddeeff00',
        snapshotFingerprint: List.filled(64, 'a').join(),
      );

      expect(adapter.requestOptions?.path, ApiConstants.closeAllPositions);
      expect(adapter.requestOptions?.data, {
        'clientOperationId': 'a1b2c3d4e5f6478899aabbccddeeff00',
        'snapshotFingerprint': List.filled(64, 'a').join(),
      });
      expect(result.allAccepted, isFalse);
      expect(result.results.single.status, 'UNKNOWN');
    },
  );

  test('placeOrder leaves position effect inference to the backend', () async {
    final adapter = _RecordingAdapter();
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;

    await TradeRepository(dio).placeOrder(
      symbol: 'AAPL',
      side: 'SELL',
      orderType: 'MARKET',
      quantity: 1,
      clientOrderId: 'client-order-1',
    );

    expect(adapter.requestOptions?.method, 'POST');
    expect(adapter.requestOptions?.path, ApiConstants.placeOrder);
    expect(adapter.requestOptions?.data, {
      'symbol': 'AAPL',
      'side': 'SELL',
      'orderType': 'MARKET',
      'quantity': 1,
      'timeInForce': 'AUTO',
      'clientOrderId': 'client-order-1',
    });
  });

  test('current account lookup returns the bound broker account ID', () async {
    final adapter = _JsonRecordingAdapter({
      'data': {'id': 42},
    });
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;

    expect(await TradeRepository(dio).getCurrentAccountId(), 42);
    expect(adapter.requestOptions?.method, 'GET');
    expect(adapter.requestOptions?.path, ApiConstants.currentAccount);
  });

  test(
    'current account lookup recognizes an explicitly unbound account',
    () async {
      final adapter = _JsonRecordingAdapter({
        'code': 'RESOURCE_NOT_FOUND',
        'message': 'Not found',
        'data': {'fieldErrors': [], 'traceId': 'test'},
      }, statusCode: 404);
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      expect(await TradeRepository(dio).getCurrentAccountId(), isNull);
      expect(adapter.requestOptions?.method, 'GET');
      expect(adapter.requestOptions?.path, ApiConstants.currentAccount);
    },
  );

  test(
    'current account lookup does not treat unrelated 404s as unbound',
    () async {
      final adapter = _JsonRecordingAdapter({
        'message': 'Not found',
      }, statusCode: 404);
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;

      await expectLater(
        TradeRepository(dio).hasCurrentBoundAccount(),
        throwsA(isA<DioException>()),
      );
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
        orderType: 'LIMIT',
        quantity: 1,
        clientOrderId: 'client-order-limit',
        price: 185.5,
      );

      expect(adapter.requestOptions?.data, {
        'symbol': 'AAPL',
        'side': 'BUY',
        'orderType': 'LIMIT',
        'quantity': 1,
        'timeInForce': 'AUTO',
        'clientOrderId': 'client-order-limit',
        'limitPrice': 185.5,
      });
    },
  );

  test('a new user submission gets a new id after an unknown result', () async {
    final adapter = _FailOnceAdapter();
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;
    final container = ProviderContainer(
      overrides: [
        tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
      ],
    );
    addTearDown(container.dispose);

    final notifier = container.read(tradeFormProvider.notifier);
    notifier
      ..setSymbol('AAPL')
      ..setQuantity('1');

    expect(await notifier.submitOrder(), isFalse);
    expect(
      container.read(tradeFormProvider).errorMessage,
      '订单提交结果尚未确认，请勿重复提交。',
    );
    expect(await notifier.submitOrder(), isTrue);
    expect(adapter.clientOrderIds, hasLength(2));
    expect(adapter.clientOrderIds.last, isNot(adapter.clientOrderIds.first));
  });

  test('an unconfirmed-order API error shows its safe message', () async {
    final adapter = _JsonRecordingAdapter({
      'code': 'ORDER_RESULT_UNCONFIRMED',
      'message': '该标的存在结果未确认的订单；请先核对订单状态，再下单',
      'data': {'fieldErrors': <dynamic>[], 'traceId': 'test'},
    }, statusCode: 409);
    final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
    dio.httpClientAdapter = adapter;
    final container = ProviderContainer(
      overrides: [
        tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
      ],
    );
    addTearDown(container.dispose);

    final notifier = container.read(tradeFormProvider.notifier);
    notifier
      ..setSymbol('AAPL')
      ..setQuantity('1');

    expect(await notifier.submitOrder(), isFalse);
    expect(
      container.read(tradeFormProvider).errorMessage,
      '该标的存在结果未确认的订单；请先核对订单状态，再下单',
    );
  });

  test(
    'a second submit is blocked while the first request is in flight',
    () async {
      final adapter = _WaitingAdapter();
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;
      final container = ProviderContainer(
        overrides: [
          tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
        ],
      );
      addTearDown(container.dispose);

      final notifier = container.read(tradeFormProvider.notifier);
      notifier
        ..setSymbol('AAPL')
        ..setQuantity('1');

      final firstSubmission = notifier.submitOrder();
      await adapter.requestStarted.future;

      expect(await notifier.submitOrder(), isFalse);
      expect(adapter.clientOrderIds, hasLength(1));

      adapter.response.complete(ResponseBody.fromString('', 200));
      expect(await firstSubmission, isTrue);
    },
  );

  test(
    'a definitive order rejection allows a separate user submission',
    () async {
      final adapter = _RejectOnceAdapter();
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;
      final container = ProviderContainer(
        overrides: [
          tradeRepositoryProvider.overrideWithValue(TradeRepository(dio)),
        ],
      );
      addTearDown(container.dispose);

      final notifier = container.read(tradeFormProvider.notifier);
      notifier
        ..setSymbol('AAPL')
        ..setQuantity('1');

      expect(await notifier.submitOrder(), isFalse);
      expect(container.read(tradeFormProvider).errorMessage, '订单数量无效');

      expect(await notifier.submitOrder(), isTrue);
      expect(adapter.clientOrderIds, hasLength(2));
      expect(adapter.clientOrderIds.last, isNot(adapter.clientOrderIds.first));
    },
  );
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

class _JsonRecordingAdapter extends _RecordingAdapter {
  _JsonRecordingAdapter(this.body, {this.statusCode = 200});

  final Map<String, dynamic> body;
  final int statusCode;

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requestOptions = options;
    return ResponseBody.fromString(
      jsonEncode(body),
      statusCode,
      headers: {
        Headers.contentTypeHeader: [Headers.jsonContentType],
      },
    );
  }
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

class _WaitingAdapter extends _RecordingAdapter {
  final requestStarted = Completer<void>();
  final response = Completer<ResponseBody>();
  final clientOrderIds = <String>[];

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) {
    final data = options.data as Map<String, dynamic>;
    clientOrderIds.add(data['clientOrderId'] as String);
    requestStarted.complete();
    return response.future;
  }
}

class _RejectOnceAdapter extends _RecordingAdapter {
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
      requestOptions = options;
      return ResponseBody.fromString(
        '{"code":"INVALID_ARGUMENT","message":"订单数量无效"}',
        400,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType],
        },
      );
    }
    return super.fetch(options, requestStream, cancelFuture);
  }
}
