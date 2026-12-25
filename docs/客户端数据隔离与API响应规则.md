# 客户端数据隔离与 API 响应规则

## 1. 总原则

Flutter 交易端、Web 交易端及第三方获授权交易客户端不得暴露任何券商供应商信息。

禁止暴露：

- 券商名称或品牌；
- 券商代码；
- 券商账户号；
- 券商发行的账户、开发者账户或供应商账户标识；
- 券商订单 ID；
- 券商成交 ID；
- 券商持仓或预览 ID；
- 券商 API 环境名称；
- 券商原始响应、请求 ID、trace/correlation ID；
- 券商原始错误、拒绝原因、响应 body 或供应商支持信息；
- `externalOrderId`、`brokerName`、券商 `message` 或供应商字段的别名。

客户端只获得 FlashTrade 自己定义的：

- 本地订单 ID；
- 本地账户/绑定会话标识；
- 股票代码、数量、方向、价格、状态；
- 本地创建、成交和更新时间；
- 本地化失败原因代码；
- 本地化安全说明；
- 不包含供应商信息的统一错误码。

## 2. 适用范围

适用于：

- Flutter 交易用户 API；
- Web 交易用户 API；
- 外部获授权交易 API；
- 下单、改单、撤单、查单、持仓、成交、行情和账户摘要响应；
- WebSocket 推送；
- 提交订单、取消订单、修改订单和批量平仓响应。

不适用于：

- 平台管理员经授权的运维 API；
- 券商账户管理、审计和同步诊断页面；
- 内部 Worker、同步任务和服务日志；
- 运维数据库、监控和管理端私有 DTO。

即使管理端经授权使用供应商字段，也不得把券商名称、供应商 ID 或原始 message 写入交易用户接口；管理端和交易端必须使用不同的响应 DTO。

## 3. 本地 ID 与供应商 ID

所有公开交易 API 使用本地不透明 ID：

```text
FlashTrade local order id
  -> 服务端映射
  -> broker external order id
```

服务端规则：

- 列表响应只返回本地订单 ID；
- 取消、改单、查状态只接受本地订单 ID；
- 后端根据当前用户、绑定账户、订单归属解析供应商订单 ID；
- 越权用户不得通过猜测本地 ID 操作或读取其他订单；
- 前端不得保存、展示或拼接供应商订单 ID；
- 外部 ID 只允许出现在数据库、Adapter、管理审计和私有运维接口中。

本地 ID 不应暴露数据库实现细节。适合使用：

- 数据库主键经不可推测编码后的本地资源 ID；
- 已存在的 UUID 或业务编号；
- 不包含券商、账户号或供应商前缀的业务 ID。

## 4. 公开响应 DTO

公开订单响应只允许包含业务字段：

```text
id
symbol
side
positionEffect
quantity
filledQuantity
price
averageFillPrice
status
orderType
timeInForce
stopPrice
orderSource
createdAt
filledAt
failureReasonCode
failureReasonDetail
```

禁止公开：

```text
brokerName
brokerCode
externalOrderId
providerOrderId
accountNo
brokerAccountNo
providerResponse
providerMessage
requestId
supportIdentifier
```

持仓和成交响应也不得包含券商名称、券商账户号、供应商持仓 ID、供应商成交 ID 或供应商订单 ID。

账户摘要不暴露券商名称和券商账户号，只可返回：

- 本地账户摘要；
- 可用资金；
- 购买力；
- 净值；
- 最近同步时间；
- 同步状态；
- 环境标签仅允许返回安全的测试/正式标签，不允许 `TRADIER` 或供应商名称。

## 5. Supplier Message 隔离

券商 Adapter 收到的 message 属于供应商内部数据，不得直接透传到客户端。

Adapter 允许返回：

- 本地错误类别；
- HTTP 状态映射；
- 是否可重试；
- 是否未知结果；
- 是否未提交；
- 脱敏的本地拒绝代码；
- 管理端受限的结构化供应商错误摘要。

禁止直接返回：

- `BrokerApiException.getMessage()`
- Tastytrade/Tradier/Schwab/E*TRADE 原始拒绝文本；
- 请求体；
- 账户号；
- 订单号；
- Token；
- API request ID；
- 供应商客服或 support identifier。

客户端统一失败模型：

