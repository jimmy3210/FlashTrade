import 'package:flash_trade_app/features/portfolio/domain/models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('position response preserves fractional quantity from broker API', () {
    final position = PositionResponse.fromJson({
      'symbol': 'AAPL',
      'quantity': 1.25,
      'averageCost': 100,
      'currentPrice': 125,
      'marketValue': 156.25,
      'unrealizedPnl': 31.25,
      'brokerName': 'TASTYTRADE',
    });

    expect(position.quantity, 1.25);
    expect(position.unrealizedPnlRate, 0.25);
  });

  test(
    'position response marks short holdings to market from the latest quote',
    () {
      const position = PositionResponse(
        symbol: 'AAPL',
        quantity: -3,
        averageCost: 100,
        currentPrice: 100,
        marketValue: -300,
        unrealizedPnl: 0,
      );

      final markedPosition = position.markToMarket(90);

      expect(markedPosition.currentPrice, 90);
      expect(markedPosition.marketValue, -270);
      expect(markedPosition.unrealizedPnl, 30);
      expect(position.currentPrice, 100);
    },
  );

  test('asset view response maps backend PositionView fields', () {
    final position = AssetViewResponse.fromJson({
      'symbol': 'AAPL',
      'netQuantity': -1.25,
      'lastPrice': 90,
      'marketValue': -112.5,
      'costValue': 125,
      'avgCost': 100,
      'unrealizedPnl': 12.5,
      'realizedPnl': 20,
      'totalPnl': 32.5,
      'totalQuantity': 4,
    });

    expect(position.quantity, -1.25);
    expect(position.currentPrice, 90);
    expect(position.unrealizedPnlRate, 0.1);
    expect(position.averageCost, 100);
    expect(position.realizedPnl, 20);
    expect(position.totalPnl, 32.5);
    expect(position.totalQuantity, 4);
  });

  test(
    'asset view recalculates market value and PnL from the latest quote',
    () {
      const asset = AssetViewResponse(
        symbol: 'AAPL',
        marketValue: 1000,
        unrealizedPnl: 0,
        currentPrice: 100,
        quantity: 10,
        costValue: 1000,
        averageCost: 100,
        realizedPnl: 20,
        totalPnl: 20,
        totalQuantity: 10,
      );

      final markedAsset = asset.markToMarket(110);

      expect(markedAsset.currentPrice, 110);
      expect(markedAsset.marketValue, 1100);
      expect(markedAsset.unrealizedPnl, 100);
      expect(markedAsset.totalPnl, 120);
    },
  );
}
