# Tastytrade 账户与账户数据说明

## 1. 获取当前客户信息

### 接口

```http
GET /customers/me
```

### 响应示例

```json
{
  "data": {
    "id": "me",
    "first-name": "John",
    "last-name": "Doe",
    "email": "johndoe@nowhere.com"
  },
  "context": "/customers/me"
}
```

## 2. 获取当前客户账户列表

### 接口

```http
GET /customers/me/accounts
```

### 响应示例

```json
{
  "data": {
    "items": [
      {
        "account": {
          "account-number": "5WT00001",
          "nickname": "Individual",
          "margin-or-cash": "Margin"
        },
        "authority-level": "owner"
      }
    ]
  },
  "context": "/customers/me/accounts"
}
```

## 3. 获取单个账户详情

### 接口

```http
GET /customers/me/accounts/{account_number}
```

## 4. 获取账户交易状态

### 接口

```http
GET /accounts/{account_number}/trading-status
```

### 响应示例

```json
{
  "data": {
    "account-number": "5WT00001",
    "is-closed": false,
    "is-frozen": false,
    "is-closing-only": false,
    "is-cryptocurrency-enabled": true
  },
  "context": "/accounts/5WT00001/trading-status"
}
```

## 5. 获取账户持仓

### 接口

```http
GET /accounts/{account_number}/positions
```

### 响应示例

```json
{
  "data": {
    "items": [
      {
        "symbol": "AAPL",
        "instrument-type": "Equity",
        "quantity": "100",
        "quantity-direction": "Long"
      }
    ]
  },
  "context": "/accounts/5WT00000/positions"
}
```

## 6. 获取账户余额

### 接口

```http
GET /accounts/{account_number}/balances
```

### 响应示例

```json
{
  "data": {
    "account-number": "5WT00000",
    "cash-balance": "7218.997",
    "net-liquidating-value": "32520.734",
    "equity-buying-power": "45657.048"
  },
  "context": "/accounts/5WT00000/balances"
}
```

## 7. 获取余额快照

### 接口

```http
GET /accounts/{account_number}/balance-snapshots
```

### 查询参数

- `snapshot-date`
- `time-of-day`: `BOD` / `EOD`（当前 Adapter 支持的时点）
- `currency`: Adapter 固定查询 `USD`

Adapter 将快照映射为最小字段集：快照日期/时点、币种、现金余额、净清算价值、可提现现金、股票/衍生品购买力及可用交易资金。无该日快照时返回空列表。

## 8. 获取账户交易流水

### 接口

```http
GET /accounts/{account_number}/transactions?type=Trade
```

Adapter 按 `page-offset` 从 0 开始顺序分页，每页请求 250 条并按执行时间升序读取；交易记录使用“账户号 + Tastytrade transaction ID”作为外部成交 ID，以支持重复同步幂等并隔离不同账户的流水。首次同步读取完整可用历史，之后从本地最新成交日期向前重叠两天读取，避免日期边界及迟到成交遗漏。

单次读取最多处理 200 页（最多 50,000 条流水）；如果券商报告的页数超过上限，同步明确失败，不会把不完整结果当作完整历史写入。Stream 通知仍只触发 REST 同步，不直接更新本地成交账本。

## FlashTrade Adapter 当前接入

- 已接入 `GET /accounts/{account_number}/balances`，映射到统一账户摘要。
- 已接入 `GET /accounts/{account_number}/balance-snapshots`，按单日与 `BOD`/`EOD` 读取 USD 快照；当前登录用户通过 `GET /api/v1/trade/current-account/balance-snapshots?snapshot-date=YYYY-MM-DD&time-of-day=EOD` 查询自己的绑定账户，账户号由后端解析。
- 已接入 `GET /accounts/{account_number}/trading-status`，映射账户关闭、冻结及只平仓状态。
- 已接入 `GET /accounts/{account_number}/transactions` 的 `Trade` 流水分页与成交映射；`BrokerSyncService` 首次读取历史，后续使用带两天重叠区间的增量读取。
- 已实现 `/customers/me/accounts` 的只读发现接口 `GET /api/v1/admin/broker-accounts/discover/tastytrade?apiEnvironment=SANDBOX|LIVE`。仅 `SUPER_ADMIN` 可调用；`apiEnvironment` 选择服务端 Sandbox 或 Production 凭证，不接受客户端传入账户号。
- 账户发现只返回账户号、昵称、账户类型与授权级别候选项，不创建数据库账户、不绑定交易用户。管理员应先确认公司归属及 API 环境，独立创建本地账户，再通过“用户账户绑定”页面分配给获授权的同公司用户；不得仅凭发现结果把账户分配给未经授权的用户。
- 对 Tastytrade，绑定券商账户记录的 `api_environment` 是每次 REST 请求的环境依据：`MOCK` 不访问券商，`SANDBOX` 使用 Sandbox 主机与凭证，`LIVE` 使用 Production 主机与凭证。部署仍必须显式允许对应模式，且两套外部凭证分别由运维 Secret 管理。
- API 侧通过 `GET /api/v1/trade/current-account/summary` 和
  `GET /api/v1/trade/current-account/trading-status` 查询当前登录用户绑定账户的数据；账户号由后端绑定关系解析，不由客户端指定券商账户号。
