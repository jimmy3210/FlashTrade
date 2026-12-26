# Binance Web3 API 概览

## 1. 文档目的

保存 Binance Web3 API 官方介绍页面的当前内容与项目侧判断。

本文只整理当前官方介绍页，不代表已读取 Web3 API 的全部接口、鉴权、限流或字段契约。

调查日期：2026-12-25

官方入口：

- [Binance Web3 API 概览](https://web3.binance.com/zh-CN/dev-docs/introduction)
- [Binance Web3 API 鉴权](https://web3.binance.com/zh-CN/dev-docs/authentication)

官方页面记录的最后修改日期：2026-12-19

## 2. 页面结论

Binance Web3 API 是面向开发者的链上数据与交易服务平台，提供统一的 RESTful API。官方介绍页将其定位为覆盖以下核心能力：

- 行情；
- 交易聚合；
- 链上交易模拟与广播；
- DeFi 数据与交易构建；
- 多链钱包余额查询。

该页面是独立于 Binance Stocks Trading API 的另一条官方产品线。它不应与 `/sapi/v1/equity/*` 美股股票交易接口混同。

## 3. 平台架构

官方介绍页给出的架构为：

```text
Client
  │
  ▼
Gateway ← 认证 / 签名验签 / 限流
  │
  ├──→ 行情 API ← 实时行情、K 线、代币分析
  ├──→ 兑换 API ← 跨 DEX 聚合报价与兑换
  ├──→ 链上交易 API ← 链上交易模拟与广播
  ├──→ 钱包 API ← 钱包余额查询
  └──→ DeFi API ← DeFi 持仓、协议、投资品与交易构建
```

页面说明 Gateway 统一承担：

- 认证；
- 签名验签；
- 限流。

当前介绍页未给出 Gateway 的具体鉴权方式、签名算法、限流阈值或请求头字段；这些内容需另行读取官方鉴权与各模块页面后确认。

## 4. API 模块总览

| 模块 | 官方页面说明 |
|---|---|
| 行情 API | 实时价格、K 线、代币分析 |
| 兑换 API | 跨 DEX 聚合报价与兑换 |
| 链上交易 API | 链上交易模拟与广播 |
| 钱包 API | 多链钱包余额查询 |
| DeFi API | DeFi 持仓、协议、投资品与交易构建 |

官方页面链接：

- [行情 API](https://web3.binance.com/zh-CN/dev-docs/products/market-api/introduction)
- [兑换 API](https://web3.binance.com/zh-CN/dev-docs/products/trading-api/introduction)
- [链上交易 API](https://web3.binance.com/zh-CN/dev-docs/products/transaction-api/introduction)
- [钱包 API](https://web3.binance.com/zh-CN/dev-docs/products/wallet-api/introduction)
- [DeFi API](https://web3.binance.com/zh-CN/dev-docs/products/defi-api/introduction)

## 5. 统一响应格式

官方介绍页说明，所有接口均返回 `OCResult<T>`：

```json
{
  "code": 0,
  "msg": "success",
  "data": {},
  "timestamp": 1713500000000,
  "success": true
}
```

字段含义：

| 字段 | 官方说明 |
|---|---|
| `code` | `0` 表示成功，非零为错误码 |
| `msg` | 返回消息，成功示例为 `success` |
| `data` | 业务数据，类型因接口而异 |
| `timestamp` | 服务器时间戳，单位为毫秒 |
| `success` | 便捷布尔值，由 `code == 0` 派生 |

当前介绍页未展示错误响应示例，也未说明：

- 非零错误码的枚举；
- `msg` 的稳定性；
- `data` 在错误时是否为空；
- `timestamp` 的时区或时钟同步要求；
- `success` 是否由服务端直接返回或仅为文档示例。

这些内容需要读取错误码、鉴权和具体接口页面后核验。

## 6. FlashTrade 项目侧判断

当前文档支持以下项目侧判断：

- Binance Web3 API 是链上数据与交易服务，不是传统美股券商 API；
- 当前介绍页的五个模块与 Binance Stocks `/sapi/v1/equity/*` 能力不同；
- Gateway 统一处理认证、签名验签和限流，但具体协议尚未读取；
- 所有接口宣称使用 `OCResult<T>`，后续接入应先建立统一的成功、错误和未知结果映射；
- “统一”只指 Web3 API 内部的五个模块共用 Gateway，不代表 Web3 与 Binance Stocks、美股交易、现货或合约共用一套接口和数据模型；
- Binance Web3 与 Binance Stocks 应分别建模为独立 Broker / Adapter；
- Web3 内部的行情、兑换、链上交易、钱包和 DeFi 应作为独立能力域建模，可共享 Web3 Gateway、认证、签名和响应解析；
- Web3 能力不应混入现有传统券商或 `BINANCE_STOCKS` Adapter。

建议的项目边界：

```text
BINANCE_STOCKS
  -> StocksBrokerClient
  -> StocksRestClient
  -> StocksMapper

BINANCE_WEB3
  -> Web3BrokerClient
  -> Web3GatewayClient
  -> Web3MarketClient
  -> Web3SwapClient
  -> Web3TransactionClient
  -> Web3WalletClient
  -> Web3DeFiClient
```

其中：

- `BINANCE_STOCKS` 继续使用 `/sapi/v1/equity/*`，保持美股/ETF 股票代币化产品边界；
- `BINANCE_WEB3` 负责链上行情、DEX 兑换、交易模拟与广播、多链钱包和 DeFi；
- Web3 内部可共享 Gateway 客户端、鉴权、签名、限流和 `OCResult<T>` 解析；
- HTTP 连接、日志、重试、凭证加密等底层基础设施可以复用，但不能因此合并业务 Adapter；
- 只有完整读取 Web3 鉴权和具体模块接口后，才应建立 `BINANCE_WEB3` 的真实请求、响应和终态模型。

因此，当前结论是：

- **Binance Stocks 美股继续单独开发；**
- **Binance Web3 未来也应单独开发；**
- **Web3 内部五个模块可以统一开发；**
- **不应把 Web3 与 Stocks 美股合并为一个通用 `BINANCE` Adapter。**

尚未确认的内容：

- API 基础 URL、版本前缀和环境；
- API Key / Secret 或其他鉴权方式；
- 签名算法、时间戳和请求头；
- 速率限制、Retry-After 和退避规则；
- 具体 endpoint、请求参数和响应 schema；
- Web3 内部模块是否共享相同鉴权、签名和限流协议；
- 链上交易的确认、终态和广播失败语义；
- 兑换报价的有效期、滑点和交易状态；
- 钱包与 DeFi 数据的同步延迟、来源和一致性；
- 错误码、幂等性和事务回滚语义；
- 地区权限、服务条款和真实账户验收要求。

## 7. 读取边界

本次已读取：

- 官方介绍页标题与正文；
- 平台架构图；
- 五个 API 模块及说明；
- `OCResult<T>` 响应格式及字段含义；
- 页面记录的最后修改日期。

本次未读取：

- Web3 API 鉴权页面；
- 行情、兑换、链上交易、钱包和 DeFi 的具体接口页面；
- 错误码、限流和更新日志；
- 官方真实环境或测试环境验收。

因此，本文件只能作为当前官方介绍页的内部摘要，不能作为接口契约或已实现能力依据。

当前文件明确区分了以下三种范围：

- Binance Stocks 美股：已有独立 `BINANCE_STOCKS` Adapter；
- Binance Web3：尚未实现，未来应建立独立 `BINANCE_WEB3` Adapter；
- Web3 内部模块：可共享 Gateway 与基础设施，但应保留独立能力域客户端。
