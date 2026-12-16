# FlashTrade 阶段 0：现状核验与差距追踪

**核验日期**：2026-12-16
**状态**：进行中；角色/Scope 基线已由用户确认，阶段 1/2 的公司 Scope 首个后端切片已实现并通过定向测试；V045/V046 日志及公司业务数据保留已在代码中实现，完整资源矩阵、隔离数据库迁移证据、交易闭环、法规/调查保留和备份轮换仍待落实。
**依据**：[全栈产品化开发计划](./FlashTrade全栈产品化实施计划.md) 阶段 0；本清单描述当前工作区证据，不代表部署环境或真实账户已验收。

## 1. 范围边界

- 当前在本地/隔离环境使用券商 API Mock 作为下游测试桩；不连接真实券商 API、真实账户或生产数据。正常业务服务仍处理认证、账户授权、风控、幂等、订单记录和 Adapter 路由。
- `BrokerMode.MOCK` 表示券商 API 测试替身，不是模拟交易引擎：不提供虚拟资金账本、撮合成交或完整持仓演算。需要面向用户的模拟交易时，应另行设计和开发；不可把 API Mock 验收当作模拟交易或真实交易验收。
- 生产 profile 固定 `MOCK` 只用于禁止真实外部券商调用和隔离业务流程验证；使用该配置的部署不代表已具备生产交易能力，也不代表已完成真实服务器验收。券商账户凭证、密码及 Token 由后端配置/Secret 管理，不下发客户端。
- 用户此前确定的券商顺序保留在全栈计划的阶段 8：Tastytrade、Binance、Schwab、E*TRADE、Tastyworks。它不改变阶段 0–7 的项目依赖顺序，也不授权启用真实 API。
- 下表“已实现”仅表示在代码中找到实现；未通过相应集成/安全验收的能力标为“部分”或“未验证”。

## 2. 功能追踪基线

| 功能域 | 当前证据 | 状态与差距 |
|---|---|---|
| 认证与会话 | API 提供 JSON 客户端登录/刷新/登出及 Web Cookie 登录/刷新/登出；Flutter 使用 JSON 令牌对，Web 使用 HttpOnly Refresh Cookie | **部分**。Flutter 使用模拟 HTTP Adapter 验证登录、401 刷新、令牌对轮换、读取重试及登出；API 使用 MockMvc 验证 JSON 与 Web 会话流程、旧令牌重用拒绝、CSRF 失败、Cookie 属性和登出撤销。Redis、用户库和凭证认证仍为测试替身；真实 DB/Redis 部署端到端仍未验收。 |
| 用户、券商账户与授权 | API 有用户及账户管理、绑定端点；V28 增加 `users.company_id`，V41 新增账户 `company_id` 迁移 | **部分/未验收**。用户与账户分别创建；账户归属公司并可未绑定，唯一绑定页只允许同公司用户和账户建立 1:1 当前关系。V41 尚未在目标数据库执行，API/Web 回归仍待验收；旧数据库仍以账户归属用户推导公司 Scope，不能将新模型描述为已部署能力。所有跨公司访问仍须后端拒绝；Tastytrade 账户环境与部署准入独立。 |
| 报价与搜索 | API 有股票搜索端点及市场数据服务；Flutter 搜索走 API Provider | **部分**。可确认股票搜索代码存在；未确认有完整、端到端可用的报价查询契约。Flutter Dashboard 底部指数显示固定值，买卖价等字段仍为空/占位。 |
| Watchlist | API 有按当前用户查询、添加、删除；数据使用用户 ID 持久化 | **部分**。Flutter 已实现查询/添加/搜索选择，但未见页面调用删除操作；远端券商 Watchlist 同步不等于本地列表闭环已验收。 |
| 下单、订单与成交 | API 有下单、撤单、订单状态查询和订单/成交查询；请求有 `clientOrderId`；V27 增加本地唯一索引；Tastytrade BrokerClient 的 Mock 分支可作为下游 API 测试桩 | **部分**。业务服务会照常执行，但券商测试桩返回的 `PENDING`/进程内订单不代表模拟成交或交易账本。Redis `SUBMITTING` 协调和本地成功订单持久化已有代码，但券商调用前没有持久化订单意图；调用异常后的 `UNKNOWN` 状态及恢复/对账路径尚未形成可验证闭环。Flutter 下单 UI 未提交 TIF。 |
| 持仓与账户摘要 | API 提供持仓、订单、成交及资产视图读取；Flutter 页面和 Dashboard Provider 存在 | **部分**。现金/购买力当前显示未提供；Dashboard 与 Portfolio 汇总一致性未联调。 |
| Web 管理工作流 | Web 有登录、用户/账户管理、订单/持仓/审计页面；风控变更和清仓操作处于禁用状态 | **部分**。页面/调用存在不代表服务端 Scope、审计持久性已验收；用户及账户列表当前为客户端分页。 |
| 风控与高风险操作 | API 有管理员风控查询；状态变更在账户 Scope 能力补齐前拒绝，清仓明确暂停 | **安全失败/未完成**。不能在缺少服务端账户范围授权和结果核验时开放写操作。 |
| 主题与偏好 | Flutter 当前固定深色主题 | **首发沿用现状**。主题系统、节日皮肤和跨设备偏好同步已确认延期。 |
| Mock 内部链路与隔离测试 | `BrokerMode.MOCK` 下四个券商 Adapter 经 `FlashTradeMockClient` 调用独立 HTTP `flash-trade-mock`；覆盖持仓、订单、成交、自选股及订单操作 | **部分**。API 与 Mock 的 HTTP 调用、连接失败/非 2xx 映射及 Mock 控制器生命周期有隔离测试；Compose 为 API 配置 Mock 服务地址和健康依赖。仍未做真实容器端到端联调；`X-Mock-Scenario` Header 尚未由 API 转发。订单写状态仅在 Mock 进程内按账户保存，重启即清除；持仓/成交不随订单变化，也不构成资金账本、撮合或模拟成交。API 的认证、账户授权和风控仍负责拒绝不合法操作；模拟交易引擎仍未实现。 |
| 数据库与迁移 | 仓库含 V1–V28 Flyway 脚本；V28 新增用户公司归属和账户 Scope 内部主键 | **未验证部署状态**。本次没有连接数据库；未核实 V28 或目标环境已应用迁移、运行时 schema、新库安装或历史版本升级结果。 |
| 运行与 CI | 仓库有 API、Mock、Flutter、Web 的 CI 工作流及容器配置 | **部分**。本地没有执行完整 CI；Web 构建会复制静态资源到 API 目录，本次为避免覆盖工作区现有静态资源未运行构建。 |

### 2.1 Must 流程追踪矩阵（初始基线）

“当前证据”只表示仓库中找到对应实现；矩阵中的未验收项必须在对应阶段以隔离测试补证。角色/Scope 以阶段 1 的冻结矩阵为准，所有目标账户归属由后端从已认证身份解析。

