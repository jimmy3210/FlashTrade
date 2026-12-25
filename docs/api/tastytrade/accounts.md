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

Sandbox 兼容性说明：2026-12-14 的运行日志观察到余额响应使用 `data.items` 外层结构，与上方官方 `data` 单对象示例不同。适配器同时兼容两种 envelope；对 `data.items` 仅接受唯一且 `account-number` 与请求路径一致的项目，避免读错账户或在响应含糊时伪造余额。生产环境实际回包形状尚未由本地运行日志验证。

账户栏将 `cash-balance` 映射为统一摘要的现金余额，将 `equity-buying-power` 映射为股票购买力；不使用衍生品购买力替代股票购买力。字段缺失时按统一摘要的空值语义处理，不用其他字段或 0 填充。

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
- 不提供账户发现管理接口。管理员在管理端新建券商账户时手动输入账户号；后端用该表单提交的 Tastytrade OAuth 凭证检查授权账户是否包含此账号，验证失败不会创建账户或保存凭证。
- 本地券商账户与 FlashTrade 用户仍需分开创建；之后由获授权管理员在“用户账户绑定”页面，为同一公司的用户和账户建立绑定。账户创建或 OAuth 验证不会自动绑定交易用户。
- 对 Tastytrade，券商账户创建成功后券商和 `api_environment` 永久固定，与账户是否绑定或解除绑定用户无关。该环境是每次 REST 请求的依据：`MOCK` 不访问券商，`SANDBOX` 使用 Sandbox 主机和该账户保存的 Sandbox 凭证，`LIVE` 使用 Production 主机和该账户保存的 Production 凭证。该账户级配置在所有 Spring Profile 下生效；开发或测试部署若配置有效 Production 凭证，也能访问真实账户。
- API 侧通过 `GET /api/v1/trade/current-account/summary` 和
  `GET /api/v1/trade/current-account/trading-status` 查询当前登录用户绑定账户的数据；账户号由后端绑定关系解析，不由客户端指定券商账户号。
