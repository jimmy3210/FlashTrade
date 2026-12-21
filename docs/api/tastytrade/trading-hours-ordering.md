# Tastytrade Web 交易页 Live 下单记录

**状态：** 仅记录 Tastytrade Live Web 交易页截图  
**最后更新：** 2026-12-21

本文只记录用户提供的 Live Web 交易页截图直接显示的页面、操作和状态。

## 总览

| 时间（ET） | 标的 | 操作 | 类型 | TIF | 限价 | 页面状态或提示 |
| --- | --- | --- | --- | --- | --- | --- |
| 2026-12-21 约 01:16 | AIB | 买入开仓确认 | Limit | Day / Regular Hours | 0.3800 | Closing Only；左侧显示 Rejected |
| 2026-12-21 约 01:17:31 | WIMI | 买入下单确认 | Limit | Day / Regular Hours | 2.55 | 提示下一有效时段开始工作 |
| 2026-12-21 约 01:19:31–01:20:08 | WIMI | 买入下单记录 | Limit | Day (Reg) | 2.55、2.66 | 两笔记录均为 Pending |
| 2026-12-21 约 01:22:22–01:23:26 | WIMI | 改单 | Limit | Day / Regular Hours | 2.65 | 页面同时保留原限价 2.55 记录 |
| 2026-12-21 约 01:26:04–01:27:04 | WIMI | 取消订单 | Limit | Day / Regular Hours | 2.65 | 页面显示 Cancelled；Watchlist 为空 |
| 2026-12-21 约 01:33:26–01:33:44 | WIMI | 买入开仓市价下单 | Market | Day | 市价 | Rejected；市场关闭不允许开仓市价单 |
| 2026-12-21 约 07:39:53–07:40:37 | WIMI | 买入开仓 | Limit | Day / Regular Hours | 2.56 | 页面提示下一个有效时段开始工作；订单记录显示 Pending |
| 2026-12-21 约 07:41:16–07:41:49 | WIMI | 买入开仓 | Market | Day | 市价 | Rejected；市场关闭不允许开仓市价单，错误码 `tif_no_after_hours_opening_market_orders` |

表格只汇总截图直接可见或能明确关联的页面状态，不表示订单成交、撤单完成或持仓变化。

## 1. tastytrade 可执行的组合记录

### 1.1 高级订单类型与 TIF 下拉组合

截图显示，订单类型可切换时，同一 TIF 下拉中均展示：

| 订单类型 | Day | GTC | GTD |
| --- | --- | --- | --- |
| Limit | 可选；说明为 Expires if not executed by end of day | 可选；说明为 Remains active until canceled or executed | 可选；说明为 Remains active until a specified date |
| Stop Limit | 可选；说明为 Expires if not executed by end of day | 可选；说明为 Remains active until canceled or executed | 可选；说明为 Remains active until a specified date |
| Market | 可选；说明为 Expires if not executed by end of day | 未在截图中展示为可选项 | 未在截图中展示为可选项 |
| Stop Market | 可选；说明为 Expires if not executed by end of day | 可选；说明为 Remains active until canceled or executed | 可选；说明为 Remains active until a specified date |

截图直接可见的组合：

| 截图时间 | 标的页面 | 订单类型 | 当前选择 | 页面可选 TIF |
| --- | --- | --- | --- | --- |
| 01:36:13 | 高级订单 | Limit | Day | Day、GTC、GTD |
| 01:36:25 | 高级订单 | Stop Limit | Day | Day、GTC、GTD |
| 01:36:40 | 高级订单 | Market | Day | 截图下拉中仅可见 Day |
| 01:37:16 | 高级订单 | Stop Market | Day | Day、GTC、GTD |

页面说明：

- `Day`：Expires if not executed by end of day；
- `GTC`：Remains active until canceled or executed；
- `GTD`：Remains active until a specified date。

该记录只证明截图中页面展示了这些下拉组合，不证明所有组合已提交、受理或成交，也不代表所有标的或账户都可使用。

### 1.2 已进入确认页的组合

| 标的 | 方向 | 数量 | 订单类型 | 限价 | TIF | 截图状态 |
| --- | --- | --- | --- | --- | --- | --- |
| AIB | Buy | 1 股 | Limit | 0.3800 | Day / Regular Hours | Closing Only；页面显示 Rejected |
| WIMI | Buy | 1 股 | Limit | 2.55 | Day / Regular Hours | 已进入确认页，后续显示 Pending |
| WIMI | Buy | 1 股 | Limit | 2.66 | Day / Regular Hours | 已进入订单记录，页面显示 Pending |
| WIMI | Buy | 1 股 | Limit | 2.65 | Day / Regular Hours | 改单确认页；页面后显示 2.65 记录 |
| WIMI | Buy | 100 股 | Limit | 2.73 | Day / Regular Hours | 新订单确认页，未显示已提交 |
| WIMI | Buy | 1 股 | Market | 市价 | Day | Rejected；市场关闭不允许开仓市价单 |