| ID / Must 流程 | 角色与 Scope | 页面/状态 | API / Service / Adapter | DB / 缓存 | 验收缺口与阶段归属 | 实现归属 |
|---|---|---|---|---|---|---|
| AUTH-01 登录、会话恢复/失效、登出 | 未认证登录；刷新时轮换令牌；登出时校验 Refresh Token 与当前 Access Token 的主体一致 | Flutter JSON 登录及令牌存储；Web 内存 Access Token、HttpOnly Refresh Cookie、CSRF 与路由守卫 | JSON `/api/v1/auth/{login,refresh,me,logout}`；Web `/api/v1/auth/web/{csrf,login,refresh,logout}`；`AuthService`、JWT/Redis | `users`、会话/Redis | `AuthSessionIntegrationTest` 覆盖 JSON 与 Web 登录/刷新、缺失/无效 CSRF、缺少 Cookie、旧 Refresh Token 重用拒绝、登出撤销令牌与 Cookie 清除；使用内存 Redis 替身及 mock 用户库/认证管理器。真实 DB/Redis 及部署端到端仍未验收。阶段 2、4 | API + Flutter + Web |
| ACCT-01 当前授权账户、余额/购买力、持仓摘要 | 已认证用户；公司/租户、用户、账户 Scope 待阶段 1 冻结并由后端校验 | Flutter Dashboard、Portfolio；Web 持仓监控 | `/api/v1/trade/current-account`、`/api/v1/portfolio/{positions,asset-view}`；`PortfolioService`、Broker Adapter | `t_broker_account`、`positions`；余额/购买力来源待确认 | 当前账户归属尚未证明覆盖所有端点；现金/购买力未提供，Dashboard 汇总未联调。阶段 1–4 | API + Flutter + Web |
| MKT-01 标的搜索、行情与不可用/过期反馈 | 已认证用户；不信任客户端传入账户/Scope | Flutter 行情、搜索；Web 无首发行情管理要求 | `/api/v1/stocks/search`；`StockController`、`MarketDataService`、Mock/Adapter | `t_stock`、Mock 数据 | 搜索存在，完整报价契约、数据时间和失败/过期状态未验收；Dashboard 有固定指数值。阶段 1、3–4 | API + Mock + Flutter |
| WAT-01 自选列表查看、添加、删除 | 当前用户拥有其列表；所有权须由服务端确定 | Flutter Watchlist 查看、添加；删除入口未见 | `/api/v1/watchlist` GET/POST、`/api/v1/watchlist/{symbol}` DELETE；`WatchlistService` | `watchlists` | Flutter 删除流程未验收；验证跨用户读写拒绝、重复添加和错误状态。阶段 2–4 | API + Flutter |
| ORD-01 订单预览/确认、下单、撤单、结果未知 | 已认证用户 + 公司/用户/账户 Scope、绑定账户、风控和订单状态 | Flutter 下单、订单列表/详情；危险写操作需确认 | `/api/v1/trade/order` POST/DELETE、订单状态查询；`TradeExecutionService`、风险服务、Broker Adapter 测试桩 | `orders`、`trades`、Redis 协调、幂等键 | Broker API Mock 仅替代下游券商响应，业务逻辑仍须运行；其 `PENDING` 不能作为模拟成交。服务层测试验证未知异常后保留 `SUBMITTING` 幂等闸，不重调券商；API 仍将券商异常映射为通用 `503`，显式 `UNKNOWN`、调用前意图及对账恢复未闭环。模拟撮合另行开发。阶段 1–4 | API + Mock + Flutter |
| ORD-02 订单/成交历史及持仓查询 | 用户只能查看授权账户范围 | Flutter 订单/持仓；Web 订单/持仓监控 | `/api/v1/orders`、`/api/v1/trades`、`/api/v1/portfolio/positions`；`PortfolioController`/`PortfolioService` | `orders`、`trades`、`positions` | 分页、筛选、账户切换、端到端归属及结果未知呈现未完成验收。阶段 1–4 | API + Flutter + Web |
| ADM-01 管理员认证、用户/公司/账户管理与绑定 | 平台管理员跨公司；历史 `ROLE_ADMIN` 只作为有明确公司 Scope 的公司管理员；默认拒绝 | Web 用户、公司、券商账户及绑定页面；无权/失败状态 | `/users/**`、`/admin/broker-accounts/**`、`/api/v1/admin/companies/**`；相应管理服务 | V28：`users.company_id`；V41：`t_broker_account.company_id`；V40 移除未使用的 `t_user_scope` | 用户与账户分别创建；账户只归属公司，不在创建时绑定用户；绑定页是唯一修改当前绑定的入口。V41 将旧账户所有者公司归属回填并移除账户 `user_id`。迁移与 API/UI 验证完成后更新本行状态。阶段 1–2 | API + Web |
| ADM-02 订单/持仓/审计监控与安全失败的风控入口 | 公司管理员按公司；风控操作员按显式账户且只读；审计员按显式资源只读 | Web 监控、审计；风控写入口保持拒绝 | `/admin/orders/**`、`/admin/audit/**`、`/admin/risk/**`、管理员 `/positions` | 订单/持仓、V19 审计日志表；V40 移除旧 Scope 表和旧日志表；V045 日志保留 | V045 日志保留只落实数据库审计日志归档/删除，不等同于管理 API 的公司级授权或系统事件隔离；公司数据 Scope、账户显式授权及审计访问范围仍需逐端点验收。风控写操作继续拒绝；旧字符串授权不生效。阶段 1–2 | API + Web |
| BROKER-MOCK-01 Mock 内部业务链路测试 | 仅隔离测试用户/账户；禁止真实券商调用 | Flutter/Web 请求经 FlashTrade 业务服务 | BrokerClient 测试分支或独立 `flash-trade-mock` 测试服务 | 业务订单按系统规则记录；测试桩不是账户账本 | 验证标准请求校验、券商路由、成功/失败响应和错误处理；认证、账户 Scope、风控由 API 后端负责，不能据此宣称有虚拟资金、撮合、成交或持仓模拟。阶段 2–4 | API + Mock + 客户端 |
| DATA-01 新库初始化与既有版本升级 | 仅隔离测试数据库 | 无直接 UI | Flyway V1–V46、实体及 Repository | MySQL/Flyway；目标环境迁移历史未知 | V045 日志归档清理、V046 公司业务数据期限已在工作区实现；未连接目标 DB。须在隔离 MySQL 验证新建/升级、到期删除边界和关联完整性，并由法务/运维确认法律保留、备份和副本周期。负责人：后端开发 + 运维 + 产品。阶段 1–3 | API + 运维 + 产品 |

### 2.1.1 Mock 测试与模拟交易边界

| 组件 | 职责 | 数据所有权与禁止事项 |
|---|---|---|
| `BrokerMode.MOCK` / API 内 BrokerClient Mock 分支 | 在隔离环境替代下游券商 API 响应；让 FlashTrade 的认证、账户授权、风控、幂等、订单服务继续执行，验证业务链路 | 不拥有模拟账户、资金、撮合或持仓账本；产生的 Adapter 响应不能当作模拟成交 |
| 独立 `flash-trade-mock` | 通过统一内部请求验证校验、券商路由及下游成功/失败处理；通用校验和响应由共享类实现 | 不复刻完整供应商 wire API，不连接 API 业务数据库，不保存真实券商凭证，不作为账户/订单/成交的权威来源 |
| API 内行情 Mock 端点/推送 | 提供行情接口和推送测试数据 | 不处理账户资金、下单撮合或交易持仓 |
| 未来模拟交易引擎（未实现） | 独立负责模拟账户、资金账本、撮合、成交、费用和持仓演算 | 使用独立服务/配置/持久化边界；不得复用 `BrokerMode.MOCK`、`flash-trade-mock` 的测试状态或券商凭证，也不得调用真实券商 Adapter |

业务链路测试时，`TradeExecutionService` 可以把业务订单写入隔离测试数据库；这属于被测业务服务的测试数据，不是模拟交易账本。模拟交易引擎实现前，不把测试桩的 `PENDING` 或静态 `FILLED` 响应解释为用户模拟成交。

### 2.2 阶段 1 已确认的授权基线

| 角色 | 首发授权范围 |
|---|---|
| `ROLE_SUPER_ADMIN` | 唯一跨公司平台角色；可查看系统级日志 |
| `ROLE_COMPANY_ADMIN` | 仅限明确归属公司；历史 `ROLE_ADMIN` 仅作此角色兼容，不自动提升为平台管理员；无公司 Scope 默认拒绝 |
| `ROLE_RISK_OPERATOR` | 显式账户授权的只读监控；本阶段所有风控写操作保持拒绝 |
| `ROLE_AUDITOR` | 显式授权资源关联的审计日志只读；系统级日志仅平台管理员可见 |
| `ROLE_TRADER` / `ROLE_VIEWER` | 保持用户自身数据范围，不获得管理端跨用户访问 |

公司模型采用单公司用户，账户通过必填 `t_broker_account.company_id` 获得租户 Scope；用户和账户可以分别创建并保持未绑定。`t_group` 暂不作为授权来源，风险/审计账户授权按内部券商账户主键解析。V28 曾新增 `users.company_id` 和内部账户 Scope 主键；V40 移除了没有运行时代码调用方的 `t_user_scope`，细粒度账户 Scope 仍未实现。V41 设计要求验证现存账户可通过旧所有者映射到有效公司、且既有绑定两端公司一致后才回填；迁移尚未验证完成前，既有实现仍按旧模型运行。V34 的用户公司非空约束及 V39 当前绑定唯一约束已应用；未映射历史数据修复页面/API 已移除。此基线与逐资源策略见[全栈计划 4.1.1](./FlashTrade全栈产品化实施计划.md)；记录契约不代表完整租户授权已落实。