- 当前账户余额摘要读取后端按 `broker_account_id` 保存的最新读模型；首次无快照或快照超过 30 秒、环境不匹配、最近同步失败时，后端合并请求券商刷新并返回同步状态、最近成功时间及过期标记。失败时保留同一环境下的最后成功余额；环境切换时不展示其他环境的旧余额。
- 摘要响应保留 `cashBalance`、`buyingPower`、`netLiquidatingValue`，并增加 `lastUpdatedAt`、`syncStatus`、`stale` 和 `sourceEnvironment`；同步状态包含 `RUNNING`、`SUCCESS`、`FAILED`、`NOT_SYNCED`。客户端只通过此授权 API 读取快照，不直连本地数据库或券商。
- 有用户订阅私有 `/user/queue/account-summary` 队列时，后端最多每 30 秒为其绑定的 Tastytrade 账户安排一次 REST 余额刷新；同一账户请求在服务端合并，并受既有 Redis 共享限流器约束。同步完成或失败后仅发送余额更新通知，Flutter 再经授权 API 读取快照。Account Streamer 的账户通知也会触发余额同步。所有速率和间隔均为本地策略，不代表券商保证的实时性或官方配额；账户 Streamer 默认关闭。
- 余额读模型只保留每个账户一份当前值，随账户删除级联清理，不形成历史余额账本。`MOCK` 环境的值是模拟数据，不代表券商账户余额。
- API 侧通过 `GET /api/v1/trade/current-account/order-validity` 查询当前订单有效时段，返回 `PRE_MARKET`、`REGULAR`、`POST_MARKET`、`DAY` 或 `UNAVAILABLE`；账户号由后端绑定关系解析。
- Tastytrade Client Secret 和 personal Grant Refresh Token 由管理员在新建账户时配置，或在编辑时为账户固定环境轮换；后端按账户和环境加密存储且不回显。编辑接口不可更改券商或环境；尚未实现每位交易用户独立授权或 OAuth consent 流程。
- Flutter 客户端的订单、持仓和余额列表读取 FlashTrade 数据库读模型：`orders` 保存 FlashTrade 下单记录及同步导入的 Tastytrade 原生订单，`order_source` 区分来源；`position_snapshot` 保存券商当前持仓投影，`positions` 保存按成交形成的开仓/平仓生命周期；`trades` 保留券商成交事实。当前尚未获取统一且可靠的合约乘数，故 `positions.realized_pnl` 保持为空，不以未乘数的价格差伪报已实现盈亏。`broker_account_balance_snapshot` 按账户覆盖保存现金、购买力、净清算价值、来源环境和最近成功时间。`broker_sync_state` 按本系统券商账户分别记录订单/持仓/余额的同步状态和最近成功时间。订单后台同步通常只拉取纽约当天的完整订单列表；日切时先快速补查前一日未完成订单，超过 10 分钟仍未终态则低频批量回查，不能逐单轮询或因未出现在列表中就将订单置为终态。具体规则见[订单提交后状态回读与后台批量同步](./orders.md#提交后获取订单状态与成交)。
- 持仓快照由后端每 3 秒调度一次读取；多绑定账户按序轮转，并继续受 Tastytrade 共享持仓读取限流约束，因此 3 秒是调度间隔，不代表每个账户都有 3 秒的硬刷新保证。成功取得并校验券商响应后，先向私有 WSS `/user/queue/positions` 推送 `POSITION_UPDATE`，再异步更新 `position_snapshot`。成交同步以幂等 `trades` 记录驱动 `positions` 生命周期，支持加仓、部分平仓、全平和反向开仓；只有成交能确认平仓。快照缺少某标的而没有对应成交时，不伪造平仓记录，生命周期标为 `RECONCILIATION_REQUIRED`，当前投影仍按成功快照更新。迁移前的当前持仓仅回填为首次观察到的 `OPEN`，其历史完整性为 `PARTIAL`，不补造已丢失的开仓/平仓事实。持仓推送仍只使用券商持仓响应，不读取订单或聚合资产视图；异步写入失败会记录失败状态和安全日志，不会阻塞已发出的实时推送。`GET /api/v1/portfolio/positions` 只读取当前投影，不触发券商请求；Flutter 首次读取快照后由 WSS 更新，不进行定时 HTTP 轮询。
- `GET /api/v1/portfolio/sync-status` 返回订单和持仓同步状态；Flutter 不定时轮询该接口，页面初始化、交易后更新或用户明确手动刷新时可读取。页面需保留最后已知数据，并在同步状态失败/延迟时明确呈现，不得把同步失败解释为无持仓或无订单。
- Account Streamer 会合并静态服务端配置及数据库中当前绑定且有效的 Tastytrade 账户映射。成交订单和持仓通知经 500 毫秒防抖后触发同一持仓专用 REST 刷新；拉取成功后按上述顺序先推 WSS、再异步持久化。其他账户通知仍触发合并后的账户 REST 同步。
- Account Streamer 在通用配置中默认关闭 (`TASTYTRADE_ACCOUNT_STREAM_ENABLED=false`)，dev profile 默认开启且允许环境变量覆盖。启用时要求所有服务端映射账户均有相同的非 Mock 环境和相同 OAuth Grant；环境或 Grant 不同会安全停用该 Stream，避免用单一连接订阅不同授权的账户。Stream 使用该环境对应的 REST 主机和账户级凭证。上游事件、网络、限流或券商响应延迟时不保证硬 SLA；失败时保留最后已知数据库快照并标记同步状态。本次未连接 Sandbox/Production 账户进行端到端验证。

## 请求限制核验（2026-11-23）

Tastytrade 官方没有公开 REST API 的固定每秒或每端点配额；服务端按动态“reasonable thresholds”限流。官方资料未说明 429 是否带 `Retry-After` 或剩余配额 Header，FlashTrade 不依赖这些 Header，也不把本地数值冒称为券商配额：

- 订单/复杂订单读取与持仓读取分别按每 3 秒最多 1 次做本地节流；跨账户共享，短暂等待最多 5 秒。
- 余额、交易状态、交易流水分页等其他账户读取共享 5 次/秒分类上限，并受所有读取请求合计 10 次/秒的限制。
- Tastytrade 上游 HTTP 429 最多重试 3 次，并采用有抖动的指数退避。本地排队超时会在调用券商前返回 `TOO_MANY_REQUESTS`，不会自动重试。订单写操作不受本地限速；网络错误、5xx 或确定性拒绝不会导致自动重放。订单结果不确定时必须先查询订单状态。
- 成交流水按每页 250 条顺序分页；每次分页请求分别计入本地限速。持仓与订单状态适合低频核对，不依赖高频 REST 轮询。
- Account Streamer 的心跳不是 REST 请求配额；官方允许每 2 秒至 1 分钟一次，当前 Adapter 每 20 秒发送一次。
- 余额快照与其他 Tastytrade 请求会记录脱敏操作名、尝试次数、HTTP 状态和耗时；日志不包含账户号、订单号、令牌或请求正文。
- 官方提示短时间内多次失败登录可能触发约 8 小时 IP 封锁（通常表现为连接超时）；本系统不使用用户名/密码登录，也不对错误 OAuth 凭证进行循环重试。

限速值、重试语义及券商 API 的后续接入要求见[券商 API 请求限速规则](../broker-api-request-limits.md)。官方 REST 限流说明见 [Tastytrade Rate limits & backoff](https://developer.tastytrade.com/docs/guides/rate-limits-and-backoff.md)。
