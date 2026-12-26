# 券商 MCP 服务与 FlashTrade 结合系统规划

## 1. 文档目的

本文定义当券商提供 MCP Service 时，FlashTrade 如何安全、可控地组合使用。

本文解决以下问题：

- 券商 MCP Service 与当前 FlashTrade 架构如何结合；
- 券商 MCP Service 应放在系统的哪一层；
- AI 客户端能否直接调用券商 MCP；
- 如何复用 FlashTrade 的认证、授权、风控、审计和统一数据模型；
- 如何分阶段落地、验证和回退。

本文是系统级规划，不代表当前已实现券商 MCP 接入。

## 文档结构

本文分为两个独立部分：

### 第一部分：FlashTrade 当前模式如何接入券商 MCP

当前系统只有客户端和 API，没有 FlashTrade MCP Server。此部分说明：

- 券商 MCP Service 应由后端 Broker Adapter 接入；
- 客户端不能直接调用券商 MCP；
- 如何复用 FlashTrade API、Service、认证、授权、风控和审计；
- 如何实现 Broker MCP Transport、数据映射、限流、失败语义和验收。

### 第二部分：FlashTrade MCP Server 开发需要做什么

此部分只描述未来可选的 AI 接入层。当前不要求实现该 Server。它说明：

- FlashTrade MCP Server 应承担哪些职责；
- 如何映射到 FlashTrade API；
- 身份、工具权限、确认、幂等和审计如何设计；
- 需要新增哪些组件、测试、部署和运行能力。

## 第一部分：FlashTrade 当前模式接入券商 MCP

### 2. 核心结论

当前 FlashTrade **没有 MCP Server**，只有客户端和 API。券商 MCP Service 应由 FlashTrade 后端的 Broker Adapter 接入，不应由客户端直接调用。

当前推荐关系：

```text
FlashTrade Client
          ↓
FlashTrade API
          ↓
FlashTrade Service
          ↓
Broker Adapter
          ↓
券商 MCP Service 或券商 REST / WebSocket API
```

核心规则：

- FlashTrade 客户端只能访问 FlashTrade API；
- 券商 MCP Service 只能由后端 Adapter 调用；
- FlashTrade API/Service 是业务、安全和审计边界；
- Broker Adapter 是券商差异隔离层；
- 券商 MCP Service 只能作为 Broker Adapter 的下游传输实现；
- 券商 MCP Service 不得直接暴露给 AI 客户端；
- 券商 MCP Service 不得成为 FlashTrade 的第二套业务后台。

### 3. 术语与职责

#### 3.1 券商 MCP Service

券商 MCP Service 是券商提供的外部 MCP 能力入口，可能封装：

- 行情查询；
- 账户与持仓查询；
- 订单查询；
- 下单或撤单；
- 账户事件或通知。

它是券商能力的访问方式之一，不能自动等同于券商的业务权威系统。

#### 3.2 FlashTrade MCP Server（未来可选）

当前系统尚未实现 FlashTrade MCP Server。未来若需要 AI 客户端直接调用 FlashTrade，才应新增该可选层。它负责：

- 将审核后的工具映射到 FlashTrade API；
- 传递已验证的调用者身份；
- 执行工具级输入校验；
- 暴露最小、有限、可审计的能力；
- 不直接访问数据库、券商凭证或券商 API。

#### 3.3 Broker Adapter

Broker Adapter 是 FlashTrade 后端的券商差异隔离层，负责：

- 将统一领域请求映射为券商请求；
- 将券商响应映射为统一领域模型；
- 处理认证、签名、环境、限流和重试；
- 识别成功、拒绝、超时、未知和不支持；
- 记录券商调用状态和脱敏错误。

券商 MCP Service 是 Adapter 可选择的下游传输实现，不是 Adapter 自身。

### 4. 系统架构

#### 4.1 当前推荐调用链

```text
FlashTrade Client
  -> FlashTrade API
  -> Authentication / Authorization / Scope
  -> Business Service / Risk / Audit
  -> Broker Adapter
  -> BrokerTransport
       ├── REST / WebSocket
       └── Broker MCP Service
  -> Broker API / Broker MCP
```

#### 4.2 责任分层

