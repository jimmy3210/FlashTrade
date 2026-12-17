import 'package:flash_trade_app/features/watchlist/domain/market_quote.dart';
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
}
