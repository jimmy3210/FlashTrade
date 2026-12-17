class CloseOrderPlan {
  const CloseOrderPlan({
    required this.symbol,
    required this.side,
    required this.positionEffect,
    required this.quantity,
    required this.orderType,
    required this.timeInForce,
  });

  final String symbol;
  final String side;
  final String positionEffect;
  final int quantity;
  final String orderType;
  final String timeInForce;

  factory CloseOrderPlan.fromJson(Map<String, dynamic> json) => CloseOrderPlan(
    symbol: _requiredString(json, 'symbol'),
    side: _requiredString(json, 'side'),
    positionEffect: _requiredString(json, 'positionEffect'),
    quantity: _requiredInt(json, 'quantity'),
    orderType: _requiredString(json, 'orderType'),
    timeInForce: _requiredString(json, 'timeInForce'),
  );
}

class CloseAllPositionsPreview {
  const CloseAllPositionsPreview({
    required this.clientOperationId,
    required this.snapshotFingerprint,
    required this.orders,
  });

  final String clientOperationId;
  final String snapshotFingerprint;
  final List<CloseOrderPlan> orders;

  factory CloseAllPositionsPreview.fromJson(Map<String, dynamic> json) {
    final rawOrders = json['orders'];
    if (rawOrders is! List) {
      throw const FormatException('Close-all preview orders are invalid');
    }
    final clientOperationId = _requiredString(json, 'clientOperationId');
    final snapshotFingerprint = _requiredString(json, 'snapshotFingerprint');
    if (!RegExp(r'^[0-9a-fA-F]{32}$').hasMatch(clientOperationId) ||
        !RegExp(r'^[0-9a-fA-F]{64}$').hasMatch(snapshotFingerprint)) {
      throw const FormatException('Close-all preview identifiers are invalid');
    }
    return CloseAllPositionsPreview(
      clientOperationId: clientOperationId,
      snapshotFingerprint: snapshotFingerprint,
      orders: List.unmodifiable(
        rawOrders.map(
          (item) => CloseOrderPlan.fromJson(_requiredMap(item, 'orders item')),
        ),
      ),
    );
  }
}

class CloseOrderExecutionResult {
  const CloseOrderExecutionResult({
    required this.symbol,
    required this.side,
    required this.positionEffect,
    required this.quantity,
    required this.status,
    this.externalOrderId,
    this.message,
  });

  final String symbol;
  final String side;
  final String positionEffect;
  final int quantity;
  final String status;
  final String? externalOrderId;
  final String? message;

  factory CloseOrderExecutionResult.fromJson(Map<String, dynamic> json) =>
      CloseOrderExecutionResult(
        symbol: _requiredString(json, 'symbol'),
        side: _requiredString(json, 'side'),
        positionEffect: _requiredString(json, 'positionEffect'),
        quantity: _requiredInt(json, 'quantity'),
        status: _requiredString(json, 'status'),
        externalOrderId: _optionalString(json, 'externalOrderId'),
        message: _optionalString(json, 'message'),
      );
}

class CloseAllPositionsExecution {
  const CloseAllPositionsExecution({
    required this.clientOperationId,
    required this.allAccepted,
    required this.results,
  });

  final String clientOperationId;
  final bool allAccepted;
  final List<CloseOrderExecutionResult> results;

  factory CloseAllPositionsExecution.fromJson(Map<String, dynamic> json) {
    final rawResults = json['results'];
    if (rawResults is! List || json['allAccepted'] is! bool) {
      throw const FormatException('Close-all execution response is invalid');
    }
    final clientOperationId = _requiredString(json, 'clientOperationId');
    if (!RegExp(r'^[0-9a-fA-F]{32}$').hasMatch(clientOperationId)) {
      throw const FormatException('Close-all execution identifier is invalid');
    }
    return CloseAllPositionsExecution(
      clientOperationId: clientOperationId,
      allAccepted: json['allAccepted'] as bool,
      results: List.unmodifiable(
        rawResults.map(
          (item) => CloseOrderExecutionResult.fromJson(
            _requiredMap(item, 'results item'),
          ),
        ),
      ),
    );
  }
}

String _requiredString(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value is! String || value.isEmpty) {
    throw FormatException('Expected non-empty "$key"');
  }
  return value;
}

int _requiredInt(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value is! num || value % 1 != 0 || value <= 0) {
    throw FormatException('Expected integer "$key"');
  }
  return value.toInt();
}

String? _optionalString(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value == null) return null;
  if (value is! String) {
    throw FormatException('Expected string "$key"');
  }
  return value;
}

Map<String, dynamic> _requiredMap(dynamic value, String field) {
  if (value is! Map) {
    throw FormatException('Expected object "$field"');
  }
  try {
    return Map<String, dynamic>.from(value);
  } on TypeError {
    throw FormatException('Invalid object "$field"');
  }
}
