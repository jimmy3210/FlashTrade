# Tradier Broker API 接入式样文档

## 1. 文档状态

- 核验日期：2026-12-24
- 环境：Production 与 Sandbox
- 认证：Static Access Token
- 接入方式：`TRADIER` Broker Adapter
- 默认环境：`LIVE`
- 测试环境：`SANDBOX`
- 非交易环境：不使用 Tradier `MOCK` 环境

当前实现状态：

- Tradier `MOCK` 完整闭环：**已完成**
- Mock 支持账户资料、余额、持仓、订单、成交、Watchlist、行情、预览、下单、改单和撤单；
- Mock 未访问真实 Tradier API；
- Sandbox 与 Production REST 映射已接入基础结构，尚待正式账户级端到端验证；
- Production 下单不得在未完成限流、脱敏、未知结果和风险验收前启用。
- Phase 2 实现状态：**固定 Host、环境 Token、REST 路由和超时已完成**；
- 真实 Sandbox 账户级端到端验证：**待执行**。
- 管理端新建券商账户按后端可用环境配置提供选项；账户创建成功后券商和环境不可修改，编辑页只读显示路由字段。
- Phase 3 实现状态：**Redis 三类限速桶、429 及读取重试已完成**；
- 真实配额、响应头和多实例验证：**待执行**。
- Phase 3 目标测试：14 个通过。
- Phase 4 实现状态：**Production 交易开关已默认关闭，显式启用后才允许 LIVE 写操作**；
- 真实账户读写、审批、回滚和上线验收：**待执行**；
- Phase 4 目标测试：16 个通过。

完成验证：

- Mock 控制器及策略测试：31 个通过；
- `TradierBrokerClient` 与环境配置测试：8 个通过；
- Mock 模式已验证不调用 `TradierRestClient`；
- 下一步不更改已完成的 Mock 语义，只进入 Sandbox 凭证和端到端验证。

本文档定义 FlashTrade 的 Tradier 接入边界、环境配置、限速、错误处理和验收标准。

## 1.1 架构约束

Tradier 开发必须遵循统一 Broker Adapter 架构：

- Trade、Position、Portfolio、Order、Sync 等核心服务不得引用 `TRADIER` 或检查 Tradier 环境；
- `TradierBrokerClient` 只实现统一 `BrokerClient` 契约；
- Tradier 响应只在 Adapter/Mapper 中转换为统一 DTO；
- Mock、Sandbox 和 Production 不生成三套业务状态机；
- 账户环境只决定 Tradier Adapter 使用的 URL、凭证、限流桶和数据源；
- 下单幂等、风控、Scope、审计、持久化和未知结果由核心统一处理；
- Tradier Adapter 不向核心暴露供应商原始 JSON 或供应商状态枚举。

相关规则见：

- [券商统一适配器重构规则](../../券商统一适配器重构规则.md)
- [券商环境切换与 API 接入设计](../../券商环境切换与API接入设计.md)

## 2. 环境与基础 URL

| 环境 | 账户 API 环境值 | 基础 URL | 令牌变量 |
| --- | --- | --- | --- |
| Sandbox | `SANDBOX` | `https://sandbox.tradier.com/v1` | `TRADIER_SANDBOX_ACCESS_TOKEN` |
| Production | `LIVE` | `https://api.tradier.com/v1` | `TRADIER_PRODUCTION_ACCESS_TOKEN` |

部署配置：

```yaml
app:
  tradier:
    environment: ${TRADIER_ENVIRONMENT:PRODUCTION}
    production-base-url: ${TRADIER_PRODUCTION_BASE_URL:https://api.tradier.com/v1}
    sandbox-base-url: ${TRADIER_SANDBOX_BASE_URL:https://sandbox.tradier.com/v1}
    production-access-token: ${TRADIER_PRODUCTION_ACCESS_TOKEN:}
    sandbox-access-token: ${TRADIER_SANDBOX_ACCESS_TOKEN:}
```

禁止：

- 在源码、日志、数据库明文记录或前端请求中暴露 Access Token；
- 使用 Production Token 调 Sandbox，或使用 Sandbox Token 调 Production；
- 在配置中改成任意域名、代理域名或重定向后的 Origin；
- 在未确认账户模式的情况下用账户号猜测环境。

