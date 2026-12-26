# Binance API 调研

本目录保存 Binance 官方 API 能力调查。

## 文档

- [美股 API 能力调查](美股API能力调查.md)
- [Stocks API 功能清单](Stocks%20API功能清单.md)
- [开发者文档菜单清单](开发者文档菜单清单.md)
- [Binance API 全功能汇总](Binance%20API%20全功能汇总.md)
- [Binance Web3 API 概览](Web3%20API%20概览.md)
- [分类文档索引](分类文档/索引.md)

分类文档按每个顶层菜单项建立独立文件；当前只有美股交易已完成分类整理，其他菜单项先建立统一骨架并标记待读取。

## 调研结论

Binance Web3 API 是独立的链上数据与交易服务平台，官方介绍页覆盖行情、兑换、链上交易、钱包和 DeFi 五个模块，并宣称统一使用 `OCResult<T>` 响应格式。该能力与 Binance Stocks Trading API 不同，当前尚未读取具体鉴权、endpoint、字段、限流和错误契约。

Binance 当前官方开发者文档明确提供 Stocks Trading API，通过 `/sapi/v1/equity/*` 支持美股和 ETF 行情、下单、撤单、查询、代币化、公司行动和用户数据流。

调查文档已复核以前的结论：此前“Binance 不提供美股 API”的判断已被当前官方 Stocks 页面和 REST API Reference 推翻。当前应把 Binance Stocks 作为独立的加密资产结算 / 股票代币化产品评估，不应把它当作传统美股券商 Broker。

FlashTrade 若接入，应新增独立的 `BINANCE_STOCKS` Adapter，并明确 USDC 结算、代币化、钱包和地区权限；传统美股券商能力仍由 E*TRADE、Schwab、Tradier 等券商提供。

当前已实现的后端范围：

- 独立 `BINANCE_STOCKS` BrokerClient；
- 账户级 LIVE API Key / API Secret 加密存储；
- HMAC-SHA256 签名和固定官方主机；
- 行情、下单、撤单、订单历史、订单详情和成交历史；
- 通用钱包余额、账户资金和代币化资产持仓映射；
- Mock 路由、LIVE 交易开关、未知结果保护和环境白名单；
- 管理端创建/编辑账户凭证。

当前未实现或未完成官方验收：

- WebSocket 行情和订单回报；
- Mint / Redeem 和代币化转换；
- 官方 Sandbox/Testnet；
- 真实生产账户端到端验收；
- 传统券商持仓接口：使用通用钱包余额和代币化资产映射，不代表传统券商持仓；
- 账户资金和持仓的真实 Production 端到端验收。
