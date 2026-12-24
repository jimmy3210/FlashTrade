const _genericApiErrorMessage = '请求暂时无法完成，请稍后重试';

final _internalProviderDetails = RegExp(
  r'\b(?:tastytrade|tastyworks|e\*?trade|schwab|mock|sandbox|live|production|broker)\b|券商',
  caseSensitive: false,
);

String sanitizeProviderMessage(String message, {required String fallback}) {
  final normalized = message.trim();
  if (_internalProviderDetails.hasMatch(normalized)) return fallback;
  return normalized;
}

String apiErrorFallback(String code) => switch (code) {
  'TOO_MANY_REQUESTS' => '请求繁忙，请稍后重试',
  'BROKER_UNAVAILABLE' => '暂时不可用',
  'BROKER_REJECTED' => '订单未被接受，请检查订单信息',
  'ORDER_RESULT_UNCONFIRMED' => '订单提交结果尚未确认；请勿重复提交',
  _ => _genericApiErrorMessage,
};

String sanitizeApiErrorMessage(String message, String code) =>
    sanitizeProviderMessage(message, fallback: apiErrorFallback(code));

String? sanitizeApiResponseMessage(
  Object? responseData, {
  required String fallback,
}) {
  if (responseData is! Map) return null;
  final message = responseData['message'];
  if (message is! String || message.trim().isEmpty) return null;
  return sanitizeProviderMessage(message, fallback: fallback);
}
