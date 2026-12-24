# Tastytrade Live Web 与 FlashTrade 差异记录

**记录时间：** 2026-12-21 美东时间约 02:05  
**适用环境：** Tastytrade Live Web 与 FlashTrade 当前实现  
**时段背景：** 周一夜盘

本文只记录可在当前代码与 Live Web 截图中核实的差异，不把截图中未提交、未回执或未成交的项目描述为已确认。

## 1. 差异总览

| 项目 | FlashTrade 当前实现 | Tastytrade Live Web 截图 | 差异结论 |
| --- | --- | --- | --- |
| 夜盘时间判定 | 按美东时间 20:00 至次日 04:00 判定夜盘 | 截图在约 01:33 ET 显示市场关闭并拒绝开仓市价单 | 夜盘为关闭市场语义一致，但 Web 不同界面不直接显示本系统的夜盘分段 |
| 夜盘自动 TIF | 夜盘自动选择 `Ext Overnight` | 截图中的高级订单下拉只展示了 `Day`、`GTC`、`GTD` | 不一致；截图未展示 `Ext Overnight` |
| 开仓市价单 | 提交到券商后由券商校验，不在本地把市价单改成限价单 | 01:33 截图显示 `Rejected` 和 `tif_no_after_hours_opening_market_orders` | 失败语义一致，拦截位置与界面不同 |
| 限价和止损订单类型 | 当前主要下单实现支持 `Market` 和 `Limit` | 截图显示 `Limit`、`Stop Limit`、`Market`、`Stop Market` | 不完整；Web 展示了本系统当前主要路径未接入的 Stop 类型 |
| TIF 选项 | 新下单使用 `AUTO`，改单页面常见选项为 `DAY`、`GTC`、`IOC`、`FOK` | 截图可选 `Day`、`GTC`、`GTD` | 不完整且不一致；本系统后端拒绝 GTD，因为缺少 `gtc-date` |
| GTD | 后端明确不支持，提交 GTD 会被拒绝 | Live Web 页面提供 GTD 和指定日期语义 | 不一致 |
| 盘前、盘中、盘后、夜盘 TIF | 盘前和盘后用 `Ext`，夜盘用 `Ext Overnight`，盘中用 `Day` | 截图主要展示 `Day`、`GTC`、`GTD`，未展示 `Ext` 系列 | 本系统的自动 TIF 与 Web 截图可见选项不直接对应 |
| Closing Only | 本系统读取账户交易状态并可映射 closing-only 状态 | AIB 截图直接显示 closing-only，禁止开仓买入 | 状态语义一致；具体实时状态需以券商 Live 页面为准 |
| 改单 | 主要支持 Tastytrade Pending/PARTIALLY_FILLED 限价单改限价和数量 | Live 页面提供 Replace，并在截图中确认新限价 | 操作语义接近，但本系统可编辑项和数量校验与 Web 不完全相同 |
| 取消订单 | 本系统使用取消接口并等待最终状态核对 | Live 页面提供 Cancel、页面显示 Cancelled | 页面状态与服务端最终状态均应核对；截图不能证明最终券商回执 |

## 2. 夜盘时段差异

FlashTrade 当前按美东时间划分：

- 04:00–09:30：盘前；
- 09:30–16:00：盘中；
- 16:00–20:00：盘后；
- 20:00–次日 04:00：夜盘。

自动下单有效期映射：

- 盘前：`EXT`
- 盘中：`DAY`
- 盘后：`EXT`
- 夜盘：`EXT OVERNIGHT`

Live Tastytrade 页面截图未展示以上自动映射过程。夜盘截图中的市价开仓确认页直接提示市场关闭，提交后页面返回：

```text
Opening market orders not allowed when market closed.
tif_no_after_hours_opening_market_orders
```

因此：

- 夜盘不允许开仓市价单；
- 本系统不会自动把市价单改成限价单；
- 本系统发送的 `EXT OVERNIGHT` 与 Live 截图可见的 `Day/GTC/GTD` 不形成相同界面选项；
- 最终是否可提交限价或止损限价，仍以账户、标的和券商实时校验为准。

