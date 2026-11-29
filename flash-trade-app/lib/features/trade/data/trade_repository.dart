import 'package:dio/dio.dart';
import '../../../core/constants/api_constants.dart';
import '../domain/close_all_positions.dart';

class TradeRepository {
  const TradeRepository(this._dio);
  final Dio _dio;

  Future<void> placeOrder({
    required String symbol,
    required String side,
    required String orderType,
    required int quantity,
    required String clientOrderId,
    double? price,
  }) async {
    final data = <String, dynamic>{
      'symbol': symbol,
      'side': side,
      'orderType': orderType,
      'quantity': quantity,
      'clientOrderId': clientOrderId,
      if (price != null) 'limitPrice': price,
    };
    await _dio.post(ApiConstants.placeOrder, data: data);
  }

  Future<CloseAllPositionsPreview> previewCloseAllPositions({
    required String clientOperationId,
  }) async {
    final response = await _dio.post(
      ApiConstants.closeAllPositionsPreview,
      data: {'clientOperationId': clientOperationId},
    );
    final data = response.data;
    if (data is! Map) {
      throw const FormatException('Close-all preview response is invalid');
    }
    return CloseAllPositionsPreview.fromJson(Map<String, dynamic>.from(data));
  }

  Future<CloseAllPositionsExecution> executeCloseAllPositions({
    required String clientOperationId,
    required String snapshotFingerprint,
  }) async {
    final response = await _dio.post(
      ApiConstants.closeAllPositions,
      data: {
        'clientOperationId': clientOperationId,
        'snapshotFingerprint': snapshotFingerprint,
      },
    );
    final data = response.data;
    if (data is! Map) {
      throw const FormatException('Close-all execution response is invalid');
    }
    return CloseAllPositionsExecution.fromJson(Map<String, dynamic>.from(data));
  }
}
