class OrderResponse {
  const OrderResponse({
    required this.id,
    required this.externalOrderId,
    required this.symbol,
    required this.side,
    this.positionEffect,
    this.orderType,
    this.timeInForce,
    this.stopPrice,
    this.brokerName,
    this.orderSource = 'FLASH_TRADE',
    required this.quantity,
    this.filledQuantity,
    this.price,
    required this.status,
    required this.createdAt,
    this.failureReason,
    this.failureReasonDetail,
  });

  final String id;
  final String externalOrderId;
  final String symbol;
  final String side;
  final String? positionEffect;
  final String? orderType;
  final String? timeInForce;
  final double? stopPrice;
  final String? brokerName;
  final String orderSource;
  final double quantity;
  final double? filledQuantity;
  final double? price;
  final String status;
  final String createdAt;
  final String? failureReason;
  final String? failureReasonDetail;

  factory OrderResponse.fromJson(Map<String, dynamic> json) => OrderResponse(
    id: (json['id'] ?? json['externalOrderId']).toString(),
    externalOrderId: (json['externalOrderId'] ?? '').toString(),
    symbol: json['symbol'] as String,
    side: json['side'] as String,
    positionEffect: json['positionEffect'] as String?,
    orderType: json['orderType'] as String?,
    timeInForce: json['timeInForce'] as String?,
    stopPrice: json['stopPrice'] != null
        ? (json['stopPrice'] as num).toDouble()
        : null,
    brokerName: json['brokerName'] as String?,
    quantity: (json['quantity'] as num).toDouble(),
    filledQuantity: (json['filledQuantity'] as num?)?.toDouble(),
    price: json['price'] != null ? (json['price'] as num).toDouble() : null,
    status: json['status'] as String? ?? 'UNKNOWN',
    orderSource: json['orderSource'] as String? ?? 'FLASH_TRADE',
    createdAt: json['createdAt'] as String? ?? '',
    failureReason: json['failureReason'] as String?,
    failureReasonDetail: json['failureReasonDetail'] as String?,
  );
}

class TradeResponse {
  const TradeResponse({
    required this.id,
    required this.orderId,
    required this.symbol,
    required this.side,
    required this.quantity,
    required this.executedPrice,
    required this.executedAt,
    this.commission = 0.0,
    this.brokerName = '',
  });

  final String id;
  final String orderId;
  final String symbol;
  final String side;
  final int quantity;
  final double executedPrice;
  final String executedAt;
  final double commission;
  final String brokerName;

  factory TradeResponse.fromJson(Map<String, dynamic> json) => TradeResponse(
    id: json['id'] as String,
    orderId: json['orderId'] as String? ?? '',
    symbol: json['symbol'] as String,
    side: json['side'] as String,
    quantity: (json['quantity'] as num).toInt(),
    executedPrice: (json['executedPrice'] as num).toDouble(),
    executedAt: json['executedAt'] as String? ?? '',
    commission: json['commission'] != null
        ? (json['commission'] as num).toDouble()
        : 0.0,
    brokerName: json['brokerName'] as String? ?? '',
  );
}