建议先使用 Sandbox 验证数据映射、下单生命周期和撤单/改单流程，再切换单个账户到 `LIVE`。

## 3. Authentication

所有 REST 请求使用 HTTP Header：

```http
Authorization: Bearer <ACCESS_TOKEN>
Accept: application/json
```

`TRADIER_ACCESS_TOKEN` 可保留为兼容字段，但不作为主要配置；优先读取环境对应的 Production 或 Sandbox Token。Token 是账户操作和限流的基础凭证，必须按安全密钥管理。

## 4. REST 能力映射

| FlashTrade 能力 | Tradier REST 范围 |
| --- | --- |
| 账户资料 | `/v1/user/profile` |
| 账户余额 | `/v1/accounts/{accountId}/balances` |
| 持仓 | `/v1/accounts/{accountId}/positions` |
| 订单列表 | `/v1/accounts/{accountId}/orders` |
| 单笔订单 | `/v1/accounts/{accountId}/orders/{orderId}` |
| 成交/历史 | `/v1/accounts/{accountId}/history` |
| 行情快照 | `/v1/markets/quotes` |
| 市场状态时钟 | `GET /v1/markets/clock` |
| 市场日历 | `GET /v1/markets/calendar?month={month}&year={year}` |
| 下单 | `POST /v1/accounts/{accountId}/orders` |
| 改单 | `PUT /v1/accounts/{accountId}/orders/{orderId}` |
| 撤单 | `DELETE /v1/accounts/{accountId}/orders/{orderId}` |

Adapter 使用券商账户的 `api_environment` 决定 Sandbox 或 Production URL 和令牌，不使用全局环境作为账户级路由依据。

### 4.1 桌面账户栏相关接口核对

依据 Tradier 官方 Brokerage API 文档于 2026-12-24 核对。下列 API 均要求 `Authorization: Bearer <ACCESS_TOKEN>` 和 `Accept: application/json`。

#### 账户余额与购买力

```http
GET /v1/accounts/{account_id}/balances
```

官方响应使用 `balances` 对象。文档示例中与桌面账户栏相关的字段如下：

| 字段路径 | 含义/使用注意 |
| --- | --- |
| `balances.total_cash` | 账户总现金；不要与可用现金混为一谈 |
| `balances.cash.cash_available` | `cash` 对象中的可用现金字段 |
| `balances.margin.stock_buying_power` | `margin` 对象中的股票购买力 |
| `balances.margin.option_buying_power` | `margin` 对象中的期权购买力 |
| `balances.total_equity` | 账户总权益 |
| `balances.open_pl` | 未实现盈亏字段 |

响应可能因账户类型而包含不同对象；不能假定始终存在统一的顶层 `buying_power`。FlashTrade 的“购买力”若用于股票下单，应明确映射到股票购买力；不要将期权购买力或现金余额误当成同一指标。

#### 市场状态

```http
GET /v1/markets/clock
```

此接口返回市场时钟对象 `clock`。官方示例包含 `state`、`description`、`timestamp`、`next_state` 和 `next_change`，可用于展示市场当前状态及下一状态切换信息。

#### 市场日历

```http
GET /v1/markets/calendar?month={month}&year={year}
```

`month` 范围为 1–12，`year` 范围为 2000–2050。响应 `calendar.days.day[]` 可包含日期、`status`、说明以及盘前、常规时段和盘后时间，适合查询假日和特殊交易日安排；它与当前状态时钟是不同接口。

#### 当前集成差异