### 1.3 截图中可见但未证明已提交的组合

- Buy / Sell / Limit / Market / Stop Limit / Stop Market；
- Day / GTC / GTD；
- Replace / Cancel / Similar / Opposite；
- 100 股限价买入、止损限价和止损市价。

以上只表示交易页面提供或截图中显示这些选项，不表示对应组合已提交、受理、成交或可在所有标的与时段使用。

## 2. 2026-12-21 下单确认页截图记录

**环境：** Tastytrade Live  
**账户：** 截图账户页的脱敏账户名 `Individual 5WY43438`  
**标的：** `AIB`  
**操作状态：** 确认页展示；截图左侧另有 `Rejected` 页面状态

**已确认事实：**

- Live确认页将账户显示为 Closing Only；
- 当前标的 `AIB` 在该确认页中不能提交开仓买入；
- 页面只允许继续考虑平仓交易；
- 截图未包含提交回执、券商订单编号、成交量或成交价；
- 截图无法证明盘前、盘中、盘后或夜盘的通用规则；
- 截图无法证明该账户永久或长期处于 Closing Only。

### 2.1 2026-12-21 Live 页面补充记录

第二张 Live 页面截图在确认页外仍显示：

- 页面左侧有 `Rejected` 状态；
- 当前标的为 `AIB`；
- 页面内对账户状态给出：
  `AIB is currently set to closing only. Only closing trades may be submitted at this time. (closing_only)`
- 界面仍显示买入确认信息：
  `Confirm 1 AIB BUY STOCK`；
- 确认页字段仍为：
  - 类型：`Limit`
  - 限价：`0.3800`
  - 有效期：`Day` / `Trading Session` / `Regular Hours`
- 左侧历史区显示一笔约 `1:16:28a` 的 `Rejected`；
- 截图中未显示该拒绝的券商错误码、完整拒绝原因、订单编号或提交时间戳；
- 红色左侧 `Rejected` 与确认页右侧 `closing_only` 提示可作为 Live 页面状态证据；
- 它们不能证明券商已收到提交、不能证明任何订单已成交，也不能证明第一次或后续提交是否经过了不同校验。

### 2.2 2026-12-21 WIMI Live 下单时序

#### 01:17:31 确认页

截图直接显示：

- 环境：Tastytrade Live 页面；
- 账户：`Individual 5WY43438`；
- 标的：`WIMI`；
- 动作：`BUY STOCK`；
- 数量：确认页为 `1` 股；
- 订单类型：`Limit`；
- 限价：`2.55`；
- TIF：`Day` / `Trading Session` / `Regular Hours`；
- 估计成交成本：`2.55 db`；
- 页面提示：`You order will begin working during next valid session.`；
- 页面底部有 `Edit` 和 `Submit Trade`；
- 截图未显示用户是否已点击提交，不能据此认定后续订单已受理。

该提示表明确认页当时预计订单会在下一有效时段开始工作，不能单独证明券商何时受理、是否接受或何时成交。

#### 01:19:31 Pending 页面

截图直接显示：

- 页面顶部为 `1:19:27 GMT-5`；
- 标的：`WIMI`；
- 页面状态：`Pending`；
- 数量：`100x100`；
- 限价：`2.66`；
- 最新买卖价和报价字段分别显示：
  `NAT 2.74 db`、`Bid 2.71`、`Ask 2.74`；
- 页面仍包含 100 股买入的显示，截图未清楚显示这是新增订单总量还是页面持仓/行情字段；
- 页面时间与下一张截图之间存在约一分多钟间隔；
- 截图证明页面进入或保持 Pending 状态，不证明成交、撤销或券商最终拒绝。

#### 01:20:08 Pending 订单明细

明细截图直接显示两笔 WIMI 订单：

| 页面序号 | 状态 | 数量 | 类型 | 限价 | TIF | 方向 | 买入价 | 时间 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | `Pending` | 1 股 | Stock | `NAT 2.74 db` | `LMT 2.55 db` | `Day (Reg)` | 1:17:35a | 订单编号尾号 `538931363` |
| 2 | `Pending` | 1 股 | Stock | `NAT 2.74 db` | `LMT 2.66 db` | `Day (Reg)` | 1:19:11a | 订单编号尾号 `538931390` |

已确认事实：

