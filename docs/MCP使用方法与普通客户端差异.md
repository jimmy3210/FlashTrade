# MCP 使用方法与普通客户端差异

## 1. 文档目的

本文说明 MCP 的使用方式、与现有 FlashTrade 普通客户端的区别，以及当前 FlashTrade 如何介入券商 MCP。

本文不代表当前已实现 FlashTrade MCP Server。当前系统只有客户端和 API。

## 2. 普通 FlashTrade 客户端的使用方式

普通客户端包括 Flutter、Web 管理端、其他程序化 API 客户端。

调用链：

```text
Flutter / Web / API 客户端
  -> FlashTrade REST API
  -> FlashTrade Service
  -> Broker Adapter
  -> 券商 API
```

客户端明确调用具体接口，例如：

```text
GET /api/v1/positions
POST /api/v1/orders
GET /api/v1/orders/{id}
```

特点：

- 客户端明确知道 endpoint、HTTP 方法和参数；
- 服务端返回统一 REST JSON；
- UI 负责页面输入、展示、确认和状态反馈；
- 认证、授权、账户归属、风控、幂等和审计由后端完成；
- 适合 App、Web、脚本和其他 API 消费方。

## 3. MCP 的使用方式

MCP 面向支持 MCP 的 AI Host、Agent 或其他 MCP Client。

调用链：

```text
AI Host / MCP Client
  -> MCP initialize
  -> tools/list
  -> tools/call
  -> FlashTrade MCP Server（未来）
  -> FlashTrade API
  -> FlashTrade Service
  -> Broker Adapter
```

MCP 客户端通常分三步：

1. 连接 MCP Server；
2. 调用 `tools/list` 获取可用工具；
3. 根据任务调用 `tools/call`。

例如，工具发现结果可能包含：

```json
{
  "name": "list_positions",
  "description": "查询当前授权账户的持仓",
  "inputSchema": {
    "type": "object",
    "properties": {
      "accountId": {
        "type": "string"
      }
    },
    "required": ["accountId"]
  }
}
```

工具调用可能是：

```json
{
  "name": "list_positions",
  "arguments": {
    "accountId": "account-001"
  }
}
```

FlashTrade MCP Server 最终应把该工具调用映射为 FlashTrade API 请求：

```text
GET /api/v1/portfolio/positions?accountId=account-001
```

MCP 的核心区别是：

> 普通客户端明确调用哪个 API；MCP 客户端先发现有哪些工具，再由 AI 选择工具调用。

## 4. 普通客户端与 MCP 的主要区别

| 项目               | 普通 FlashTrade 客户端 | MCP 客户端                             |
| ------------------ | ---------------------- | -------------------------------------- |
| 调用入口           | REST API               | MCP tools                              |
| 调用方             | App、Web、API 程序     | AI Host、Agent                         |
| 是否知道 endpoint  | 是                     | 通常只知道工具名和 schema              |
| 是否由模型决定调用 | 否                     | 是                                     |
| 参数来源           | 页面、表单或程序       | 模型生成的结构化参数                   |
| 结果展示           | 固定 UI                | AI 解释与结构化工具结果                |
| 用户确认           | 固定 UI 按钮或表单     | 可信 Host 展示确认，不能只靠模型文本   |
| 安全边界           | FlashTrade API         | FlashTrade MCP Server + FlashTrade API |

## 5. MCP 的特别使用方法

### 5.1 先发现工具，再调用工具

MCP Host 通常先调用：

```text
tools/list
```

然后根据工具名称、描述和输入 schema 决定调用哪个工具。

因此，工具定义必须：

- 名称稳定；
- 描述明确；
- 参数结构清晰；
- 只暴露受支持的业务能力；
- 不暴露内部实现、数据库字段或券商原始工具名。

### 5.2 模型不能决定权限

模型可能生成：

```json
{
  "accountId": "其他用户的账户"
}
```

但 FlashTrade 后端仍必须重新验证：

- 调用者身份；
- 用户、角色和 Scope；
- 账户归属；
- 查询或交易权限；
- 请求参数和账户状态。

MCP Server 不能把模型提供的账户 ID、权限声明或确认文字当作授权依据。

### 5.3 交易确认不能由模型自行完成

模型不能通过自然语言宣称：

```text
用户已经确认下单
```

也不能把工具参数中的：

```json
{
  "confirmed": true
}
```

直接作为交易确认。

正确流程：

```text
MCP 工具请求
  -> FlashTrade API 生成交易预览
  -> 可信 UI/MCP Host 展示完整参数
  -> 用户明确确认
  -> 后端生成确认凭证
  -> 提交交易
```

确认凭证应绑定：

- 调用者；
- MCP 客户端；
- 账户；
- 操作类型；
- 完整规范化订单参数；
- 短有效期。

### 5.4 MCP 工具应比 REST API 更有限

MCP 不应提供通用代理工具，例如：

```text
execute_http_request
execute_sql
call_any_broker_api
```

应提供明确的业务工具，例如：

```text
list_positions
list_orders
get_quote
place_order
cancel_order
```

工具越通用，越容易绕过权限、输入校验、审计和风控。

### 5.5 MCP 查询应使用后端读模型

MCP 每次调用不应自动触发券商实时查询。

例如：

```text
list_positions
  -> 查询 FlashTrade 后端持仓快照
  -> 返回数据时间、来源和同步状态
```

券商刷新应由后端异步同步、合并请求和限流控制，而不是由模型循环触发。

## 6. 当前 FlashTrade 如何使用券商 MCP

当前系统没有 FlashTrade MCP Server，只有客户端和 API。

因此当前模式是：

