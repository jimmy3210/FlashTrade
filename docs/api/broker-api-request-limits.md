# 券商 API 请求限速规则

## 目的与边界

本规则约束 FlashTrade 后端到券商的出站请求，避免轮询、并发同步或分页任务挤占交易请求。它不替代对 FlashTrade 入站 API 的认证、授权、租户 Scope 和风控，也不代表券商公布的配额。

每个券商必须独立配置和隔离限速器；一个券商的限速、错误或退避不得拖慢其他券商。若券商使用共享凭证，计数范围必须覆盖所有账户及所有 API 实例；多实例部署应使用 Redis 等共享的原子协调机制，不能依赖每个进程各自的内存计数。

## 接入前必须核实

新增券商接入是一个完整的限流接入任务，不允许只实现“调用 API 并在收到 429 时抛错”。每个券商都必须先确认官方配额，再实现对应代码、配置、指标、测试和文档；未完成限流核验时不得启用 Production。

每个券商 Adapter 至少记录以下内容，并标注官方来源和核验日期：

1. REST 配额是固定值还是动态阈值；限额按凭证、用户、账户、端点或环境计算。
2. 429 响应是否提供 `Retry-After`、限额/剩余额度 Header，以及官方退避建议。
3. 分页大小、批量查询数量、订单腿数等请求形状限制；这些不能和每秒请求配额混为一谈。
4. WebSocket 会话数、订阅数、每类事件上限及订阅变更速率；流式限制与 REST 限制分别记录。
5. 认证失败是否会触发 IP 封锁、封锁时长及恢复方式。

官方没有公布数值时，必须明确写成“未公布固定配额/动态阈值”，不得把其他 SDK、MCP 服务或自行设置的值误写成券商 REST 配额。系统侧采用保守的本地保护值，并通过 429 日志及受控环境逐步校准。

## 新券商接入流程

每新增一个券商，必须按以下顺序完成并在代码评审中逐项确认：

1. **确认官方契约**
   - 核实固定配额或动态阈值；
   - 核实限额单位、窗口起点、重置方式和计数身份；
   - 区分读取、行情、认证、交易、Stream、分页和批量接口；
   - 核实 Production、Sandbox、OAuth 应用或账户凭证之间是否隔离；
   - 核实官方 `429`、`Retry-After`、剩余额度 Header 和推荐退避方式；
   - 记录官方文档 URL、核验日期和最终确认人。
2. **设计券商级限速器**
   - 按凭证、环境、操作类别和券商名称建立独立限速桶；
   - 多实例使用 Redis 等共享原子协调；
   - 配置合理的本地 headroom，不允许超过官方已确认配额；
   - 读取设置最大等待；超限不得无限排队；
   - 交易写操作不得因读取流量或本地排队被延迟或拒绝；
   - 官方配额未知时只允许保守本地保护值，不得将其标记为官方配额。
3. **实现 Adapter 响应处理**
   - 读取官方限额和剩余额度 Header；
   - 读取并遵循 `Retry-After`；
   - 区分确定性 4xx、429、5xx、网络错误和认证错误；
   - 读取请求有限重试，交易写操作重试前先核实状态；
   - 不得因超时或断网盲目重复下单、撤单或改单；
   - Redis 协调不可用时明确降级，不静默放行。
4. **实现可运维配置**
   - 配置放在 Spring 或密钥管理系统，不写入源码；
   - 生产、Sandbox、OAuth 和账户级凭证严格隔离；
   - 支持本地/配置中心覆盖限额、最大等待和退避；
   - 启动时校验配置合法性，非法或超过官方配额的配置应拒绝启动或明确告警。
5. **补齐测试**
   - Mock 测试官方配额、窗口、类别桶和环境隔离；
   - 测试并发、跨实例共享、Redis 不可用和本地超限；
   - 测试 429、`Retry-After`、5xx、网络超时、认证失败；
   - 测试交易提交未知结果不能盲目重放；
   - 测试真实生产密钥不会用于 Sandbox；
   - 所有验收不得连接真实账户提交真实订单。
6. **补齐文档与发布闸门**
   - 更新券商接入式样文档；
   - 更新本规则和券商请求配额表；
   - 更新环境变量、密钥、监控和告警清单；
   - 记录未完成项或官方未明确项；
   - 生产发布前完成受控连接和限流验证。

## 系统侧限速与优先级

