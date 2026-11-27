class PositionResponse {
  const PositionResponse({
    required this.symbol,
    required this.quantity,
    required this.averageCost,
    required this.currentPrice,
    required this.marketValue,
    required this.unrealizedPnl,
    this.brokerName = '',
  });

  final String symbol;
  final double quantity;
  final double averageCost;
  final double currentPrice;
  final double marketValue;
  final double unrealizedPnl;
  final String brokerName;

  double get unrealizedPnlRate {
    final costBasis = quantity.abs() * averageCost;
    return costBasis == 0 ? 0 : unrealizedPnl / costBasis;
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
  });

  final String symbol;
  final double marketValue;
  final double unrealizedPnl;
  final double currentPrice;
  final double quantity;
  final double costValue;

  double get unrealizedPnlRate =>
      costValue == 0 ? 0 : unrealizedPnl / costValue;

  factory AssetViewResponse.fromJson(Map<String, dynamic> json) {
    return AssetViewResponse(
      symbol: json['symbol'] as String,
      marketValue: _optionalNumber(json, 'marketValue'),
      unrealizedPnl: _optionalNumber(json, 'unrealizedPnl'),
      currentPrice: _optionalNumber(json, 'lastPrice'),
      quantity: _requiredNumber(json, 'netQuantity'),
      costValue: _optionalNumber(json, 'costValue'),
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

double _optionalNumber(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value == null) return 0;
  if (value is! num) {
    throw FormatException('Expected numeric field "$key"');
  }
  return value.toDouble();
}
