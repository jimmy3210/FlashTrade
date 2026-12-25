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
    required this.conflictFingerprint,
    required this.orders,
    required this.conflicts,
  });

  final String clientOperationId;
  final String snapshotFingerprint;
  final String conflictFingerprint;
  final List<CloseOrderPlan> orders;
  final List<CloseOrderConflict> conflicts;

  factory CloseAllPositionsPreview.fromJson(Map<String, dynamic> json) {
    final rawOrders = json['orders'];
    final rawConflicts = json['conflicts'];
    if (rawOrders is! List || rawConflicts is! List) {
      throw const FormatException('Close-all preview orders are invalid');
    }
    final clientOperationId = _requiredString(json, 'clientOperationId');
    final snapshotFingerprint = _requiredString(json, 'snapshotFingerprint');
    final conflictFingerprint = _requiredString(json, 'conflictFingerprint');
    if (!RegExp(r'^[0-9a-fA-F]{32}$').hasMatch(clientOperationId) ||
        !RegExp(r'^[0-9a-fA-F]{64}$').hasMatch(snapshotFingerprint) ||
        !RegExp(r'^[0-9a-fA-F]{64}$').hasMatch(conflictFingerprint)) {
      throw const FormatException('Close-all preview identifiers are invalid');
    }
    return CloseAllPositionsPreview(
      clientOperationId: clientOperationId,
      snapshotFingerprint: snapshotFingerprint,
      conflictFingerprint: conflictFingerprint,
      orders: List.unmodifiable(
        rawOrders.map(
          (item) => CloseOrderPlan.fromJson(_requiredMap(item, 'orders item')),
        ),
      ),
      conflicts: List.unmodifiable(
        rawConflicts.map(
          (item) =>
              CloseOrderConflict.fromJson(_requiredMap(item, 'conflicts item')),
        ),
      ),
    );
  }
}

class CloseOrderConflict {
  const CloseOrderConflict({
    required this.symbol,
    required this.side,
    required this.quantity,
    required this.status,
    required this.cancellable,
  });

  final String symbol;
  final String side;
  final num quantity;
  final String status;
  final bool cancellable;

  factory CloseOrderConflict.fromJson(Map<String, dynamic> json) {
    final quantity = json['quantity'];
    final cancellable = json['cancellable'];
    if (quantity is! num || cancellable is! bool) {
      throw const FormatException('Close-all conflict response is invalid');
    }
    return CloseOrderConflict(
      symbol: _requiredString(json, 'symbol'),
      side: _requiredString(json, 'side'),
      quantity: quantity,
      status: _requiredString(json, 'status'),
      cancellable: cancellable,
    );
  }
}

class CloseOrderConflictCancellationResult {
  const CloseOrderConflictCancellationResult({
    required this.symbol,
    required this.side,
    required this.quantity,
    required this.status,
  });

  final String symbol;
  final String side;
  final num quantity;
  final String status;

  factory CloseOrderConflictCancellationResult.fromJson(
    Map<String, dynamic> json,
  ) {
    final quantity = json['quantity'];
    if (quantity is! num) {
      throw const FormatException(
        'Close-all conflict cancellation result is invalid',
      );
    }
    return CloseOrderConflictCancellationResult(
      symbol: _requiredString(json, 'symbol'),
      side: _requiredString(json, 'side'),
      quantity: quantity,
      status: _requiredString(json, 'status'),
    );
  }
}

class CloseAllConflictCancellation {
  const CloseAllConflictCancellation({
    required this.clientOperationId,
    required this.allTerminal,
    required this.results,
  });

  final String clientOperationId;
  final bool allTerminal;
  final List<CloseOrderConflictCancellationResult> results;

  factory CloseAllConflictCancellation.fromJson(Map<String, dynamic> json) {
    final rawResults = json['results'];
    if (rawResults is! List || json['allTerminal'] is! bool) {
      throw const FormatException(
        'Close-all conflict cancellation response is invalid',
      );
    }
    final clientOperationId = _requiredString(json, 'clientOperationId');
    if (!RegExp(r'^[0-9a-fA-F]{32}$').hasMatch(clientOperationId)) {
      throw const FormatException(
        'Close-all conflict cancellation identifier is invalid',
      );
    }
    return CloseAllConflictCancellation(
      clientOperationId: clientOperationId,
      allTerminal: json['allTerminal'] as bool,
      results: List.unmodifiable(
        rawResults.map(
          (item) => CloseOrderConflictCancellationResult.fromJson(
            _requiredMap(item, 'results item'),
          ),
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
  });

  final String symbol;
  final String side;
  final String positionEffect;
  final int quantity;
  final String status;

  factory CloseOrderExecutionResult.fromJson(Map<String, dynamic> json) =>
      CloseOrderExecutionResult(
        symbol: _requiredString(json, 'symbol'),
        side: _requiredString(json, 'side'),
        positionEffect: _requiredString(json, 'positionEffect'),
        quantity: _requiredInt(json, 'quantity'),
        status: _requiredString(json, 'status'),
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