- 仅在对应券商 Adapter 的出站边界限速；不同券商独立的全局桶、端点类别桶和配置，不添加跨券商共享的限速器。
- 将下单、撤单、改单等交互写操作与订单/持仓读取、行情、账户同步、认证分别分类。交互写操作不得被低优先级行情轮询或后台分页任务排队阻塞。
- 对后台/读取流量设置有界速率与最大排队时间。超出最大等待后要明确返回限流错误，不得无限占用工作线程，也不得静默丢弃请求。
- 优先使用券商 Stream、批量接口及缓存；对非实时数据避免高频轮询。分页任务应顺序或有限并发执行，并设置明确页数上限。
- 限速配置应有合理默认值、可运维覆盖方式和启动时校验。限速协调服务不可用时不得静默放行未限速请求。

## 429、重试与交易写操作

- 429 按券商官方响应处理。若有 `Retry-After`，优先遵循；没有时使用有抖动的指数退避及有界重试。不得紧循环重试。
- 安全读取请求可对 429、暂时性 5xx 或网络错误有限重试；参数错误、权限错误等确定性 4xx 不重试。
- 下单接口没有服务端幂等保证时，不得因超时、断网或 5xx 等结果未知而盲目重复提交。只有确定请求未被接受的响应（例如明确的 429）才可按券商契约重试；订单拒绝、校验错误不重试。结果不确定时先按券商支持的外部订单标识查询状态。
- 撤单、改单也应在重试前查询状态，避免对已成交、已终结或仍处理中订单重复操作。
- 重试次数必须封顶并测试；不得让 Adapter 内重试与业务层重试叠加成不可控的总尝试数。

## 日志、指标与审计

每次券商调用至少能按“券商 + 操作类别”识别下单、订单读取、持仓读取、行情、账户同步、认证等请求，并记录尝试次数、HTTP 状态或错误类别、耗时、本地排队/拒绝情况。应能从日志和指标区分本地限流与券商 429。

日志不得包含 Token、凭证、完整请求体、账户号、订单号或不必要的证券/账户信息。操作类别应使用稳定的脱敏名称，例如 `orders.submit`、`orders.list`、`positions.read`；关键错误应有告警，且日志/指标不能成为高基数字段爆炸源。

## 验证要求

以下验收要求适用于所有券商，不得只针对当前接入的券商例外：

每个券商接入或限速策略变更都应覆盖：

- 多线程/多实例下全局与端点类别配额不会被并发突破；
- 达到本地上限时优先级、最大等待、拒绝结果与日志分类正确；
- 429、`Retry-After`（若有）、5xx、网络错误、认证失败和确定性 4xx 的重试次数正确；
- 下单未知结果不会盲目重放，明确拒绝不会被伪装成成功；
- 分页与批量请求严格遵守供应商请求形状上限；
- 流式会话及订阅限制与 REST 限速分别验证；
- 所有验证仅使用 mock/test 环境，不连接真实账户或提交真实订单。

## Tastytrade 当前策略（2026-11-23 核验）

官方 REST 文档没有公开固定的每秒或每端点配额；阈值为动态“reasonable thresholds”。官方资料没有说明 `Retry-After` 或剩余配额 Header；遇到 429 时不能依赖这些 Header。FlashTrade 当前只对 Tastytrade 出站读取流量实施 Redis 共享限速：

| 操作类别 | 系统侧默认值 | 说明 |
| --- | ---: | --- |
| 全部读取请求 | 10 次/秒 | 共享总上限 |
| 订单/复杂订单读取 | 每 3 秒 1 次 | 跨账户共享，减少非实时状态轮询 |
| 持仓读取 | 每 3 秒 1 次 | 跨账户共享 |
| 行情快照 | 3 次/秒 | 单个行情请求最多 100 个标的，超出自动分批 |
| 其他账户读取 | 5 次/秒 | 余额、交易状态、交易流水分页等 |
| OAuth Token 请求 | 2 次/秒 | 共享凭证；避免并发刷新风暴 |
| 下单、撤单、改单 | 不做本地限速 | 不因系统侧限速延迟或拒绝交互交易写操作 |

读取请求最多等待 5 秒；超出后在尚未调用券商前返回 FlashTrade 的 `TOO_MANY_REQUESTS`，不会自动重试本地拒绝。除 OAuth 认证请求外，上游 HTTP 429 最多重试 3 次，退避为约 1、2、4 秒并带抖动。OAuth 429 不重试，以免反复触发认证或供应商 IP 防护；订单写操作仍只对明确的上游 429 响应重试，网络错误、5xx、订单拒绝不自动重放。订单/持仓请求日志使用脱敏操作名，不记录账户号或订单号。

