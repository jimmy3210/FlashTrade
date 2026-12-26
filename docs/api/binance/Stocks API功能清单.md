# Binance Stocks API 功能清单

## 1. 文档目的

本文件以 Binance 官方 Stocks Trading 文档为基线，整理当前美股和 ETF API 的全部已确认功能。

范围：

- 官方 Stocks 概览；
- Stocks 基本信息；
- Stocks REST API；
- Stocks WebSocket Streams；
- Stocks 更新日志；
- Stocks 错误代码。

本文件只整理 Binance Stocks API，不把以下能力混入：

- Binance Spot 加密货币现货；
- Binance Futures / Margin / Options；
- Binance.US 加密货币 API；
- 传统美股券商 API；
- 美股行情供应商 API。

## 2. 当前官方能力

Binance Stocks Trading API 提供：

- NYSE / NASDAQ 上市美股普通股；
- 美股 ETF；
- 交易规则与 Symbol 查询；
- 代币化资产列表；
- 最新报价；
- 下单、撤单、全部撤单；
- 当前挂单、订单历史、订单详情、成交历史；
- Mint / Redeem；
- 转换状态和历史；
- 公司行动记录；
- 美股免责声明签署；
- Listen Key；
- 订单回报 WebSocket；
- 价格、报价、K 线、市场日历、交易状态、可交易方向 WebSocket。

所有 Stocks REST 接口共享前缀：

```text
/sapi/v1/equity/*
```

生产 REST Base URL：

```text
https://api.binance.com
```

生产 WebSocket Base URL：

```text
wss://nbstream.binance.com/equity
```

## 3. 官方页面覆盖状态

| 官方页面 | 当前状态 | 用途 |
|---|---|---|
| 概览 | 已读取 | 产品定位、接口分组、默认约定 |
| 更新日志 | 已读取 | 首次发布、字段和接口变化 |
| 基本信息 | 已读取 | 免责声明、限频、Symbol、计价、时间戳、枚举、手续费 |
| 快速开始 | 已读取 | API Key / Secret、SAPI 权限、HMAC / Ed25519 签名、限价买入 curl 示例 |
| 通用枚举定义 | 已读取 | 全部枚举值、UPPERCASE 规则、订单状态和交易方向 |
| 错误代码 | 已读取 | SAPI 预检错误、Equity 业务错误、错误 envelope |
| 行情接口基本信息 | 已读取 | MARKET_DATA 前缀、Symbol、USD 计价、报价最多约 5 秒延迟 |
| REST API | 行情、交易、代币化、账户、用户数据流均已读取 | 操作清单与官方 REST Reference 对齐 |
| WebSocket 流基本信息 | 英文页面已读取 | 连接方式、RPC、流名、认证、心跳 |
| WebSocket 数据流 | 行情流和用户流已读取 | 7 个 WebSocket 流 |

页面加载异常不应被解释为接口不存在。正式接入前仍需以官方实时 API Reference 和 Schema 逐项核验。

### 3.1 快速开始

官方快速开始页面要求：

- 使用已开通 SAPI 权限的 Binance 账号；
- 一对 API Key + Secret；
- TRADE 接口需要启用交易权限；
- USER_DATA 查询接口需要 USER_DATA 权限；
- 所有交易接口都对 query string 做 HMAC-SHA256 或 Ed25519 签名。

官方限价买入 curl 示例的关键参数：

```text
symbol=AAPL
side=BUY
orderType=LIMIT
price=180.50
quantity=1
tradingSession=RTH
timeInForce=DAY
timestamp=<毫秒时间戳>
```

示例响应：

```json
{
  "status": "S",
  "orderId": "c3c58f49-7b0d-4b9e-a2db-1a2f9a3b8c71",
  "clientOrderId": "web_2c9c92b74f1e4a7c8f3b9e1a2d3c4b5a"
}
```

快速开始还指向：

- 基本信息：URL 前缀、Symbol 格式、默认报价资产和 UPPERCASE 枚举；
- 通用枚举定义：side、orderType、orderStatus、tradingSession 等；
- 错误代码：错误码层次。

### 3.2 行情接口基本信息

官方行情接口基本信息页面说明：

- 行情接口挂在 `/sapi/v1/equity/market/`；
- 所有行情接口都是 `MARKET_DATA`；
- 返回美股实时报价与市场阶段信息；
- 不需要签名，但需要 API Key；
- Symbol 为大写美股 ticker；
- 价格以 USD 计价；
- `/market/quote` 数据最多延迟约 5 秒；
- 参数和响应结构见对应 REST API 页面。

