import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flash_trade_app/core/constants/api_constants.dart';
import 'package:flash_trade_app/features/orders/data/orders_repository.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test(
    'loads live orders without pagination and cancels by broker order ID',
    () async {
      final adapter = _RecordingAdapter();
      final dio = Dio(BaseOptions(baseUrl: 'https://test.example'));
      dio.httpClientAdapter = adapter;
      final repository = OrdersRepository(dio);

      final orders = await repository.getOrders();

      expect(adapter.requestOptions?.path, ApiConstants.orders);
      expect(adapter.requestOptions?.queryParameters['paginated'], false);
      expect(orders.single.id, 'broker-order-123');
      expect(orders.single.externalOrderId, 'broker-order-123');
      expect(orders.single.quantity, 1.5);
      expect(orders.single.orderType, isNull);

      await repository.cancelOrder(orders.single.externalOrderId);

      expect(adapter.requestOptions?.method, 'DELETE');
      expect(
        adapter.requestOptions?.path,
        '${ApiConstants.placeOrder}/broker-order-123',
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
    return ResponseBody.fromString(
      '[{"id":null,"externalOrderId":"broker-order-123","symbol":"AAPL",'
      '"side":"BUY","positionEffect":"OPEN","quantity":1.5,"price":190.25,'
      '"status":"PENDING","createdAt":"2026-11-21T00:00:00"}]',
      200,
      headers: {
        Headers.contentTypeHeader: ['application/json'],
      },
    );
  }

  @override
  void close({bool force = false}) {}
}
