# Binance 美股 API 能力调查

## 1. 调查目的

确认 Binance 官方开发者文档是否提供美股和 ETF 交易 API，以及该能力能否作为 FlashTrade 的券商接入目标。

调查日期：2026-12-24

官方调查入口：

- [Binance Stocks 概览](https://developers.binance.com/zh-CN/docs/products/stocks/introduction)
- [Binance Stocks 基本信息](https://developers.binance.com/zh-CN/docs/products/stocks/general-info)
- [Binance Stocks REST API](https://developers.binance.com/zh-CN/docs/catalog/advanced-trading-stocks-trading/api/rest-api)
- [Binance Stocks 更新日志](https://developers.binance.com/zh-CN/docs/products/stocks/change-log)

## 2. 调查结论

**结论：Binance 当前官方开发者文档明确提供美股和 ETF 的 Stocks Trading API。**

该能力不是传统美股券商账户 API，而是 Binance 自身的股票交易产品：

- 使用加密货币或稳定币完成交易与结算；
- 交易标的为 NYSE / NASDAQ 上市的美股普通股和 ETF；
- 通过 `/sapi/v1/equity/*` 接口提供行情、交易、代币化、账户和用户数据流；
- 支持直接使用美股 ticker，例如 `AAPL`、`NVDA`、`TSLA`、`SPY`、`QQQ`；
- 代币化资产、Mint、Redeem 和公司行动是该产品的一部分；
- 不应把它等同于 E*TRADE、Schwab 或 Tradier 等传统美股券商账户。

FlashTrade 的适配结论：

- **可以评估并实现 Binance Stocks Adapter；**
- **不能把它当作传统美股券商 Broker；**
- 应把它建模为独立的 `BINANCE_STOCKS` 资产产品，明确稳定币结算、代币化和地区权限；
- 传统美股券商能力仍应由 E*TRADE、Schwab、Tradier 等券商提供；
- 美股行情也可以使用独立行情供应商，不应把 Binance 加密资产行情接口伪装为美股行情。

## 3. 官方页面确认的当前能力

### 3.1 产品定位

官方 Stocks 概览页面明确写明：

```text
股票交易 —— 使用加密货币交易股票和 ETF。
```

股票交易 API 通过 SAPI 提供美股交易能力，所有接口共享前缀：

```text
/sapi/v1/equity/*
```

### 3.2 支持的交易品种

官方页面支持：

- NYSE / NASDAQ 上市的美股普通股；
- 在美股交易所挂牌的 ETF。

股票和 ETF 共用同一套接口。请求与响应中的 `symbol` 使用纯大写美股 ticker，不带前缀：

```text
AAPL
NVDA
TSLA
SPY
QQQ
```

非法格式示例：

```text
EQ_AAPL
AAPLUSDT
aapl
```

### 3.3 当前接口分组

官方 REST API 参考包含：

| 分组 | 当前能力 |
|---|---|
| 行情接口 | 交易规则与 Symbol 列表、代币化资产列表、最新报价 |
| 交易接口 | 下单、撤单、全部撤单、当前挂单、订单历史、订单详情、成交历史 |
| 代币化接口 | 铸造、赎回、转换状态、转换历史、公司行动记录 |
| 账户接口 | 签署美股免责声明 |
| 用户数据流 | Listen Key、订单回报 |
| WebSocket 行情 | 全量价格、报价、K 线、市场阶段日历、交易状态、可交易方向 |

### 3.4 当前 REST 操作

官方 REST API 参考中可确认的操作包括：

#### 行情

```text
GET /sapi/v1/equity/market/exchangeInfo
GET /sapi/v1/equity/market/tokenized-assets
GET /sapi/v1/equity/market/quote
```

#### 交易

```text
POST /sapi/v1/equity/order/place
POST /sapi/v1/equity/order/cancel
POST /sapi/v1/equity/order/cancel-all
GET  /sapi/v1/equity/order/open-orders
GET  /sapi/v1/equity/order/history
GET  /sapi/v1/equity/order/detail
GET  /sapi/v1/equity/trade/history
```

#### 代币化

```text
POST /sapi/v1/equity/tokenized/mint
POST /sapi/v1/equity/tokenized/redeem
GET  /sapi/v1/equity/tokenized/convert-status
GET  /sapi/v1/equity/tokenized/convert-history
GET  /sapi/v1/equity/corp-action/history
GET  /sapi/v1/equity/bstocks/corp-action/history
```

#### 账户

```text
POST /sapi/v1/equity/account/disclaimer
```

接口路径、字段、枚举和错误应以官方实时 API Reference 为准；本文件不能替代完整 schema。

### 3.5 发布状态

官方 Stocks 更新日志显示：

- 2026-07-20：Stocks Trading API 首次发布；
- 2026-11-25：新增公司行动记录接口；
- 当前官方文档继续维护订单、代币化和行情字段。

该时间线说明，旧的 Spot API 文档仓库和历史调查不能否定当前 Stocks 产品的官方 API。

## 4. 认证、签名和环境

官方 Stocks 基本信息页面说明：

- REST Base URL 为 `https://api.binance.com`；
- REST Base URL 与其他 SAPI 接口一致；
- 签名方案与其他 SAPI 接口一致；
- 支持 HMAC / Ed25519 签名；
- 请求和响应时间戳为 Unix epoch 毫秒；
- `recvWindow` 默认 5000 ms，最大 60000 ms；
- 私有接口需要 API Key 和有效签名；
- 下单前必须签署美股免责声明；
- 未签署免责声明时，下单会被拒绝，官方错误码为 `486410`。

当前官方页面未把“传统美股券商 OAuth”作为认证方式。它使用 Binance API Key / Secret 与 SAPI 签名。

## 5. 订单和结算规则

### 5.1 下单参数

官方下单接口支持：

- `symbol`：美股 ticker；
- `side`：`BUY` / `SELL`；
- `orderType`：`MARKET` / `LIMIT`；
- `price`：限价订单必填，最多 2 位小数；
- `quantity`：限价订单和卖出市价单必填；
- `notional`：买入市价单必填；
- `timeInForce`：`DAY` / `GTC`；
- `tradingSession`：`RTH` / `EXTENDED` / `24H`；
- `walletType`：`CARD` / `MAIN`；
- `clientOrderId`：客户端自定义订单 ID；
- `tokenize`：成交后是否代币化；
- `tokenizedAssetSettleWalletType`：代币化资产结算钱包；
- `timestamp` 和 `recvWindow`。

官方下单页面还说明：

- `tokenize` 默认 `true`；
- 未开启代币化的 symbol 会忽略 `tokenize`；
- `tokenizedAssetSettleWalletType` 默认 `CARD`；
- `clientOrderId` 格式为 32 到 36 个大小写字母、数字、连字符或下划线。

### 5.2 计价和结算

官方页面明确：

- `quoteAsset` 默认 `USDC`；
- 服务端维护允许集合；
- 价格隐式以 USD 计价；
- `walletType` 控制 BUY 侧付款钱包；
- SELL 侧固定结算至 CARD；
- `tokenize=true` 时，买入股票成交后可铸造代币化资产；
- `tokenize` 默认 `true`；
- 未开启代币化的 symbol 会忽略 `tokenize`，仍按传统底层股票交易方式结算。

这里的“传统底层股票交易方式结算”是官方页面的描述，但不等同于 FlashTrade 的传统美股券商账户模型。接入时必须保留 Binance 股票产品的资产形态和结算语义。

### 5.3 订单确认和终态

官方下单响应中的 `status`：

- `S`：请求已接受；
- `F`：请求失败。

该字段不是订单生命周期状态。订单生命周期必须通过：

```text
GET /sapi/v1/equity/order/detail
GET /sapi/v1/equity/order/history
```

查询。

下单接口返回订单 ID 和客户端订单 ID，但不能仅凭 HTTP 2xx 或 `status=S` 宣称已成交。

### 5.4 交易时段和碎股

官方页面说明：

- `tradingSession` 支持 `RTH`、`EXTENDED`、`24H`；
- LIMIT 订单必须指定 tradingSession；
- MARKET 订单禁止传 tradingSession；
- 碎股 GTC 订单必须搭配 `EXTENDED` 或 `24H`；
- 订单数量可以是小数，或者使用 notional 下单。

## 6. 频率限制

官方 Stocks 基本信息页面列出以下 per-UID 限额：

| 接口 | 限额 |
|---|---|
| `POST /order/place` | 200 次 / 分钟（UID） |
| `POST /tokenized/mint` | 50 次 / 分钟（UID） |
| `POST /tokenized/redeem` | 50 次 / 分钟（UID） |

除此之外，还要遵循共享的 SAPI 权重 / IP 限制。

接入 FlashTrade 时需要：

- 按 UID、环境和操作类别分别限流；
- 解析官方限流响应头和 `Retry-After`；
- 429 后退避，不无限重试；
- 交易写操作超时后先查单，不盲目重复下单；
- 读取和交易不要通过逐客户端轮询放大请求。

## 7. 代币化和公司行动

官方 Stocks 产品提供：

- 铸造代币化资产；
- 赎回代币化资产；
- 查询转换状态和历史；
- 查询公司行动记录；
- 查询 bStocks 公司行动记录。

这些能力属于 Binance Stocks 产品的一部分，不是传统美股券商的完整持仓和公司行动模型。

接入时必须明确：

- 资产所有权和赎回语义；
- 代币化资产与底层股票的映射；
- 结算钱包；
- 公司行动和分红处理；
- 代币化资产与传统底层股票交易的区别；
- 地区、账户和许可限制。

## 8. 与以前调查结果的差异

此前调查曾得出“Binance 不提供美股 API”的结论。该结论基于：

- Binance 全球 Spot API 文档；
- Binance.US 官方 API 文档；
- 旧的官方组织仓库检索；
- 未发现 `/sapi/v1/equity/*` 的旧资料。

这项结论已被新的官方 Stocks 页面和 API Reference 推翻。

| 以前结论 | 当前官方资料复核 |
|---|---|
| Binance 不提供美股交易 API | 官方 Stocks 页面明确提供美股和 ETF 交易 API |
| `/sapi/v1/equity/*` 是未经确认的旧路径 | 当前官方 API Reference 明确列出该前缀和操作 |
| `AAPL`、`TSLA` 等只能是社区猜测 | 当前官方页面明确使用纯大写 ticker |
| Mint / Redeem 不受官方支持 | 当前官方 REST API 明确列出 mint / redeem |
| 只有加密货币现货 API | Binance 当前官方开发者文档另有 Stocks 产品 |

旧的 Binance Spot API 文档仓库仍然主要描述加密货币现货 API；它不能否定当前独立的 Stocks 产品文档。

## 9. 对 FlashTrade 的接入结论

### 9.1 可实现的方向

可以评估独立的 Binance Stocks Adapter：

```text
FlashTrade
  -> BinanceStocksBrokerClient
  -> BinanceStocksRestClient
  -> BinanceStocksMapper
  -> /sapi/v1/equity/*
```

Adapter 应负责：

- API Key / Secret 与 HMAC / Ed25519 签名；
- 账户免责声明前置检查；
- USDC 或允许的 quoteAsset；
- 交易时段、碎股和订单类型映射；
- `tokenize` 和结算钱包；
- Mint / Redeem 和转换状态；
- 公司行动记录；
- 官方限流和错误 envelope；
- 订单确认与终态查询；
- 超时或未知结果处理；
- 账户、地区和产品权限。

### 9.2 不应复用的模型

不应把 Binance Stocks 当作传统美股券商：

- 不应复用 E*TRADE 的 OAuth 1.0a；
- 不应假设传统券商账户、持仓和股权模型；
- 不应把 Binance 的 USDC 结算等同于美股券商现金账户；
- 不应把代币化资产等同于真实美股股权；
- 不应把 `status=S` 等同于订单成交；
- 不应把加密资产行情接口等同于美股行情。

### 9.3 需要独立建模的字段

建议在统一模型中明确区分：

- `assetProduct = BINANCE_STOCKS`；
- `quoteAsset = USDC` 或其他允许资产；
- `settlementWalletType = CARD / MAIN`；
- `tokenize = true / false`；
- `tradingSession = RTH / EXTENDED / 24H`；
- `tokenizedAsset`；
- `underlyingAsset`；
- `conversionStatus`；
- `corporateActionId`；
- `accountDisclaimerAccepted`。

这些字段应只存在于 Binance Stocks Adapter 的专用 DTO 或扩展模型，不应污染传统美股券商的核心领域。

## 10. 待官方实时验证的内容

正式接入前仍需逐项核对官方实时 Reference：

- 账户地区、KYC 和产品权限；
- API Key 权限和当前签名算法；
- Testnet 是否支持 Stocks API；
- 所有 REST operation 的完整请求 / 响应 schema；
- 错误 envelope、错误码和重试语义；
- 订单状态枚举、成交字段和终态；
- Mint / Redeem 的资产所有权、赎回和结算语义；
- 公司行动、分红和拆股处理；
- 代币化资产与传统底层股票交易的区别；
- 当前限流 Header、429 和 Retry-After；
- 生产和测试环境的固定主机；
- 产品地区限制和账户许可。

未完成上述核验，不得宣称全量接入完成。

## 11. 结论摘要

| 项目 | 当前结论 |
|---|---|
| Binance 是否提供美股 / ETF 交易 API | 是 |
| 官方接口前缀 | `/sapi/v1/equity/*` |
| 支持标的 | NYSE / NASDAQ 美股普通股和 ETF |
| 交易计价 | 默认 USDC，价格隐式以 USD 计价 |
| 认证 | Binance API Key / Secret，HMAC / Ed25519 |
| 是否为传统美股券商账户 API | 否 |
| 是否适合 FlashTrade 接入 | 可作为独立 Binance Stocks Adapter |
| 是否应混入传统美股 Broker 模型 | 否 |
| 是否已完成全量官方验收 | 否 |

## 12. 官方参考

- [Binance Stocks 概览](https://developers.binance.com/zh-CN/docs/products/stocks/introduction)
- [Binance Stocks 基本信息](https://developers.binance.com/zh-CN/docs/products/stocks/general-info)
- [Binance Stocks REST API 参考](https://developers.binance.com/zh-CN/docs/catalog/advanced-trading-stocks-trading/api/rest-api)
- [Binance Stocks 更新日志](https://developers.binance.com/zh-CN/docs/products/stocks/change-log)