## 4. REST API 功能清单

### 4.1 行情接口

| 方法 | 路径 | 安全类型 | 功能 |
|---|---|---|---|
| GET | `/sapi/v1/equity/market/exchangeInfo` | MARKET_DATA | 查询交易规则与可交易美股 Symbol |
| GET | `/sapi/v1/equity/market/tokenized-assets` | MARKET_DATA | 查询可铸造/赎回的代币化资产、标的美股和转换倍数 |
| GET | `/sapi/v1/equity/market/quote` | MARKET_DATA | 查询单只美股最新最优买一/卖一报价 |

行情接口需携带 `X-MBX-APIKEY`，但无需签名。

#### exchangeInfo

关键参数：

- `symbol`：可选，过滤单只美股 ticker；
- 未传时返回全部上架 Symbol；
- 未知 ticker 返回空 `symbols` 数组，HTTP 200。

关键响应：

- `timezone`；
- `symbols`；
- `symbol`；
- `tradability`；
- `tradabilityUpdateTime`；
- `tradingSession`；
- `fractional`；
- `minNotional`；
- `maxNotional`；
- `maxOpenOrders`。

#### tokenized-assets

返回：

- 代币化资产；
- 标的美股 Symbol；
- 转换倍数；
- 可铸造/赎回状态。

#### quote

查询：

- `symbol`；
- 最新 bid / ask；
- bid / ask 数量；
- 价格时间。

### 4.2 交易接口

| 方法 | 路径 | 安全类型 | 功能 |
|---|---|---|---|
| POST | `/sapi/v1/equity/order/place` | TRADE | 下单 |
| POST | `/sapi/v1/equity/order/cancel` | TRADE | 撤单 |
| POST | `/sapi/v1/equity/order/cancel-all` | TRADE | 撤销全部挂单 |
| GET | `/sapi/v1/equity/order/open-orders` | USER_DATA | 查询当前挂单 |
| GET | `/sapi/v1/equity/order/history` | USER_DATA | 查询订单历史 |
| GET | `/sapi/v1/equity/order/detail` | USER_DATA | 查询订单详情 |
| GET | `/sapi/v1/equity/trade/history` | USER_DATA | 查询成交历史 |

#### 下单

下单支持：

- `symbol`：美股 ticker；
- `side`：`BUY` / `SELL`；
- `orderType`：`MARKET` / `LIMIT`；
- `price`：LIMIT 必填，最多 2 位小数；
- `quantity`：LIMIT 和 SELL MARKET 必填；
- `notional`：BUY MARKET 必填；
- `timeInForce`：`DAY` / `GTC`；
- `tradingSession`：`RTH` / `EXTENDED` / `24H`；
- `quoteAsset`：默认 `USDC`；
- `walletType`：`CARD` / `MAIN`；
- `clientOrderId`；
- `tokenize`；
- `tokenizedAssetSettleWalletType`；
- `timestamp`；
- `recvWindow`。

下单注意事项：

- LIMIT 订单必须传 `tradingSession`；
- MARKET 订单禁止传 `tradingSession`；
- GTC 仅支持 LIMIT；
- 碎股 GTC 必须使用 `EXTENDED` 或 `24H`；
- `clientOrderId` 格式为 32 到 36 个大小写字母、数字、连字符或下划线；
- `tokenize` 默认 `true`；
- 未开启代币化的 symbol 会忽略 `tokenize`；
- `tokenizedAssetSettleWalletType` 默认 `CARD`。

下单响应：

```text
status = S -> 请求已接受
status = F -> 请求失败
```

`status=S` 不是订单生命周期状态。必须通过订单详情或历史查询确认：

- 未成交；
- 部分成交；
- 完全成交；
- 已撤销；
- 已过期；
- 已拒绝。

#### 撤单

撤单接口：

- 接受订单 ID；
- 返回请求确认和订单信息；
- 受理和最终撤销必须分开；
- 超时或响应丢失时标记未知，不自动重复撤单。

#### 全部撤单

可按账户或可交易范围撤销全部挂单。

正式接入前需要核对：

- 是否按 Symbol 过滤；
- 是否有订单状态限制；
- 返回的受理状态和后续查询方式。

#### 当前挂单

返回当前未完成订单。

#### 订单历史

支持：

- 时间范围；
- 分页；
- Symbol 过滤；
- 订单状态；
- 订单 ID；
- 客户端订单 ID。

