# 券商环境切换与 API 接入设计

> **实现状态说明（2026-12-22）**：全局券商运行配置表和写入口已由 Flyway V035 移除。Tastytrade 的 `MOCK`/`SANDBOX`/`LIVE` 环境及对应 OAuth 凭证由单个券商账户记录控制，不受 Spring Profile 或部署级环境开关限制；账户凭证仍须经后端验证和加密保存。其他券商的账户级环境与凭证流程尚未接入（TODO），只能使用 MOCK。真实 Sandbox/Production 端到端验收尚未完成。

## 1. 目的与边界

定义 FlashTrade 的 Mock、券商 Sandbox 和生产 API 账户路由方式。券商和环境在券商账户创建时确定，账户创建成功后不可修改；Flutter、Web 和获授权 API 客户端始终调用 FlashTrade 后端，不直接访问券商。

## 1.1 统一架构规则（长期目标）

本系统只维护一份交易、持仓、账户、订单和行情领域逻辑。券商和外部环境不是领域分支：

```text
UI / API
  -> FlashTrade 核心服务（唯一业务逻辑）
  -> BrokerClient 统一接口
  -> 具体券商 Adapter 或 Mock Adapter
  -> Trade / Sandbox / Production 数据源
```

### 核心服务禁止事项

核心交易、持仓、同步、下单和展示逻辑不得出现：

- `if (brokerName == "TRADIER")`
- `if (apiEnvironment == "SANDBOX")`
- `if (mode == BrokerMode.MOCK)`
- 根据券商或环境决定是否成交、是否撤单、是否持仓或是否保存数据；
- 根据券商或环境生成不同的本地状态机；
- UI 为测试环境或生产环境维护独立交易逻辑。

允许核心按以下统一能力工作：

- `BrokerPortfolio`
- `BrokerAccountSummary`
- `BrokerOrder`
- `BrokerTrade`
- `MarketData`
- `PlaceOrderResult`
- `BrokerClient` 下的统一下单、改单、撤单、查单和查询接口。

### Adapter 与数据源边界

每个券商实现同一个 `BrokerClient`，负责：

- 封装认证差异；
- 将券商请求参数转换为统一领域请求；
- 将券商响应转换为统一领域响应；
- 选择生产、Sandbox 或 Mock 数据源；
- 处理供应商限流、重试、超时和未知交易结果；
- 不把供应商字段泄漏成核心领域状态；
- 不把环境差异泄漏成核心领域状态。

Mock、Sandbox 和 Production 是同一 Adapter 的外部数据源，不是三套本系统业务代码：

| 数据源 | 用途 | 外部请求 |
|---|---|---|
| Mock | 回归测试、演示、异常场景 | 不调用券商 |
| Sandbox | 虚拟账户和集成验证 | 固定 Sandbox 主机及对应测试凭证 |
| Production | 真实账户交易和数据 | 固定 Production 主机及对应生产凭证 |

Mock 的职责：

- 实现与真实 Adapter 相同的统一契约；
- 支持成功、部分成交、拒绝、撤单、改单、限流、超时和未知结果；
- 不含生产业务分支；
- 不维护一套独立于真实 Adapter 的订单状态机；
- 主要用于后端回归测试、Flutter 回归测试和受控演示；
- 不得被核心逻辑作为“快捷成功”或绕过风控的分支。

环境只在创建券商账户时选择，Adapter 出站时读取账户固定路由：

```text
账户 api_environment
  -> Adapter 解析环境
  -> 选择 Base URL 和凭证
  -> 统一接口调用
  -> 统一 DTO 返回
```

账户创建成功后，不得修改其券商或环境。需要其他券商或环境时，必须创建独立账户记录，并按授权流程绑定用户；不得通过编辑账户或故障回退改变路由。

当前 Tastytrade 已实现按券商账户路由 Sandbox/Production REST 并使用账户级加密 OAuth 凭证，但真实 Sandbox/Production 端到端验收尚未完成。任何部署都能为 Tastytrade 账户选择 `MOCK`、`SANDBOX` 或 `LIVE`；开发/测试部署若保存有效 Production 凭证，同样可能访问真实账户。其他券商仍未接入账户级环境，使用 MOCK。

## 2. 模式模型

| 模式 | 含义 | 对外网络请求 |
|---|---|---|
| `MOCK` | 本地/隔离 Adapter 测试桩；不是模拟交易撮合 | 不调用券商 |
| `SANDBOX` | 券商提供的测试环境；Tastytrade 账户级选项 | 使用该账户的 Sandbox 凭证和固定 Sandbox 主机 |
| `PRODUCTION`（管理端显示 `LIVE`） | 券商生产环境；Tastytrade 账户级选项 | 使用该账户的 Production 凭证和固定 Production 主机 |

## 3. 账户环境与不可变路由

Tastytrade 账户的 `api_environment` 是该账户外部请求的唯一环境依据；不会从全局券商模式、Spring Profile、请求参数或凭证存在与否推断环境。

- 有权限的平台管理员在创建账户时选择券商和环境；账户创建成功后，这两个字段永久固定，即使账户尚未绑定用户或之后解除绑定也不可更改。
- 需要使用另一券商或环境时，创建独立券商账户记录并配置该账户自己的凭证；不得将现有账户切换到 `MOCK`、`SANDBOX`、`LIVE` 或另一家券商。
- 后端先验证 OAuth 凭证，再核对供应商授权账户包含输入的账户号；成功后按账户与环境加密保存。
- 用户交易请求从后端解析出的绑定账户读取环境和凭证；客户端不能在请求中指定环境、账户号或 API URL 来改变路由。
- 账户状态、身份/公司 Scope、资源归属、风控、幂等和审计仍由后端独立校验。环境配置不替代这些授权。
- `LIVE` 在任何部署都可能产生真实交易。开发和测试环境不得存放 Production 凭证；测试使用 mock/test 凭证和隔离账户。
- Tastytrade 以外的券商尚未接入账户级外部环境；这些账户仍限制为 `MOCK`。

