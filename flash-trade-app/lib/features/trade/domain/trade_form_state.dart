const _sentinel = Object();

class TradeFormState {
  const TradeFormState({
    this.symbol = '',
    this.side = 'BUY',
    this.positionEffect,
    this.orderType = 'MARKET',
    this.timeInForce = 'DAY',
    this.quantity = '',
    this.price = '',
    this.isLoading = false,
    this.isRestoringPendingOrder = false,
    this.hasUnconfirmedOrder = false,
    this.pendingOrderStorageUnavailable = false,
    this.errorMessage,
  });

  final String symbol;
  final String side;
  final String? positionEffect;
  final String orderType;
  final String timeInForce;
  final String quantity;
  final String price;
  final bool isLoading;
  final bool isRestoringPendingOrder;
  final bool hasUnconfirmedOrder;
  final bool pendingOrderStorageUnavailable;
  final String? errorMessage;

  TradeFormState copyWith({
    String? symbol,
    String? side,
    Object? positionEffect = _sentinel,
    String? orderType,
    String? timeInForce,
    String? quantity,
    String? price,
    bool? isLoading,
    bool? isRestoringPendingOrder,
    bool? hasUnconfirmedOrder,
    bool? pendingOrderStorageUnavailable,
    Object? errorMessage = _sentinel,
  }) {
    return TradeFormState(
      symbol: symbol ?? this.symbol,
      side: side ?? this.side,
      positionEffect: identical(positionEffect, _sentinel)
          ? this.positionEffect
          : positionEffect as String?,
      orderType: orderType ?? this.orderType,
      timeInForce: timeInForce ?? this.timeInForce,
      quantity: quantity ?? this.quantity,
      price: price ?? this.price,
      isLoading: isLoading ?? this.isLoading,
      isRestoringPendingOrder:
          isRestoringPendingOrder ?? this.isRestoringPendingOrder,
      hasUnconfirmedOrder: hasUnconfirmedOrder ?? this.hasUnconfirmedOrder,
      pendingOrderStorageUnavailable:
          pendingOrderStorageUnavailable ?? this.pendingOrderStorageUnavailable,
      errorMessage: errorMessage == _sentinel
          ? this.errorMessage
          : errorMessage as String?,
    );
  }
}
