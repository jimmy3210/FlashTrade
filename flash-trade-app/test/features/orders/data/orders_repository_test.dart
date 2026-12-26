import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flash_trade_app/core/constants/api_constants.dart';
import 'package:flash_trade_app/features/orders/data/orders_repository.dart';
import 'package:flash_trade_app/features/orders/domain/models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('missing local order IDs remain empty', () {
    final order = OrderResponse.fromJson({
      'id': null,
      'symbol': 'WIMI',
      'side': 'BUY',
      'quantity': 1,
      'status': 'PENDING',
      'createdAt': '2026-12-24T09:00:00',
    });

    expect(order.id, isEmpty);
  });

  test(
    'loads live orders without pagination and cancels by local order ID',
    () async {
      final adapter = _RecordingAdapter();
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;
      final repository = OrdersRepository(dio);

      final orders = await repository.getOrders();

      expect(adapter.requestOptions?.path, ApiConstants.orders);
      expect(adapter.requestOptions?.queryParameters['paginated'], false);
      expect(orders.single.id, '123');
      expect(orders.single.quantity, 1.5);
      expect(orders.single.filledQuantity, 0.5);
      expect(orders.single.orderType, 'LIMIT');
      expect(orders.single.timeInForce, 'DAY');

      await repository.cancelOrder(orders.single.id);

      expect(adapter.requestOptions?.method, 'DELETE');
      expect(adapter.requestOptions?.path, '${ApiConstants.placeOrder}/123');

      final replacementOrderId = await repository.replaceOrder(
        orders.single.id,
        symbol: 'AAPL',
        side: 'BUY',
        positionEffect: 'OPEN',
        orderType: 'LIMIT',
        quantity: 1,
        timeInForce: 'GTC',
        limitPrice: 190.25,
      );

      expect(replacementOrderId, '456');
      expect(adapter.requestOptions?.method, 'PUT');
      expect(adapter.requestOptions?.path, '${ApiConstants.placeOrder}/123');
      expect(adapter.requestOptions?.data, {
        'symbol': 'AAPL',
        'side': 'BUY',
        'positionEffect': 'OPEN',
        'orderType': 'LIMIT',
        'quantity': 1,
        'timeInForce': 'GTC',
        'limitPrice': 190.25,
      });

      await repository.refreshOrderStatus(orders.single.id);

      expect(adapter.requestOptions?.method, 'GET');
      expect(
        adapter.requestOptions?.path,
        '${ApiConstants.placeOrder}/123/status',
      );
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
    if (options.method == 'PUT') {
      return ResponseBody.fromString(
        '{"id":456}',
        200,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType],
        },
      );
    }
    return ResponseBody.fromString(
      '[{"id":123,"symbol":"AAPL",'
      '"side":"BUY","positionEffect":"OPEN","quantity":1.5,'
      '"filledQuantity":0.5,"price":190.25,'
      '"status":"PENDING","orderType":"LIMIT","timeInForce":"DAY",'
      '"brokerName":"TASTYTRADE","createdAt":"2026-11-21T00:00:00"}]',
      200,
      headers: {
        Headers.contentTypeHeader: ['application/json'],
      },
    );
  }

  @override
  void close({bool force = false}) {}
}