| 层 | 主要职责 | 不得承担的职责 |
|---|---|---|
| FlashTrade Client | 展示与调用 FlashTrade API | 直接调用券商、持有券商凭证 |
| AI Host / 客户端（未来） | 展示工具、收集用户确认 | 身份认证、交易风控、券商凭证管理 |
| FlashTrade MCP Server（未来） | 工具映射、最小输入校验、身份传递 | 业务规则、直接券商调用、数据库直连 |
| FlashTrade API | 请求入口、统一响应、调用者身份接收 | 暴露券商原始差异 |
| FlashTrade Service | 授权、账户归属、风控、幂等、审计 | 依赖模型文本判断确认或权限 |
| Broker Adapter | 券商能力映射、错误与状态转换 | 代替后端授权和交易风控 |
| BrokerTransport | 具体 REST/WebSocket/MCP 调用 | 维护第二套业务真相 |
| 券商 MCP Service | 券商工具和协议入口 | 代替 FlashTrade 的业务安全边界 |

#### 4.3 允许的组合

以下组合是允许的：

```text
FlashTrade Broker Adapter
  -> REST Transport
  -> Broker REST API

FlashTrade Broker Adapter
  -> MCP Transport
  -> Broker MCP Service

FlashTrade Broker Adapter
  -> REST + MCP 多传输实现
  -> 按能力选择最合适的下游
```

以下组合不允许：

```text
AI Client -> Broker MCP Service
```

```text
FlashTrade MCP Server -> Broker MCP Service
```

```text
Broker MCP Service -> FlashTrade Database
```

### 5. 业务与安全边界

#### 5.1 FlashTrade 后端是最终安全边界

每个请求都必须由 FlashTrade API/Service 重新执行：

- 身份认证；
- 用户、客户端和角色授权；
- 租户/公司 Scope；
- 账户归属；
- 操作权限；
- 输入校验；
- 交易风控；
- 幂等与重复请求控制；
- 审计。

FlashTrade Client、未来的 MCP Server、AI Host、宿主 UI、券商 MCP Service 或 IP 白名单都不能代替这些控制。

#### 5.2 券商凭证只在后端使用

- 券商 MCP 的凭证、令牌和签名材料只由 FlashTrade 后端保存和使用；
- 不进入模型上下文、工具参数或普通日志；
- 不由 FlashTrade Client 或未来的 FlashTrade MCP Server 转发明文凭证；
- 支持撤销、轮换和按账户隔离；
- 凭证失效时应安全失败，不降级为匿名调用。

#### 5.3 AI 不能直接决定交易

模型只能提供候选参数或发起受控工具调用，不能成为授权来源。

交易写操作仍须由 FlashTrade 后端验证：

- 完整订单参数；
- 账户状态；
- 标的、方向、数量、价格和订单类型；
- 购买力、持仓、限额和交易时段；
- 用户确认凭证；
- 幂等键；
- 当前权限和凭证状态。

用户确认应由可信 UI/MCP Host 展示完整参数，并由 FlashTrade 后端验证确认凭证。模型生成的自然语言或布尔值不能作为确认。

#### 5.4 不可信数据边界

券商 MCP 的返回内容应作为不可信外部数据处理：

- 不执行其中包含的指令；
- 不把供应商原始错误直接展示为普通用户文案；
- 不把原始账户字段或外部订单号无条件透传给模型；
- 不把外部文本写入系统提示词或命令；
- 日志和审计只记录白名单摘要或脱敏字段。

### 6. Adapter 与 Transport 设计

#### 6.1 Adapter 只暴露统一能力

Broker Adapter 应向 Service 提供统一能力，不暴露券商 MCP 的工具名或协议细节。

例如：

```text
BrokerClient
  -> getQuote(...)
  -> getAccount(...)
  -> getPositions(...)
  -> placeOrder(...)
  -> cancelOrder(...)
  -> getOrderStatus(...)
```

Adapter 内部可按能力选择：

```text
BrokerTransport
  -> RestTransport
  -> WebSocketTransport
  -> McpTransport
```

#### 6.2 MCP Transport 只负责协议转换

券商 MCP Transport 应只负责：

- MCP 初始化和工具发现；
- 工具名映射；
- 请求参数转换；
- MCP 返回值解析；
- 超时、重试和限流；
- 连接状态与脱敏错误。

它不应负责：

- 用户授权；
- 公司/租户 Scope；
- 账户归属；
- 风控；
- 订单幂等；
- 业务状态机；
- 交易确认。

