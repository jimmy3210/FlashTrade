# Tastytrade Open API 全量摘要

> **文档版本：**内部版 1.0 | **官方资料读取日期：**2026-12-11（America/New_York） | **整理范围：**官方 API Reference 索引中的 16 个服务、97 个 operation；同时核对 127 个 Markdown 页面、16 份 OpenAPI 3.1 规范及 AsyncAPI 流规范。
> **用途边界：**这是中文功能摘要，不替代官方 OpenAPI 的字段、参数、枚举和响应 Schema，也不表示 FlashTrade 已实现这些接口。

官方 API Reference 会更新。实施前应重新核对对应操作的 Markdown 页面、OpenAPI 3.1 规范及 Release Notes；不要只依据本文提交交易请求。

## 1. 服务目录

| 服务 | 操作数 | 功能范围 |
|---|---:|---|
| Account Status | 1 | 账户交易状态 |
| Accounts and Customers | 4 | 客户、账户和行情 Token |
| Backtesting | 7 | 回测创建、查询、取消、日志及单笔模拟 |
| Balances and Positions | 4 | 余额、余额快照和持仓 |
| Instruments | 23 | 股票、期权、期货、权证、加密货币及合约链 |
| Margin Requirements | 2 | 账户保证金要求与保证金 Dry Run |
| Market Data | 1 | 按标的类别批量获取行情快照 |
| Market Metrics | 3 | 市场指标、历史分红和财报 |
| Market Sessions | 11 | 股票/期货交易时段及假期 |
| Net Liquidating Value History | 1 | 账户净清算价值历史 |
| Orders | 19 | 查询、提交、Dry Run、改单、撤单及复杂订单 |
| Quote Alerts | 3 | 报价提醒查询、创建和删除 |
| Risk Parameters | 4 | 价格区间、有效保证金要求和仓位限制 |
| Symbol Search | 1 | 符号搜索 |
| Transactions | 4 | 账户流水、费用汇总和交易量促销 |
| Watchlists | 9 | 用户、公开及配对观察列表 |
| **合计** | **97** | **16 个服务** |

## 2. 通用契约与操作注意事项

### 2.1 环境与认证

- Production REST：`https://api.tastyworks.com`；Sandbox REST：`https://api.cert.tastyworks.com`。
- 每个 API 请求都需要 OAuth2 Bearer access token 和 `User-Agent`。官方 OAuth 文档说明 access token 有效期为 15 分钟；OAuth 请求本身也必须提供 `User-Agent`。
- Sandbox 与 Production 的 OAuth 应用、Refresh Token 和账户数据相互隔离，不能混用。
- personal Grant 只授权持有人自己的账户。让其他 Tastytrade 用户授权应用，需先完成 Tastytrade trusted third-party verification，并实现对应的 Authorization Code 和 Token 生命周期。
- Client Secret、Refresh Token、Access Token 不得写入源码、普通日志、工单或客户端。

### 2.2 API 版本与 Schema

- Tastytrade 的 API 版本使用日期格式 `YYYYMMDD`，通过 `Accept-Version` 请求头指定。
- `20261012` Release 只影响 Order API：订单搜索要求 `start-date` 或 `start-at`，客户级 live orders 增加分页；未显式指定版本的 Order API 当前仍使用旧版 `20250813`。FlashTrade REST Builder 当前显式发送 `Accept-Version: 20261012`，订单分页实现按新契约处理；本项目没有调用客户级 live orders。
- 已弃用版本至少有 6 个月迁移窗口；请求不再支持的旧版本会得到 HTTP 406。
- Reference 页面没有版本选择器，页面内容本身不能证明特定版本当前仍受支持。应同时查看 OpenAPI 规范中的 `deprecated` 标记和 Release Notes。
- 字段名、请求体结构和每个操作的参数以对应 OpenAPI Schema 为准；以下摘要不复制完整字段表。

### 2.3 分页、错误与限流

