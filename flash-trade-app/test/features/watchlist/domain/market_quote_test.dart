import 'package:flash_trade_app/features/watchlist/domain/market_quote.dart';
import 'package:flash_trade_app/features/watchlist/domain/watchlist_item.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('market subscription includes selected, watched, and held symbols', () {
    final symbols = marketSymbolsForSubscription(
      watchlistSymbols: ['aapl', 'MSFT'],
      positionSymbols: ['msft', 'NVDA'],
      selectedSymbol: ' brk.b ',
    );

    expect(symbols, {'AAPL', 'MSFT', 'NVDA', 'BRK.B'});
  });

  test('watchlist item parses an optional percent change', () {
    final item = WatchlistItem.fromJson({
      'symbol': 'AAPL',
      'changePercent': 1.25,
    });

    expect(item.changePercent, 1.25);
    expect(WatchlistItem.fromJson({'symbol': 'AAPL'}).changePercent, isNull);
  });
}
