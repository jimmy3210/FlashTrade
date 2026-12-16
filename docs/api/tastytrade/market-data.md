# Tastytrade 市场数据说明

## 1. 按类型查询行情

### 接口

```http
GET /market-data/by-type
```

### 查询参数

- `equity=AAPL,TSLA`
- `cryptocurrency=BTC/USD`
- `equity-option=SPY 250428P00355000`
- `index=SPX`
- `future=/CLM5`
- `future-option=/MESU5EX3M5 250620C6450`

### 示例

```bash
curl -X GET "https://api.tastyworks.com/market-data/by-type?equity=AAPL,TSLA" \
  -H "Authorization: Bearer <access_token>"
```

### 响应示例

```json
{
  "data": {
    "items": [
      {
        "symbol": "AAPL",
        "instrument-type": "Equity",
        "bid": "210.55",
        "ask": "210.6",
        "mid": "210.575",
        "mark": "210.55",
        "last": "210.511"
      }
    ]
  }
}
```

## 2. 实时流说明

- Market Data Stream：DXLink 行情。Adapter 调用 `GET /api-quote-tokens` 获取短期行情令牌和 WebSocket 地址，再按 DXLink 顺序执行 `SETUP`、`AUTH`、`CHANNEL_REQUEST`、`FEED_SETUP` 与 `FEED_SUBSCRIPTION`。仅订阅 Tastytrade 美股的后端用户会收到行情；报价按用户和账户写入缓存并推送至 `/user/queue/market/{symbol}`，客户端不直接连接券商。
- Account Streamer：账户与订单状态更新

### Sandbox 限制

- Sandbox 的 REST `/market-data` 与 `/market-metrics` 路由返回 HTTP 502，因此不能用 `/market-data/by-type` 获取 Sandbox 行情快照。这个限制与 OAuth 是否成功无关。
- 官方文档仅记录过一次：一个已有 Customer record 的 Sandbox 账户通过 `GET /api-quote-tokens` 获得 `demo` 级别 Token 和指向 `/delayed` 的 DXLink 地址，并成功收到 AAPL 行情。该单次观察不保证其他账户可用，也未确认报价时效；不能据此承诺 Sandbox 行情可用或实时。
- Sandbox 与 Production OAuth 凭证相互独立。Sandbox 账户只使用 Sandbox DXLink 行情，不回退到 Production 行情。Sandbox 下单要求有不超过 5 秒的 DXLink 报价，且 bid/ask 有效；缺失、过期或无效时拒绝发送订单。Production 仅在 Production 账户环境下使用 Production DXLink 和 REST 快照。

Market Data Stream 当前仅处理美股 `Quote` 与 `Trade` 事件。连接由已认证的 Tastytrade 用户订阅驱动；断连后重新获取 Quote Token 并在 5 秒后重连。Production 建连/重连时可用一次 REST 快照填充初始行情；Tastytrade Sandbox 和 Production 都不使用周期 REST 轮询。其他券商仍沿用各自现有行情调度方式。开发和 Sandbox profile 默认启用 `TASTYTRADE_MARKET_STREAM_ENABLED`，基础配置和 Production 默认关闭；有效模式为 `MOCK` 时不会连接。生产启用前仍须在隔离验收环境验证账户权限与行情数据，并由运维明确配置生产准入；不得用本地测试连接真实账户。

账户与订单变更通知见 [账户说明](./accounts.md)；Account Streamer 只触发 REST 同步，不直接修改本地状态。

## 3. 使用建议

- 对于订单状态变化，优先使用 Account Streamer
- 对于实时价格，优先使用 Market Data Stream
- 避免高频轮询订单状态接口

## 4. 请求与流订阅限制

官方 `GET /market-data/by-type` 每个请求最多接受 100 个标的（所有 instrument type 合计）。FlashTrade 当前只从此 Adapter 查询 Equity；超过 100 个的请求会自动去重并分批发送，每个请求不超过 100 个标的。行情快照本地限速为 3 次/秒，上游 HTTP 429 最多重试 3 次并使用带抖动的指数退避；本地队列超时则明确拒绝，不会自动重试。

Tastytrade REST API 没有公开固定的每秒/每端点配额；具体阈值为动态值，官方资料没有说明 429 的 `Retry-After` 或剩余配额 Header。实时行情优先使用 DXLink，不要用 REST 快照轮询模拟实时流。

DXLink 官方上限（按凭证/会话计）：

- 最多 5 个并发 DXLink 会话。
- 每会话最多 25,000 个订阅；本 Adapter 每个标的订阅 `Quote` 与 `Trade` 两类事件。为使首次订阅可在单分钟变更配额内完成，本地最多接受每会话 5,000 个行情标的。
- `Candle`、`Order`、`Series` 各最多 100 个订阅；本 Adapter 当前不订阅这些事件。
- 订阅变更上限为每分钟 10,000 次。Adapter 按 DXLink 会话维护 60 秒滑动窗口，新增/删除的每个 `Quote` 或 `Trade` 项都计为一次变更；若窗口余量不足，会明确返回 `TOO_MANY_REQUESTS`，且不更改目标订阅集合，不会排队后静默丢弃。
- 5 会话上限由 Redis 租约跨 API 实例协调，租约每 10 秒续期、30 秒过期；Redis 不可用时失败关闭，配额已满时 30 秒后再尝试。协调范围按配置的 Tastytrade REST host 共享，因此同一 host 下的多个凭证也会保守地共用 5 个名额。

Market Data Stream 在基础配置和 Production 默认关闭；开发和 Sandbox profile 默认开启。`MOCK` 账户不再阻断 Sandbox DXLink；流只选择同一外部环境的账户和订阅，且只向 `api_environment` 匹配的 Tastytrade 用户推送。若同时存在 Sandbox 与 Production 账户，当前单连接实现会安全禁用，避免混用行情。要访问 Tastytrade Sandbox 或 Production，运维仍须分别开放 `SANDBOX`/`PRODUCTION` 部署准入并配置对应 Secret。Tastytrade 环境由管理端券商账户的 `api_environment`（`MOCK`、`SANDBOX` 或 `LIVE`）选择，不通过全局运行模式切换；其他券商仍强制使用 `MOCK`。启用真实凭证前需完成生产准入验证。本次实现和测试不连接真实账户。具体系统侧限速和接入要求见[券商 API 请求限速规则](../broker-api-request-limits.md)；官方数据见 [Tastytrade Market Data](https://developer.tastytrade.com/docs/concepts/market-data.md) 和 [Rate limits & backoff](https://developer.tastytrade.com/docs/guides/rate-limits-and-backoff.md)。