- 分页、排序和过滤参数因接口而异，按各操作的 Schema 和分页指南实现；大集合不可假设单次响应完整。
- 错误响应包含 `error.code` 与 `error.message`；下单预检错误还可能包含 `error.errors[]`。`warnings` 含义依操作而定：普通 Dry Run 文档明确说明出现 warning 即表示实际提交会被拒绝；不能从其他操作的 warning 语义推断订单预检可继续。
- REST 限流没有公开的逐端点数值配额，也没有供客户端依赖的限流响应头。遇到 429、5xx 或网络错误时采用带 jitter 的指数退避并限制次数；不要紧密循环。
- 反复登录失败可能导致来源 IP 被临时阻断（官方指南称约 8 小时），表现可能是连接超时，而非 429。

### 2.4 订单提交、幂等与未知结果

- 提交订单前先调用对应的 Dry Run，并检查错误、警告、购买力和保证金影响。
- 普通订单提交成功的 `201` 响应按该操作读取 `data.order.id`/`status`；复杂订单读取 `data.complex-order.id` 和组件订单结果。`201` 表示订单已被接受/路由，不等于交易所已确认挂单或已成交。后续状态及成交明细通过对应单笔 GET 操作读取，不能把提交响应结构直接套用于详情响应。
- Tastytrade 不提供通用 `Idempotency-Key` 请求头，也不会对重复提交去重。`external-identifier` 是客户端关联字段，不是服务端幂等键。
- 下单响应超时、网络中断、5xx 或成功响应解析失败时，结果属于未知：先按实际订单类型调用官方详情/列表端点；普通订单搜索至少提供 `start-date` 或 `start-at` 并遍历全部分页，在回包中核对 `external-identifier`、状态和提交时间。复杂订单用对应复杂订单查询端点及其分页。只有完整核实订单不存在并遵守本地幂等约束后，才可考虑重试；不能盲目重复 POST。
- 撤单、改单和替换前先读取订单当前状态；已成交、已取消或已拒绝的终态订单不能按原状态再次操作。

### 2.5 行情、实时流和 Sandbox

- REST 行情批量接口最多接收 100 个标的；实时行情优先使用 DXLink，而不是高频轮询。
- DXLink 行情流与账户更新 WebSocket 是两个独立服务。行情流需要 `GET /api-quote-tokens` 返回的 quote token（官方说明有效期 24 小时）；账户流用于订单、余额、持仓等状态通知。流用于同步状态，REST 仍是查询与执行操作的接口。
- DXLink 限制与 REST 限流不同：最多 5 个并发 session、每个 session 25,000 个订阅、`Candle`/`Order`/`Series` 各最多 100 个订阅，订阅变更速率最多 10,000 次/分钟。
- Sandbox 使用模拟资金，订单不会进入真实市场；状态约每 24 小时重置。
- 官方 Sandbox 文档说明 REST `/market-data`、`/market-metrics` 返回 502，净清算价值历史为 Production-only。Sandbox 的模拟成交不能证明真实市场撮合表现。

## 3. 97 个 API 操作摘要

以下路径均相对于对应环境的 REST Base URL。操作标题链接到官方服务索引；请求参数、响应结构和示例以该索引中的单项文档及 OpenAPI 规范为准。

### 3.1 Account Status（1）