#### 订单详情

按订单 ID 或 clientOrderId 查询。

#### 成交历史

支持：

- 时间范围；
- 分页；
- 订单和 Symbol 关联；
- 分笔成交；
- 成交费用。

### 4.3 代币化接口

| 方法 | 路径 | 安全类型 | 功能 |
|---|---|---|---|
| POST | `/sapi/v1/equity/tokenized/mint` | TRADE | 从标的股票铸造代币化资产 |
| POST | `/sapi/v1/equity/tokenized/redeem` | TRADE | 赎回代币化资产换回标的股票 |
| GET | `/sapi/v1/equity/tokenized/convert-status` | USER_DATA | 查询代币化转换状态 |
| GET | `/sapi/v1/equity/tokenized/convert-history` | USER_DATA | 查询代币化转换历史 |
| GET | `/sapi/v1/equity/corp-action/history` | USER_DATA | 查询公司行动记录 |
| GET | `/sapi/v1/equity/bstocks/corp-action/history` | USER_DATA | 查询 bStocks 公司行动记录 |

代币化功能需要明确建模：

- `underlyingAsset`；
- `tokenizedAsset`；
- `conversionStatus`；
- `conversionId`；
- `settlementWalletType`；
- `corporateActionId`；
- 资产所有权；
- 赎回和结算语义；
- 代币化资产与传统底层股票交易的区别。

### 4.4 账户接口

| 方法 | 路径 | 安全类型 | 功能 |
|---|---|---|---|
| POST | `/sapi/v1/equity/account/disclaimer` | TRADE | 签署美股免责声明 |

下单前，账户必须先签署免责声明。

未签署时，下单会被拒绝，官方错误码：

```text
486410 - Please sign the trading disclaimer before placing an order.
```

Stocks 账户接口本身只包含免责声明。账户资金和资产明细属于通用 Wallet API，
不属于 Stocks `/account/*` 子页面。

### 4.4.1 通用钱包余额接口

| 方法 | 路径 | 安全类型 | 功能 |
|---|---|---|---|
| GET | `/sapi/v1/asset/wallet/balance` | USER_DATA | 查询用户钱包余额和可选资产明细 |

关键参数：

- `quoteAsset`：默认 BTC；Stocks 接入使用 USDC；
- `needBalanceDetail=true`：返回 `assetBalances`；
- `timestamp`；
- `recvWindow`。

关键响应：

- `activate`；
- `balance`；
- `walletName`；
- `assetBalances`；
- `asset`；
- `free`；
- `locked`；
- `freeze`；
- `withdrawing`；
- `ipoable`；
- `btcValuation`。

该接口不是传统券商持仓 API。它只返回 Binance 钱包和资产余额。
Stocks 持仓映射需要额外结合：

- `/sapi/v1/equity/market/tokenized-assets`；
- 代币化资产代码与标的美股 Symbol；
- `multiplier`；
- `/sapi/v1/equity/market/quote`。

### 4.5 用户数据流 REST 接口

| 方法 | 路径 | 安全类型 | 功能 |
|---|---|---|---|
| POST | `/sapi/v1/equity/listenKey` | USER_STREAM | 创建或续期 Listen Key |

行为：

- 同一用户已有活跃 Listen Key 时，延长有效期；
- 无活跃 Listen Key 时，创建新 Key；
- 返回的 Listen Key 用于订阅订单回报流；
- Listen Key 需要在 60 分钟 TTL 前续期。

## 5. WebSocket Streams 功能清单

生产端点：

```text
wss://nbstream.binance.com/equity
```

### 5.1 行情流

| 流 | Stream 名称 | 频率 / 参数 | 功能 |
|---|---|---|---|
| 价格流 | `price` | 固定流 | 全量价格快照，每 3 秒推送一次 |
| 报价流 | `{SYMBOL}@quote` | Symbol | 单只美股最优买一 / 卖一报价 |
| K 线流 | `{SYMBOL}@kline_{interval}` | Symbol + interval | K 线 |
| 日历流 | `calendar` | 固定流 | 市场阶段日历 |
| 可交易方向流 | `{SYMBOL}@tradability` | Symbol | 当前可交易方向 |
| 交易状态流 | `{SYMBOL}@tradingStatus` | Symbol | 交易状态 |

K 线 interval：

```text
5m
1h
1d
1w
1M
```

WebSocket 不发布 `1Min`。

### 5.2 用户流