- 截图中有两笔不同限价的 Live 页面订单，均为 `Pending`；
- 第一笔约在 1:17 提交确认时序后显示，限价 `2.55`；
- 第二笔约在 1:19 页面状态后显示，限价 `2.66`；
- 订单编号尾号可用于区分页面记录，但截图未显示完整券商订单编号；
- 截图未显示成交数量、成交价、撤单状态或券商最终回执；
- 不得仅凭订单详情中的 `Pending` 或行情快照推断限价已到达、正在成交或一定会成交。

### 2.3 2026-12-21 WIMI Live 改单时序

#### 01:22:22 改单页面

截图直接显示：

- 页面标题：`Replace Trade WIMI`；
- 账户：`Individual 5WY43438`；
- 方向：`Buy`；
- 数量：`1` 股；
- 限价：`2.65`；
- 订单类型：`Limit`；
- TIF：`Day`；
- 交易时段：`Regular Hours`；
- 当前行情：Bid `2.71`、MID `2.72`、Ask `2.74`；
- 操作按钮：`Review & Send`；
- 截图未显示该改单所替换的原始订单完整编号。

#### 01:22:29 确认改单

截图直接显示：

- 页面标题：`Confirm Replace Trade WIMI`；
- 动作：`BUY STOCK`；
- 数量：`1` 股；
- 限价：`2.65`；
- TIF：`Day` / `Trading Session` / `Regular Hours`；
- 页面提示：`Your order will begin working during next valid session.`；
- 操作按钮：`Submit Replacement Trade`；
- 截图未显示用户是否已点击提交，也未显示券商改单回执。

#### 01:23:26 改单后页面

截图直接显示两笔页面记录：

| 标的 | 状态列时间 | NAT | 限价 | 数量 |
| --- | --- | --- | --- | --- |
| WIMI | `1:23:31a` | `2.73 db` | `LMT 2.65 db` | 1 股 |
| WIMI | `1:17:35a` | `2.73 db` | `LMT 2.55 db` | 1 股 |

已确认事实：

- 页面显示一笔 `2.65` 限价记录和原先 `1:17:35a` 的 `2.55` 限价记录；
- 截图未显示是否发生了取消原单、创建新订单或修改原订单；
- 不能仅凭同时出现新旧限价推断原单已取消、新单已成交或改单失败；
- 改单成功与否应以券商改单回执、订单状态和订单编号关联为准；
- 截图未显示成交数量、成交价或最终订单状态。

### 2.4 2026-12-21 WIMI Live 取消订单时序

#### 01:26:04 新订单确认页

截图直接显示：

- 页面标题：`New Trade WIMI`；
- 方向：`Buy`；
- 数量：`100` 股；
- 限价：`2.73`；
- 订单类型：`Limit`；
- TIF：`Day`；
- 交易时段：`Regular Hours`；
- 当前行情：Bid `2.70`、MID `2.71`、Ask `2.73`；
- 操作按钮：`Review & Send`；
- 截图未显示该订单是否已提交。

#### 01:26:23 现有订单记录

截图直接显示一笔 WIMI 订单：

- 数量：`1` 股；
- 限价：`LMT 2.65 db`；
- NAT：`2.73 db`；
- 订单编号尾号：`538931470`；
- 截图未显示原新订单是否已受理或成交。

#### 01:26:36 取消操作菜单

截图直接显示该订单的操作菜单：

- `Cancel`
- `Replace`
- `Similar`
- `Opposite`

截图未显示是否已选择或确认 `Cancel`。

#### 01:26:51 Cancelled 页面通知

截图显示 `Cancelled` 通知：

- 标的：`WIMI`；
- 订单编号尾号：`538931470`；
- 股票数量：`1` 股；
- 限价：`LMT 2.65 db`；
- 页面时间约为 `1:26:39a`；

该状态证明页面显示 Cancelled 通知；截图未显示券商最终回执之外的成交或撤单明细。

#### 01:27:04 Watchlist 页面

截图直接显示：

- 页面标题：`Watchlist`；
- 当前 Watchlist 内容：`There are no symbols in this watchlist`。

已确认事实：

- 截图中 Watchlist 当前为空；
- 空 Watchlist 不证明持仓已清空；
- 空 Watchlist 不证明订单已成交、撤销或无法撤销；
- 最终取消结果应以订单状态、撤单回执和持仓回读为准。

### 2.5 2026-12-21 WIMI Live 市价开仓确认页

截图直接显示：

- 页面标题：`Confirm New Trade WIMI`；
- 账户：`Individual 5WY43438`；
- 动作：`BUY STOCK`；
- 数量：`1` 股；
- 订单类型：`Market`；
- TIF：`Day`；
- 买卖价：`2.63 ×201 Bid/Ask`；
- 行情：`2.70 Q / 2.73 Q 4.3K×82`；
- 页面提示：
  `Opening market orders not allowed when market closed.`；
