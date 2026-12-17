class PositionResponse {
  const PositionResponse({
    required this.symbol,
    required this.quantity,
    required this.averageCost,
    required this.currentPrice,
    required this.marketValue,
    required this.unrealizedPnl,
    this.brokerName = '',
    this.updatedAt,
  });

  final String symbol;
  final double quantity;
  final double averageCost;
  final double currentPrice;
  final double marketValue;
  final double unrealizedPnl;
  final String brokerName;
  final String? updatedAt;

  double get unrealizedPnlRate {
    final costBasis = quantity.abs() * averageCost;
    return costBasis == 0 ? 0 : unrealizedPnl / costBasis;
  }

  PositionResponse markToMarket(double? latestPrice) {
    if (!_isValidMarketPrice(latestPrice)) return this;
    final price = latestPrice!;
    return PositionResponse(
      symbol: symbol,
      quantity: quantity,
      averageCost: averageCost,
      currentPrice: price,
      marketValue: price * quantity,
      unrealizedPnl: (price - averageCost) * quantity,
      brokerName: brokerName,
      updatedAt: updatedAt,
    );
  }

  factory PositionResponse.fromJson(Map<String, dynamic> json) =>
      PositionResponse(
        symbol: json['symbol'] as String,
        quantity: _requiredNumber(json, 'quantity'),
        averageCost: _optionalNumber(json, 'averageCost'),
        currentPrice: _optionalNumber(json, 'currentPrice'),
        marketValue: _optionalNumber(json, 'marketValue'),
        unrealizedPnl: _optionalNumber(json, 'unrealizedPnl'),
        brokerName: json['brokerName'] as String? ?? '',
        updatedAt: json['updatedAt'] as String?,
      );
}

class PortfolioSyncStatusResponse {
  const PortfolioSyncStatusResponse({
    required this.brokerName,
    required this.orders,
    required this.positions,
  });

  final String brokerName;
  final PortfolioSyncState orders;
  final PortfolioSyncState positions;

  bool get isRunning => orders.isRunning || positions.isRunning;

  factory PortfolioSyncStatusResponse.fromJson(Map<String, dynamic> json) =>
      PortfolioSyncStatusResponse(
        brokerName: json['brokerName'] as String,
        orders: PortfolioSyncState.fromJson(
          json['orders'] as Map<String, dynamic>,
        ),
        positions: PortfolioSyncState.fromJson(
          json['positions'] as Map<String, dynamic>,
        ),
      );
}

class PortfolioSyncState {
  const PortfolioSyncState({
    required this.status,
    this.lastAttemptAt,
    this.lastSuccessAt,
    this.errorCode,
  });

  final String status;
  final String? lastAttemptAt;
  final String? lastSuccessAt;
  final String? errorCode;

  bool get isRunning => status == 'RUNNING';

  factory PortfolioSyncState.fromJson(Map<String, dynamic> json) =>
      PortfolioSyncState(
        status: json['status'] as String,
        lastAttemptAt: json['lastAttemptAt'] as String?,
        lastSuccessAt: json['lastSuccessAt'] as String?,
        errorCode: json['errorCode'] as String?,
      );
}

class AssetViewResponse {
  const AssetViewResponse({
    required this.symbol,
    required this.marketValue,
    required this.unrealizedPnl,
    required this.currentPrice,
    required this.quantity,
    required this.costValue,
    this.averageCost,
    this.realizedPnl,
    this.totalPnl,
    this.totalQuantity,
  });

  final String symbol;
  final double marketValue;
  final double unrealizedPnl;
  final double currentPrice;
  final double quantity;
  final double costValue;
  final double? averageCost;
  final double? realizedPnl;
  final double? totalPnl;
  final double? totalQuantity;

  double get unrealizedPnlRate =>
      costValue == 0 ? 0 : unrealizedPnl / costValue;

  AssetViewResponse markToMarket(double? latestPrice) {
    if (!_isValidMarketPrice(latestPrice)) return this;
    final price = latestPrice!;
    final cost =
        averageCost ?? (quantity == 0 ? 0 : costValue / quantity.abs());
    final markedUnrealizedPnl = (price - cost) * quantity;
    return AssetViewResponse(
      symbol: symbol,
      marketValue: price * quantity,
      unrealizedPnl: markedUnrealizedPnl,
      currentPrice: price,
      quantity: quantity,
      costValue: costValue,
      averageCost: averageCost,
      realizedPnl: realizedPnl,
      totalPnl: (realizedPnl ?? 0) + markedUnrealizedPnl,
      totalQuantity: totalQuantity,
    );
  }

  factory AssetViewResponse.fromJson(Map<String, dynamic> json) {
    return AssetViewResponse(
      symbol: json['symbol'] as String,
      marketValue: _optionalNumber(json, 'marketValue'),
      unrealizedPnl: _optionalNumber(json, 'unrealizedPnl'),
      currentPrice: _optionalNumber(json, 'lastPrice'),
      quantity: _requiredNumber(json, 'netQuantity'),
      costValue: _optionalNumber(json, 'costValue'),
      averageCost: _nullableNumber(json, 'avgCost'),
      realizedPnl: _nullableNumber(json, 'realizedPnl'),
      totalPnl: _nullableNumber(json, 'totalPnl'),
      totalQuantity: _nullableNumber(json, 'totalQuantity'),
    );
  }
}

double _requiredNumber(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value is! num) {
    throw FormatException('Expected numeric field "$key"');
  }
  return value.toDouble();
}

bool _isValidMarketPrice(double? price) =>
    price != null && price.isFinite && price > 0;

double _optionalNumber(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value == null) return 0;
  if (value is! num) {
    throw FormatException('Expected numeric field "$key"');
  }
  return value.toDouble();
}

double? _nullableNumber(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value == null) return null;
  if (value is! num) {
    throw FormatException('Expected numeric field "$key"');
  }
  return value.toDouble();
}