| 流 | Stream 名称 | 功能 |
|---|---|---|
| 订单回报流 | `{listenKey}@orderReport` | 订单新增、更新、成交、撤销和终态通知 |

订单回报流需要先调用 Listen Key 接口。

### 5.3 连接方式

#### 单流

```text
wss://nbstream.binance.com/equity/ws/AAPL@quote
```

Raw stream 直接返回事件 payload，不包装 stream 名称。

#### 组合流

```text
wss://nbstream.binance.com/equity/stream?streams=AAPL@quote/NVDA@quote/price
```

Combined stream 返回：

```json
{
  "stream": "AAPL@quote",
  "data": {}
}
```

#### RPC 订阅

连接到：

```text
wss://nbstream.binance.com/equity/ws
```

发送：

```json
{
  "method": "SUBSCRIBE",
  "params": ["AAPL@quote"],
  "id": 1
}
```

支持：

- `SUBSCRIBE`；
- `UNSUBSCRIBE`；
- `LIST_SUBSCRIPTIONS`；
- `SET_PROPERTY`；
- `GET_PROPERTY`。

### 5.4 WebSocket 认证

| 流 | 是否需要认证 |
|---|---|
| `price` | 否 |
| `*@quote` | 否 |
| `*@kline_*` | 否 |
| `calendar` | 否 |
| `*@tradingStatus` | 否 |
| `*@tradability` | 否 |
| `{listenKey}@orderReport` | 是 |

订单回报流的认证是 stream 名称中包含有效 listenKey；WebSocket URL 本身不携带签名。

### 5.5 WebSocket 时间和事件类型

所有 `t` / `T` / `E` / `time` / `ts` 字段均为 UTC epoch 毫秒。

事件类型：

| `e` | 事件 |
|---|---|
| `price` | 价格流 |
| `quote` | 报价流 |
| `kline` | K 线流 |
| `calendar` | 日历流 |
| `tradingStatus` | 交易状态流 |
| `tradability` | 可交易方向流 |
| `orderReport` | 订单回报流 |

## 6. 认证和签名

Stocks REST API 使用 Binance SAPI 认证：

- API Key；
- HMAC 或 Ed25519 签名；
- `timestamp`；
- `recvWindow`；
- `X-MBX-APIKEY`。

`recvWindow`：

- 默认 5000 ms；
- 最大 60000 ms。

市场数据接口：

- 需要 API Key；
- 不需要签名。

交易、代币化、账户和用户数据接口：

- 需要 API Key；
- 需要签名；
- 需要当前时间戳。

## 7. 频率限制

官方 Stocks 基本信息列出的 per-UID 限额：

| 接口 | 限额 |
|---|---|
| `POST /order/place` | 200 次 / 分钟（UID） |
| `POST /tokenized/mint` | 50 次 / 分钟（UID） |
| `POST /tokenized/redeem` | 50 次 / 分钟（UID） |

此外还需要遵循共享 SAPI 权重和 IP 限制。

FlashTrade 接入时应：

- 按 UID、环境和操作类别限流；
- 解析 `x-mbx-used-weight-*`；
- 遵循 429 和 `Retry-After`；
- 交易写操作超时后先查单；
- 不因 429 或超时重复下单；
- 行情优先使用 WebSocket，不用 REST 轮询。

## 8. 错误处理

官方 Stocks 错误页面区分：

1. 标准 SAPI 预检错误；
2. Equity 业务错误。

标准 SAPI 错误包括：

- 签名；
- 时间戳；
- 参数；
- 格式；
- 10xx、3xxx-5xxx 和负数错误码。

Equity 业务错误：

- 正数错误码；
- 例如 `486410`；
- 只有请求通过预检后才会返回。

标准 SAPI 错误 envelope：

- `code`；
- `msg`；
- 必要时 `data`。

接入要求：

- 不把 HTTP 2xx 自动解释为成交；
- 不把 `status=S` 自动解释为订单生命周期终态；
- 解析失败时标记未知；
- 不把供应商原始错误暴露给普通用户；
- 交易超时后查单和对账；
- 不盲目重试写操作。

## 9. 统一数据模型建议

Binance Stocks 应作为独立产品建模：

```text
BINANCE_STOCKS
  -> REST / WebSocket
  -> USDC 或允许的 quoteAsset
  -> 传统底层股票交易
  -> 可选代币化资产
  -> CARD / MAIN 结算钱包
  -> RTH / EXTENDED / 24H 交易时段
```

建议专用字段：