官方：[服务索引](https://developer.tastytrade.com/reference/account-status.md) · [OpenAPI](https://developer.tastytrade.com/openapi/account-status.json)

- `GET /accounts/{account_number}/trading-status` — 查询账户当前交易状态。

### 3.2 Accounts and Customers（4）

官方：[服务索引](https://developer.tastytrade.com/reference/accounts-and-customers.md) · [OpenAPI](https://developer.tastytrade.com/openapi/accounts-and-customers.json)

- `GET /api-quote-tokens` — 获取 DXLink 行情流使用的 quote token 和连接地址。
- `GET /customers/{customer_id}` — 查询客户信息。
- `GET /customers/{customer_id}/accounts` — 列出客户可访问的账户。
- `GET /customers/{customer_id}/accounts/{account_number}` — 查询客户下的指定账户。

### 3.3 Backtesting（7）

官方：[服务索引](https://developer.tastytrade.com/reference/backtesting.md) · [OpenAPI](https://developer.tastytrade.com/openapi/backtesting.json)

- `GET /available-dates` — 查询可用于回测的数据日期范围。
- `GET /backtests` — 列出当前用户的回测。
- `POST /backtests` — 创建回测任务。
- `GET /backtests/{id}` — 查询指定回测及其状态/结果。
- `POST /backtests/{id}/cancel` — 取消运行中的回测。
- `GET /backtests/{id}/logs` — 查询回测日志。
- `POST /simulate-trade` — 模拟单笔交易。

### 3.4 Balances and Positions（4）

官方：[服务索引](https://developer.tastytrade.com/reference/balances-and-positions.md) · [OpenAPI](https://developer.tastytrade.com/openapi/balances-and-positions.json)

- `GET /accounts/{account_number}/balance-snapshots` — 查询账户余额快照。
- `GET /accounts/{account_number}/balances` — 查询账户余额及购买力等信息。
- `GET /accounts/{account_number}/balances/{currency}` — 查询指定币种的余额。
- `GET /accounts/{account_number}/positions` — 列出账户持仓。

### 3.5 Instruments（23）

官方：[服务索引](https://developer.tastytrade.com/reference/instruments.md) · [OpenAPI](https://developer.tastytrade.com/openapi/instruments.json)

- `GET /futures-option-chains/{symbol}` — 列出期货期权链详情。
- `GET /futures-option-chains/{symbol}/nested` — 以嵌套结构列出期货期权链。
- `GET /instruments/cryptocurrencies` — 列出加密货币标的。
- `GET /instruments/cryptocurrencies/{symbol}` — 查询指定加密货币。
- `GET /instruments/equities` — 查询股票标的。
- `GET /instruments/equities/{symbol}` — 查询指定股票。
- `GET /instruments/equities/active` — 列出活跃股票。
- `GET /instruments/equity-options/{symbol}` — 查询指定股票期权合约。
- `GET /instruments/future-option-products` — 列出期货期权产品。
- `GET /instruments/future-option-products/{exchange}/{root_symbol}` — 按交易所和 root symbol 查询期货期权产品。
- `GET /instruments/future-option-products/{root_symbol}` — 按 root symbol 查询期货期权产品；OpenAPI 将此操作标记为 deprecated，使用前核对当前规范。
- `GET /instruments/future-options/{symbol}` — 查询指定期货期权合约。
- `GET /instruments/future-products` — 列出期货产品。
- `GET /instruments/future-products/{exchange}/{code}` — 按交易所和代码查询期货产品。
- `GET /instruments/futures` — 列出期货合约。
- `GET /instruments/futures/{symbol}` — 查询指定期货合约。
- `GET /instruments/quantity-decimal-precisions` — 查询各类标的的数量小数精度。
- `GET /instruments/search` — 按搜索条件查找标的。
- `GET /instruments/warrants` — 列出权证。
- `GET /instruments/warrants/{symbol}` — 查询指定权证。
- `GET /option-chains/{symbol}` — 列出指定标的的期权链详情。
- `GET /option-chains/{symbol}/compact` — 以紧凑结构列出期权链。
- `GET /option-chains/{symbol}/nested` — 以嵌套结构列出期权链。

### 3.6 Margin Requirements（2）

官方：[服务索引](https://developer.tastytrade.com/reference/margin-requirements.md) · [OpenAPI](https://developer.tastytrade.com/openapi/margin-requirements.json)

- `POST /margin/accounts/{account_number}/dry-run` — 试算账户保证金要求。
- `GET /margin/accounts/{account_number}/requirements` — 查询账户当前保证金要求。

### 3.7 Market Data（1）

官方：[服务索引](https://developer.tastytrade.com/reference/market-data.md) · [OpenAPI](https://developer.tastytrade.com/openapi/market-data.json)

- `GET /market-data/by-type` — 按标的类型批量查询行情快照；遵守官方最多 100 个标的的限制。

### 3.8 Market Metrics（3）

官方：[服务索引](https://developer.tastytrade.com/reference/market-metrics.md) · [OpenAPI](https://developer.tastytrade.com/openapi/market-metrics.json)

- `GET /market-metrics` — 按符号查询市场指标。
- `GET /market-metrics/historic-corporate-events/dividends/{symbol}` — 查询指定符号的历史分红事件。
- `GET /market-metrics/historic-corporate-events/earnings-reports/{symbol}` — 查询指定符号的历史财报事件。

### 3.9 Market Sessions（11）

官方：[服务索引](https://developer.tastytrade.com/reference/market-sessions.md) · [OpenAPI](https://developer.tastytrade.com/openapi/market-sessions.json)

- `GET /market-time/equities/holidays` — 查询股票市场假期。
- `GET /market-time/equities/sessions/current` — 查询当前股票交易时段。
- `GET /market-time/equities/sessions/next` — 查询下一股票交易时段。
- `GET /market-time/equities/sessions/previous` — 查询上一股票交易时段。
- `GET /market-time/futures/holidays/{instrument_collection}` — 按期货标的集合查询假期。
- `GET /market-time/futures/sessions/current` — 查询当前期货交易时段。
- `GET /market-time/futures/sessions/current/{instrument_collection}` — 按期货标的集合查询当前交易时段。
- `GET /market-time/futures/sessions/next/{instrument_collection}` — 按期货标的集合查询下一交易时段。
- `GET /market-time/futures/sessions/previous/{instrument_collection}` — 按期货标的集合查询上一交易时段。
- `GET /market-time/sessions` — 查询日期范围内的交易时段。
- `GET /market-time/sessions/current` — 查询各标的集合的当前交易时段。

### 3.10 Net Liquidating Value History（1）

官方：[服务索引](https://developer.tastytrade.com/reference/net-liquidating-value-history.md) · [OpenAPI](https://developer.tastytrade.com/openapi/net-liquidating-value-history.json)

- `GET /accounts/{accountNumber}/net-liq/history` — 查询账户净清算价值历史；官方 Sandbox 文档标注为 Production-only。

### 3.11 Orders（19）

官方：[服务索引](https://developer.tastytrade.com/reference/orders.md) · [OpenAPI](https://developer.tastytrade.com/openapi/orders.json)

- `GET /accounts/{account_number}/complex-orders` — 按条件查询复杂订单。
- `POST /accounts/{account_number}/complex-orders` — 提交复杂订单。
- `GET /accounts/{account_number}/complex-orders/{id}` — 查询复杂订单详情。
- `DELETE /accounts/{account_number}/complex-orders/{id}` — 取消复杂订单。
- `PATCH /accounts/{account_number}/complex-orders/{id}` — 编辑 PAIRS 复杂订单。
- `POST /accounts/{account_number}/complex-orders/{id}/dry-run` — 试算复杂订单修改。
- `POST /accounts/{account_number}/complex-orders/dry-run` — 试算复杂订单。
- `GET /accounts/{account_number}/complex-orders/live` — 查询当日复杂订单。
- `GET /accounts/{account_number}/orders` — 按条件搜索账户订单。
- `POST /accounts/{account_number}/orders` — 提交账户订单。
- `GET /accounts/{account_number}/orders/{id}` — 查询订单详情。
- `PUT /accounts/{account_number}/orders/{id}` — 替换订单。
- `DELETE /accounts/{account_number}/orders/{id}` — 取消订单。
- `PATCH /accounts/{account_number}/orders/{id}` — 编辑订单。
- `POST /accounts/{account_number}/orders/{id}/dry-run` — 试算订单修改。
- `POST /accounts/{account_number}/orders/dry-run` — 试算订单。
- `GET /accounts/{account_number}/orders/live` — 查询账户当日订单。
- `GET /customers/{customer_id}/orders` — 按条件搜索客户订单。
- `GET /customers/{customer_id}/orders/live` — 查询客户当日订单。

### 3.12 Quote Alerts（3）

官方：[服务索引](https://developer.tastytrade.com/reference/quote-alerts.md) · [OpenAPI](https://developer.tastytrade.com/openapi/quote-alerts.json)

- `GET /quote-alerts` — 列出当前用户的报价提醒。
- `POST /quote-alerts` — 创建报价提醒。
- `DELETE /quote-alerts/{alert_external_id}` — 删除指定报价提醒。

### 3.13 Risk Parameters（4）

官方：[服务索引](https://developer.tastytrade.com/reference/risk-parameters.md) · [OpenAPI](https://developer.tastytrade.com/openapi/risk-parameters.json)

- `GET /accounts/{account_number}/expected-price-ranges/equity/{underlying_symbol}/effective` — 查询股票标的的有效预期价格区间。
- `GET /accounts/{account_number}/expected-price-ranges/future/{underlying_symbol}/effective` — 查询期货标的的有效预期价格区间。
- `GET /accounts/{account_number}/margin-requirements/{underlying_symbol}/effective` — 查询指定标的的有效保证金要求。
- `GET /accounts/{account_number}/position-limit` — 查询账户仓位限制。

### 3.14 Symbol Search（1）

官方：[服务索引](https://developer.tastytrade.com/reference/symbol-search.md) · [OpenAPI](https://developer.tastytrade.com/openapi/symbol-search.json)

- `GET /symbols/search/{symbol}` — 搜索符号及匹配标的。

### 3.15 Transactions（4）

官方：[服务索引](https://developer.tastytrade.com/reference/transactions.md) · [OpenAPI](https://developer.tastytrade.com/openapi/transactions.json)

- `GET /accounts/{account_number}/transactions` — 列出账户交易流水。
- `GET /accounts/{account_number}/transactions/{id}` — 查询单笔交易流水。
- `GET /accounts/{account_number}/transactions/total-fees` — 查询当日费用汇总。
- `GET /accounts/{account_number}/trade-volume-promotions/{promo_code}` — 查询账户指定交易量促销的使用情况。

### 3.16 Watchlists（9）

官方：[服务索引](https://developer.tastytrade.com/reference/watchlists.md) · [OpenAPI](https://developer.tastytrade.com/openapi/watchlists.json)

- `GET /pairs-watchlists` — 列出配对观察列表。
- `GET /pairs-watchlists/{pairs_watchlist_name}` — 查询指定配对观察列表。
- `GET /public-watchlists` — 列出公开观察列表。
- `GET /public-watchlists/{watchlist_name}` — 查询指定公开观察列表。
- `GET /watchlists` — 列出当前用户观察列表。
- `POST /watchlists` — 创建观察列表。
- `GET /watchlists/{watchlist_name}` — 查询指定用户观察列表。
- `PUT /watchlists/{watchlist_name}` — 替换/更新指定观察列表。
- `DELETE /watchlists/{watchlist_name}` — 删除指定观察列表。

## 4. FlashTrade 实际接入核对（2026-12-13）

下表按本地调用点核对官方操作、请求/响应边界及当前可达状态。它用于区分“官方存在”与“系统实际使用”，不是 97 个官方操作的本地支持声明。

| 本地能力/调用点 | 官方操作与请求 | 响应读取与状态语义 | 当前边界 |
|---|---|---|---|
| 账户凭证验证 | `POST /oauth/token`；随后 `GET /customers/me/accounts` | OAuth token envelope 与 `data.items` 分别解析；仅验证授权可见账户 | personal Grant；不提供第三方 OAuth consent 流程 |
| 余额/账户状态 | `GET /accounts/{account}/balances`、`/balance-snapshots`、`/trading-status` | 分别解析 `data`、快照分页/字段、状态 DTO；格式无效时应失败而非伪造默认值 | 余额写入本地快照后供摘要读取；无当前环境的初始快照时由后端先同步并成功落库再返回；失败不覆盖旧快照 |
| 市场时段/自动订单有效期 | `GET /market-time/equities/sessions/current` | 解析 `data` 中当前/前一/下一 session 的 ISO-8601 时刻；盘前/盘中/盘后按 API 的 `start-at`、`open-at`、`close-at`、`close-at-ext` 分类；夜盘按 20:00–04:00 窗口并要求 API 返回次日有效 session | 市场卡片读后端数据库快照，由后端初始化并定时刷新；下单时 TIF 仍即时查询券商，不依赖展示快照；不使用本地假日/提前收盘表；`state` 在 OpenAPI 中未定义枚举，因此不猜测其字符串值；MOCK 保持模拟 DAY。该 equities 端点不是按个股交易所分别查询 |
| 持仓/流水 | `GET /accounts/{account}/positions?include-marks=true`、`/transactions` | 持仓按 `data.items` 解析；流水按日期与 `page-offset` 完整分页 | 只同步本地需要的持仓和 Trade 流水，不覆盖所有交易流水端点 |
| 普通订单读取 | `GET /accounts/{account}/orders`、`GET /accounts/{account}/orders/{id}` | 列表使用时间过滤和分页；详情从 `data` 订单对象解析，检查 ID、legs/fills | 不调用 `/orders/live`；列表与详情不是同一 envelope |
| 普通订单写入 | `POST /accounts/{account}/orders/dry-run`、`POST /accounts/{account}/orders`、`PUT/DELETE /accounts/{account}/orders/{id}` | Dry Run 的任一 warning 按该操作文档视为阻断；POST 使用 `data.order`，201 后用 ID 单次 GET 回读；PUT 使用操作自己的订单回包；DELETE 读取 `data` 订单并核对 ID/状态 | 下单前预检由配置控制；DELETE 200 是 `Cancel Requested` 阶段的受理回执，不表示最终 `Cancelled`；网络/5xx 结果未知时不重放 |
| Watchlist 同步 | `GET/POST /watchlists`、`PUT /watchlists/{name}` | 读取 `data.items`；PUT 是全量替换，需保留 `group-name`、`order-index` 及完整 entries | 仅同步用户 watchlist；不接入 public/pairs watchlists |
| 行情快照/行情流 | `GET /api-quote-tokens`、`GET /market-data/by-type`；DXLink WebSocket | quote token 解析 token/stream URL；REST 快照按最多 100 symbols 批量；DXLink 按 COMPACT 消息解析 | Sandbox 行情快照不可用；流受配置及账户/会话配额约束 |
| 账户事件流 | Account Streamer WebSocket | 只处理通知并触发后端 REST 同步，不以事件消息直接覆盖数据库订单/持仓 | 默认关闭；需要相同授权环境/Grant 的账户 |
| 复杂订单 | Adapter 有 POST、Dry Run 和 DELETE 方法；TradeExecutionService 对 Tastytrade 复杂订单提交执行安全门禁并在发送前拒绝。DELETE 路径仍可达 | DELETE 读取复合响应并核对整体 ID；当前没有完整复杂订单 GET/聚合响应模型，组件状态未映射/持久化 | 不得描述为 Quick Trade 或完整复杂订单已接入；逐腿行情校验和组件状态闭环未完成 |

**账户余额摘要读模型：**`GET /api/v1/trade/current-account/summary` 返回本地数据库中与当前账户环境匹配的余额快照。首次没有有效快照时，后端完成券商读取、字段校验和持久化后才返回；后续由后端异步刷新。现金或购买力字段缺失时同步失败，不写入伪造值；刷新失败时保留同环境的上次成功快照。客户端不呈现内部同步状态；没有可读快照时使用中性占位符。

### 4.1 股票市场时段接入（2026-12-13）

- **展示与同步：**客户端调用授权 API；`TradeExecutionService` 校验绑定账户后，
  `BrokerAccountMarketStatusSyncService` 读取按账户和环境隔离的数据库快照。首次没有匹配快照时，
  后端同步券商数据、写入数据库后才返回；后续由后端为活跃订阅账户轮询更新，UI 不负责券商同步。
  自动订单 TIF 不读取该展示快照，仍在下单路径即时请求券商并按最新结果校验。
- **调用环境：**`TastytradeBrokerClient` 通过
  `TastytradeRestClient.getCurrentEquitiesSession` 请求当前 session。MOCK 环境不请求券商 API；
  SANDBOX/Production 使用绑定账户对应环境的 OAuth token 和 Base URL。
- **官方操作：**`GET /market-time/equities/sessions/current`。所有请求仍需 OAuth access token 和
  `User-Agent`；该操作不要求额外 OAuth scope。响应的 `data` 对象包含 `instrument-collection`、
  当前 session 时段，以及可选的 `previous-session`、`next-session`。时刻按 ISO-8601 offset
  解析为绝对时间，不能假设固定 UTC offset。
- **状态计算：**当前 session 的 `start-at` 至 `open-at` 映射盘前，`open-at` 至 `close-at`
  映射盘中，`close-at` 至 `close-at-ext` 映射盘后。夜盘按纽约时间 20:00–04:00 判断，并要求
  API 返回次日 04:00 的有效 session；休市日和提前收盘不再从本地假日表推算。顶部市场状态和
  自动订单 TIF 共用该解析结果。
- **失败语义：**401 时按现有 OAuth 流程刷新 token 并重试一次；API 错误、无效响应或缺失时段
  字段会显式失败，不回退到本地日历。首次同步失败时不会创建成功形状的快照；已有快照刷新失败
  时保留最后一次成功值。数据库中的 `UNAVAILABLE` 表示有效的休市结果；请求失败不会伪装成休市，
  客户端仅以中性占位符表示暂时没有可展示数据。MOCK 仍返回模拟 `DAY`。
- **持久化与边界：**数据库每个绑定账户仅保留当前展示状态及来源环境/更新时间，不保存历史 session。
  独立的 `/market-time/equities/holidays` 尚未调用。此端点提供通用 equities 日历，不是按
  Nasdaq/NYSE 或个股分别查询，也不代表个股没有停牌。OpenAPI 中的 `state` 只有 `string` 类型、
  没有定义枚举，所以本地不猜测其字符串取值。
- **验证记录：**使用本地 HTTP mock 覆盖授权请求、session 时间解析、格式错误失败及市场时段
  边界；`mvn -q test` 通过。未连接 Sandbox 或 Production 账户实测。

除上表外，独立假期列表 `/market-time/equities/holidays`、其他 Market Sessions 操作、Backtesting、Instrument/Option Chain、Margin、Market Metrics、NLV、Quote Alerts、Risk Parameters、Symbol Search、客户级订单、订单 PATCH/Live、复杂订单列表/详情/PATCH 等官方操作未接入 FlashTrade 当前 Tastytrade 调用路径。新增这些功能前仍须按官方操作逐项完成契约核对。

**此前不完整的原因：**只按局部功能和内部摘要核对，未把 Reference 全部操作、引用 schema、认证/流/错误/版本文档与本地真实调用点放进同一清单；同时把“Adapter 有方法”与“服务可达”混为一谈，并复用普通订单的成功/详情假设。后续按仓库后端规则维护双清单及每个操作独立的请求—响应—后续查询测试。

## 5. 官方资料与复核入口

- [API Reference 总索引](https://developer.tastytrade.com/reference/)
- [Agent/LLM 文档索引（含全部 API 路径和 OpenAPI 下载）](https://developer.tastytrade.com/llms.txt)
- [OAuth2 认证](https://developer.tastytrade.com/docs/authentication/oauth2.md)
- [Sandbox 说明](https://developer.tastytrade.com/docs/sandbox.md)
- [API 版本策略](https://developer.tastytrade.com/docs/concepts/api-versions.md)
- [限流与退避](https://developer.tastytrade.com/docs/guides/rate-limits-and-backoff.md)
- [幂等与安全重试](https://developer.tastytrade.com/docs/guides/idempotency-and-retries.md)
- [实时流说明](https://developer.tastytrade.com/docs/concepts/streaming.md)
- [错误参考](https://developer.tastytrade.com/reference/errors.md)
- [Release Notes](https://developer.tastytrade.com/docs/release-notes.md)
- [当前股票交易时段 API](https://developer.tastytrade.com/reference/market-sessions/getMarketTimeEquitiesSessionsCurrent.md)
- [股票假期 API（尚未接入）](https://developer.tastytrade.com/reference/market-sessions/getMarketTimeEquitiesHolidays.md)
- [Market Sessions OpenAPI](https://developer.tastytrade.com/openapi/market-sessions.json)