- 页面底部仍有 `Edit` 和 `Submit Trade`；
- 截图未显示用户是否已提交或券商是否已返回拒绝回执。

已确认事实：

- Live 确认页直接显示开仓市价单不可在市场关闭时提交；
- 页面仍保留 `Submit Trade` 按钮，但截图不证明点击后实际发送；
- 截图不证明该时段为休市的完整市场状态；
- 截图不证明账户 Closing Only、Frozen 或其他账户限制；
- 最终拒绝原因、券商错误码和提交结果应以券商回执为准。

#### 01:33:44 提交后的 Live Rejected 回执

截图直接显示：

- 页面左侧状态：`Rejected`；
- 订单状态列：`MKT`；
- 标的：`WIMI`；
- 数量：`1` 股；
- 页面时间：`1:33:32a`；
- 页面右侧错误：
  `Opening market orders not allowed when market closed.`；
- 页面错误码：
  `(tif_no_after_hours_opening_market_orders)`；
- 确认页仍显示市场关闭提示；
- 页面未显示券商订单编号、成交记录或有效持仓变化；
- 错误码与上一张确认页提示一致。

已确认事实：

- Live 页面显示该开仓市价单已进入 `Rejected` 状态；
- 券商页面提供明确错误码：
  `tif_no_after_hours_opening_market_orders`；
- 截图证明该时刻该笔 WIMI 买入开仓市价单未被页面接受；
- 截图未证明失败前没有创建券商内部订单记录；
- 截图未提供完整订单回执、成交数量或服务端订单编号；
- 最终持仓状态仍应以券商持仓和成交记录回读为准。

### 2.6 2026-12-21 Live TIF 选项界面

截图直接显示以下 Live 下拉选项：

| 选项 | 页面说明 |
| --- | --- |
| `Day` | Expires if not executed by end of day |
| `GTC` | Remains active until canceled or executed |
| `GTD` | Remains active until a specified date |

已确认事实：

- 限价、止损限价、市价和止损市价界面均可切换显示该 TIF 下拉；
- 页面至少展示 `Day`、`GTC`、`GTD`；
- 截图中的选项不证明当前标的、账户或订单组合一定可提交；
- 截图未展示 GTD 的指定日期控件，也未证明 Live 已成功提交 GTD；
- 截图未展示界面中的其他 TIF，如 `Ext`、`Ext Overnight`、`GTC Ext` 或 `GTC Ext Overnight`；
- 最终有效期及券商接受规则仍以提交回执为准。

### 2.7 2026-12-21 盘前 WIMI Live 下单记录（约 07:39–07:41 ET）

#### 07:39:53 限价单确认页

截图直接显示：

- 页面标题：`Confirm New Trade WIMI`；
- 动作：`BUY STOCK`；
- 数量：`1` 股；
- 订单类型：`Limit`；
- 限价：`2.56`；
- TIF：`Day`；
- 交易时段：`Regular Hours`；
- 页面提示：`Your order will begin working during next valid session.`；
- 页面底部有 `Edit` 和 `Submit Trade`。

#### 07:40:37 Pending 通知

截图直接显示：

- 页面状态通知：`Pending`；
- 标的：`WIMI`；
- 订单：`Buy to open 1 LMT at 2.56`；
- 订单编号：`538947383`；
- 页面通知时间约为 `7:40:26a`；
- 页面订单记录显示 1 股限价单，限价 `2.56`，状态 `Pending`。

该截图证明页面显示 Pending，不证明订单已成交，也不保证下一有效时段会成交。

#### 07:41:16 市价单确认页

截图直接显示：

- 页面标题：`Confirm New Trade WIMI`；
- 动作：`BUY STOCK`；
- 数量：`1` 股；
- 订单类型：`Market`；
- TIF：`Day`；
- 页面提示：`Opening market orders not allowed when market closed.`；
- 页面底部仍有 `Edit` 和 `Submit Trade`。

#### 07:41:49 Rejected 通知

截图直接显示：

- 页面状态通知：`Rejected`；
- 标的：`WIMI`；
- 订单：`Buy to open 1 MKT at MKT`；
- 订单编号：`538947741`；
- 页面通知时间约为 `7:41:42a`；
- 错误：`Opening market orders not allowed when market closed.`；
- 错误码：`tif_no_after_hours_opening_market_orders`。

已确认事实：

- 限价单页面状态为 `Pending`，确认页提示它会在下一个有效时段开始工作；
- 市价单页面状态为 `Rejected`，页面给出市场关闭时不允许开仓市价单的原因和错误码；
- 两笔记录的页面状态不同；截图不显示限价单成交，也不显示市价单自动重试；
- 截图未显示成交回执、成交数量或持仓变化；最终状态应以券商订单与成交记录为准。