## 3. 订单类型差异

Tastytrade Live 高级订单截图直接展示：

| 订单类型 | 截图可见 TIF |
| --- | --- |
| Limit | Day、GTC、GTD |
| Stop Limit | Day、GTC、GTD |
| Market | 截图下拉中仅可见 Day |
| Stop Market | Day、GTC、GTD |

FlashTrade 当前主要交易接口只明确处理：

- `MARKET`
- `LIMIT`

它不完整支持截图中的：

- `Stop Limit`
- `Stop Market`

页面截图也不能证明所有标的或账户都允许以上 Stop 订单。

## 4. GTD 差异

Tastytrade Live 页面直接展示：

- `GTD`
- 页面说明：`Remains active until a specified date`

FlashTrade 当前后端的 Tastytrade 适配层明确拒绝：

```text
Tastytrade GTD 下单必须提供 gtc-date；当前订单请求不支持该字段
```

因此，Live Web 可显示和选择 GTD，但不代表 FlashTrade 当前 API 已具备等价提交能力。

## 5. 改单差异

Live Web 截图中：

- Replace 页面可修改限价；
- 确认页使用 `Submit Replacement Trade`；
- 页面最后保留或展示原限价记录；

FlashTrade 当前：

- 仅允许部分 Market/LIMIT 单据进入改单流程；
- 限价改单可调整数量和限价；
- 必须满足整数数量、已成交数量和 Pending/PARTIALLY_FILLED 等后端及前端条件；
- 改单成功并不以“请求提交成功”作为最终成交状态。

两者都不应在改单后直接展示为已完成；应核对原订单取消或替换、新订单状态和成交记录。

## 6. 取消订单差异

Live Web 截图中：

- 订单可通过操作菜单选择 `Cancel`；
- 页面随后显示 `Cancelled` 通知；
- 页面未提供完整券商撤单回执。

FlashTrade 当前应执行受控取消，并保留 Cancel Requested 与最终 Cancelled 的状态语义。

页面显示 `Cancelled` 或本系统请求受理不等于所有成交和撤单明细已完成；最终状态应以券商订单回读为准。

## 7. Closing Only 差异

Live 页面截图中的 AIB 明确显示：

```text
AIB is currently set to closing only.
Only closing trades may be submitted at this time.
closing_only
```

本系统读取交易状态时会映射 closing-only、futures closing-only、cryptocurrency closing-only 和 risk reducing-only 为统一 closing-only 风险状态。

该差异不在于语义，而在于实时来源：

- Live 页面是用户看到的实时券商页面状态；
- 本系统状态来自后端同步或请求校验；
- 两者可能存在刷新延迟，不能假设完全实时一致。

## 8. 实施结论

1. 本系统夜盘和 Tastytrade Live 的市价开仓限制在核心语义上一致：夜盘/休市不开仓市价单。
2. 本系统夜盘自动 TIF 使用 `EXT OVERNIGHT`，与 Live 截图可见的 `Day/GTC/GTD` 下拉不直接对应。
3. 本系统未完整覆盖 Live 页面展示的 Stop Limit、Stop Market 和 GTD。
4. 本系统的改单和取消结果需要继续核对券商最终状态，不能把页面或请求受理作为成交或撤单完成。
5. Live 截图只是特定账户、标的和时刻的页面证据，不代表所有券商账户或交易时段都具有相同可执行组合。

## 9. 主要核对位置

- [UsEquityMarketHoursService.java](../../../flash-trade-api/src/main/java/com/tradex/flashtrade/service/UsEquityMarketHoursService.java)
- [TastytradeBrokerClient.java](../../../flash-trade-api/src/main/java/com/tradex/flashtrade/broker/tastytrade/TastytradeBrokerClient.java)
- [TastytradeRestClient.java](../../../flash-trade-api/src/main/java/com/tradex/flashtrade/broker/tastytrade/TastytradeRestClient.java)
- [quick_trade_screen.dart](../../../flash-trade-app/lib/features/trade/presentation/quick_trade_screen.dart)
