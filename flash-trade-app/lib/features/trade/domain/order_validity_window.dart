enum OrderValidityWindow {
  day('DAY', '当日有效'),
  preMarket('PRE_MARKET', '盘前有效'),
  regular('REGULAR', '盘中有效'),
  postMarket('POST_MARKET', '盘后有效'),
  overnight('OVERNIGHT', '夜盘有效'),
  unavailable('UNAVAILABLE', '当前不在支持的下单时段');

  const OrderValidityWindow(this.apiValue, this.label);

  final String apiValue;
  final String label;

  static OrderValidityWindow fromApiValue(Object? value) {
    return OrderValidityWindow.values.firstWhere(
      (window) => window.apiValue == value,
      orElse: () => throw FormatException('Unknown order validity window'),
    );
  }
}