- `TradierBrokerClient` 将 `balances.total_cash` 映射为账户栏“现金”，保证金账户将 `balances.margin.stock_buying_power` 映射为股票“购买力”；仅当响应没有 `margin` 对象时，才将 `balances.cash.cash_available` 用作现金账户购买力。若响应存在 `margin` 但缺少股票购买力，则保留 `null`，不回退到现金或期权购买力。`balances.total_equity` 映射到账户净值。相应的 Adapter 测试覆盖保证金、现金账户和缺字段情况。
- 账户市场状态通过官方 `GET /v1/markets/clock` 读取 `clock.state`：`premarket`、`open`、`postmarket`、`closed` 分别映射为盘前、常规交易时段、盘后和休市；缺少或出现未知状态时明确报错，不将订单有效期 `DAY` 伪作市场状态。请求使用当前账户环境的主机与凭证，并计入市场数据限流。Mock 环境使用共享市场时段服务。
- 官方示例使用 Production Host。FlashTrade Sandbox 请求仍按账户环境路由到 Sandbox Host；本次只核对公开文档和代码，没有调用 Sandbox 或 Production 账户。Sandbox 对这些接口的实际可用性及回包仍需在获准的测试环境中验证。

## 5. 请求限流

官方配额按 access token 和 1 分钟窗口计算。窗口从该令牌的第一个请求开始，约满 1 分钟后重置。

| 操作类别 | Production | Sandbox |
| --- | ---: | ---: |
| Standard：`/accounts`、`/watchlists`、`/users`、`/orders`读取 | 120 请求/分钟 | 60 请求/分钟 |
| Market Data：`/markets` | 120 请求/分钟 | 60 请求/分钟 |
| Trading：`trade` scope 下的交易写操作 | 60 请求/分钟 | 60 请求/分钟 |

下单不计入上面的 Standard 类别，但受独立 Trading 配额约束。

响应 Header：

```text
X-Ratelimit-Allowed
X-Ratelimit-Used
X-Ratelimit-Available
X-Ratelimit-Expiry
```

FlashTrade 系统侧建议保守地使用官方配额的 90% headroom：

| 操作类别 | Production | Sandbox |
| --- | ---: | ---: |
| Standard | 108 请求/分钟 | 54 请求/分钟 |
| Market Data | 108 请求/分钟 | 54 请求/分钟 |
| Trading | 54 请求/分钟 | 54 请求/分钟 |

实施要求：

1. 限速按 token、环境和操作类别隔离；
2. 多实例部署应使用共享原子限速器，不能只依赖进程内计数；
3. 优先使用行情缓存、批量行情和订阅能力，避免逐标的轮询；
4. 读取任务发生本地限流时返回明确错误，不无限排队；
5. HTTP 429 时优先遵循 `Retry-After`；没有时指数退避加抖动；
6. 读取最多有限重试；交易写操作不得因超时或网络异常盲目重放；
7. 每次请求处理成功的 `X-Ratelimit-*` Header，剩余额度低于阈值时触发限流或告警。

## 6. Sandbox 限制

Sandbox 不是完整的实时 Production 环境：

- 市场数据延迟约 15 分钟；
- 无账户 activity 信息；
- 不提供 streaming market data；
- 虚拟资金为 $100,000；
- 接口与数据限制可能影响持仓、成交、流水和实时性验收。

验收和压力测试不得提交真实账户订单。

## 7. 下单与订单生命周期

下单参数至少包括：

```text
class=equity
symbol
side
quantity
type=market|limit
duration=day|gtc
price（limit 单）
```

安全规则：

- 下单前校验 symbol、数量、类型、限价、duration 和 position effect；
- Adapter 内部不根据时间或本地持仓猜测未知的开平仓意图；
- 下单后保存 Tradier 订单 ID 和请求幂等标识；
- HTTP 超时、断网、5xx 或响应不明确时查询订单状态，不自动重放；
- 429 不明确时不能假定订单未提交；先按订单 ID 或事务标识核实；
- 撤单和改单先查询当前状态，避免重复修改已成交或已终结订单；
- 参数校验、权限、认证和明确拒绝不重试。

## 8. 数据映射

统一映射到现有 `BrokerPortfolio`、`BrokerOrder`、`BrokerTrade`、`MarketData` 等 DTO：

