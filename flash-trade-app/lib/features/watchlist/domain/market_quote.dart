class MarketQuote {
  const MarketQuote({
    required this.symbol,
    this.lastPrice,
    this.previousClose,
    this.bidPrice,
    this.askPrice,
    this.timestamp,
  });

  final String symbol;
  final double? lastPrice;
  final double? previousClose;
  final double? bidPrice;
  final double? askPrice;
  final int? timestamp;

  factory MarketQuote.fromJson(Map<String, dynamic> json) {
    return MarketQuote(
      symbol: json['symbol'] as String? ?? '',
      lastPrice: (json['lastPrice'] as num?)?.toDouble(),
      previousClose: (json['previousClose'] as num?)?.toDouble(),
      bidPrice: (json['bidPrice'] as num?)?.toDouble(),
      askPrice: (json['askPrice'] as num?)?.toDouble(),
      timestamp: (json['timestamp'] as num?)?.toInt(),
    );
  }
}

Set<String> marketSymbolsForSubscription({
  required Iterable<String> watchlistSymbols,
  required Iterable<String> positionSymbols,
  required String selectedSymbol,
}) {
  return {...watchlistSymbols, ...positionSymbols, selectedSymbol}
      .map((symbol) => symbol.trim().toUpperCase())
      .where((symbol) => symbol.isNotEmpty)
      .toSet();
}
