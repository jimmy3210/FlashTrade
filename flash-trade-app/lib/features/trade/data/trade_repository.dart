import 'package:dio/dio.dart';
import '../../../core/constants/api_constants.dart';
import '../../../core/network/api_interceptor.dart';
import '../domain/close_all_positions.dart';
import '../domain/current_account_summary.dart';
import '../domain/order_validity_window.dart';

class TradeRepository {
  const TradeRepository(this._dio);
  final Dio _dio;

  Future<int?> getCurrentAccountId() async {
    try {
      final response = await _dio.get(ApiConstants.currentAccount);
      final responseData = response.data;
      final data = responseData is Map && responseData.containsKey('data')
          ? responseData['data']
          : responseData;
      if (data is! Map) {
        throw const FormatException('Current account response is invalid');
      }
      final id = data['id'];
      if (id is! num || !id.isFinite || id <= 0 || id.toInt() != id) {
        throw const FormatException('Current account ID is invalid');
      }
      return id.toInt();
    } on DioException catch (exception) {
      final responseError = exception.error;
      final apiError = responseError is ApiError
          ? responseError
          : ApiError.tryParse(exception.response?.data);
      if (exception.response?.statusCode == 404 &&
          apiError?.code == 'RESOURCE_NOT_FOUND') {
        return null;
      }
      rethrow;
    }
  }

  Future<bool> hasCurrentBoundAccount() async =>
      await getCurrentAccountId() != null;

  Future<OrderValidityWindow> getCurrentOrderValidityWindow() async {
    final response = await _dio.get(ApiConstants.currentOrderValidity);
    final responseData = response.data;
    final data = responseData is Map ? responseData['data'] : responseData;
    return OrderValidityWindow.fromApiValue(data);
  }

  Future<CurrentAccountSummary> getCurrentAccountSummary() async {
    final response = await _dio.get(ApiConstants.currentAccountSummary);
    final responseData = response.data;
    final data = responseData is Map && responseData.containsKey('data')
        ? responseData['data']
        : responseData;
    if (data is! Map) {
      throw const FormatException('Account summary response is invalid');
    }
    return CurrentAccountSummary.fromJson(Map<String, dynamic>.from(data));
  }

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
      'timeInForce': 'AUTO',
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

  Future<CloseAllConflictCancellation> cancelCloseAllConflicts({
    required String clientOperationId,
    required String snapshotFingerprint,
    required String conflictFingerprint,
  }) async {
    final response = await _dio.post(
      ApiConstants.closeAllPositionsCancelConflicts,
      data: {
        'clientOperationId': clientOperationId,
        'snapshotFingerprint': snapshotFingerprint,
        'conflictFingerprint': conflictFingerprint,
      },
    );
    final data = response.data;
    if (data is! Map) {
      throw const FormatException(
        'Close-all conflict cancellation response is invalid',
      );
    }
    return CloseAllConflictCancellation.fromJson(
      Map<String, dynamic>.from(data),
    );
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