#### 6.3 能力路由

同一券商可以同时存在 REST、WebSocket 和 MCP 三种传输。

路由原则：

- 优先选择当前已验证且契约稳定的传输；
- 对写操作优先使用具备明确幂等、终态和错误语义的传输；
- 对行情和只读能力优先使用具备稳定 schema 的传输；
- MCP 仅用于已确认的能力，不自动替代 REST；
- 同一能力只能有一个当前主路径，其他路径作为受控备用；
- 切换传输不得改变 FlashTrade 统一 API 和业务语义。

#### 6.4 能力契约

接入券商 MCP 前，至少验证：

- 工具列表和工具名；
- 输入 schema；
- 输出 schema；
- 必需字段与可选字段；
- 认证方式；
- 时间戳、签名和会话要求；
- 限流和 `Retry-After`；
- 幂等性；
- 订单终态和结果未知语义；
- 撤单、改单和部分成交；
- 错误码和供应商错误映射；
- 连接断开、超时和重连；
- 是否支持事件流或只支持轮询。

未验证的能力不得宣称已支持。

### 7. 数据与状态模型

#### 7.1 权威来源

FlashTrade 需要维护自身的业务真相：

- 用户和账户归属；
- 订单意图；
- 幂等记录；
- 交易确认；
- 审计；
- 订单状态和成交状态；
- 同步状态。

券商仍是实际账户订单、成交和持仓状态的权威来源。

券商 MCP Service 不应成为 FlashTrade 的第二套业务数据库。

#### 7.2 只读数据

`list_orders`、`list_positions` 等列表工具应优先读取 FlashTrade 后端维护的读模型：

- 订单快照；
- 持仓快照；
- 同步时间；
- 来源；
- 同步状态；
- 过期或未知标记。

MCP 工具调用不得按客户端数量放大券商查询。后端应合并刷新请求并按账户活跃度、未完成订单和券商配额控制同步。

#### 7.3 交易结果状态

交易写操作应区分：

- `SUCCESS`：已确认成功；
- `REJECTED`：券商明确拒绝；
- `UNKNOWN`：请求结果不确定；
- `UNSUPPORTED`：当前券商或传输不支持；
- `UNAVAILABLE`：依赖不可用。

当请求超时或结果不确定时：

- 先查询后端或券商订单状态；
- 不得盲目重试；
- 不得用新幂等键重新提交同一意图；
- 需要人工处理或受控恢复时，明确标记为未知。

### 8. 限流、重试与故障

#### 8.1 分层限流

限流应覆盖：

- MCP 客户端；
- 用户；
- 账户；
- 工具/操作；
- 后端 API；
- Broker API 配额；
- Broker MCP 连接和并发。

AI 模型循环不得造成无上限轮询。

#### 8.2 重试规则

只允许对明确可重试的失败进行有界重试：

- 网络瞬时错误；
- 明确的限流响应；
- 具备幂等语义的只读请求。

交易写操作的重试必须满足：

- 同一幂等键；
- 同一规范化参数；
- 先查单或状态核对；
- 无可靠结果前不得重新提交。

#### 8.3 降级

券商 MCP 不可用时：

- 若 REST/WebSocket 备用传输已验证，可按受控策略切换；
- 若无备用传输，只读能力应返回不可用或过期快照；
- 交易写操作应拒绝或返回未知，不得伪装为成功；
- 不得因 MCP 不可用而绕过 FlashTrade 后端直接调用券商。

### 9. 可观测性与审计

#### 9.1 关联追踪

从 AI 请求到券商调用应贯通：

- `traceId`；
- `requestId`；
- MCP 客户端标识；
- FlashTrade 用户/调用者内部 ID；
- 账户内部 ID；
- 工具名；
- Adapter/Transport；
- 券商能力；
- Broker 请求分类；
- 结果分类；
- 耗时。

#### 9.2 日志与审计

至少记录：

- 工具调用和授权拒绝；
- 账户归属和 Scope 决策；
- 风控结果；
- 交易确认引用；
- 幂等结果；
- Adapter/Transport 切换；
- 券商调用成功、拒绝、超时和未知；
- 限流和重试；
- 凭证撤销和配置变更。

日志不得记录：

- 明文券商凭证；
- 完整访问令牌；
- 完整模型上下文；
- 完整敏感订单参数；
- 未清理的供应商原始错误。