```text
FlashTrade 客户端
  -> FlashTrade API
  -> FlashTrade Service
  -> Broker Adapter
  -> Broker MCP Transport
  -> 券商 MCP Service
```

当前模式的关键规则：

- FlashTrade 客户端不能直接调用券商 MCP；
- 券商 MCP Service 只能由后端 Adapter 调用；
- 券商 MCP 的凭证只由后端保存和使用；
- Adapter 将券商 MCP 的工具返回映射为 FlashTrade 统一领域模型；
- 认证、授权、账户归属、风控、幂等和审计由 FlashTrade 后端完成；
- MCP Transport 只负责协议转换，不实现业务授权或交易风控。

## 7. 未来 FlashTrade MCP Server 的使用方式

未来若需要 AI 客户端直接使用 FlashTrade，才应新增 FlashTrade MCP Server：

```text
AI Host / MCP Client
  -> FlashTrade MCP Server
  -> FlashTrade API
  -> FlashTrade Service
  -> Broker Adapter
  -> 券商 MCP Service
```

该 Server 的职责是：

- 注册和暴露审核后的工具；
- 校验工具输入；
- 传递已验证的调用者身份；
- 调用 FlashTrade API；
- 映射 API 响应为稳定 MCP 输出；
- 记录 trace、审计和限流。

该 Server 不负责：

- 直接访问券商 MCP；
- 直接访问数据库；
- 保存券商凭证；
- 重复实现交易风控、账户授权或审计；
- 根据模型文本判断交易确认。

## 8. MCP 如何辅助 FlashTrade 系统

MCP 不会自动增加券商数据、交易能力、风控或智能决策。它提供的是一种标准化工具调用方式，让 AI 在授权范围内调用 FlashTrade 已有业务能力。

### 8.1 券商 MCP：辅助后端连接券商

券商提供 MCP Service 时，可由 FlashTrade 后端的 Broker Adapter 调用：

```text
FlashTrade API
  -> Broker Adapter
  -> 券商 MCP Transport
  -> 券商 MCP Service
```

潜在价值：

- 如果券商 MCP 提供稳定且完整的接口，可作为 REST/WebSocket 之外的一种接入方式；
- Adapter 可统一转换其工具参数和返回值，避免券商差异泄漏到客户端；
- 可复用 FlashTrade 现有的账户授权、风控、幂等、订单状态和审计流程。

但采用 MCP 不必然优于直接使用券商 REST/WebSocket API。应先比较契约稳定性、认证、限流、错误语义、幂等、订单终态、运行可观测性和备用方案；若 MCP 没有明显优势，不必仅为采用 MCP 而改变现有接入方式。

### 8.2 FlashTrade MCP：未来辅助 AI 使用系统

未来若实现 FlashTrade MCP Server，AI 助手可以通过它调用 FlashTrade API 的授权能力。例如用户可以询问：

- “汇总当前持仓，并标出数据更新时间和过期状态。”
- “列出今天尚未完成的订单。”
- “按我设定的条件筛选持仓，并说明筛选依据。”

AI 可以查询已授权的数据、整理结果、解释状态或生成待确认的操作预览。账户权限、数据权威性、风控与交易结果仍由 FlashTrade 后端确定。

### 8.3 面向用户的实际价值

普通用户不需要理解 MCP、工具发现或工具调用协议。若产品提供 AI 能力，用户仍通过熟悉的客户端、聊天或语音入口使用；MCP 在 AI 与 FlashTrade API 之间工作。

建议的用户体验：

```text
用户提出问题或操作意图
  -> AI 将意图转成结构化请求
  -> FlashTrade API 验证身份、账户范围和业务规则
  -> 查询时返回权威读模型，写操作时生成待确认预览
  -> 用户通过可信界面确认高风险操作
  -> 后端提交并核对结果
```

AI 适合辅助自然语言输入、跨步骤查询、信息汇总和操作预览；不应隐藏账户、数量、价格、风险提示或结果状态。传统页面仍应保留，作为明确、可核对的主操作界面。

### 8.4 MCP 的边界

- MCP 是工具连接协议，不是 AI 模型、券商 API 或业务服务；
- 券商 MCP 解决后端如何访问券商能力，不直接带来面向用户的 AI 助手；
- FlashTrade MCP Server 解决 AI 如何发现并调用 FlashTrade 工具，不替代 FlashTrade API；
- AI 负责理解和表达，不能成为授权、风控、确认或交易结果的权威来源；
- 任何调用仍须经过 FlashTrade API/Service 的认证、授权、账户归属、风控、幂等和审计。

### 8.5 推荐落地顺序

1. 按券商评估 MCP 与 REST/WebSocket 的能力、契约、安全和运行差异；
2. 若决定采用券商 MCP，先在 Adapter 内接入已核实的只读能力；
3. 通过 Mock/隔离环境验证映射、授权、限流、过期数据和故障语义；
4. 若产品确有自然语言交互需求，再独立规划 FlashTrade MCP Server；
5. FlashTrade MCP Server 先开放只读工具；交易写能力须另行完成确认、幂等、风控和安全验收。

目前 FlashTrade 没有 MCP Server，也没有因此具备 AI 助手能力；以上 AI 使用场景均为未来规划。

## 9. 最简单的理解

普通客户端：

> “我明确调用哪个 REST API。”

MCP 客户端：

> “AI 先查看有哪些工具，再选择工具调用。”

无论使用普通客户端还是 MCP，最终都应由 FlashTrade API 和 Service 完成业务、安全和审计控制。

当前阶段，券商 MCP 只能作为 FlashTrade 后端 Broker Adapter 的下游传输；未来的 FlashTrade MCP Server 不能替代 FlashTrade API。