| 字段类别 | 映射原则 |
| --- | --- |
| 持仓数量 | `positions.position.quantity` |
| 成本价 | 总 cost basis 除以数量；无法除时保留为 null |
| 当前价 | 优先使用 Tradier 返回的当前价或行情快照 |
| 市值 | 数量 × 当前价或直接使用券商市值字段 |
| 未实现盈亏 | 优先使用券商字段，不存在时计算；计算失败保留 null |
| 订单状态 | `pending/open/filled/partially_filled/canceled/rejected/expired/unknown` 转为系统统一枚举 |
| 成交时间 | 解析 ISO-8601 日期或日期时间；无法解析时不伪造时间 |
| 行情时间戳 | 使用系统接收时间，并标记 `TRADIER_REST` |

字段不明确时不得编造 0 值。缺失字段应保留 `null`，由上层决定是否降级或标记 stale。

## 9. 错误处理

| HTTP 状态 | Adapter 处理 |
| --- | --- |
| 200/201 | 解析响应并映射；不能仅凭 HTTP 成功就假定交易已成交 |
| 400 | 视为参数或请求形状错误，不重试 |
| 401 | 令牌无效、过期或没有账户权限，不重试 |
| 403 | 权限或 scope 不足，不重试 |
| 404 | 账户、订单或资源不存在；不重试 |
| 429 | 本地限流或上游限流；读取有限重试，交易先核实状态 |
| 5xx | 读取有限重试；交易写操作结果不明确时先查询 |
| 网络超时 | 读取有限重试；交易写操作先核实状态 |

日志不得记录 Access Token、完整请求参数、账户号或订单号。指标至少按以下维度记录：

- `tradier.read.standard`
- `tradier.read.market`
- `tradier.trade.submit`
- `tradier.trade.replace`
- `tradier.trade.cancel`
- HTTP 状态
- 尝试次数
- 耗时
- 本地限流次数
- 上游 429 次数

## 10. 验收标准

### Mock 验收

- Tradier 账户环境支持 `MOCK`；
- Mock 策略使用 `tradier-ord-` 订单前缀；
- Mock 支持持仓、订单、成交、Watchlist、行情、预览、下单、改单和撤单；
- Mock 行情返回 Tradier 的 `quotes.quote` 形状；
- Mock 行情响应提供 `X-Ratelimit-Allowed/Used/Available/Expiry`；
- Mock 只维护模拟账户状态，不向真实 Tradier Production/Sandbox 发请求；
- Mock 账户不会共享其他券商的订单、持仓或成交状态。

### 配置验收

- Production 与 Sandbox URL 完全隔离；
- 每个账户的 `api_environment` 正确；
- 缺少对应环境 Token 时启动或调用得到明确失败；
- 生产密钥不会出现在 Sandbox 配置或日志中。

### 功能验收

- 账户资料、余额、持仓、订单、历史、行情可读取；
- 下单、改单、撤单可以在 Sandbox 完成；
- Limit/Market 等请求参数正确；
- 订单状态可从未知、待成交、部分成交、成交、撤销、拒绝等状态迁移；
- Sandbox 无实时性依赖导致误判为失败。

### 限速验收

- 三类限流桶互相隔离；
- 多实例不超出共享配额；
- 本地限流不会无限等待；
- 429 Header 被读取并用于节流；
- 交易写操作不会因读取流量阻塞；
- Production 和 Sandbox 配额以及窗口重置正确。

## 11. 官方依据与免责声明

- [Getting Started with Tradier API](https://support.tradier.com/kb/guide/en/getting-started-with-tradier-api-JYIaTkOdD1/Steps/4577201,4577212)
- [Tradier API Documentation](https://docs.tradier.com/)
- [Get Account Balance](https://docs.tradier.com/brokerage-api/account-details/get-account-balance)
- [Get Market Clock](https://docs.tradier.com/brokerage-api/market-data/get-market-clock)
- [Get Market Calendar](https://docs.tradier.com/brokerage-api/market-data/get-market-calendar)
- [Tradier Rate Limits](https://docs.tradier.com/brokerage-api/getting-started/rate-limits)
- [Tradier API Agreement](https://api.tradier.com/v2/applications/agreements?key=api_agreement)

限流数字与限制以 Tradier 官方文档和实际响应 Header 为准。正式上线前应使用真实账户级 Sandbox/Production 配额运行一次验证，确认窗口、Header、交易 scope 和账户权限。