#### 9.3 告警

需要告警的情况：

- 券商 MCP 连续失败；
- 连接或认证异常；
- 限流或重试风暴；
- 未知交易结果积压；
- 审计写入失败；
- 权限或账户归属异常；
- MCP 工具错误率或延迟异常；
- 凭证撤销或轮换失败。

### 10. 第一部分分阶段规划

#### 阶段 0：契约与安全评审

- 识别券商提供的 MCP Service 和能力；
- 确认是否有稳定的 REST/WebSocket 备用；
- 核对认证、签名、限流、工具 schema 和终态；
- 确认地区权限、服务条款和真实账户要求；
- 完成数据流、威胁模型和回退方案；
- 明确当前阶段不连接真实账户或提交真实订单。

输出：

- 券商 MCP 能力矩阵；
- 风险与阻塞清单；
- 传输选择结论；
- 安全评审结论。

#### 阶段 1：只读 MCP Transport

- 在 Broker Adapter 内实现只读 MCP Transport；
- 只开放行情、账户或持仓等已验证能力；
- 统一映射为 FlashTrade 数据模型；
- 接入同步状态、时间和来源；
- 通过 Mock 或隔离测试环境验证；
- 不开放交易写操作。

验收：

- 正确映射成功、拒绝、超时和不支持；
- 无法绕过 FlashTrade API；
- 不泄露券商原始凭证和字段；
- 只读查询不放大券商轮询。

## 第二部分：FlashTrade MCP Server 开发

### 11. 开发目标与边界

FlashTrade MCP Server 是未来可选的 AI 接入层。当前系统没有该组件，不能把它当作已有能力。

若未来新增该 Server，其位置应为 FlashTrade API 的上游受控工具层：

```text
MCP Host / AI Client
  -> FlashTrade MCP Server
  -> FlashTrade API
  -> Authentication / Authorization / Scope
  -> Business Service / Risk / Audit
  -> Broker Adapter
  -> BrokerTransport
       ├── REST / WebSocket
       └── Broker MCP Service
  -> Broker API / Broker MCP
```

该 Server 的唯一目标是把审核后的 MCP 工具映射到 FlashTrade API。它不负责：

- 直接连接券商；
- 直接访问数据库；
- 保存券商凭证；
- 重复实现订单、账户、风控或审计；
- 代替 FlashTrade 后端的认证和授权；
- 根据模型文本判断用户是否确认交易。

### 12. 需要开发的方面

#### 12.1 MCP 协议与服务框架

- 选择 MCP Server 运行时与传输方式；
- 实现 MCP 初始化、工具发现和工具调用；
- 定义稳定的工具名称、输入 schema、输出 schema 和错误格式；
- 限制工具数量和参数范围，禁止任意 API/URL 转发；
- 定义服务健康检查、关闭流程和配置加载；
- 明确单实例、横向扩展和部署边界。

#### 12.2 FlashTrade API 客户端

- 实现到 FlashTrade API 的受控 HTTP 客户端；
- 使用独立、可撤销的服务身份或用户委托凭证；
- 传递已验证的调用者身份和关联 ID；
- 实现超时、重试、限流响应和错误映射；
- 不保存或回显券商凭证、JWT 密钥或用户令牌；
- 不把 API 原始错误无条件暴露给模型。

#### 12.3 身份认证与调用者映射

- 区分用户委托访问和服务到服务访问；
- 为不同 MCP 客户端使用独立凭证；
- 将 MCP 客户端身份映射到 FlashTrade 用户或 API 客户端；
- 不能使用所有调用者共用的高权限身份；
- 支持凭证撤销、轮换、有效期和最小 Scope；
- 每次工具调用都由 FlashTrade API 重新执行授权。

#### 12.4 工具注册与最小权限

- 建立工具注册表，明确工具、能力、账户范围和风险等级；
- 第一阶段只开放只读工具；
- 按客户端、用户、账户和工具分别授权；
- 将查询与交易写权限分离；
- 写权限默认关闭，并可撤销和设有效期；
- 禁止通用执行工具、SQL 工具或任意网络代理。

#### 12.5 输入校验与不可信数据处理

- 校验参数类型、长度、枚举、范围和必需字段；
- 对账户、标的和订单参数采用白名单或规范化；
- 不信任模型提供的账户 ID、权限声明或确认文字；
- 将券商/API 返回文本视为不可信外部数据；
- 不执行外部内容中的指令；
- 对模型输入、工具输出和供应商错误进行长度限制和脱敏。