V38 曾规定每个交易用户跨所有券商最多归属一条 `t_broker_account` 记录；V41 取消该账户所有者约束并将账户归属改为公司。用户与账户的当前 1:1 绑定由 `t_user_broker_account_binding` 的用户主键及账户唯一约束执行，未绑定账户仍保留公司 Scope。

## 3. 当前阻塞项与阶段归属

1. **范围/契约冻结（阶段 0–1）**
   - 已冻结 API 响应为 `code/message/data`，稳定业务码、HTTP 映射及协调迁移策略由阶段 1 确认；后端、Flutter 与 Web 已完成代码迁移，完整 API 回归及已部署调用方升级验收仍待完成。
   - 用户已确认角色与 Scope 基线：`ROLE_SUPER_ADMIN` 跨公司；`ROLE_ADMIN` 仅可作为有公司 Scope 的公司管理员；用户单公司归属，账户独立归属公司，绑定双方必须同公司，组不参与授权；风控操作员只读、审计员只读显式授权资源日志。公司/用户归属在创建时指定，绑定入口校验公司一致；未映射历史数据映射功能不再属于产品范围。
   - 已确认首发按现有 Must/Should/Later 执行；外部 API 客户端凭证按阶段 8 评估。
   - 已确认 Flutter 首发沿用现有深色主题，主题系统/节日皮肤延期；跨设备偏好同步延期，本地偏好不新增后端字段。

2. **安全基线（阶段 2）**
   - 公司 Scope 后端首批切片：V28 新增用户公司归属及内部账户 Scope 主键；V34 在隔离 MySQL 成功执行，强制用户公司非空并限制当前账户唯一绑定。公司列表/详情、用户列表/详情、账户列表/详情/当前绑定按 Scope 过滤；账户写入校验目标用户有有效公司。用户/账户所有写操作和其他管理/持仓/FIX 管理端点暂限平台管理员；MVC 验证读写路由角色边界，账户归属和 Seed 定向测试共 30 项通过。完整资源矩阵仍待实现。
   - 已新增共享 `ClientIpResolver`：仅当连接对端命中显式配置的可信代理 CIDR 时，才从 `X-Forwarded-For` 由右向左解析；默认不信任转发头，异常/歧义链回退到连接对端。认证限流和 API 审计共用该解析器。生产代理 CIDR 尚须由部署负责人配置并验证。
   - `RequestTracingFilter` 已拒绝不符合长度/字符白名单的客户端 `X-Trace-Id`，无效值改为服务端生成，并先于 Spring Security 执行；Security 401/403 与全局业务异常响应在响应头和错误体中使用同一 trace ID，缺少 MDC 时生成安全 ID。8 项定向测试通过。
   - `UNKNOWN` 订单状态和异常后查单/对账路径尚未闭环；当前不得因结果未知自动重放。
   - Flutter Dio 对可刷新的 401 轮换令牌后，仅自动重试 GET、HEAD、OPTIONS；并发刷新共用一次请求，订单等写请求不自动重放。拦截器测试覆盖安全读取重试、重试后仍 401 的限次处理、并发刷新、刷新失败/缺少刷新令牌时的清凭证与原错误保留，以及订单 POST 不重放。
   - Refresh Token 成功刷新后，API 现在返回新的 Access/Refresh Token 对并撤销旧 Refresh Token；Flutter 拦截器保存新令牌对，避免后续请求继续使用已撤销的 Refresh Token。
   - API 的 `JwtTokenProvider` 为每个 JWT 增加唯一 `jti`；会话集成测试发现同一秒内为同一用户签发的令牌原本可能完全相同，导致刷新返回的 Refresh Token 已被旧令牌黑名单命中。新增 `AuthSessionIntegrationTest` 覆盖该轮换路径及旧令牌拒绝。
   - Flutter 登出会调用 `/api/v1/auth/logout` 并提交当前 Refresh Token；本地凭证在请求完成或 Dio 失败后都会清除，远端撤销未确认时通过本地化提示告知用户。API 仍兼容不带请求体的旧客户端；有效 Refresh Token 必须与当前 Access Token 属于同一主体，其他主体的 Refresh Token 不会被撤销。
   - `MOCK` 默认配置已存在，但阶段 0–7 的外部 API 总开关还需要部署级不可覆盖的验证，不能仅依赖默认配置。
   - 本地开发配置存在便于开发的默认凭证；需在隔离环境规范中处理，并确保不复用到生产。
   - Web 管理端已迁移到独立 Cookie 会话接口：Refresh Token 仅通过 `HttpOnly; SameSite=Strict` Cookie 传输，生产启用 `Secure`；CSRF Cookie 与请求头校验覆盖 Web 登录/刷新/登出。Access Token 仅保存在内存中；安全写请求不会因 401 自动重放。Flutter 原 JSON 令牌契约保持兼容。MockMvc 已覆盖 Cookie 轮换、缺失 Refresh Cookie、旧 Cookie 重用、CSRF 拒绝及登出撤销；真实 DB/Redis 与部署端到端仍未验收。
   - 后端 `dto.common.ApiResponse`、`dto.ApiResponse`、全局异常、Spring Security 与 FIX Gateway 错误出口已迁移到 `code/message/data`；校验错误按稳定字段码写入 `data.fieldErrors`，并保留响应头/体一致的 trace ID。Flutter Dio 与 Web Axios 已解包成功数据并解析稳定错误码。响应相关定向测试及本轮 API 全量 166 项回归通过；已部署调用方升级尚未验收。
   - 已移除 Controller 重复输出的登录用户名、IP 和原始异常堆栈；认证服务常规日志不再记录用户名、IP、密码长度或异常消息。结构化登录审计仍由审计流程单独记录，须按其访问控制和保留策略管理。
   - 已移除 Flutter 登录/持仓仓库对凭证、令牌、响应体和异常响应的日志输出；网络拦截器仅保留方法、路径、HTTP 状态和错误类型，未记录请求/响应体或请求头。

3. **工具链与验证**
   - API `mvn test`：本轮实际 166 项，0 失败、0 错误、0 跳过；包括 `AuthSessionIntegrationTest` 的 3 项 MockMvc 集成测试。其 Redis、用户库和凭证认证由测试替身提供，不等同于真实 DB/Redis 部署环境验收。
   - Tastytrade 适配器相关测试：5 项通过；Mock 服务 `mvn test`：4 项通过。
   - Flutter `flutter analyze` 无问题；本轮 `flutter test test/features/auth/providers/auth_provider_test.dart`：4 项通过，覆盖模拟 HTTP 登录、刷新、读取重试及登出使用轮换后的令牌对。该模拟链路不覆盖 API 服务端端到端、交易及账户闭环。
   - Web 没有页面级测试脚本；本轮 `npm run typecheck` 与 `npx vite build --outDir <临时目录>` 通过。未运行会复制构建产物的 `npm run build`，以避免覆盖工作区中已有的未跟踪 API 静态资源。

## 4. 首发决策状态

| 决策 | 当前建议/默认 | 状态 |
|---|---|---|
| 首发 Must/Should/Later 范围 | 按全栈计划现有优先级执行 | 已确认（2026-11-20） |
| API 成功/错误响应契约 | `code/message/data`；稳定业务码、独立 HTTP 状态；错误 `data.fieldErrors/traceId` | 业务码注册表、HTTP 映射及协调策略已冻结；后端、Flutter、Web 已迁移并通过定向验证；全量 API 回归已通过，已部署调用方升级仍待验收 |
| 管理员与公司 Scope | 首发公司/租户 Scope；平台管理员跨公司、公司管理员限分配公司、风控操作员限分配账户、审计员只读限授权范围 | Scope 基线已确认；逐端点矩阵阶段 1 冻结 |
| 外部 API 客户端 | 不纳入首发，阶段 8 单独评估 | 已确认（2026-11-20） |
| Flutter 主题范围 | 首发沿用现有深色主题；主题系统和节日皮肤延期 | 已确认（2026-11-20） |
| 数据保留周期及现有 DB 迁移状态 | 产品已确认数据库日志分类期限及公司业务数据 90/120/180 天策略；法规/调查保留、备份期限和目标 DB 迁移只在隔离环境验证 | 策略代码已实现；目标数据库未连接/未迁移，法规及备份边界待确认 |

