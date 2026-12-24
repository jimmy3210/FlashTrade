import 'package:dio/dio.dart';
import '../../../core/constants/api_constants.dart';
import '../domain/models.dart';

class OrdersRepository {
  const OrdersRepository(this._dio);
  final Dio _dio;

  Future<List<OrderResponse>> getOrders() async {
    final response = await _dio.get(
      ApiConstants.orders,
      queryParameters: const {'paginated': false},
    );
    final list = response.data as List<dynamic>;
    return list
        .map((e) => OrderResponse.fromJson(e as Map<String, dynamic>))
        .toList();
  }

  Future<List<TradeResponse>> getTrades() async {
    final response = await _dio.get(ApiConstants.trades);
    final list = response.data as List<dynamic>;
    return list
        .map((e) => TradeResponse.fromJson(e as Map<String, dynamic>))
        .toList();
  }

  Future<void> cancelOrder(String orderId) async {
    await _dio.delete(
      '${ApiConstants.placeOrder}/${Uri.encodeComponent(orderId)}',
    );
  }

  Future<String> replaceOrder(
    String orderId, {
    required String symbol,
    required String side,
    required String positionEffect,
    required String orderType,
    required int quantity,
    required String timeInForce,
    double? limitPrice,
  }) async {
    final response = await _dio.put(
      '${ApiConstants.placeOrder}/${Uri.encodeComponent(orderId)}',
      data: {
        'symbol': symbol,
        'side': side,
        'positionEffect': positionEffect,
        'orderType': orderType,
        'quantity': quantity,
        'timeInForce': timeInForce,
        if (limitPrice != null) 'limitPrice': limitPrice,
      },
    );
    final data = response.data;
    if (data is! Map<String, dynamic> ||
        data['externalOrderId'] is! String ||
        (data['externalOrderId'] as String).isEmpty) {
      throw const FormatException('改单响应缺少订单标识');
    }
    return data['externalOrderId'] as String;
  }

  Future<void> refreshOrderStatus(String orderId) async {
    await _dio.get(
      '${ApiConstants.placeOrder}/${Uri.encodeComponent(orderId)}/status',
    );
  }
}