```json
{
  "code": "BROKER_REJECTED",
  "message": "券商已拒绝该订单",
  "traceId": "本系统追踪号"
}
```

不允许把供应商名称或供应商原文拼接到 `message`、`failureReasonDetail` 或 WebSocket 内容。

`traceId` 只允许是本系统追踪号，不能复用供应商 trace、request ID 或关联号。

## 6. 失败原因映射

后端必须把供应商拒绝映射为稳定的本地错误代码：

| 本地代码 | 面向客户端的固定文案 |
|---|---|
| `INVALID_ORDER_REQUEST` | 订单参数无效，请检查后重试 |
| `INSUFFICIENT_BUYING_POWER` | 可用资金不足 |
| `MARKET_CLOSED` | 当前不允许该交易 |
| `SYMBOL_REJECTED` | 标的不可交易 |
| `BROKER_REJECTED` | 订单未提交 |
| `BROKER_UNAVAILABLE` | 别名：券商暂时不可用，请稍后重试 |
| `ORDER_STATE_UNKNOWN` | 订单提交状态尚未确认，请在订单列表核实 |
| `ORDER_NOT_FOUND` | 订单不存在或已不允许该操作 |
| `ORDER_STATE_CONFLICT` | 订单状态已变化，请刷新后重试 |
| `RATE_LIMITED` | 请求繁忙，请稍后重试 |

供应商拒绝的详细原因只可写入：

- 本地数据库脱敏字段；
- 管理审计 DTO；
- 运维日志；
- 管理端限制可见的诊断接口。

交易用户接口不返回供应商文本，即使本地化后仍不得包含供应商名称。

## 7. 管理端边界

平台管理员 API 可以另外定义：

- `OrderAdminDto`；
- `BrokerAccountAdminDto`；
- `SyncDiagnosticDto`；
- `SupplierResponseDetailsDto`。

这些 DTO 只能通过管理员和审计权限接口暴露，不能复用交易端 `OrderResponse`、`PositionResponse` 或 `TradeResponse`。

管理端供应商字段必须：

- 不写入交易端缓存；
- 不写入交易端 WebSocket；
- 不写入公开审计日志；
- 不回显到普通用户 API；
- 不进入前端通用订单模型；
- 不与本地订单状态混用；
- 对账户号、外部订单号、request ID 和支持信息脱敏或按权限揭示。

## 8. 日志与指标边界

供应商名称允许出现在后端日志、指标和管理审计中，不允许出现在交易用户响应中。

日志允许：

- 券商技术标识；
- 本地账户 ID；
- 本地订单 ID；
- 状态码；
- 尝试次数；
- 耗时；
- 限流类别；
- 脱敏 provider 诊断摘要。

日志禁止：

- Token；
- Secret；
- 完整供应商请求和响应；
- 供应商账户号；
- 供应商订单号；
- 供应商支持 identifier；
- Cookie、授权 Header 或敏感查询参数。

## 9. 移除现有泄漏的实施规则

交易公开 DTO 中需要移除或不再填充：

- `brokerName`
- `externalOrderId`
- 券商账户或账户号字段
- `providerMessage`
- 原始供应商失败详情

取消、改单、查状态接口改为：

```http
DELETE /api/v1/trade/orders/{localOrderId}
PUT /api/v1/trade/orders/{localOrderId}
GET /api/v1/trade/orders/{localOrderId}/status
```

后端从本地订单解析供应商订单，只在 Adapter 内使用外部订单标识。

下单响应只返回本地订单 ID 和本地状态，不返回外部订单 ID。

WebSocket 不能推送：

- 供应商名称；
- 供应商账户号；
- 券商订单号；
- 券商成交号；
-供应商原始 message。

## 10. 验收标准

每次新增或修改券商 Adapter，必须验证：

- 交易用户接口不包含券商名称；
- 交易用户接口不包含供应商账户或订单 ID；
- 交易用户接口不包含供应商原始 message；
- 取消、改单、查状态只接受本地订单 ID；
- 越权用户无法访问其他账户或订单；
- 供应商异常统一映射为本地错误码；
- 供应商名称只出现在管理端、日志、指标或运维数据；
- WebSocket 不推送供应商信息；
- 管理端不能通过交易端复用 DTO；
- 快照、缓存、队列和队列消息不包含供应商敏感标识；
- 每个失败场景都可通过单元测试验证脱敏和无泄漏。
