class WatchlistItem {
  const WatchlistItem({
    required this.symbol,
    required this.companyName,
    required this.exchange,
    required this.active,
    this.lastPrice,
    this.bidPrice,
    this.askPrice,
    this.changePercent,
    this.source,
    this.sourceUpdatedAt,
  });

  final String symbol;
  final String companyName;
  final String exchange;
  final bool active;
  final double? lastPrice;
  final double? bidPrice;
  final double? askPrice;
  final double? changePercent;
  final String? source;
  final int? sourceUpdatedAt;

  factory WatchlistItem.fromJson(Map<String, dynamic> json) {
    return WatchlistItem(
      symbol: json['symbol'] as String,
      companyName: json['companyName'] as String? ?? '',
      exchange: json['exchange'] as String? ?? '',
      active: json['active'] as bool? ?? true,
      lastPrice: (json['lastPrice'] as num?)?.toDouble(),
      bidPrice: (json['bidPrice'] as num?)?.toDouble(),
      askPrice: (json['askPrice'] as num?)?.toDouble(),
      changePercent: (json['changePercent'] as num?)?.toDouble(),
      source: json['source'] as String?,
      sourceUpdatedAt: (json['sourceUpdatedAt'] as num?)?.toInt(),
    );
  }
}