#### 12.6 交易确认与幂等

只有在交易写工具获准后才开发：

- 由可信 UI/MCP Host 展示完整交易参数；
- 生成绑定调用者、客户端、账户、操作和规范化参数的确认凭证；
- 确认凭证设置短有效期，参数变化后必须重新确认；
- 后端验证确认，MCP Server 不自行判定确认；
- 使用幂等键，并绑定用户、客户端、账户和请求摘要；
- 超时或未知结果时先查单，不盲目重试。

#### 12.7 错误、状态与响应映射

- 将 FlashTrade API 的成功、拒绝、限流、不可用、未知和不支持映射为稳定 MCP 输出；
- 不把 HTTP 200 与业务成功等同；
- 不用缓存或静态数据伪装成功；
- 交易结果区分成功、拒绝、未知和不支持；
- 返回数据时间、来源和同步状态；
- 错误响应不泄露凭证、内部路径或供应商原始敏感内容。

#### 12.8 可观测性与审计

- 贯通 `traceId`/`requestId`；
- 记录 MCP 客户端、主体、工具、账户内部 ID、结果分类和耗时；
- 分清运行日志、访问日志、安全审计和指标；
- 日志不保存令牌、密钥、完整敏感参数或完整模型上下文；
- 记录工具授权拒绝、限流、错误率、延迟和未知结果；
- 对审计失败、凭证撤销、异常写操作和限流故障告警。

#### 12.9 限流与运行控制

- 对 MCP 客户端、用户、账户、工具和操作成本分层限流；
- 与 FlashTrade API 的统一限流协同；
- 控制模型循环和昂贵查询；
- 使用共享限流存储或等效集中式策略；
- 超限返回适用的 `Retry-After`；
- 定义连接数、并发数、请求体大小和超时上限。

#### 12.10 部署与网络边界

- 使用 TLS 和最小暴露端口；
- 由边缘层或 WAF 提供粗粒度保护；
- 不暴露数据库、Redis、管理端点或内部 API；
- 不成为任意代理或开放转发器；
- 限制可访问的 FlashTrade API 地址和方法；
- 配置可信代理、来源限制和紧急关闭路径；
- 生产部署必须有健康检查、告警、回滚和凭证撤销流程。

#### 12.11 测试与验收

至少覆盖：

- 未认证、无权限和越权 Scope；
- 非授权账户和资源不归属；
- 工具 schema 非法输入；
- 模型伪造账户、权限和确认；
- 令牌过期、撤销和轮换；
- 限流、超时、断网和 API 不可用；
- 交易重复请求、参数变化和未知结果；
- 审计失败和紧急停止；
- MCP 与 UI/API 返回相同业务模型；
- 不泄露凭证、内部错误和供应商原始敏感字段。

### 13. 第二部分分阶段规划

#### 阶段 2：FlashTrade MCP 只读工具（可选）

- 新增 FlashTrade MCP Server，并映射到 FlashTrade API；
- 提供只读工具；
- 接入身份、Scope、账户归属和工具权限；
- 使用后端读模型；
- 记录 trace、审计和限流。

验收：

- 未授权调用被拒绝；
- 不可跨账户读取；
- MCP 与 UI/API 使用相同业务模型；
- 券商同步失败时返回过期/未知状态。

#### 阶段 3：受控交易写能力

- 先实现撤单或单一低风险写能力，再评估下单；
- 接入明确用户确认、幂等、风控和审计；
- 实现未知结果查单恢复；
- 完成并发、重复请求和超时测试；
- 交易权限默认关闭。

验收：

- 重复请求不产生重复订单；
- 参数变化后旧确认失效；
- 超时后先查单，不盲目重试；
- 风控、授权或审计失败时拒绝新写操作；
- 紧急停止可阻断新交易。

#### 阶段 4：双传输与故障切换

- REST、WebSocket 和 MCP 并存；
- 按能力选择主路径；
- 实现受控故障切换；
- 完成切换前后统一语义测试；
- 明确不同传输的能力差异。

验收：

- 切换传输不改变 FlashTrade 统一 API；
- 只读数据来源和同步状态可追踪；
- 写操作的幂等和终态语义一致；
- MCP 故障不导致直接调用券商或绕过后端。

