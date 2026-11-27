import 'package:dio/dio.dart';
import '../../../core/constants/api_constants.dart';

class TradeRepository {
  const TradeRepository(this._dio);
  final Dio _dio;

  Future<void> placeOrder({
    required String symbol,
    required String side,
    required String positionEffect,
    required String orderType,
    required int quantity,
    required String clientOrderId,
    double? price,
  }) async {
    final data = <String, dynamic>{
      'symbol': symbol,
      'side': side,
      'positionEffect': positionEffect,
      'orderType': orderType,
      'quantity': quantity,
      'clientOrderId': clientOrderId,
      if (price != null) 'limitPrice': price,
    };
    await _dio.post(ApiConstants.placeOrder, data: data);
  }
}
