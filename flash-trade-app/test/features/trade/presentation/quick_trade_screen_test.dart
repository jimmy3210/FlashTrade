import 'package:flash_trade_app/core/constants/app_colors.dart';
import 'package:flash_trade_app/features/orders/domain/models.dart';
import 'package:flash_trade_app/features/orders/providers/orders_provider.dart';
import 'package:flash_trade_app/features/portfolio/domain/models.dart';
import 'package:flash_trade_app/features/portfolio/providers/portfolio_provider.dart';
import 'package:flash_trade_app/features/trade/presentation/quick_trade_screen.dart';
import 'package:flash_trade_app/features/trade/providers/trade_provider.dart';
import 'package:flash_trade_app/features/watchlist/domain/watchlist_item.dart';
import 'package:flash_trade_app/features/watchlist/providers/watchlist_provider.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets(
    'QuickTrade page replaces live panel with orders and retains quick order',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(1280, 800));
      addTearDown(() => tester.binding.setSurfaceSize(null));

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            positionsProvider.overrideWith(
              (ref) async => const [
                PositionResponse(
                  symbol: 'AAPL',
                  quantity: 100,
                  averageCost: 190,
                  currentPrice: 195.30,
                  marketValue: 19530,
                  unrealizedPnl: 530,
                  brokerName: 'TASTYTRADE',
                ),
              ],
            ),
            currentBrokerAccountIdProvider.overrideWith((ref) async => 42),
            watchlistProvider.overrideWith(
              (ref) async => const [
                WatchlistItem(
                  symbol: 'AAPL',
                  companyName: 'Apple Inc.',
                  exchange: 'NASDAQ',
                  active: true,
                  bidPrice: 195.20,
                  askPrice: 195.35,
                ),
              ],
            ),
            ordersProvider.overrideWith(
              (ref) async => const [
                OrderResponse(
                  id: 'test-order-1',
                  externalOrderId: 'test-order-1',
                  symbol: 'AAPL',
                  side: 'BUY',
                  positionEffect: 'OPEN',
                  orderType: 'LIMIT',
                  timeInForce: 'DAY',
                  brokerName: 'TASTYTRADE',
                  quantity: 10,
                  price: 195.30,
                  status: 'PENDING',
                  createdAt: '2026-11-21T00:00:00',
                ),
                OrderResponse(
                  id: 'test-order-2',
                  externalOrderId: 'test-order-2',
                  symbol: 'TSLA',
                  side: 'SELL',
                  positionEffect: 'OPEN',
                  orderType: 'MARKET',
                  brokerName: 'TASTYTRADE',
                  quantity: 1,
                  status: 'UNKNOWN',
                  createdAt: '2026-11-21T00:00:00',
                ),
              ],
            ),
          ],
          child: const MaterialApp(
            home: Scaffold(
              backgroundColor: AppColors.primaryBg,
              body: QuickTradeScreen(),
            ),
          ),
        ),
      );

      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));

      expect(find.text('自选股'), findsOneWidget);
      expect(find.text('快速下单'), findsOneWidget);
      expect(find.text('买入参考价'), findsOneWidget);
      expect(find.text('卖出参考价'), findsOneWidget);
      expect(find.text('开仓'), findsNothing);
      expect(find.text('平仓'), findsNothing);
      expect(find.text('搜索股票代码'), findsOneWidget);
      expect(find.text('持仓一览'), findsOneWidget);
      expect(find.text('股票代码'), findsWidgets);
      expect(find.text('方向'), findsWidgets);
      expect(find.text('持仓股数'), findsOneWidget);
      expect(find.text('平均成本价'), findsOneWidget);
      expect(find.text('现价'), findsWidgets);
      expect(find.text('持仓盈亏'), findsOneWidget);
      expect(find.text('已实现盈亏'), findsNothing);
      expect(find.text('总净利'), findsNothing);
      expect(find.text('总股数'), findsNothing);
      expect(find.text('订单一览'), findsOneWidget);
      expect(find.text('操作'), findsOneWidget);
      expect(find.text('代码'), findsOneWidget);
      expect(find.text('价格'), findsOneWidget);
      expect(find.text('已成交'), findsOneWidget);
      expect(find.text('方向'), findsWidgets);
      expect(find.text('状态'), findsWidgets);
      expect(find.byTooltip('改单'), findsOneWidget);
      expect(find.byTooltip('取消订单'), findsOneWidget);
      expect(find.byTooltip('订单确认中'), findsOneWidget);
      expect(find.text('实时交易面板'), findsNothing);
      expect(find.text('账户摘要'), findsNothing);
    },
  );

  testWidgets('empty data panels show only their title rows', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1280, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          currentAccountBoundProvider.overrideWith((ref) async => true),
          positionsProvider.overrideWith((ref) async => const []),
          watchlistProvider.overrideWith((ref) async => const []),
          ordersProvider.overrideWith((ref) async => const []),
          portfolioSyncStatusProvider.overrideWith(
            (ref) async => const PortfolioSyncStatusResponse(
              brokerName: 'TASTYTRADE',
              orders: PortfolioSyncState(status: 'NOT_SYNCED'),
              positions: PortfolioSyncState(status: 'NOT_SYNCED'),
            ),
          ),
        ],
        child: const MaterialApp(
          home: Scaffold(
            backgroundColor: AppColors.primaryBg,
            body: QuickTradeScreen(),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('自选股'), findsOneWidget);
    expect(find.text('持仓一览'), findsOneWidget);
    expect(find.text('订单一览'), findsOneWidget);
    expect(find.text('暂无自选股'), findsNothing);
    expect(find.text('暂无在仓持仓'), findsNothing);
    expect(find.text('暂无订单'), findsNothing);
    expect(find.text('在仓数据加载失败'), findsNothing);
    expect(find.text('订单数据加载失败'), findsNothing);
    expect(find.byType(CircularProgressIndicator), findsNothing);
    expect(tester.takeException(), isNull);
  });
}