- Tastytrade OAuth 凭证仍由服务端配置管理；尚未实现每位交易用户独立授权或 OAuth consent 流程。
- Flutter 客户端的订单和持仓列表读取 FlashTrade 数据库快照：`orders` 保存 FlashTrade 下单记录及同步导入的 Tastytrade 原生订单，`order_source` 区分来源；`positions` 保存当前持仓读模型。`broker_sync_state` 按本系统券商账户分别记录订单/持仓的同步状态和最近成功时间。首次订单同步最多回溯 3650 天，后续按最近成功时间向前重叠两天，并单独核对未完成订单；持仓仅在响应完整且校验成功后替换，失败时保留上次快照。
- 快照同步由后台定时任务和受授权账户列表请求触发的异步任务共同完成；请求只读取绑定账户数据，不等待券商网络调用。用户请求有 30 秒防抖/冷却，目标是效率优先、尽可能近实时，而非保证 100% 实时。`GET /api/v1/portfolio/sync-status` 返回订单和持仓同步状态，页面需保留旧数据并显示失败/延迟，不得把同步失败解释为无持仓或无订单。
- Account Streamer 会合并静态服务端配置及数据库中当前绑定且有效的 Tastytrade 账户映射。账户通知只触发合并后的 `BrokerSyncService` 重拉 REST 权威数据，并清除该账户 REST 缓存；不会直接以 WebSocket 消息更新订单/持仓快照或本地账本。
- Account Streamer 默认关闭 (`TASTYTRADE_ACCOUNT_STREAM_ENABLED=false`)。启用时要求所有服务端映射账户均有相同的非 Mock 环境；混合 Sandbox/Production 映射会安全停用该 Stream，避免用单一连接订阅不同环境账户。Stream 使用该环境对应的 REST 主机和凭证。尚未使用 Sandbox/生产账户进行联调。

## 请求限制核验（2026-11-23）

Tastytrade 官方没有公开 REST API 的固定每秒或每端点配额；服务端按动态“reasonable thresholds”限流。官方资料未说明 429 是否带 `Retry-After` 或剩余配额 Header，FlashTrade 不依赖这些 Header，也不把本地数值冒称为券商配额：

- 订单/复杂订单读取与持仓读取分别按每 3 秒最多 1 次做本地节流；跨账户共享，短暂等待最多 5 秒。
- 余额、交易状态、交易流水分页等其他账户读取共享 5 次/秒分类上限，并受所有读取请求合计 10 次/秒的限制。
- Tastytrade 上游 HTTP 429 最多重试 3 次，并采用有抖动的指数退避。本地排队超时会在调用券商前返回 `TOO_MANY_REQUESTS`，不会自动重试。订单写操作不受本地限速；网络错误、5xx 或确定性拒绝不会导致自动重放。订单结果不确定时必须先查询订单状态。
- 成交流水按每页 250 条顺序分页；每次分页请求分别计入本地限速。持仓与订单状态适合低频核对，不依赖高频 REST 轮询。
- Account Streamer 的心跳不是 REST 请求配额；官方允许每 2 秒至 1 分钟一次，当前 Adapter 每 20 秒发送一次。
- 账户发现、余额快照与其他 Tastytrade 请求也会记录脱敏操作名、尝试次数、HTTP 状态和耗时；日志不包含账户号、订单号、令牌或请求正文。
- 官方提示短时间内多次失败登录可能触发约 8 小时 IP 封锁（通常表现为连接超时）；本系统不使用用户名/密码登录，也不对错误 OAuth 凭证进行循环重试。

限速值、重试语义及券商 API 的后续接入要求见[券商 API 请求限速规则](../broker-api-request-limits.md)。官方 REST 限流说明见 [Tastytrade Rate limits & backoff](https://developer.tastytrade.com/docs/guides/rate-limits-and-backoff.md)。