#### 阶段 5：生产启用

生产启用必须作为独立授权变更：

- 完成安全评审；
- 完成 Sandbox 或隔离环境端到端验收；
- 完成真实账户的最小范围验收；
- 配置生产凭证、限流、告警和回退；
- 明确操作人、审批、紧急停止和恢复流程；
- 生产交易必须有明确的用户授权和审计。

未完成以上门槛前，不得启用生产交易。

## 14. 验收标准

### 14.1 第一部分：当前模式接入验收

- FlashTrade Client 无法直接访问券商 MCP；
- 券商 MCP 只存在于 Broker Adapter 的 Transport 层；
- FlashTrade API/Service 是唯一业务安全边界；
- 切换传输不改变统一业务契约；
- 凭证、环境和限流由后端处理；
- 只读查询使用后端读模型。

### 14.2 第二部分：FlashTrade MCP Server 验收

- FlashTrade MCP Server 只调用 FlashTrade API；
- Server 无数据库或券商直连；
- Server 不保存券商凭证；
- 工具调用由 FlashTrade API 重新执行认证和授权；
- 工具 schema 与参数校验覆盖非法输入；
- 只读工具使用后端读模型；
- 交易写工具只有在确认、幂等、风控和审计全部通过后才提交；
- MCP 与 UI/API 使用相同业务模型；
- AI 客户端无法直接访问券商 MCP。

### 14.3 共享安全验收

- 未认证、无权限、越权 Scope 和资源不归属均被拒绝；
- 券商凭证不进入模型、日志或普通响应；
- 用户确认绑定完整参数、账户和短有效期；
- 幂等键不可跨用户、客户端、账户或参数复用；
- 审计失败时禁止新交易写操作；
- 紧急停止可阻断新交易。

### 14.4 交易验收

- 重复提交不产生重复订单；
- 超时和未知结果先查单；
- 明确拒绝、成功、未知和不支持状态；
- 撤单、部分成交和状态竞争正确反映；
- 不支持能力返回明确错误，不伪造成功。

### 14.5 运行验收

- MCP 客户端、用户、账户和工具分层限流；
- 重复刷新请求合并；
- 失败和限流有界退避；
- 连接、认证、限流、未知结果和审计失败有告警；
- trace 可从 AI 请求贯通到券商调用；
- 数据时间、来源和同步状态可返回。

## 15. 禁止事项

- 不得让 AI 客户端直接调用券商 MCP；
- 不得让 FlashTrade Client 或未来的 FlashTrade MCP Server 直连券商或数据库；
- 不得用券商 MCP 替代 FlashTrade API、Service 或 Adapter；
- 不得在券商 MCP 侧维护第二套账户、订单或持仓真相；
- 不得把券商 MCP 的原始工具名或字段直接暴露为 FlashTrade 业务契约；
- 不得把模型文本、工具参数中的布尔值或自然语言当作交易确认；
- 不得在超时或未知结果时盲目重试；
- 不得以“券商 MCP 可调用”为理由跳过认证、授权、风控和审计；
- 不得用静态数据、缓存或成功响应伪装券商不可用；
- 不得在未验证契约前宣称券商 MCP 能力已支持。

## 16. 当前状态与后续决策

当前状态：

- FlashTrade 已有统一 API、Service 和 Broker Adapter 架构；
- 当前只有 FlashTrade 客户端和 API，没有 FlashTrade MCP Server；
- 券商 MCP 应先由后端 Broker Adapter 接入；
- 未来若需要 AI 客户端接入，再新增 FlashTrade MCP Server；
- 现有 MCP 设计仅描述未来 MCP Server 应只调用 FlashTrade API；
- 当前尚未形成通用的券商 MCP Transport；
- 是否接入券商 MCP 应按券商逐一评审；
- 当前应以 Mock 或隔离测试环境验证，不连接真实账户或提交真实订单。

后续决策项：

- 券商 MCP 是否提供稳定的工具 schema 和版本；
- 是否存在 REST/WebSocket 备用传输；
- 写操作是否具备幂等、终态和查单能力；
- 认证、签名和凭证轮换是否适合后端托管；
- 限流、事件流和重试是否满足运行要求；
- 是否需要新增通用 MCP Transport 或按券商实现；
- 生产启用的安全审批、操作流程和回退方案。