- `assetProduct = BINANCE_STOCKS`；
- `quoteAsset`；
- `walletType`；
- `tradingSession`；
- `tokenize`；
- `tokenizedAssetSettleWalletType`；
- `tokenizedAsset`；
- `underlyingAsset`；
- `conversionStatus`；
- `conversionId`；
- `corporateActionId`；
- `accountDisclaimerAccepted`；
- `listenKey`。

不应把这些字段混入传统美股券商核心模型。

## 10. FlashTrade 接入边界

推荐架构：

```text
Flutter / Vue / API 客户端
  -> FlashTrade Controller
  -> FlashTrade Service
  -> BinanceStocksBrokerClient
  -> BinanceStocksRestClient
  -> BinanceStocksWebSocketClient
  -> BinanceStocksMapper
  -> /sapi/v1/equity/*
  -> wss://nbstream.binance.com/equity
```

Adapter 应负责：

- API Key / Secret；
- HMAC / Ed25519 签名；
- 环境和固定主机；
- 地区、账户和产品权限；
- 免责声明前置检查；
- 交易规则和 Symbol；
- 订单参数和状态映射；
- Mint / Redeem；
- 公司行动；
- Listen Key 和订单回报；
- 行情 WebSocket；
- 限流、429、未知结果和审计。

核心服务禁止：

- 直接调用 Binance Stocks HTTP / WebSocket；
- 复制供应商字段或状态机；
- 将 Binance Stocks 当作传统美股券商；
- 将代币化资产当作真实美股股权；
- 将下单确认当作成交；
- 在超时后重复下单。

## 10.1 当前实现状态

当前后端已实现：

- `BINANCE_STOCKS` BrokerClient；
- 账户级 API Key / API Secret 加密存储；
- HMAC-SHA256 签名；
- 固定 `https://api.binance.com` 主机白名单；
- 行情 quote；
- 下单、撤单；
- 当前挂单、订单历史、订单详情；
- 成交历史；
- 通用钱包余额、账户资金和代币化资产持仓映射；
- Mock 与 LIVE 账户环境路由；
- LIVE 交易显式开关。

当前未实现或未官方验收：

- WebSocket 行情和订单回报；
- Mint / Redeem；
- 代币化转换和公司行动；
- 传统券商持仓接口：使用通用钱包余额和代币化资产映射，不代表传统券商持仓；
- Sandbox / Testnet；
- Production 真实账户端到端验收。

## 11. 当前未完成的官方核验

正式接入前仍需逐项核对：

- 账户地区、KYC 和产品权限；
- API Key 权限和当前签名算法；
- Testnet 是否支持 Stocks API；
- 代币化和账户页面的完整实时 schema；
- 所有请求和响应字段；
- 订单状态和成交字段；
- Mint / Redeem 的资产所有权、赎回和结算；
- 公司行动、分红和拆股；
- 429、Retry-After 和限流 Header；
- 通用钱包余额与 Stocks 代币化资产的持仓映射；
- 交易结果未知和幂等语义；
- 生产主机、测试主机和地区限制；

未完成上述核验，不得宣称全量接入完成。

## 12. 官方参考

- [Stocks 概览](https://developers.binance.com/zh-CN/docs/products/stocks/introduction)
- [Stocks 基本信息](https://developers.binance.com/zh-CN/docs/products/stocks/general-info)
- [Stocks 快速开始](https://developers.binance.com/zh-CN/docs/products/stocks/quick-start)
- [Stocks 通用枚举定义](https://developers.binance.com/zh-CN/docs/products/stocks/common-definition)
- [Stocks 行情接口基本信息](https://developers.binance.com/zh-CN/docs/products/stocks/market-data-general-info)
- [Stocks REST API](https://developers.binance.com/zh-CN/docs/catalog/advanced-trading-stocks-trading/api/rest-api)
- [Stocks WebSocket Streams](https://developers.binance.com/zh-CN/docs/catalog/advanced-trading-stocks-trading/api/ws-streams)
- [Stocks WebSocket 流基本信息](https://developers.binance.com/zh-CN/docs/products/stocks/websocket-streams-general-info)
- [Stocks 更新日志](https://developers.binance.com/zh-CN/docs/products/stocks/change-log)
- [Stocks 错误代码](https://developers.binance.com/zh-CN/docs/products/stocks/error-code)
- [Wallet 资产 REST API](https://developers.binance.com/zh-CN/docs/catalog/core-trading-wallet/api/rest-api/asset)