## 4. API 地址与凭证

- Tastytrade API 主机和 OAuth 端点由服务端属性固定配置，并按 Sandbox/Production 环境映射；不得接受前端传入 URL，也不得以数据库中的任意 `base_url` 作为网络目标。
- 服务端校验 Tastytrade 主机必须匹配相应官方 HTTPS 地址；配置无效时拒绝该环境，不回退到其他主机。
- 管理 API 不读取或回显 API URL；创建账户时管理端展示服务器支持的环境，编辑账户时券商和环境只读。
- Tastytrade Client Secret 和 OAuth Refresh Token 按券商账户及环境加密存储；Access Token 在服务端短期缓存。秘密不得出现在普通环境参数、API 响应、前端或日志中。
- 需要分别确认各券商的认证、令牌刷新/撤销、账户授权、市场数据权限和 Sandbox 规则。仅有 URL 和 key 不足以完成接入。
- 现有实现已体现券商认证差异，例如 Schwab OAuth 配置、E*TRADE OAuth 1.0a，以及 Tastyworks Session Token；Adapter 应继续封装提供方差异。

## 5. 请求路由

1. 用户请求先由 FlashTrade 后端完成身份、角色/Scope、账户归属、输入、风控和幂等校验。
2. 后端从已授权账户映射取得券商标识；不能信任客户端传入券商模式或目标 API URL。
3. 后端读取账户数据库中的 `api_environment`，并解析该账户、该环境对应的已验证凭证。
4. `MOCK` 路由到本地 Mock 实现；Tastytrade `SANDBOX`/`LIVE` 分别路由到固定 Sandbox/Production 主机。
5. 不同环境使用各自的券商账户和凭证；FlashTrade 按账户隔离业务数据与凭证。生产部署的数据存储须与本地/开发部署分开。Mock 或 Sandbox 故障时不得自动降级/升级到其他环境。

## 6. 交易失败语义

- 写请求超时、断网或响应丢失时，交易结果为未知状态；先查单/对账，不得盲目重复提交。
- 下单、撤单继续使用服务端风控、资源归属检查、幂等键和审计。切换模式不会绕过这些校验。
- Sandbox 的成功响应不是生产订单；UI 和日志必须显示真实环境及数据来源，避免将测试结果误认为真实成交。

## 7. 管理与运维

- 新建账户时管理端展示 `MOCK`、`SANDBOX` 和 `LIVE`，并在创建 `LIVE` 账户时要求显式确认真实账户风险；编辑账户时不提供券商或环境修改功能，也不提供自定义 URL。
- 账户创建记录券商、环境和操作者；之后账户资料更新不得改写券商或环境，凭证轮换仅限同一账户和固定环境。
- 开放 Sandbox 前逐券商完成认证、行情、账户、下单、撤单、查单、限流、超时/未知状态和隔离测试。
- 开放生产前另行完成明确授权、凭证管理、风险审批、操作确认、审计告警、限流、回退和专项验收。
- `MOCK` 账户不执行券商网络调用。Sandbox/Live 请求只有在对应账户凭证有效时才会发出；不要在开发或测试部署配置真实 Production 凭证。

## 8. 当前实现与后续阶段

当前阶段：

- Tastytrade 账户环境由账户记录控制；管理端提供 `MOCK`/`SANDBOX`/`LIVE`，各 Spring Profile 不限制账户环境。
- `LIVE` 使用账户自身经验证的 Production OAuth 凭证；未配置该账户凭证时请求失败，不降级到 Mock 或 Sandbox。
- 其他券商账户仍限制为 `MOCK`，直到其账户级环境和凭证流程完成实现。
- 券商端点由服务端属性提供，数据库 URL 不作为请求目标。

后续顺序：

1. 完成本地 Mock 的 API、Flutter、Web 纵向闭环及验收。
2. 针对选定券商单独评审并实现 Sandbox Adapter，配置隔离的测试账户和固定 Sandbox 端点，逐项验收。
3. 生产凭证和账户级授权准备完成后，按账户配置 `LIVE`；交易写操作继续经过现有服务端风控、确认、幂等及审计流程。

## 9. 验收用例

- `MOCK` 账户不触发外部 API；没有绑定真实环境账户时，应用启动和健康检查不触发 Tastytrade 请求。
- 账户选择 `SANDBOX` 时只使用 Sandbox 主机和该账户 Sandbox 凭证；选择 `LIVE` 时只使用 Production 主机和该账户 Production 凭证。
- Sandbox 凭证不能用于 Live，Live 凭证不能用于 Sandbox；凭证验证必须确认授权账户包含该券商账户号。
- 所有 Spring Profile 下均能读取 Tastytrade 三种可用账户环境；其他未接入券商的外部环境仍被拒绝。
- 客户端传入账户环境、账户号或任意 URL 不能改变后端根据授权绑定和账户记录作出的路由。
- 环境值未知、账户凭证缺失/无效或数据库不可用时，不得按生产模式继续执行或回退到其他环境。
- 越权账户、重复订单、风控拒绝、超时/结果未知等场景，在切换模式前后仍由后端一致处理。