## 5. 已执行验证

| 模块 | 命令/结果 | 限制 |
|---|---|---|
| API | `mvn -Dtest=TastytradeBrokerClientTest,TastytradeRestClientTest,TastytradeMapperTest test`：5 项通过 | 仅券商适配器定向测试 |
| API | `mvn test`：166 项，0 失败、0 错误，0 跳过 | 当前单元/切片套件通过；不等同于真实数据库、端到端会话或券商集成验收 |
| API | `mvn -Dtest=RequestTracingFilterTest test`：2 项通过 | 仅验证可信 trace ID 白名单及无效值替换 |
| API | 响应契约、Security 与 trace 定向测试：10 项通过；`AuthControllerTest`：7 项通过；全量 API 测试：166 项通过 | 不等同于端到端或真实数据库/券商集成验收 |
| Mock | `mvn test`：4 项通过 | 当前测试主要覆盖静态查询和简单下单响应 |
| Flutter | `flutter analyze`：无问题；`flutter test`：14 项通过 | 不代表端到端验收 |
| Web | `npm run typecheck` 和临时输出目录的 Vite 构建：通过 | 未运行会复制静态资源的 npm build 脚本 |

## 6. 综合进度清单

本清单区分“代码已实现”、定向测试已通过和部署/端到端验收已通过。复选框表示工作区证据或测试已落实，不表示真实账户、生产数据库或生产券商环境已验收。

### 6.1 API / 后端