DXLink 官方上限为每组凭证最多 5 个并发会话、每会话 25,000 个订阅、`Candle`/`Order`/`Series` 各最多 100 个订阅、每分钟 10,000 次订阅变更。当前 Adapter 仅订阅每标的 `Quote` 与 `Trade`，每会话最多接受 5,000 个标的，并按会话对订阅变更实施 60 秒滑动窗口。5 会话上限通过 Redis 租约跨 API 实例协调，租约续期失败会关闭连接，Redis 不可用时不会建立新会话；名额按配置的 REST host 共享，因此同 host 不同凭证之间会采用更保守的共享上限。Stream 默认关闭，行情数据跨实例转发尚未实现。

Tastytrade 官方还提示，短时间内多次失败登录可能触发约 8 小时的 IP 封锁，表现为连接超时而非 429。FlashTrade 使用服务端 OAuth Token 刷新，不应通过循环重试错误凭证来处理认证失败。

### 官方依据

- [Rate limits & backoff](https://developer.tastytrade.com/docs/guides/rate-limits-and-backoff.md)
- [Streaming](https://developer.tastytrade.com/docs/concepts/streaming.md)
- [Market data](https://developer.tastytrade.com/docs/concepts/market-data.md)
- [Pagination & filtering](https://developer.tastytrade.com/docs/guides/pagination-and-filtering.md)
- [Idempotency & retries](https://developer.tastytrade.com/docs/guides/idempotency-and-retries.md)
- [Orders & order types](https://developer.tastytrade.com/docs/concepts/orders-and-order-types.md)

## Tradier 当前规范（2026-12-24 官方核验）

Tradier 官方文档确认限流按 access token 和一档 API 类别计算，限流窗口从该访问令牌的第一个请求开始计时，满 1 分钟后重置，不是全局固定时钟窗口。官方三类配额如下：

| 类别 | 路径范围 | Production | Sandbox |
| --- | --- | ---: | ---: |
| Standard | `/accounts`、`/watchlists`、`/users`、`/orders`；不包括下单操作 | 120 请求/分钟 | 60 请求/分钟 |
| Market Data | `/markets` | 120 请求/分钟 | 60 请求/分钟 |
| Trading | 带 `trade` scope 的资源、下单等交易写操作 | 60 请求/分钟 | 60 请求/分钟 |

这是官方文档确认的基准配额，不是 FlashTrade 自设配额。各类别按同一 access token 分别计数；Production 与 Sandbox 也应使用不同令牌和独立计数。限额按 app 和 user 的 access token 组合隔离，而不是按券商账户号隔离。

每次适用限流的响应提供：

```text
X-Ratelimit-Allowed
X-Ratelimit-Used
X-Ratelimit-Available
X-Ratelimit-Expiry
```

FlashTrade 默认预留 10% headroom，避免接近官方阈值后仍继续流量：

| 类别 | Production 系统侧目标 | Sandbox 系统侧目标 |
| --- | ---: | ---: |
| Standard | 108 请求/分钟 | 54 请求/分钟 |
| Market Data | 108 请求/分钟 | 54 请求/分钟 |
| Trading | 54 请求/分钟 | 54 请求/分钟 |

系统侧配置不应高于官方配额；若实际响应中的 `X-Ratelimit-*` 与本地配置不一致，以官方响应中的剩余额度为准，并增加限流和告警。遇到 HTTP 429 时：

- 优先读取 `Retry-After`；当前官方文档未强制要求该 Header，但不应假设它不存在。
- 没有 `Retry-After` 时使用指数退避加抖动。
- Standard 和 Market Data 读取最多有限重试。
- Trading 写操作不得因本地限速或网络超时盲目重放；请求提交结果不明确时先查询订单状态。
- 不得对参数校验、认证、权限、明确拒绝等确定性错误重复重试。

Sandbox 用于测试虚拟账户，不等同于 Production 的实时环境：

- 市场数据延迟 15 分钟；
- 不提供账户 activity 信息；
- 不提供 streaming market data；
- 虚拟账户资金为 $100,000；
- 真实账户交易、密钥和生产订单必须与 Sandbox 账户和令牌严格隔离。

### 官方依据

- [Tradier API Access / Getting Started](https://support.tradier.com/kb/guide/en/getting-started-with-tradier-api-JYIaTkOdD1/Steps/4577201,4577212)
- [Tradier API Documentation Portal](https://docs.tradier.com/)
- [Tradier Rate Limits](https://docs.tradier.com/brokerage-api/getting-started/rate-limits)
- [Tradier API Agreement](https://api.tradier.com/v2/applications/agreements?key=api_agreement)
