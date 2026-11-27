import 'package:flash_trade_app/features/trade/presentation/quick_trade_prototype_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('renders the prototype panels and legacy position columns', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData.dark(),
        home: const QuickTradePrototypeScreen(),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.textContaining('不连接后台'), findsOneWidget);
    expect(find.text('自选股'), findsOneWidget);
    expect(find.text('订单一览'), findsOneWidget);
    expect(find.text('快速下单'), findsOneWidget);
    expect(find.text('市价买'), findsOneWidget);
    expect(find.text('市价卖'), findsOneWidget);
    expect(find.text('限价买'), findsOneWidget);
    expect(find.text('限价卖'), findsOneWidget);
    expect(find.text('更改订单'), findsNWidgets(2));
    expect(find.text('提示：双击订单行载入改单信息'), findsOneWidget);
    expect(find.text('USD'), findsNothing);
    final limitPriceFields = tester
        .widgetList<TextField>(find.byType(TextField))
        .where(
          (field) =>
              field.controller?.text == '368.50' ||
              field.controller?.text == '368.35',
        );
    expect(limitPriceFields, hasLength(2));
    for (final field in limitPriceFields) {
      expect(field.decoration?.suffixText, isNull);
      expect(field.textAlign, TextAlign.right);
    }
    expect(find.text('在仓一览'), findsOneWidget);
    expect(find.text('开仓'), findsNothing);
    expect(find.text('平仓'), findsNothing);
    expect(find.text('操作'), findsOneWidget);
    expect(find.text('股票代码'), findsOneWidget);
    expect(find.text('持仓股数'), findsOneWidget);
    expect(find.text('平均成本价'), findsOneWidget);
    expect(find.text('已实现盈亏'), findsOneWidget);
    expect(find.text('总净利'), findsNWidgets(2));
    expect(find.text('总毛利'), findsOneWidget);
    expect(find.text('总股数'), findsNWidgets(2));
    expect(find.byKey(const ValueKey('positions-summary')), findsOneWidget);
    expect(
      find.byKey(const ValueKey('positions-summary-divider')),
      findsOneWidget,
    );
    expect(find.text('+483.90'), findsNWidgets(2));
    expect(find.text('85'), findsOneWidget);
    expect(find.text('下单 6/1230'), findsOneWidget);
    expect(find.text('撤单 1/350'), findsOneWidget);
    expect(find.byKey(const ValueKey('order-count-divider')), findsOneWidget);
    expect(find.byKey(const ValueKey('order-filter-divider')), findsOneWidget);
  });

  testWidgets('desktop layout retains the position area at reference size', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1192, 767));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData.dark(),
        home: const QuickTradePrototypeScreen(),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('在仓一览'), findsOneWidget);
    expect(find.byKey(const ValueKey('positions-summary')), findsOneWidget);
    expect(
      find.byKey(const ValueKey('positions-summary-divider')),
      findsOneWidget,
    );
    final warning = tester.getRect(find.text('高风险：一键平仓将关闭全部持仓；原型中仅清空模拟数据。'));
    final positionsTable = tester.getRect(find.byType(DataTable).last);
    expect(positionsTable.top - warning.bottom, lessThan(24));
    final labeledDecorators = tester
        .widgetList<InputDecorator>(find.byType(InputDecorator))
        .where((decorator) => decorator.decoration.labelText != null);
    expect(labeledDecorators, hasLength(9));
    for (final decorator in labeledDecorators) {
      expect(tester.getSize(find.byWidget(decorator)).height, 36);
      expect(decorator.decoration.constraints?.maxHeight, 36);
    }
    final ticketInputs = tester
        .widgetList<TextField>(find.byType(TextField))
        .where((field) => field.decoration?.isCollapsed ?? false);
    expect(ticketInputs, hasLength(7));
    for (final input in ticketInputs) {
      expect(input.decoration?.border, InputBorder.none);
      expect(input.decoration?.enabledBorder, InputBorder.none);
      expect(input.decoration?.focusedBorder, InputBorder.none);
      expect(input.textAlign, TextAlign.right);
      expect(input.textAlignVertical, TextAlignVertical.bottom);
    }
    expect(tester.takeException(), isNull);
  });

  testWidgets('performance query is present as a design-stage menu item', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData.dark(),
        home: const QuickTradePrototypeScreen(),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.byTooltip('订单演示操作'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('业绩查询'));
    await tester.pumpAndSettle();

    expect(find.text('业绩查询仅为 UI 设计入口，暂无真实查询功能或数据'), findsOneWidget);
  });

  testWidgets('rejected orders can be selected in the order filter', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData.dark(),
        home: const QuickTradePrototypeScreen(),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.byType(DropdownButton<String>));
    await tester.pumpAndSettle();
    await tester.tap(find.text('已拒绝').last);
    await tester.pumpAndSettle();

    expect(find.text('已拒绝'), findsNWidgets(2));
  });

  testWidgets('simulated order requires explicit local-only confirmation', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData.dark(),
        home: const QuickTradePrototypeScreen(),
      ),
    );
    await tester.pumpAndSettle();

    await tester.ensureVisible(find.text('市价买'));
    await tester.tap(find.text('市价买'));
    await tester.pumpAndSettle();

    expect(find.text('确认模拟下单'), findsOneWidget);
    expect(find.textContaining('不会发送后台请求'), findsOneWidget);
    await tester.tap(find.text('仅本地演示'));
    await tester.pumpAndSettle();

    expect(find.textContaining('未连接后台'), findsWidgets);
    expect(find.text('下单 7/1230'), findsOneWidget);
    expect(find.text('撤单 1/350'), findsOneWidget);
  });

  testWidgets('one-click close is prominent and warns about its risk', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData.dark(),
        home: const QuickTradePrototypeScreen(),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('一键平仓'), findsOneWidget);
    expect(find.textContaining('高风险：一键平仓'), findsOneWidget);
    await tester.tap(find.text('一键平仓'));
    await tester.pumpAndSettle();

    expect(find.text('高风险：模拟一键平仓'), findsOneWidget);
    expect(find.textContaining('真实交易中'), findsOneWidget);
    expect(find.textContaining('不会发送后台请求'), findsOneWidget);
  });

  testWidgets('double-tapping an order loads and updates it locally', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(1280, 900));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData.dark(),
        home: const QuickTradePrototypeScreen(),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('368.00'));
    await tester.pump(const Duration(milliseconds: 100));
    await tester.tap(find.text('368.00'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(FilledButton, '更改订单'));
    await tester.pumpAndSettle();

    expect(find.text('确认模拟改单'), findsOneWidget);
    expect(find.textContaining('买入 QQQ'), findsOneWidget);
    expect(find.textContaining('金额：368.00'), findsOneWidget);
    final amountField = tester
        .widgetList<TextField>(find.byType(TextField))
        .firstWhere((field) => field.controller?.text == '368.00');
    expect(amountField.textAlign, TextAlign.right);
    expect(find.textContaining('不会发送后台请求'), findsOneWidget);
    await tester.tap(find.text('仅本地演示'));
    await tester.pumpAndSettle();

    expect(find.text('下单 6/1230'), findsOneWidget);
  });

  testWidgets('mobile layout keeps the prototype usable without overflow', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(390, 844));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData.dark(),
        home: const QuickTradePrototypeScreen(),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.textContaining('不连接后台'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