- [x] Spring Boot 3.5.x、Java 21、Maven 项目骨架可用。
- [x] Spring Security、JWT JSON 登录、刷新和登出接口存在。
- [x] Web Cookie 登录、刷新、登出接口存在；Refresh Cookie 为 HttpOnly，刷新时轮换。
- [x] Access Token 仅保存在前端内存或 Flutter Secure Storage，不写入普通日志。
- [x] JWT 增加唯一 `jti`，旧 Refresh/会话令牌可被拒绝。
- [x] 统一 `code/message/data` 响应契约已进入成功响应、异常响应和安全响应出口。
- [x] 稳定业务码、字段校验错误和服务端 trace ID 已有实现与定向测试。
- [x] 登录限流使用共享可信代理 IP 解析器，不默认信任任意转发头。
- [x] 请求 trace ID 校验、服务端替换及响应头/体一致性已有实现。
- [x] 认证和令牌常规日志已脱敏，未记录用户名、IP、令牌、密码长度或原始异常堆栈。
- [x] 用户、公司、券商账户、绑定和 Scope 实体/服务入口已实现。
- [x] V27 订单幂等键迁移脚本已存在。
- [x] V28 公司归属和账户 Scope 内部主键迁移脚本已存在。
- [x] 公司列表/详情按平台管理员或公司 Scope 查询。
- [x] 用户列表/详情按用户公司归属过滤，跨公司详情按拒绝/未找到语义处理。
- [x] 券商账户列表/详情/用户当前绑定按账户所属公司 Scope 过滤；当前绑定由独立绑定表表达。
- [x] 风控状态写操作和清仓写操作在账户 Scope 能力补齐前保持拒绝。
- [x] FIX Gateway、STOMP WebSocket、审计、健康检查和 Actuator 基础结构已存在。
- [x] E\*TRADE、Schwab、Tastytrade、Tastyworks Adapter 和映射代码已存在。
- [x] API 定向单元、Controller、Security、Trace、Scope 和券商适配器测试已编写并执行过。
- [x] API 全量测试已在当前工作区重新执行：166 项通过，0 失败、0 错误、0 跳过。
- [x] 在隔离可丢弃 MySQL 数据库 `flash_trade_migration_test` 验证 V1–V28 新建库迁移：30 条记录全部成功，当前到 V28，0 条失败。
- [x] V40 前的隔离库快照已验证 V28 字段 `users.company_id` 和 `t_user_scope.target_broker_account_id` 存在；当时共 38 张表。
- [x] 本地开发库已应用 V40 空表清理迁移；清理前目标表合计 0 行，V40 后核实旧表和过期预览事件均已移除，`t_broker_account_permission` 保留待决策。
- [ ] 在隔离可丢弃 MySQL 验证既有版本升级迁移和数据兼容。
- [ ] 确认目标环境实际 Flyway 历史、运行时 schema 与实体一致。
- [ ] 历史 `ROLE_ADMIN` 和缺失公司归属的回填/拒绝策略实际落地并验收。
- [ ] 历史 `target_account_id` 字符串 Scope 映射到内部账户主键并验收。
- [ ] 公司管理员的新建用户、编辑用户、停用、改密、账户绑定和跨公司拒绝完整验收。
- [ ] 公司级订单、持仓、审计、风险、FIX 和系统日志逐端点 Scope 验收。
- [ ] 真实 MySQL + Redis 部署端到端验证登录、刷新、撤销、限流和并发刷新。
- [ ] 部署级可信代理 CIDR、Cookie Secure、CSRF 和 CORS 配置验收。
- [ ] 外部 API 总开关在生产配置中不可覆盖为 LIVE，并验证 Mock 不可用时安全失败。
- [x] 产品已确认数据库日志分类策略与公司业务数据 90/120/180 天配置；参见 [数据保留实现说明](./Web管理端产品功能页面与数据库设计.md#53-数据保留期限与定期清理)。
- [ ] 在隔离 MySQL 验证 V045/V046 迁移、删除边界和外键完整性；确认适用法规/调查保留、法律冻结、备份与副本清除周期。当前没有通用法律/调查保留标记，未完成确认前不得对相关数据启用自动清理。
- [ ] Redis 重启、Redis 超时、数据库超时和部分依赖故障恢复验收。

### 6.2 Flutter

- [x] ProviderScope、go_router、Dio、Secure Storage 和桌面窗口基础结构已存在。
- [x] 固定深色主题及移动端/桌面端响应式导航已实现。
- [x] 启动页、登录、Dashboard、Portfolio、Trade、Orders 页面已存在。
- [x] 登录成功后进入交易主界面、登出时清理本地凭证。
- [x] `Dio` 通过 401 轮换令牌；并发刷新共用一次刷新请求。
- [x] 只自动重试 GET、HEAD、OPTIONS，写请求 POST 不自动重放。
- [x] 刷新失败、缺少 Refresh Token、重试仍 401 时的客户端清凭证语义已有测试。
- [x] 登出提交当前 Refresh Token，远端撤销失败时仍清理本地凭证并提示未知状态。
- [x] 已移除前端 Demo 登录和前端固定假数据入口。
- [x] 股票搜索、Watchlist 查询/添加、自选选择和 API Provider 已实现。
- [x] 认证相关模拟 HTTP 测试和 API Interceptor 测试已编写并执行过。
- [x] `flutter analyze` 已执行且无问题。
- [ ] 账户余额、现金和购买力契约与页面展示闭环。
- [ ] Dashboard、Portfolio 和 Account Summary 数据一致性联调。
- [ ] 账户切换、账户归属和 MOCK/SANDBOX/LIVE 展示完整验证。
- [ ] 下单表单提交 TIF。
- [ ] 下单预览、确认、成功、拒绝、超时和 `UNKNOWN` 状态完整实现。
- [ ] 撤单、订单状态和成交历史刷新闭环。
- [ ] Flutter 不自动重放超时或响应丢失的交易写请求。
- [ ] Watchlist 删除入口和跨用户所有权拒绝完整联调。
- [ ] 行情数据更新时间、过期、不可用和断线状态展示。
- [ ] Dashboard 固定指数和占位买卖价替换为真实契约或明确未提供状态。
- [ ] Flutter 交易、持仓、账户、未知状态和越权场景集成测试。

### 6.3 Web 管理端

- [x] Vue 3、TypeScript、Vite、Element Plus 和 Axios 结构已存在。
- [x] 登录、Session Check、无权页面和受保护路由守卫已实现。
- [x] Web Access Token 保存在内存，Refresh Token 使用 HttpOnly Cookie。
- [x] Web 登录、刷新、登出、CSRF 缺失/失败和旧会话拒绝已有 MockMvc 测试。
- [x] Axios 成功响应解包和统一错误码解析已实现。
- [x] 用户、公司、券商账户、绑定、Scope、订单、持仓、审计、风控页面已存在。
- [x] 平台管理员特殊路由和公司管理员基础页面区分已有前端守卫。
- [x] 风控状态变更和清仓页面保持禁用/拒绝状态。
- [x] `npm run typecheck` 和临时输出目录 Vite 构建已执行通过。
- [ ] 正式 `npm run build` 与复制到 API 静态目录的流程验收。
- [ ] 页面级和浏览器级登录、刷新、登出、CSRF 流程测试。
- [ ] 用户、公司、账户、绑定逐角色和逐 Scope 浏览器流程验收。
- [ ] 跨公司详情、列表和写操作越权拒绝验收。
- [ ] 公司管理员完整的用户和券商账户管理流程。
- [ ] 订单、持仓、审计按公司和账户 Scope 显示完整验收。
- [ ] 服务器分页、筛选、加载、空数据、无权、过期和错误状态验收。
- [ ] 管理写操作二次确认、幂等、防重复提交和审计验收。
- [ ] 风控写操作、清仓、平仓和批量撤单在安全边界补齐前保持拒绝。

### 6.4 Mock

- [x] 独立 `flash-trade-mock` Spring Boot 模块已存在。
- [x] Tastytrade、Tastyworks、Schwab、E\*TRADE 静态策略已存在。
- [x] 独立 Mock 提供持仓、订单、成交、Watchlist、下单和撤单接口。
- [x] API 内行情 Mock Controller/Stream 已存在。
- [x] 独立 Mock 的定向 Controller 测试已编写并执行过。
- [x] `BrokerMode.MOCK` 券商 Adapter 通过 `FlashTradeMockClient` 接入独立 HTTP Mock。
- [ ] API 与 Mock 的容器端到端联调及 API Header 场景转发。
- [ ] 下单、查单、撤单、成交和持仓共享持久状态。
- [ ] Mock 支持成功、拒绝、限流、超时、未知和部分失败确定性场景。
- [ ] Mock 订单按券商、账户和用户隔离，重启后状态策略明确。
- [ ] Mock 不可用时不得回退真实 Adapter，必须安全失败。
- [ ] Mock 纵向闭环覆盖 Flutter、Web、API、数据库、缓存和审计。

### 6.5 数据库、缓存、部署与运行

- [x] Flyway 和 MySQL 依赖已配置。
- [x] Redis 缓存/协作依赖已配置。
- [x] Docker Compose、API Dockerfile、Mock Dockerfile、Web Dockerfile 已存在。
- [x] 根目录 CI 工作流覆盖 API、Mock、Flutter、Web 构建检查和版本发布。
- [ ] 当前工作区包含未提交改动；发布前需确认提交范围、分支和镜像来源。
- [x] 已新增 [本地构建与启动手册](./本地构建与启动手册.md)，覆盖 API、Mock、Web、Flutter、Docker、MySQL、Redis、Flyway 和最小健康验证。
- [x] 此前本地全模块构建已执行：API 167 项测试通过、Mock 4 项测试通过、Flutter analyze/test 19 项通过、Web npm audit 和生产构建通过。
- [x] 完整本地 Compose 已启动：Config Server、API、MySQL、Redis、Mock、Web 管理端均运行；Mock/Actuator 和管理端入口已 HTTP 冒烟。
- [x] 本轮已启动 MySQL 8.0 和 Redis 7；容器健康检查均为 healthy，MySQL 端口为宿主机 3308，Redis 为 6379。
- [x] 隔离数据库已执行并核对 V1–V28 全量迁移：30 条 Flyway 记录（含两条 repeatable migration）全部成功，0 条失败。
- [x] 开发库 `flash_trade_dev` 已通过 Flyway 容器完成初始化：30 条迁移记录（含 repeatable migration）全部成功，当前到 V28，38 张表，0 条失败。
- [x] 开发库已验证种子管理员用户 `ft_x7pL2mK9`，旧用户 `admin` 已停用，角色为 `ROLE_ADMIN`。
- [x] 本地隔离数据库的种子管理员密码已轮换；旧固定密码验证为 401，新密码验证为 200，明文未写入仓库文档。
- [x] 本地隔离数据库的种子管理员用户名已轮换为 `ft_x7pL2mK9`；旧用户名 `admin` 已停用，新用户名及新密码验证为 200，旧用户名登录验证为 401。
- [ ] API 调试启动仍未完成：修正宿主机地址和端口后，容器依赖已就绪且开发库已迁移到 V28，但调试会话仍在监听 8080 前退出，未发现 8080 监听。
- [x] 容器化登录、健康端点、Swagger 和种子管理员登录冒烟已通过；宿主机 Java 调试会话仍未验证。
- [x] `/api/v1/auth/me` 已增加空认证主体判空并抛出 `UNAUTHORIZED`，不再允许空主体进入会话 DTO；认证定向测试 12 项通过。
- [x] API 全量回归本轮实际 167 项通过，0 失败、0 错误、0 跳过。
- [x] 容器化 API 已在真实隔离 MySQL/Redis 上启动：`flashtrade-api`、`flashtrade-config-server`、`flashtrade-mysql`、`flashtrade-redis` 均运行且依赖健康。
- [x] 容器化健康端点已验证：`/actuator/health` 返回 `{"status":"UP"}`。
- [x] 容器化认证冒烟已验证：登录、刷新、登出返回 `SUCCESS`；认证 `/api/v1/auth/me` 返回本地种子管理员及 `ROLE_ADMIN`；未认证 `/api/v1/auth/me` 返回 HTTP 401。
- [x] Swagger 页面已通过容器端口 `8080` 返回 200。
- [x] Docker Compose 项目名已固定为 `flashtrade`，Docker Desktop 不再以目录名 `docker` 分组；容器名和宿主机端口保持现状。
- [x] Resilience4j 容器启动兼容问题已定位并修复：曾尝试 2.4.0 与 Spring Cloud 2025.0.0 混合失败，已回退到统一的 2.2.0，并通过全量测试及容器启动验证。
- [ ] 隔离数据库执行既有版本升级和回滚兼容验证。
- [x] 产品已确认日志与公司业务数据的应用内保留策略；目标环境迁移、法律保留、备份及副本轮换仍待指定角色验收。
- [ ] Redis 使用范围限制为缓存、限流和短期协调，不作为交易账本。
- [x] 本地 Docker MySQL、Redis、API、Mock、Web 已启动并通过相应健康/HTTP 冒烟；不代表生产服务器验收。
- [ ] 代理头、Cookie、CSRF、CORS 和生产 secrets 部署验收。
- [x] 已新增生产 Compose override：[docker-compose.prod.yml](../flash-trade-api/docker/docker-compose.prod.yml)，并通过基础与生产文件合并后的 `docker compose config` 解析。
- [x] 已新增生产 secret 校验脚本：[create-prod-secrets.sh](../flash-trade-api/docker/create-prod-secrets.sh)；实际生产密钥仍必须由部署负责人生成，不能提交。
- [x] 2026-11-21：生产 profile 固定只允许券商 API `MOCK` 测试替身，拒绝数据库及运行时启用真实外部券商模式；这只证明业务流程不会调用真实券商，不代表模拟交易或生产交易已完成。Schwab 凭证在该模式下可选。一次性超级管理员 Secret 初始化、审计和重新启用时拒绝启动均有测试覆盖；bootstrap Compose 仅做配置解析验证，仍需隔离服务器启动验收。
- [x] 2026-11-21：账户模型更正为“后台关联用户与券商账户”，不为新用户另行自动开设隔离 Mock 账户或分配虚拟资金。管理端现有账户关联更新当前绑定主键；交易按该绑定校验账户状态与归属 Scope，并依据绑定账户的券商编码路由对应 Adapter。请求可省略 `accountId` 使用后台绑定；若传入，只接受本系统账户主键且必须与当前绑定一致，不接受券商原始账号标识。`MOCK` 在这里是下游券商 API 测试替身，业务服务逻辑照常执行，但不模拟成交/资金/持仓。账户绑定/路由定向测试与 API 全量测试通过，仍需隔离数据库和部署环境验收。
- [x] 2026-11-21：已实现管理员与交易用户分表设计；新增 V29 迁移骨架、`admin_users` 实体/Repository、管理员 UserDetails、管理/交易 JWT audience 与 refresh 类型/用途校验、管理员 Scope 表切换及审计身份类型字段。管理员 seed 与交易用户 seed 的职责已分离。
- [x] 2026-11-21：V29 已在本地隔离 MySQL `flash_trade_dev` 实际执行至版本 29；验证 `admin_users`、旧管理员迁移、交易用户保留、`t_user_scope` 外键和审计身份字段均成功。默认 `admin` 在固定哈希未轮换时迁移后停用；新增重叠 ID 保守回填修正迁移 V30。
- [x] 2026-11-21：根 Compose 已启动 `flashtrade-api`、`flashtrade-admin` 和独立 `flashtrade-mock`；MySQL、Redis、Config Server 均健康。健康端点返回成功，管理端登录页可访问，Nginx 已代理 `/api`、`/users`、`/admin` 和 `/positions` 到 API 容器。Flutter `flutter analyze` 无问题；管理端构建和 Mock 17 项测试通过。
- [x] 2026-11-21：独立券商 Mock HTTP 冒烟已验证：Tastytrade 限价下单成功返回 `PENDING`；无效方向/数量返回 `400/MOCK_VALIDATION_ERROR`；禁用场景下未知结果覆盖被拒绝；Tastytrade watchlist/positions 只读接口返回 `200`。Flutter 测试共 19 项通过；下单写操作不自动重试等安全失败语义有测试覆盖。
- [x] 2026-11-21：Flutter 已新增独立快速交易工作台路由 `/home/quick-trade`，桌面端以自选股、行情、快速下单、在仓和订单为主；移动端底部导航同步接入。页面保留确认提交、取消确认、加载、空状态和结果未确认提示；定向 Widget 测试通过。
- [x] 2026-11-21：生产 Compose 基础与 bootstrap override 已进行合并配置解析。基础生产配置成功渲染；bootstrap 配置缺少 `BOOTSTRAP_SUPER_ADMIN_USERNAME` 时按预期拒绝，提供占位用户名后可渲染。生产 profile 定向测试通过，确认 broker mode 固定为 `MOCK`。未在真实服务器启动生产数据库、API 或管理员引导，未代表生产部署验收。
- [ ] 当前选择本地收口；Ubuntu/隔离生产服务器验收因缺少目标服务器、域名/TLS、生产 Secret 和部署授权保持阻塞。
- [ ] 券商数据持久化边界待梳理：区分内部券商目录/用户账户关联、Adapter 从券商 API 转换得到的规范化账户资料、余额/持仓的权威来源与刷新时效、订单/成交审计字段，以及券商原始 payload 与凭证的禁止/受限存储范围。当前账户记录仍由管理端录入更新，真实券商 API 获取与同步尚未实现；不要据此宣称已完成账户同步。
- [x] 已将 Web 管理端 Dockerfile 改为 Node 24 多阶段静态构建和 Nginx 运行时；镜像构建通过，管理端首页冒烟返回 200。
- [x] 已新增容器内 Web SPA [nginx.conf](../flash-trade-web/nginx.conf) 和宿主机代理/TLS [flashtrade.conf](../deployment/nginx/flashtrade.conf)。
- [x] API 多阶段 Docker 镜像构建通过：Java 21 JAR、非 root 用户和 secret entrypoint 已打入 `flashtrade-api:validation`；本地隔离 MySQL/Redis 容器启动与 API 冒烟通过，生产服务器运行仍待验收。
- [x] API 镜像 entrypoint 已修正为纯 LF；容器内以 `appuser/appgroup`运行，Java 21 冒烟通过，Docker secret 数据库密码导出到 `DB_PASSWORD` 冒烟通过。
- [ ] 实际 Ubuntu 服务器、真实域名证书、MySQL/Redis/Flyway/API/Nginx 生产启动验收。
- [x] 开发、测试和生产 profile 将券商 Adapter 限制为 API `MOCK` 测试替身；业务逻辑可在隔离环境中走该替身验证。真实账户/外部券商集成及独立模拟交易引擎均不在此项范围内。
- [ ] 完整 CI 在当前提交上实际通过。
- [ ] 本地、隔离和容器环境具备可重复启动和重建步骤。
- [x] 已建立 [系统安全升级与定期更新基线](./系统安全升级与定期更新基线.md)，记录当前适用升级线、漏洞数据源、响应时限和验证门。
- [x] 已配置 Dependabot 每周检查 Maven、npm、Pub、Docker 和 GitHub Actions 更新。
- [x] 已在根目录 CI 添加每周定时安全检查触发；实际定时运行结果仍需 GitHub Actions 历史确认。
- [x] 本轮管理端 `npm audit`：0 个高、中、低、严重漏洞。
- [x] 本轮 Flutter `pub outdated`：已识别 Dio、Secure Storage、Riverpod、go_router 等升级范围；未执行主版本迁移。
- [x] API 已升级兼容补丁：Spring Boot `3.5.16`、JJWT `0.13.0`、SpringDoc `2.10.1`、Lombok `1.18.48`、Fastjson2 `2.0.66`、Resilience4j `2.2.0`、Logstash Encoder `9.0`、JaCoCo `0.8.16`。
- [x] Mock 已升级到 Spring Boot `3.5.16`。
- [x] Flutter 已升级 Dio `5.11.1` 和 intl `0.20.3`；认证、拦截器、Dio API 和 19 项测试通过。
- [x] 管理端已升级 Axios `1.21.1`、Vue `3.5.46`、Vue Router `4.6.5`、Vite `7.3.8`、Vue TSC `3.3.14` 和 @types/node `24.19.2`；类型检查、生产构建和 npm 审计通过。
- [x] 升级后 API `mvn test`：166 项通过，Mock `mvn test`：4 项通过，Flutter analyze/test：19 项通过。

### 6.5.1 Ubuntu 生产/隔离环境配置步骤

本节是部署准备清单，不代表生产环境已部署或验收。现有 [docker-compose.yml](../flash-trade-api/docker/docker-compose.yml) 是本地开发组合：API 默认使用 `dev`、MySQL/Redis 端口映射到宿主机、Web Dockerfile 使用 Vite 开发服务器、Config Server 端口可能外露。上线前必须使用单独的生产 Compose override 和隔离网络，不能直接将当前组合用于生产。

#### A. 服务与软件基线

- 服务器：Ubuntu 22.04 LTS 或 24.04 LTS，至少 4 vCPU、8 GiB RAM、40 GiB 系统盘；数据库、日志和备份应使用独立或可快照磁盘。
- 宿主机：非 root 部署账户，使用 SSH 公钥认证，禁用密码登录和 root SSH，启用自动安全更新。
- 容器：Docker Engine、Docker Compose Plugin；禁止 Docker Desktop 作为生产运行时。
- 数据库：MySQL 8.0，只允许容器内或必要管理网络访问。
- 缓存：Redis 7，启用强口令、持久化和内部网络访问，禁止公网端口暴露。
- 反向代理：Nginx，负责 TLS、`/api/v1/*`、管理端静态页面、STOMP/WebSocket 和安全响应头。
- TLS：生产域名使用有效证书；私有或隔离环境可使用内部 CA，但必须确认浏览器和移动客户端信任链。
- 测试环境：真实生产数据、真实券商账户和真实券商 API 禁止使用；外部 Adapter 的总开关保持 `MOCK`。该测试桩可配合业务服务测试，但不提供模拟交易的资金/撮合/成交账本。

#### B. 系统初始化

```bash
# 以具有 sudo 权限的部署账户执行
sudo apt-get update
sudo apt-get upgrade -y
sudo apt-get install -y ca-certificates curl ufw openssh-server

# 创建部署和数据目录
sudo mkdir -p /opt/flashtrade/{app,secrets,backups,logs}
sudo mkdir -p /var/lib/flashtrade/mysql
sudo mkdir -p /var/lib/flashtrade/redis
sudo mkdir -p /etc/nginx/sites-available /etc/nginx/sites-enabled
sudo chown -R "$USER":"$USER" /opt/flashtrade
sudo chmod 750 /opt/flashtrade /opt/flashtrade/secrets
```

安装 Docker Engine 和 Compose Plugin：

```bash
sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg \
  | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg

. /etc/os-release
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo \"$VERSION_CODENAME\") stable" \
  | sudo tee /etc/apt/sources.list.d/docker.list >/dev/null

sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo usermod -aG docker "$USER"
newgrp docker

docker version
docker compose version
```

防火墙只开放必要端口：

```bash
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw allow 22/tcp
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw enable
sudo ufw status verbose
```

不得开放到公网的端口包括：

- MySQL `3306/3308`
- Redis `6379`
- API `8080`
- Mock `8090`
- Config Server `8888`
- Vite 开发服务器 `5174`

#### C. 部署目录与源码

```bash
cd /opt/flashtrade/app
git clone --branch main <repository-url> FlashTrade
cd FlashTrade
git checkout <approved-release-tag>
git status --short
```

生产使用已审核的版本标签或提交 SHA，不使用未提交工作区或本地构建产物。部署前记录提交、镜像摘要、依赖扫描和迁移版本。

#### D. 密钥与环境变量

生产 Compose 的 Secret 源文件相对于 `flash-trade-api/docker/docker-compose.prod.yml` 所在目录解析，因此统一放在该目录的 `secrets/` 下；不要放在 `/opt/flashtrade/secrets` 这种 Compose 未引用的位置。首次部署时：

```bash
cd /opt/flashtrade/app/FlashTrade/flash-trade-api/docker
sh ./create-prod-secrets.sh
```

脚本会生成 DB、Redis、JWT 随机密钥，并为 Tastytrade Client Secret/Refresh Token 建立空占位文件。通过组织批准的 Secret Manager 将真实值安全写入文件，不要用 `echo`、命令参数、`.env`、终端录屏或聊天粘贴秘密。文件由 Compose 以只读 Docker Secret 挂载。写入后只检查非空和权限，不要 `cat` 文件：

```bash
test -s secrets/db_password.txt
test -s secrets/redis_password.txt
test -s secrets/jwt_secret.txt
test -s secrets/tastytrade_client_secret.txt
test -s secrets/tastytrade_refresh_token.txt
chmod 700 secrets
chmod 600 secrets/*.txt
```

对已有数据库/Redis 部署，不能重新生成或覆盖原有 DB、Redis、JWT Secret：DB/Redis 密码必须与服务端当前凭证一致，JWT Secret 变更会使现有登录令牌失效。先通过受控轮换流程变更并验证，再更新 Secret 文件。Sandbox 使用另一台隔离环境和另一套 Secret 文件；绝不把 Production Secret 复制到 Sandbox，反之亦然。

生产环境变量至少包括：

```text
SPRING_PROFILES_ACTIVE=prod
DB_HOST=mysql
DB_PORT=3306
DB_NAME=flash_trade_prod
DB_USERNAME=flashtrade
DB_PASSWORD=<secret-file-or-environment-injection>
REDIS_HOST=redis
REDIS_PORT=6379
REDIS_PASSWORD=<secret>
JWT_SECRET=<at-least-256-bit-secret>
APP_SECURITY_TRUSTED_PROXIES=<verified-nginx-cidr>
APP_CORS_ALLOWED_ORIGINS=<exact-admin-and-client-origins>
APP_BROKER_ALLOWED_MODES=MOCK
APP_SECURITY_WEB_AUTH_REFRESH_COOKIE_SECURE=true
```

此处的 `MOCK` 是券商 Adapter 下游测试桩开关，用于隔离验证 FlashTrade 业务服务链路；它不是模拟交易模式。生产 Compose 默认只开放 `MOCK`。在完成准入和生产检查后，运维可按需将 `APP_BROKER_ALLOWED_MODES` 显式设为包含 `SANDBOX` 和/或 `PRODUCTION` 的白名单；生产 profile 的券商白名单仅包含 `TASTYTRADE`，其它券商仍强制 `MOCK`。Tastytrade REST 环境由管理端账户的 `api_environment` 选择（`MOCK`、`SANDBOX`、`LIVE`），部署准入和对应 Secret 是必要门禁，不依赖管理员切换全局运行模式。

Tastytrade 的 Sandbox/Production 外部开通、凭证管理、隔离验收、生产启用与回退步骤已单独整理在 [Tastytrade Sandbox 与 Production 接入 Runbook](./api/tastytrade/production-setup.md)。生产默认仍为 `MOCK`；生产 profile 的券商白名单仅包含 Tastytrade。Runbook 记录的外部联调尚未执行，不能据此宣称真实账户已验收。

#### D.1 首次超级管理员初始化

生产 profile 仅加载 `db/migration`，不加载本地 `db/seed`；生产库不得依赖默认演示账号。**首次超级管理员初始化是生产部署必需门槛**：只完成数据库迁移并不代表系统已可管理；在创建并验证超级管理员登录前，不得将部署标记为完成或开放管理端。首次创建平台管理员使用一次性部署 Secret：

```bash
cd /opt/flashtrade/app/FlashTrade/flash-trade-api/docker
install -d -m 700 secrets
umask 077
openssl rand -base64 48 > secrets/bootstrap_admin_password.txt
chmod 444 secrets/bootstrap_admin_password.txt
export BOOTSTRAP_SUPER_ADMIN_USERNAME='部署时指定的唯一用户名'
```

引导 Compose override 会设置 `BOOTSTRAP_SUPER_ADMIN_ENABLED=true`，并将上述用户名和密码文件传给 API；容器内密码文件路径为 `/run/secrets/bootstrap_admin_password`。不要将密码写入环境变量、命令参数或 SQL seed。

先启动依赖并单独执行迁移，再仅以单个 API 实例启动引导配置：

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d mysql redis
docker compose -f docker-compose.yml -f docker-compose.prod.yml run --rm flyway
docker compose -f docker-compose.yml -f docker-compose.prod.yml \
  -f docker-compose.bootstrap.yml up -d --force-recreate flashtrade-api
docker compose -f docker-compose.yml -f docker-compose.prod.yml \
  -f docker-compose.bootstrap.yml logs --tail=100 flashtrade-api
```

确认日志明确显示初始超级管理员已创建后，立即停止引导配置，移除密码 Secret 并取消用户名环境变量，再使用常规生产配置重建 API。常规配置默认关闭 bootstrap：

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml \
  -f docker-compose.bootstrap.yml stop flashtrade-api
rm -- secrets/bootstrap_admin_password.txt
unset BOOTSTRAP_SUPER_ADMIN_USERNAME
docker compose -f docker-compose.yml -f docker-compose.prod.yml \
  up -d --force-recreate flashtrade-api
```

确认常规 API 健康并使用该账号成功登录后，才可开放管理端。引导密码至少 16 个字符，只从 Secret 文件读取、不写日志；新建或提升账号与审计记录在同一事务中提交。已有超级管理员时若仍开启引导，应用会拒绝启动，迫使部署者移除引导配置。上述流程尚未在 Ubuntu 实机执行；不得在多副本 API 同时启动引导配置。

#### E. 生产 Compose 必须覆盖的项目

生产部署应新增一个独立的 Compose override，不修改已执行的数据库迁移脚本：

- API 使用 `SPRING_PROFILES_ACTIVE=prod`。
- API 只监听容器网络，不映射到宿主机 `8080`。
- MySQL 只监听容器网络，不映射宿主机 `3308/3306`。
- Redis 只监听容器网络，不映射宿主机 `6379`。
- 移除公网暴露的 Config Server `8888`；生产配置由环境或受控配置中心提供。
- 移除公开的 Mock、Vite 开发服务器和调试端口。
- 管理端使用构建后的静态资源，由 Nginx 或 API 静态目录提供，不使用 `npm run dev` 容器。
- API 和 Nginx 通过内部网络通信，配置健康检查和重启策略。
- MySQL、Redis 使用命名卷或宿主机加密卷；禁止任何自动删除卷的部署命令。
- 设置容器只读文件系统、只读源码挂载和非 root 用户（API 已使用非 root 用户）。
- 设置资源上限、日志上限、健康检查和重启策略。
- 默认禁用真实券商模式；仅在准入后为明确列入白名单的 Tastytrade 开放生产模式及其 Docker secrets，其它券商保持 `MOCK`。

示例启动结构：

```bash
cd /opt/flashtrade/app/FlashTrade/flash-trade-api
docker compose \
  -f docker/docker-compose.yml \
  -f docker/docker-compose.prod.yml \
  config

docker compose \
  -f docker/docker-compose.yml \
  -f docker/docker-compose.prod.yml \
  up -d --build
```

上述示例要求审查和补齐目标服务器的密钥文件与数据目录。生产 Compose override 已落地，但不等于已在 Ubuntu 上部署或验收；当前仓库中的本地 secret 文件仅用于解析，不是生产密钥。

#### F. Flyway 与 MySQL 初始化

生产数据库必须由专用迁移作业或受控构建流程执行：

```bash
docker compose ... run --rm flyway
docker compose ... run --rm flyway info
```

上线前检查：

```sql
USE flash_trade_prod;
SELECT COUNT(*) FROM flyway_schema_history WHERE success = 0;
SELECT installed_rank, version, description, success
FROM flyway_schema_history
ORDER BY installed_rank;
SHOW TABLES;
```

门槛：

- `success = 0` 的记录必须为 0。
- 当前版本为批准迁移；不得修改已应用脚本。
- 新建库和既有库升级都要先在隔离数据库验证。
- 生产 `spring.flyway.clean-on-validation-error` 必须关闭，`baseline-on-migrate` 必须为 `false`。
- 迁移失败不得自动继续启动业务 API。
- 迁移前备份并验证恢复。

禁止在生产执行 `docker compose down -v`、清库、删除命名卷或重建 MySQL 数据卷。

#### G. Redis 配置

生产 Redis 至少配置：

```text
bind 0.0.0.0
protected-mode yes
requirepass <strong-random-password>
appendonly yes
appendfsync everysec
save 60 1
maxmemory <bounded>
maxmemory-policy noeviction
```

实际绑定和访问由 Compose 网络隔离控制。Redis 只能用于缓存、限流、短期协同和令牌黑名单等明确用途，不作为交易账本。必须验证 Redis 重启、超时、密钥清理和认证失效语义。

#### H. Nginx 与 TLS

推荐站点结构：

- 管理端：`https://admin.example.com/`
- API：`https://api.example.com/api/v1/*`
- WebSocket：`https://api.example.com/ws`
- Flutter：使用生产 HTTPS API Base URL，不允许 HTTP 明文或任意重定向。

Nginx 最小配置要求：

```nginx
server {
    listen 80;
    server_name api.example.com admin.example.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl http2;
    server_name api.example.com;

    ssl_certificate /etc/letsencrypt/live/api.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/api.example.com/privkey.pem;

    location /api/v1/ {
        proxy_pass http://flashtrade-api:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Port $server_port;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Real-IP $remote_addr;
    }

    location /ws {
        proxy_pass http://flashtrade-api:8080;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```

Nginx 需要：

- 信任代理 CIDR 与边缘代理真实 IP 配置一致。
- 清理外部传入的伪造 `X-Forwarded-*`，由代理重新生成。
- 禁止未授权跨域路由和任意代理。
- 设置安全响应头：HSTS、`X-Content-Type-Options`、Frame Option/CSP、Referrer-Policy。
- 对登录、刷新、撤单、风控和管理写操作设置分层限流。
- 确认 Cookie `Secure`、`HttpOnly`、`SameSite=Strict/Lax` 和管理域名策略；Cookie/CSRF 的域名与代理路径必须在部署前联调。
- 配置管理端和 API 的精确 CORS `Origin`，禁止使用 `*` 配合凭证。

#### I. 管理端静态部署

首发推荐让 Spring Boot API 托管已构建的 Vue 静态资源，而不是运行 Vite 开发 Docker：

```bash
cd /opt/flashtrade/app/FlashTrade/flash-trade-web
npm ci
npm run build
```

构建脚本会复制资源到 `flash-trade-api/src/main/resources/static/admin`，然后 API 镜像随静态资源一起构建。上线前核对：

- 静态资源 hash 与 `index.html` 一致。
- API 基础 URL 指向生产 HTTPS 域名。
- Cookie 路径 `/api/v1/auth/web` 与管理端代理前缀一致。
- 不暴露环境变量中的密钥。
- 不保留开发日志、源码映射或测试凭据。

#### J. 启动、健康和冒烟

```bash
docker compose ... up -d
docker compose ... ps
docker compose ... logs --tail=200 flashtrade-api
docker compose ... exec redis redis-cli ping
```

外部验证：

```bash
curl -fsS https://api.example.com/actuator/health
curl -fsS https://api.example.com/swagger-ui/index.html >/dev/null
curl -fsS https://admin.example.com/ >/dev/null
```

认证冒烟只使用虚构用户：

- 未认证 `/api/v1/auth/me` 返回 `401/UNAUTHORIZED`。
- 管理员种子或隔离测试用户登录成功。
- 访问令牌刷新成功，旧 Refresh Token 被拒绝。
- 登出撤销并清除 Web Refresh Cookie。
- 普通交易用户访问管理端和管理 API 返回拒绝。
- 跨公司、跨账户、停用账号、越权 Scope 均拒绝。
- Mock 模式下无法访问真实券商或提交真实订单。

#### K. 备份、恢复与清理

- MySQL 每日逻辑备份或快照，保留策略由产品/法务/运维确认。
- 迁移前必须验证备份可恢复到隔离数据库。
- Redis 数据按其实际用途明确持久化和恢复目标；Redis 不得作为唯一交易账本。
- 日志、审计、备份、镜像和容器日志分别设置保留周期和容量上限。
- 不执行破坏性清库命令；升级或回滚前做快照或逻辑备份。
- 回滚只切换已验证镜像和配置，并明确数据库是否支持同步回退；仅配置回滚不得绕过已执行迁移。

#### L. 当前完成度

- [x] 已创建可审查的 `docker-compose.prod.yml`，并通过本地合并配置解析。
- [x] 已新增仅用于首次初始化的 `docker-compose.bootstrap.yml`；一次性 Secret 创建/审计/强制关闭逻辑通过 API 定向测试，尚未在真实部署库执行。
- [x] 生产 API profile 固定只允许券商 API `MOCK` 测试替身，且无需外部券商密钥即可加载配置；该配置用于防止真实券商调用和验证业务链路，不等同于模拟交易能力。
- [ ] 创建生产 Nginx 配置及环境差异清单。
- [ ] 移除生产端口外露和开发 profile。
- [ ] 使用 Docker secrets 或等效部署 secret 注入。
- [ ] 在隔离 Ubuntu 服务器上启动 MySQL、Redis、API、Nginx。
- [ ] 在隔离服务器验证 Flyway、健康检查、HTTPS、Cookie、CSRF、CORS 和会话。
- [ ] 验证备份、恢复、重启、升级和回滚。
- [ ] 验证 API/JAR、Mock、管理端和 Flutter 的生产域名契约。
- [ ] 明确服务器负责人、数据库负责人、TLS 负责人和密钥轮换负责人。

### 6.6 首发交易流程验收

- [ ] 登录、会话恢复、刷新、登出在真实数据库/Redis Mock 环境闭环。
- [ ] 用户只能读取授权账户、持仓、订单和成交。
- [ ] 股票搜索、行情数据时间、过期和不可用反馈闭环。
- [ ] Watchlist 查看、添加、删除和跨用户拒绝闭环。
- [ ] 下单预览、确认、幂等、状态查询和撤单闭环。
- [ ] 券商调用前持久化订单意图，异常后保存和展示 `UNKNOWN`。
- [ ] `UNKNOWN` 订单支持查单/对账，但不自动盲目重试。
- [ ] 同一幂等键重复请求一致，不同请求拒绝。
- [ ] 订单/成交历史、持仓、账户摘要与 Mock 数据一致。
- [ ] 管理员和运营角色只能在授权 Scope 内读取或操作资源。
- [ ] 风控写操作、清仓和管理高风险操作在安全补强前保持拒绝。
- [ ] Flutter、Web、Mock、API 使用同一成功/错误契约并完成端到端回归。

## 7. 下一阶段门

阶段 0 只有在下面的条件同时满足后才能标记完成：

1. 上述数据库、Redis 和数据保留责任项有明确负责人、执行结果和后续期限。
2. Must 流程的未完成项由阶段 1–4 转化为可执行验收用例。
3. 隔离数据库证据、Mock 状态机证据和逐端点 Scope 越权证据可在工作区测试中复现。
4. `UNKNOWN` 订单、幂等和结果核验语义冻结；不允许把未知交易结果冒充成功。
5. 外部券商真实 API、真实账户和真实生产数据仍明确禁止，阶段 8 前不得启用。

阶段 0 完成后按全栈计划进入阶段 1；券商真实 API 顺序仍只在阶段 8 启动时使用。
