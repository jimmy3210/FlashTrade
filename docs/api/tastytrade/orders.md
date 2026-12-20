# Tastytrade 订单接口说明

FlashTrade 的 Tastytrade 预检由 `app.tastytrade.order-dry-run-enabled` 控制，默认关闭；设置环境变量 `TASTYTRADE_ORDER_DRY_RUN_ENABLED=true` 可重新启用。关闭预检只跳过券商 dry-run，不跳过 FlashTrade 后端的认证、账户授权、风控、审计和幂等检查。

## 下单请求字段核对

依据当前官方 [Orders OpenAPI](https://developer.tastytrade.com/openapi/orders.yaml) 中 `POST /accounts/{account_number}/orders` 操作级 schema；FlashTrade 请求版本为 `20261012`。普通下单与 `orders/dry-run` 使用相同请求结构。

| 字段                                                      | 操作级 schema                                                                                                                                                                                                                             | FlashTrade 单腿股票请求                                       |
| --------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------- |
| `gtc-date`                                                | `string(date)`；仅 GTD                                                                                                                                                                                                                    | 不发送；当前不支持 GTD                                        |
| `order-type`                                              | `string` enum (`Limit`, `Market`, `Marketable Limit`, `Notional Market`, `Stop`, `Stop Limit`)；必填                                                                                                                                      | `Market` / `Limit`，有效                                      |
| `stop-trigger`                                            | `string(decimal)`；仅 Stop / Stop Limit                                                                                                                                                                                                   | 不发送；当前股票下单只支持 Market / Limit                     |
| `time-in-force`                                           | `string` enum (`Day`, `Ext`, `Ext Overnight`, `GTC`, `GTC Ext`, `GTC Ext Overnight`, `GTD`, `IOC`)；必填                                                                                                                                  | 使用 enum 中的规范大小写值；GTD 因缺少 `gtc-date` 被拒绝      |
| `price`                                                   | `string(decimal)`；Limit / Stop Limit 必需                                                                                                                                                                                                | Limit 时按十进制字符串发送；Market 时省略                     |
| `price-effect`                                            | `string` enum (`Credit`, `Debit`)；Limit / Stop Limit 必需                                                                                                                                                                                | 买入 `Debit`、卖出 `Credit`；Market 时省略                    |
| `value` / `value-effect`                                  | `string(decimal)` / `string` enum；Notional Market                                                                                                                                                                                        | 不发送；当前不支持 Notional Market                            |
| `automated-source`                                        | `boolean`，可选                                                                                                                                                                                                                           | 不发送                                                        |
| `external-identifier`                                     | `string`，可选                                                                                                                                                                                                                            | 映射 `clientOrderId`                                          |
| `partition-key` / `preflight-id`                          | `string`，可选                                                                                                                                                                                                                            | 不发送                                                        |
| `source`                                                  | `string`，可选                                                                                                                                                                                                                            | 默认 `FlashTrade`                                             |
| `legs`                                                    | `array`；必填                                                                                                                                                                                                                             | 单腿 Equity 股票订单                                          |
| `legs[].action`                                           | `string` enum；必填                                                                                                                                                                                                                       | 按 side/position effect 映射为合法值 `Buy/Sell to Open/Close` |
| `legs[].instrument-type`                                  | `string` enum；必填                                                                                                                                                                                                                       | `Equity`                                                      |
| `legs[].quantity`                                         | `string(decimal)`；Notional Market 除外必需                                                                                                                                                                                               | 按整数数量转为十进制字符串                                    |
| `legs[].symbol`                                           | `string`；必填                                                                                                                                                                                                                            | 股票代码转大写                                                |
| `rules`                                                   | `object`，可选                                                                                                                                                                                                                            | 不发送                                                        |
| `rules.cancel-at` / `rules.route-after`                   | `string(date-time)`                                                                                                                                                                                                                       | 随可选 `rules` 一并省略                                       |
| `rules.conditions[]`                                      | `array`；字段为 `action` (`string` enum: `cancel`/`route`)、`instrument-type` (`string` enum)、`symbol` (`string`)、`comparator` (`string` enum: `gte`/`lte`)、`indicator` (`string` enum: `last`/`nat`)、`threshold` (`string(decimal)`) | 不发送                                                        |
| `rules.conditions[].price-components[]`                   | `array`；字段为 `instrument-type` (`string` enum)、`quantity` (`string(decimal)`)、`quantity-direction` (`string` enum: `Long`/`Short`)、`symbol` (`string`)                                                                              | 不发送                                                        |
| `advanced-instructions.strict-position-effect-validation` | `boolean`，可选                                                                                                                                                                                                                           | 不发送                                                        |

官方 OpenAPI 将 `price` 和 `legs[].quantity` 定义为 JSON 字符串；官方[股票下单指南](https://developer.tastytrade.com/docs/guides/place-an-equity-order.md)的示例也将 `price` 写为字符串，但将 `quantity` 写为 JSON 数字。FlashTrade 按操作级 schema 序列化数量；数量格式仍需通过 Sandbox Dry Run 验证。两笔历史 500 没有保存原始 wire body，不能据此认定是字段类型导致。

订单失败日志会记录实际 API host、`apiVersion`、响应 Content-Type/Server、`payloadFieldTypes`、订单类型/TIF/方向等 `payloadSemantics`、券商响应中名称包含 request/correlation/trace ID 的安全字符值，以及 Support Identifier；不会记录完整请求体、账户号或 `external-identifier`。HTTP 时延日志中的 `client_request_sequence` 是本地序号，不是券商请求 ID。

临时调查 5xx 时，Tastytrade 订单客户端仅在 DEBUG 级别附加脱敏 URL（账户号遮蔽）、query 参数名、完整序列化请求 JSON（`external-identifier` 脱敏）和供应商错误 JSON 白名单字段。不开启 DEBUG 时不输出这些详细字段；错误 JSON 中未知字段及凭证/账户标识会被省略或脱敏，Support Identifier 保留供供应商调查。

- FlashTrade 的 `clientOrderId` 映射为 Tastytrade 请求字段 `external-identifier`。它用于关联和查询订单，不是券商端幂等键；重复使用它不会阻止券商创建重复订单。
- 不发送 `ext-client-order-id`：官方幂等指南将其说明为响应中的只读字段，订单请求 schema 没有该字段。Submit Order 页面导语对该字段的说法与请求 schema/幂等指南不一致。
- 普通订单提交/预检响应按普通订单对象解析：`data.order`；复杂订单提交/预检响应按复杂订单对象解析：`data.complex-order`。解析依据是本次实际调用的 API 路由，不按响应中字段的先后顺序选择；两类订单的 ID 不可互换。

## 自动 time-in-force 规则

FlashTrade 交易端发送 `timeInForce: "AUTO"`。美股时段由 FlashTrade 内部按美东时间统一定义，不读取券商当前状态或 session API，也不缓存券商返回的时段。当前仅 Tastytrade 使用该时段计算自动 TIF；其他券商沿用 `Day`。

| 交易时段 | TIF             |
| -------- | --------------- |
| 盘前     | `Ext`           |
| 盘中     | `Day`           |
| 盘后     | `Ext`           |
| 夜盘     | `Ext Overnight` |

FlashTrade 内部时段采用以下边界：

| 时段 | 美东时间         |
| ---- | ---------------- |
| 盘前 | 04:00–09:30      |
| 盘中 | 09:30–16:00      |
| 盘后 | 16:00–20:00      |
| 夜盘 | 20:00–次日 04:00 |

下单时段的 TIF 按 `America/New_York` 当前本地时间选择，自动适应夏令时：盘前和盘后使用 `Ext`，夜盘使用 `Ext Overnight`，其他时间使用 `DAY`。此选择不代表交易时段已开放，也不根据本地日历或市场状态拒绝订单。周末、节假日、提前收盘、标的资格及市价单限制均由 Tastytrade 预检/下单 API 返回最终结果；系统展示该券商响应，不会在发请求前按这些券商规则本地拦截。市价单不会自动转换为限价单。

夜盘时间是本系统按需求采用的 20:00–04:00 规则，不等同于 NYSE Arca 公布的 21:00–04:00 夜盘安排。具体标的和账户是否可使用 `Ext Overnight`，仍以券商预检结果为准。

Tastytrade API schema 虽列出 `Ext`、`Ext Overnight`、`GTC Ext` 等值，但枚举不保证特定标的或路由接受该组合，最终仍以券商校验结果为准。FlashTrade 当前未提供 `GTD` 所需的 `gtc-date`，因此不支持通过本接口提交 GTD。

## 1. 下单前校验（Dry Run）

### 接口

```http
POST /accounts/{account_number}/orders/dry-run
```

### 作用

用于验证订单是否合法、是否足够买入力、是否可能被拒绝，不真正下单。

Sandbox 下的普通和复杂订单始终先调用券商 Dry Run；预检拒绝或预检调用失败时，不提交实际订单。生产模式是否启用预检由 `TASTYTRADE_ORDER_DRY_RUN_ENABLED` 控制。预检通过不保证实际下单一定成功，后续提交仍以券商响应为准；提交结果未知时不得重试。

### Sandbox 失败调查记录（2026-12-14）

复核 API 容器日志中 07:25 ET 的两笔 AAPL 请求。两笔都只调用了 `orders.preview`；对应 trace 下没有 `orders.submit`，因此未发送实际订单请求：

| 时间（ET） | 订单                                                         | Dry Run 结果                                                                                                                                         | 结论                                                                                                                                    |
| ---------- | ------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- |
| 07:25:49   | 买入开仓 Limit，6 股，限价 339.30，`Ext`                     | HTTP 500，`internal_server_error`；provider errors/warnings 为空。Support identifier：`5c44ac24-f151-47e6-bbfe-8948b9468a92`                         | Tastytrade 预检服务内部错误；没有字段级错误信息，不能据此认定是请求字段类型导致。需凭 support identifier 向 Tastytrade 查询服务端原因。 |
| 07:25:59   | 买入开仓 Market，7 股，`Ext`                                 | HTTP 422，`preflight_check_failure`；错误码 `tif_limit_orders_only`，消息为 `Orders with a time in force of Ext must be Limit or Stop Limit orders.` | Tastytrade 明确拒绝 `Ext` 市价单。该订单在预检阶段被券商拒绝，不是 FlashTrade 在调用券商前本地拦截。                                    |
| 08:21:06   | 直接 cURL：买入开仓 Market，1 股，`Day`                      | HTTP 502，`Content-Type: text/html`，`Server: nginx/1.31.9`；无 support identifier                                                                   | Sandbox 网关返回通用 Bad Gateway 页面；无法从响应判断请求是否到达订单服务或具体上游故障。请求走 Dry Run，不会提交实际订单。             |
| 08:48:06   | 直接 cURL：买入开仓 Market，1 股，`Day`                      | HTTP 502，HTML nginx 1.31.9；无 support identifier                                                                                                   | 与 08:21 的返回相同；当时仍是盘前，不能据此判断市价单业务校验结果。请求走 Dry Run，不会提交实际订单。                                   |
| 08:48:22   | 直接 cURL：卖出平仓 Market，1 股，`Day`                      | HTTP 502，HTML nginx 1.31.9；无 support identifier                                                                                                   | 与买入请求相同，未见方向相关的不同响应；仍无法区分网关/上游故障和盘前市价请求触发的后端异常。请求走 Dry Run，不会提交实际订单。         |
| 08:55:17   | 直接 cURL：买入开仓 Market，1 股，`Day`                      | HTTP 502，HTML nginx 1.31.9；无 support identifier                                                                                                   | 盘前再次得到相同网关响应；请求走 Dry Run，不会提交实际订单。                                                                            |
| 08:55:25   | 直接 cURL：卖出平仓 Market，1 股，`Day`                      | HTTP 502，HTML nginx 1.31.9；无 support identifier                                                                                                   | 与买入请求相同；请求走 Dry Run，不会提交实际订单。                                                                                      |
| 09:12:19   | 只读 `GET /customers/me/accounts`，使用相同 Authorization 头 | HTTP 401，`token_invalid`，`This token is invalid or has expired`                                                                                    | 当时 `$Token` 为空，因此该 401 与无有效 token 相符；该端点不使用账户号。                                                                |

09:17 ET 的 PowerShell 检查显示 `AccountSet=False`、`TokenSet=False`。同一会话中之前按空环境变量赋值的 cURL 请求因此使用了空账户路径（`/accounts//orders/dry-run`）和空 Bearer token。此前的 502/401 不能用来推断订单参数或 Sandbox 订单服务状态；这些是未提供账户号及有效认证信息的无效测试请求。账户号和 token 均需从授权的 Sandbox 配置/凭证来源正确设置，并先通过只读 `GET /customers/me/accounts` 验证后再测试 Dry Run。

订单列表中的“下单前检查未通过”等说明是本系统的归一化失败类别；排查时应以 `orders.preview` 的券商 HTTP 状态、provider error 和 support identifier 为准。上述 500 的实际根因仍未确认；不要因预检返回 500 而重发实际订单。

对该限价请求的源码构造复核未发现明显的 schema 不匹配：`order-type=Limit`、`time-in-force=Ext`、买入 `price-effect=Debit`，单腿为 `Equity/AAPL/Buy to Open`、数量为 decimal 字符串；`price` 也按 decimal 字符串序列化。运行容器中的 `app.jar` 时间为 07:18:04 ET，相关源码文件修改时间为 07:06:54 ET；Dockerfile 从源码构建，因此修正很可能已包含在该镜像中，但镜像没有源码版本标记，且未保存原始 wire body，无法完全证明。500 响应没有字段级错误，不能排除券商内部缺陷或未记录的请求/环境因素；需用 support identifier 获取 Tastytrade 服务端诊断。

只读核对本地 Sandbox 提交记录发现，同一 Tastytrade 账户、同一 AAPL 标的共记录 8 次 HTTP 500：覆盖 `Market`/`Limit`、`DAY`/`EXT`/`EXT OVERNIGHT` 以及买入/卖出；其中 7 次历史结果仍为 `UNKNOWN`，1 次是本节记录的 Dry Run `NOT_SUBMITTED`。这 7 次的 support identifier 为 `edeb099e-f670-4714-b0e1-ce075e6d07aa`、`fda8b462-47e3-4590-9d5d-f7a1d5bc837e`、`31a184dd-69b9-4d4b-b6e0-29b08fe09f2f`、`ad6b136f-8dd1-4bd0-a8d1-b87542c46c9d`、`eb11e15c-8ceb-47e0-a04b-7246a6d2c135`、`d6015206-7dcd-4edb-995e-75059e0872b1`、`def316df-b666-4f76-a1ed-dbca703ba1b8`。8 次 500 的 provider errors/warnings 均为空；同一账户也有 4 次 HTTP 201 的 `DAY` 市价/限价受理记录。因此不是该账户或所有 AAPL 订单必然失败，也没有证据表明单一 TIF/订单类型能解释全部 500。

本地订单表中的 7 次历史 `UNKNOWN` 均无券商订单号且本地成交量为 0；这不能证明券商没有接受订单。必须先按时间范围完整查询券商订单历史并核对，不能把这些订单当作已拒绝或直接重提。

### 后续复查（2026-12-17 06:44 ET）

按用户截图时间检查当前 API 容器日志（容器 UTC 时间 11:44，ET 为 UTC-5）。运行中的镜像已包含失败诊断日志字段；两笔最新请求均为 Sandbox `POST orders/dry-run`（日志 operation=`orders.preview`），未见对应 trace 发起 `orders.submit`：

| 时间（ET） | 订单                                          | 券商响应                                                                                                                                                                   | 结论                                                                                                                                                                                                                                                                                                                                                                     |
| ---------- | --------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 06:44:47   | AAPL 买入开仓 Limit，5 股，限价 328.29，`Ext` | HTTP 500 `internal_server_error`；`application/json`，`nginx/1.31.9`；Support Identifier：`432d3239-b236-460a-9304-cfffcc18faa6`；trace `6b23cb2ef69d3f7024f4b2dc0fc31d1b` | 实际 host 为 `api.cert.tastyworks.com`，API 版本 `20261012`。诊断字段显示 `price`、`price-effect=Debit`、`time-in-force=Ext`、单腿 `Equity/AAPL/Buy_to_Open` 和 `quantity` 均按字符串发送；响应没有 provider errors/warnings，也没有 request/correlation ID。此次复查没有发现可由日志证明的字段/类型不匹配；500 根因仍需 Tastytrade 按 Support Identifier 查服务端记录。 |
| 06:44:58   | AAPL 买入开仓 Market，6 股，`Ext`             | HTTP 422 `preflight_check_failure`，错误码 `tif_limit_orders_only`；无 Support Identifier；trace `6b23cb362364ebc0ed4a2456b8f939da`                                        | Tastytrade 明确拒绝 `Market + Ext`：`Ext` 必须搭配 Limit 或 Stop Limit。这是券商预检拒绝，不是字段序列化问题；未提交订单。                                                                                                                                                                                                                                               |

这解释了截图中至少两种不同失败原因：市价单 `Ext` 是确定的参数组合限制；限价单 `Ext` 仍收到券商内部 500。对后者不要再重复源码/schema 核对或连续重发同一请求；下一步应先用上述 Support Identifier 联系 Tastytrade，取得其服务端诊断。若仍需验证数量类型差异，应在 Sandbox Dry Run 中设计一次只改变 `quantity` JSON 类型的受控对照，并保存两次请求的安全字段摘要和各自 Support Identifier；不得提交真实订单。当前日志不保存原始请求体，因此不能事后恢复原始 wire body。

### 后续复查（2026-12-17 07:36 ET）

截图时间为 07:37 ET；API 容器日志中的两笔最新 AAPL 请求均为 `orders.preview`，没有相应 `orders.submit`：

| 时间（ET） | 订单                                      | 请求与响应                                                                                                                                                                                                                                                                                                                               | 结论                                                                                                                |
| ---------- | ----------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------- |
| 07:36:44   | 买入开仓 Limit，11 股，限价 328.64，`Ext` | `POST https://api.cert.tastyworks.com/accounts/[账户号已脱敏]/orders/dry-run`，无 query 参数。日志字段摘要：`orderType=Limit`、`timeInForce=Ext`、`priceEffect=Debit`、`Equity/AAPL/Buy_to_Open`、数量 11。HTTP 500 `internal_server_error`，provider errors/warnings 为空。Support Identifier：`9e837ce2-cc56-4bd2-8057-a639779d5ae5`。 | 字段类型摘要与之前一致；没有证据显示请求参数不符合 schema。券商仍返回内部错误，需以 Support Identifier 追查服务端。 |
| 07:36:56   | 买入开仓 Market，12 股，`Ext`             | `POST .../orders/dry-run`。HTTP 422 `preflight_check_failure`，错误 `tif_limit_orders_only`：`Ext` 必须搭配 Limit 或 Stop Limit。                                                                                                                                                                                                        | 明确是 Tastytrade 对 `Market + Ext` 的预检拒绝，不是 HTTP 500 或序列化失败；没有提交订单。                          |

该时刻容器已运行包含临时 DEBUG 诊断的镜像，但 DEBUG 响应 JSON 中 UUID 被通用长串脱敏规则遮掉；Support Identifier 仍在独立日志字段中可见。随后调整为在 DEBUG 诊断 JSON 中保留 Support Identifier，同时继续遮蔽账户号、客户端订单 ID 和凭证。完整序列化请求体改为仅在 DEBUG 输出；本次失败发生时尚未部署该更新，因此不能从这次日志宣称已取得原始 wire body。

### 后续复查（2026-12-17 07:51–07:52 ET）

复查两张用户截图对应时段的 API 容器日志：

| 时间（ET） | 订单                                                              | 结果                                                                                                                                                                              | 结论                                                                                   |
| ---------- | ----------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------- |
| 07:51:52   | AAPL 买入开仓 Market，13 股，`Ext`                                | `orders.preview` HTTP 422，`tif_limit_orders_only`；对应 trace 下没有 `orders.submit`                                                                                             | Tastytrade 拒绝盘前 `Market + Ext`，该订单没有提交。                                   |
| 07:51:59   | AAPL 买入开仓 Limit，14 股，328.57，`Ext`（数量和价格以截图为准） | `orders.preview` HTTP 201，随后 `orders.submit` HTTP 201；首次提交后详情 GET 连续 3 次 HTTP 500，第四次 GET HTTP 200。服务层记录下单成功；截图先显示未成交，后显示 14/14 已成交。 | 限价订单已被 Sandbox 接受，后续详情读取的临时 500 已恢复；GET 重试没有重复 POST 下单。 |
| 07:52:30   | AAPL 买入开仓 Market，15 股，`Ext`                                | `orders.preview` HTTP 422，`tif_limit_orders_only`；对应 trace 下没有 `orders.submit`                                                                                             | 再次确认市价单失败是 `Ext` 组合限制，不是通用服务故障。                                |
| 07:52:41   | 后续另一笔限价单                                                  | `orders.preview` HTTP 201、`orders.submit` HTTP 201、详情 GET HTTP 200，服务层记录下单成功                                                                                        | 该时间段另有一笔订单被接受；若非预期操作，应在订单列表核对。                           |

因此目前可以确认：Sandbox 盘前的 `Limit + Ext` 可以预检并提交；`Market + Ext` 会被券商明确拒绝。后端对自动 TIF 仍按盘前映射为 `Ext`，不会把市价单静默改成限价单。若产品要求支持盘前市价单，需要先按 Tastytrade 对不同 TIF 的正式规则确定可用组合，再明确设计行为；不应把订单自动改成可能改变成交风险的类型。此前订单成功日志会输出原始账户标识，已移除该字段以减少敏感账户数据进入日志。

### TIF 组合逐项 Sandbox Dry Run（2026-12-17 08:47 ET）

按顺序对每个组合只调用本系统 `POST /api/v1/trade/order/preview`：AAPL 买入开仓 1 股；Limit 使用 328.57，Market 不传价格。运行前核对当前绑定账户为 Tastytrade `SANDBOX`，每次预览固定使用该账户 ID。只测试 `Day`、`Ext`、`Ext Overnight`、`GTC`、`GTC Ext`、`GTC Ext Overnight`、`IOC`；GTD 因本系统未提供 `gtc-date` 而排除。

本系统预览接口对通过项返回 HTTP 200、`valid=true`、`status=Received`、`Preview accepted`；失败项在客户端显示 HTTP 503 `BROKER_UNAVAILABLE`。该 503 是本系统错误映射，表中另列日志确认的 Tastytrade 原始 HTTP 状态和错误。成功响应没有把券商 HTTP 状态透传给客户端，故不据此推断券商成功状态码。日志核对到 14 个独立 trace，均有 `orders.preview`，没有任何对应的 `orders.submit`；本轮没有提交订单。

| 组合                       | 本系统预览响应                                                | Tastytrade Dry Run 结果                                                                                                                                              | Trace / Support Identifier                                                                          |
| -------------------------- | ------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------- |
| Market + Day               | HTTP 503 `BROKER_UNAVAILABLE`                                 | HTTP 422 `preflight_check_failure`；error `tif_no_after_hours_opening_market_orders`：`Opening market orders not allowed when market closed.`；warnings 为空         | `6b23e7d83e9f0d201c5b036742b64edf`                                                                  |
| Market + Ext               | HTTP 503 `BROKER_UNAVAILABLE`                                 | HTTP 500 `internal_server_error`；errors/warnings 为空；响应为通用内部错误                                                                                           | trace `6b23e7d9e9402994b041b5ad1f892891`；Support Identifier `dab97461-51b7-4c25-b620-2a2ab0df641f` |
| Market + Ext Overnight     | HTTP 503 `BROKER_UNAVAILABLE`                                 | HTTP 422 `preflight_check_failure`；error `tif_limit_orders_only`：`Orders with a time in force of Ext Overnight must be Limit or Stop Limit orders.`；warnings 为空 | `6b23e7dacb93b151751bed2ff6d443c2`                                                                  |
| Market + GTC               | HTTP 503 `BROKER_UNAVAILABLE`                                 | HTTP 500 `internal_server_error`；errors/warnings 为空；响应为通用内部错误                                                                                           | trace `6b23e7da0b192bf1b9b7450f87fafda6`；Support Identifier `168b6c29-5b4b-41ff-b42e-148e38d5752e` |
| Market + GTC Ext           | HTTP 503 `BROKER_UNAVAILABLE`                                 | HTTP 422 `preflight_check_failure`；error `tif_limit_orders_only`：`Orders with a time in force of GTC Ext must be Limit or Stop Limit orders.`；warnings 为空       | `6b23e7dabfe0da049e7938d31743c90f`                                                                  |
| Market + GTC Ext Overnight | HTTP 503 `BROKER_UNAVAILABLE`                                 | HTTP 500 `internal_server_error`；errors/warnings 为空；响应为通用内部错误                                                                                           | trace `6b23e7db8d9e8ceaba78fb671b7e431a`；Support Identifier `29d7002b-fb2f-4874-9926-16b0a16bc310` |
| Market + IOC               | HTTP 503 `BROKER_UNAVAILABLE`                                 | HTTP 422 `preflight_check_failure`；error `tif_no_after_hours_opening_market_orders`：`Opening market orders not allowed when market closed.`；warnings 为空         | `6b23e7dbad94dcdedca16e53b100c981`                                                                  |
| Limit + Day                | HTTP 200；`valid=true`、`status=Received`、`Preview accepted` | 预检通过；成功响应未透传券商 HTTP 状态                                                                                                                               | `6b23e7dcbc15243c8338ea779f7272b7`                                                                  |
| Limit + Ext                | HTTP 200；`valid=true`、`status=Received`、`Preview accepted` | 预检通过；成功响应未透传券商 HTTP 状态                                                                                                                               | `6b23e7dd8f5800556ba57706c2ee0333`                                                                  |
| Limit + Ext Overnight      | HTTP 200；`valid=true`、`status=Received`、`Preview accepted` | 预检通过；成功响应未透传券商 HTTP 状态                                                                                                                               | `6b23e7de634f3033a79770595a8524c0`                                                                  |
| Limit + GTC                | HTTP 200；`valid=true`、`status=Received`、`Preview accepted` | 预检通过；成功响应未透传券商 HTTP 状态                                                                                                                               | `6b23e7deb7ec381f9db08b5b15756437`                                                                  |
| Limit + GTC Ext            | HTTP 200；`valid=true`、`status=Received`、`Preview accepted` | 预检通过；成功响应未透传券商 HTTP 状态                                                                                                                               | `6b23e7dfb9d146fff723139e278e54c3`                                                                  |
| Limit + GTC Ext Overnight  | HTTP 503 `BROKER_UNAVAILABLE`                                 | HTTP 500 `internal_server_error`；errors/warnings 为空；响应为通用内部错误                                                                                           | trace `6b23e7e0fbd6c8b362ead383e0018328`；Support Identifier `e9eb26ff-332f-44d9-a7f6-9413a9f32c74` |
| Limit + IOC                | HTTP 200；`valid=true`、`status=Received`、`Preview accepted` | 预检通过；成功响应未透传券商 HTTP 状态                                                                                                                               | `6b23e7e1b2949e6fb62ea1471032a77e`                                                                  |

结论仅限本次 Sandbox 预检：六种 Limit 组合通过，`Limit + GTC Ext Overnight` 返回券商 500；七种 Market 组合均未通过，其中四种返回 Tastytrade 422 业务拒绝，另外三种返回 500。`Market + Day` 与 `Market + IOC` 的 provider 错误明确为市场关闭时不允许开仓市价单；`Ext Overnight`、`GTC Ext` 市价单明确要求改为 Limit 或 Stop Limit。`Market + Ext`、`Market + GTC`、`Market + GTC Ext Overnight` 以及 `Limit + GTC Ext Overnight` 的 500 各有 Support Identifier，不能把它们解释为已确认的 TIF 规则，应凭 ID 向 Tastytrade 查询。之前单次 `Market + Ext` 得到 422；本轮得到 500，说明该组合的响应并不稳定，不能只依据一次结果定规则。本轮只验证 Sandbox Dry Run，不等于真实提交、成交或其他时段/账户下的可用性。

### 请求示例

```json
{
  "time-in-force": "Day",
  "order-type": "Limit",
  "price": "150.25",
  "price-effect": "Credit",
  "legs": [
    {
      "instrument-type": "Equity",
      "symbol": "AAPL",
      "quantity": "1",
      "action": "Sell to Close"
    }
  ]
}
```

### 响应示例

```json
{
  "data": {
    "order": {
      "account-number": "5WT00001",
      "status": "Received"
    },
    "warnings": [],
    "buying-power-effect": {
      "impact": "2.302",
      "effect": "Debit"
    }
  },
  "context": "/accounts/5WT00001/orders/dry-run"
}
```

## 2. 提交订单

### 接口

```http
POST /accounts/{account_number}/orders
```

### 示例：股票市价单

```json
{
  "time-in-force": "Day",
  "order-type": "Market",
  "legs": [
    {
      "instrument-type": "Equity",
      "symbol": "AAPL",
      "quantity": "100",
      "action": "Buy to Open"
    }
  ]
}
```

### 示例：股票期权限价单

```json
{
  "time-in-force": "Day",
  "order-type": "Limit",
  "price": "1.09",
  "price-effect": "Debit",
  "legs": [
    {
      "instrument-type": "Equity Option",
      "symbol": "AAPL  230818C00197500",
      "quantity": "1",
      "action": "Buy to Open"
    }
  ]
}
```

### 响应示例

```json
{
  "data": {
    "order": {
      "id": 771043,
      "status": "Routed",
      "order-type": "Limit"
    }
  },
  "context": "/accounts/5WT0001/orders/"
}
```

### 提交后获取订单状态与成交

- 普通订单 `POST /accounts/{account_number}/orders` 返回 HTTP `201` 表示券商已接受并路由请求；从 `data.order.id` 取得普通订单 ID，`data.order.status` 是当前状态，不代表订单已在交易所挂出或已成交。共享响应 schema 可能包含其他资源字段，必须依实际调用的操作选取对应资源。
- 普通订单成功提交后，Adapter 会立即用该 ID 调用一次 `GET /accounts/{account_number}/orders/{id}` 获取当前订单详情、legs、fills 和状态；此单笔查询的响应 `data` 本身是订单对象，不可套用提交响应的 envelope 结构。回读成功时用详情更新返回状态和成交信息，同时保留 POST 的 HTTP 状态及请求关联号。
- 若这次 GET 失败或返回的订单 ID/状态不可用，Adapter 保留 POST 已接受的订单 ID、状态和 HTTP `201`，记录回读失败分类，不把已接受订单伪报成未提交或拒绝；后续订单同步仍负责补齐状态。回读是一次性请求，不进行无上限轮询。
- `POST /accounts/{account_number}/orders` 返回 HTTP `422` 且错误码为 `illegal_buy_and_sell_on_same_symbol` 时，订单会被明确标记为未接受，并显示“同一标的存在方向相反的未完成订单，请先处理后再提交”；系统不会自动撤销冲突订单或重发卖单。
- `Received`、`Routed`、`In Flight`、`Contingent`、`Live`、`Cancel Requested` 和 `Replace Requested` 都是非终态，系统统一显示为处理中；例如 `Cancel Requested` 不等同于已撤销。终态 `Filled` 的 fills 可能稍后才齐全，必要时应再次读取详情。
- 如果提交响应没有可用 ID，或请求超时、连接中断、5xx 导致结果未知，禁止立即重发。通过 `GET /accounts/{account_number}/orders` 按提交时间范围查询；`start-date` 或 `start-at` 至少提供一个，按 `page-offset`/`per-page` 遍历完整结果，并在返回订单中比对 `external-identifier`。该字段是关联标识，不是券商去重键；仅凭空页、单页或 `/orders/live` 查不到，不能断定订单不存在。
- `BrokerSyncService` 默认每 5 秒检查仍为 `PENDING`、`PARTIALLY_FILLED` 或 `UNKNOWN` 的 Tastytrade 订单账户（由 `app.broker-sync.order-poll-interval-ms` 配置）。订单列表查询必须使用完整分页结果批量更新本地已有订单；后台轮询不得逐个调用 `GET /accounts/{account_number}/orders/{id}`，也不得因某订单未出现在本次列表中就推断其已过期、拒绝或取消。只有券商列表明确返回的状态才能作为状态更新依据；请求或分页失败时同步标记失败并保留最后已知状态。
- 订单历史按 `America/New_York` 日历日切分。通常 `start-date` 为纽约当天；若本地仍有更早日期的未完成订单，则纽约时间次日 `00:00` 至 `00:10` 继续按快速轮询频率批量回查，覆盖日终附近尚未返回最终结果的订单。超过 `00:10` 仍未终结的旧订单，降为每分钟一次批量回查，直到取得券商明确终态；有当天未完成订单时，当天订单仍按快速频率查询。回查起始日取最早未完成订单的本地创建日期，以免有更早的未终结记录被漏掉。
- 快速交易客户端可以按当天规则过滤可见订单，但显示过滤不能裁剪后端订单同步范围，也不能删除或终止数据库中的旧未完成订单。订单状态变化持久化成功且快照确有变化时，后端通过认证的私有 STOMP 队列通知客户端重读本地订单快照；无变化的轮询不触发列表刷新。提交后立即进行的单笔详情回读是独立路径，不替代后台批量对账。
- `/accounts/{account_number}/orders/live` 返回本交易日创建或更新的订单（包括当日已成交、撤销、拒绝、过期的订单，也可能包含仍有效的旧 GTC 订单），名称中的 `live` 不等于“只返回活动/未成交订单”。
- Account Streamer 可用于及时收到状态变化并触发刷新；恢复、核对和补齐订单详情仍使用相应 REST 查询。若状态已为 `Filled` 但 fills 尚未齐全，依官方订单生命周期说明稍后重新读取详情。

官方依据：[Submit Order](https://developer.tastytrade.com/reference/orders/postAccountsAccountNumberOrders.md)、[Get Order](https://developer.tastytrade.com/reference/orders/getAccountsAccountNumberOrdersId.md)、[Search Orders](https://developer.tastytrade.com/reference/orders/getAccountsAccountNumberOrders.md)、[Today's Orders](https://developer.tastytrade.com/reference/orders/getAccountsAccountNumberOrdersLive.md)、[Submit Complex Order](https://developer.tastytrade.com/reference/orders/postAccountsAccountNumberComplexOrders.md)、[Get Complex Order](https://developer.tastytrade.com/reference/orders/getAccountsAccountNumberComplexOrdersId.md)、[Order Lifecycle](https://developer.tastytrade.com/docs/concepts/order-lifecycle.md)、[Idempotency & retries](https://developer.tastytrade.com/docs/guides/idempotency-and-retries.md)。

## 3. 撤单

### 接口

```http
DELETE /accounts/{account_number}/orders/{id}
```

### 响应示例

```json
{
  "data": {
    "id": 12345,
    "status": "Cancel Requested"
  },
  "context": "/accounts/5WT00001/orders/12345"
}
```

`DELETE` 的 HTTP `200` 与响应订单对象表示撤单请求已受理；`Cancel Requested` 不是最终 `Cancelled`。Adapter 读取返回订单并核对订单 ID/状态，服务层将本地状态留在 `UNKNOWN` 直到后续 REST 同步确认终态。

## 4. 改单（Cancel/Replace）

### 接口

```http
PUT /accounts/{account_number}/orders/{id}
```

### 请求示例

```json
{
  "time-in-force": "Day",
  "order-type": "Limit",
  "price": "3.0",
  "price-effect": "Credit",
  "legs": [
    {
      "instrument-type": "Equity Option",
      "symbol": "SPY   191018C00299000",
      "quantity": "1",
      "action": "Buy to Open"
    }
  ]
}
```

## 5. 复杂订单

### 接口

```http
POST /accounts/{account_number}/complex-orders
```

### 示例：OTOCO

```json
{
  "type": "OTOCO",
  "trigger-order": {
    "order-type": "Limit",
    "price": "157.97",
    "price-effect": "Debit",
    "time-in-force": "Day",
    "legs": [
      {
        "instrument-type": "Equity",
        "symbol": "AAPL",
        "action": "Buy to Open",
        "quantity": "100"
      }
    ]
  },
  "orders": [
    {
      "order-type": "Limit",
      "price": "198.68",
      "price-effect": "Credit",
      "time-in-force": "GTC",
      "legs": [
        {
          "instrument-type": "Equity",
          "symbol": "AAPL",
          "action": "Sell to Close",
          "quantity": "100"
        }
      ]
    }
  ]
}
```

### 取消复杂订单

```http
DELETE /accounts/{account_number}/complex-orders/{id}
```

- 复杂订单提交响应中的 `data.complex-order.id` 是整体复杂订单 ID，`data.orders[]` 给出组件订单；组件订单 ID 不能代替整体 ID 调用 `GET /accounts/{account_number}/complex-orders/{id}`。用整体 ID 读取复杂订单及其 trigger/component orders；需要单独查询组件订单时，使用该组件自己的订单 ID 调用普通订单详情端点。若结果未知且没有整体 ID，使用 `GET /accounts/{account_number}/complex-orders` 遍历分页，再依据响应中的关联信息核对；不能只查普通订单列表或仅看一页。
- 普通订单和复杂订单的提交/预检返回分别解析 `data.order` 与 `data.complex-order`；依据调用的 API 操作决定解析对象，不能按哪个字段先出现来选择。复杂订单 HTTP `201` 表示结构已被接受，但各组件可能处于不同状态（例如 `Contingent`），须分别读取当前状态；接受不等于所有组件已路由或成交。
- FlashTrade 当前未开放 Tastytrade 复杂订单提交：`TradeExecutionService` 会在发出券商请求前因缺少逐腿行情校验而拒绝。Adapter 中存在的 POST/Dry Run 方法不代表业务端点可达。复杂订单撤单仍可调用，Adapter 会读取 DELETE 响应并核对整体 complex-order ID；Tastytrade 返回的 `200` 表示各非终态组件进入撤单流程（如 `Cancel Requested`），并不代表最终均已 `Cancelled`。当前 Adapter 尚未将响应中的组件状态映射/持久化，也未实现复杂订单详情 GET，故不得把撤单请求受理显示为最终撤单完成。

## 6. 订单字段说明

### 订单类型

- `Limit`
- `Market`
- `Stop`
- `Stop Limit`
- `Notional Market`

## 7. 请求限制、重试与日志

Tastytrade 没有公布这些 REST 订单端点的固定每秒/每端点配额；服务端按动态阈值返回 429，官方资料没有说明 `Retry-After` 或剩余配额 Header。FlashTrade 不对下单、撤单、改单及复杂订单写操作施加本地速率限制，以免系统侧节流延迟交互交易。

- 订单请求形状另有限制，不应与每秒配额混淆：股票、期货与加密货币订单为单腿；股票期权和期货期权订单最多 4 腿；一个 HTTP 请求只针对一个账户。
- 明确收到 Tastytrade 上游 429 时，订单写操作最多重试 3 次，退避约为 1、2、4 秒并带抖动；其他订单拒绝/校验类 4xx 不重试。本地限速拒绝不会自动重试。
- 订单写操作遇到网络错误、超时或 5xx 时不自动重放，因为券商可能已处理请求但响应未到达。必须查询订单状态后再决定后续操作。
- 对带 `clientOrderId` 的下单，服务在调用券商前将本地订单意图以 `UNKNOWN` 状态及一条 `IN_PROGRESS` 提交尝试写入 MySQL。响应后尝试记录更新为 `ACCEPTED`、`REJECTED`、`UNKNOWN` 或 `NOT_SUBMITTED`，并记录可用的 HTTP 状态、券商错误/警告、请求/支持编号和外部订单号；成功时订单记录也会更新券商订单号与状态。只保存这些结构化字段，不保存完整原始响应正文。网络异常或结果未知时记录会保留；同一幂等 ID 的后续请求会被拒绝重提，不依赖 Redis 锁的有效期。系统不会自动把未知尝试与券商对账，需先核实券商订单历史；确认原请求未被接受后，才可使用新幂等 ID 重提。
- Flutter 客户端会在发送请求前将待确认标记写入按登录用户名隔离的安全存储；结果未知时会暂停后续下单，应用重启或退出登录后仍保留该标记。用户须刷新订单列表并在券商端核对，再显式解除保护；安全存储不可用时不会发送订单。
- 普通订单列表/详情读取本地按每 3 秒最多 1 次节流；提交成功后的单次详情回读使用共享 REST 读取总预算，不等待列表轮询节流。所有读取仍受全局限速、上游 429 和安全重试规则约束；被本地拒绝或上游返回 429 时会明确记录，不会显示为下单成功。
- 系统日志记录 `orders.submit`、`orders.cancel`、`orders.replace`、`orders.preview`、`orders.list` 等脱敏操作名、尝试次数、状态和耗时，不记录账户号、订单号、令牌或订单正文。

重试仅对明确的 429 写请求和安全读取请求适用；不将券商未公布的 REST 配额误写成固定上限。更多规则见[券商 API 请求限速规则](../broker-api-request-limits.md)及官方 [Rate limits & backoff](https://developer.tastytrade.com/docs/guides/rate-limits-and-backoff.md)、[Idempotency & retries](https://developer.tastytrade.com/docs/guides/idempotency-and-retries.md)。

## FlashTrade Adapter 当前接入

- 股票下单、Dry Run、撤单、单笔订单状态查询和改单已接入 Adapter。Tastytrade 复杂订单提交在服务层被安全门禁拒绝；Adapter 方法存在不表示对外功能已接入。复杂订单撤单请求可达，但当前缺少复杂订单详情/组件终态回读闭环。
- `POST /api/v1/trade/order` 必须提供 `side`（`BUY`/`SELL`）；省略 `positionEffect` 时，后端读取当前券商持仓，以多仓为正、空仓为负推断开平。反向订单不超过现有持仓时按 `CLOSE` 提交；超过时拆为 `CLOSE` 和剩余数量的 `OPEN`，先提交平仓单，收到券商受理后再提交开仓单。受理不代表成交，期间仓位可能暂时偏离预期；第一笔失败或结果未确认时不会提交第二笔。旧 API 客户端仍可显式传 `positionEffect`。
- 动作映射为 `BUY+OPEN` → `Buy to Open`、`BUY+CLOSE` → `Buy to Close`、`SELL+OPEN` → `Sell to Open`、`SELL+CLOSE` → `Sell to Close`。自动推断使用券商实时持仓，不使用本地或客户端缓存；持仓/订单读取无效或存在同标的未完成订单时安全拒绝下单。
- 订单动作会在服务端按券商 Adapter 能力校验；未声明支持的动作在执行 Dry Run/下单前拒绝，不会调用券商。当前 Tastytrade Adapter 声明支持上述四种动作；其他 Adapter 在完成对应映射和验证前保持拒绝。
- 启用 Tastytrade Dry Run 时，会检查具体账户的权限、购买力、持仓及订单数量限制；订单 Dry Run 文档明确说明任何 warning 都代表实际提交会被拒绝，预检拒绝时不会提交真实订单。开空仓须由账户本身具备相应交易权限。
- Tastytrade 下单必须提供客户端生成的 `clientOrderId`；同一订单意图在结果未确认时重试须复用原 ID，编辑订单意图后须使用新 ID。
- 业务端点为 `/api/v1/trade/order/preview`、`PUT /api/v1/trade/order/{externalOrderId}`、
  `/api/v1/trade/complex-order` 和 `DELETE /api/v1/trade/complex-order/{externalComplexOrderId}`。
- Adapter 的普通订单模型按 Tastytrade `data.items`、`data.order` 和单笔 GET 的 `data` 订单对象分别解析；leg 的 `remaining-quantity`、fill 的 `fill-price`/`filled-at` 按 OpenAPI 字段映射，并容忍 schema 未声明的额外 leg/fill 字段。成交优先从各 `legs[].fills[]` 映射，并保留对应 leg 的标的与买卖方向。旧的单腿订单级 `fills[]` 响应仍兼容；无法归属到具体 leg 的多腿订单级成交不会被错误展开。
- 真实账户仍被部署配置的 `MOCK` 模式禁用；上述 REST 调用未在 Sandbox 或生产凭证下联调。

### 价格影响

- `Debit`
- `Credit`

### Time In Force

- `Day`
- `GTC`
- `GTD`
- `Ext`
- `GTC Ext`
- `Ext Overnight`
- `GTC Ext Overnight`

### Leg 字段

- `instrument-type`
- `symbol`
- `quantity`
- `action`
