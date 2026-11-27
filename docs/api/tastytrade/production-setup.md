# Tastytrade Sandbox 与 Production 接入 Runbook

本文只描述 Tastytrade 外部账号准备、FlashTrade Sandbox 验收、Production 部署与回退步骤。通用生产基础设施要求见[全栈产品化差距追踪](../../FlashTrade阶段0现状与差距追踪.md)。

> **当前边界：**代码支持单一服务端 OAuth personal Grant，适用于 Grant 持有人自己的 Tastytrade 账户。尚未完成真实 Sandbox/Production 账户联调。不得把本文视为生产验收已通过，也不得在未获账户所有者和变更审批人明确授权时提交真实订单。

## 1. 环境与授权边界

| 环境 | REST API | FlashTrade profile / mode | 数据与凭证 |
|---|---|---|---|
| Sandbox | `https://api.cert.tastyworks.com` | `sandbox` profile 或已获准入的 `SANDBOX` 账户 | 独立 Sandbox 用户、OAuth 应用、Client Secret、Grant、测试账户 |
| Production | `https://api.tastyworks.com` | `prod` profile + 显式准入的 `LIVE` 账户 | Production OAuth 应用、Grant、真实账户 |

- Sandbox 与 Production 的凭证和账户完全隔离，不能互换。
- 同一 `prod` 部署可同时服务 `MOCK`、`SANDBOX` 与 `LIVE` Tastytrade 账户；路由由管理端券商账户记录的 `apiEnvironment` 决定，而不是 Tastytrade 全局运行配置。运维须显式设置 `APP_BROKER_ALLOWED_MODES=MOCK,SANDBOX,PRODUCTION` 并分别挂载 Sandbox 与 Production Secret。未获准入或缺少对应凭证时，账户创建、绑定或请求会被拒绝。
- Sandbox 使用模拟资金；状态可能每 24 小时重置。模拟成交行为不代表真实市场撮合。
- Tastytrade personal Grant 仅能访问持有人自己的账户。
- 如需其他 Tastytrade 用户授权，必须先完成供应商 trusted third-party verification。FlashTrade 当前未实现第三方 Authorization Code、多用户独立 Token 与用户撤销流程；供应商批准本身不会自动补齐这些代码。
- Sandbox REST `/market-data`、`/market-metrics` 不可用；本 Runbook 不用 Production 凭证补测 Sandbox 行情。DXLink 行情 Stream 默认关闭。

官方资料：

- [OAuth2 authentication](https://developer.tastytrade.com/docs/authentication/oauth2)
- [Sandbox](https://developer.tastytrade.com/docs/sandbox)
- [Sandbox account tools](https://developer.tastytrade.com/docs/sandbox/tools)
- [Quickstart](https://developer.tastytrade.com/docs/get-started)

## 2. 外部创建 OAuth 应用与 Grant

### 2.1 Sandbox 凭证

1. 打开 [Sandbox account tools](https://developer.tastytrade.com/docs/sandbox/tools)，创建 Sandbox 用户并登录 Sandbox。
2. 在 Sandbox OAuth 管理页面创建专用应用，选择本系统需要的 `read`、`trade` scopes，并按 Tastytrade 要求启用 2FA。
3. 记录 Client ID；Client Secret 只显示一次，立即放入 Sandbox Secret Manager。
4. 在该应用下创建 personal Grant，将 Refresh Token 放入 Sandbox Secret Manager。
5. 确认该 Secret 只挂载到隔离 staging 环境。不得拷贝 Production 凭证、数据库、Redis 数据或账户映射到 staging。
6. Client Secret 遗失时按供应商流程重新生成；重新生成会使关联 Grants 失效。Refresh Token 泄露或遗失时，撤销原 Grant 并创建新 Grant。不要用循环请求来排查错误凭证。

### 2.2 Production 凭证

只有 Sandbox 验收完成且已审批进入 Production 后执行：

1. 在 [my.tastytrade.com](https://my.tastytrade.com) 登录账户，进入 **Manage → My Profile → API → OAuth Applications → + New OAuth client**。
2. 创建独立 Production OAuth 应用，选择 `read`、`trade` scopes；使用组织控制的完整 HTTPS Redirect URI。个人 Grant 不会调用 FlashTrade 的 OAuth 回调，但供应商仍要求应用登记 Redirect URI。
3. 为账户开启 2FA。记录 Client ID；把只显示一次的 Client Secret 立即存入 Production Secret Manager。
4. 进入该应用的 **Manage → Create Grant** 创建 Production personal Grant，并安全保存 Refresh Token。
5. 不要点击 Regenerate，除非准备同时撤销旧 Grant 并执行密钥轮换。不得把 Client Secret/Refresh Token 放入 Git、Compose 环境值、`.env`、CI 输出、镜像、普通日志或聊天。
6. 本系统当前通过 `client_secret` 与 `refresh_token` 刷新 Token；Client ID 可供运维留存，但不是当前刷新请求的必填字段。

## 3. Sandbox 隔离验收

### 3.1 建立 staging 环境

使用专用 staging 部署、数据库和 Redis；不连接 Production 数据库，不加载 Production Secret。由部署平台通过只读 Secret 文件挂载 Sandbox 凭证，应用环境设置为：

```text
SPRING_PROFILES_ACTIVE=sandbox
APP_BROKER_ALLOWED_MODES=MOCK,SANDBOX
TASTYTRADE_SANDBOX_BASE_URL=https://api.cert.tastyworks.com
TASTYTRADE_SANDBOX_CLIENT_SECRET_FILE=/run/secrets/tastytrade_sandbox_client_secret
TASTYTRADE_SANDBOX_REFRESH_TOKEN_FILE=/run/secrets/tastytrade_sandbox_refresh_token
TASTYTRADE_MARKET_STREAM_ENABLED=false
APP_TASTYTRADE_API_VERSION=20261012
APP_TASTYTRADE_ORDER_HISTORY_LOOKBACK_DAYS=365
```

`APP_TASTYTRADE_API_VERSION` 固定请求的 `Accept-Version`，默认 `20261012`；按 Tastytrade Release Notes 在旧版本退役前更新并先经 Sandbox 验收。`APP_TASTYTRADE_ORDER_HISTORY_LOOKBACK_DAYS` 控制订单列表同步的回溯天数，默认 365，允许 1–3650 天；订单按 Tastytrade 分页完整读取，超过客户端页数上限会显式报错而不是静默截断。Production 可在部署平台用相同变量调整。不要用 `docker-compose.prod.yml` 跑 Sandbox：它固定使用 `prod` profile。`dev`/`test` profile 会强制 `MOCK`；`sandbox` profile 只允许 Tastytrade 使用 `SANDBOX`，其它券商保持 `MOCK`。容器入口脚本支持从 `*_FILE` 路径读取 Secret；Secret 内容不应通过环境变量值或命令行传入。

### 3.2 验证 Sandbox 凭证

Sandbox 账户环境不通过全局券商配置切换。`sandbox` profile 会限制为 `MOCK`/`SANDBOX`；生产混合部署则必须通过 `APP_BROKER_ALLOWED_MODES` 显式允许 `SANDBOX` 并挂载独立 Sandbox Secret。创建或绑定 Sandbox 账户前，确认部署准入和凭证已配置；首次 Sandbox 请求会使用相应凭证。Tastytrade 全局运行配置页面不是账户环境的权威来源。

### 3.3 发现并绑定 Sandbox 账户

1. 使用 `SUPER_ADMIN` 调用 `GET /admin/broker-accounts/discover/tastytrade?apiEnvironment=SANDBOX`。它使用 Sandbox OAuth 凭证，只读发现，不会自动创建或绑定本地账户。
2. 核对发现的账户属于当前 Sandbox 用户。
3. 通过管理端 `POST /admin/broker-accounts` 创建本地券商账户，字段如下：

   ```json
   {
     "userId": 123,
     "brokerName": "TASTYTRADE",
     "accountNo": "<Sandbox account number>",
     "accountType": "CASH",
     "status": "ACTIVE",
     "apiEnvironment": "SANDBOX"
   }
   ```

4. 使用 `SUPER_ADMIN` 调用 `POST /admin/broker-accounts/user/{userId}/bind/{accountId}` 绑定到同一测试用户和正确的公司 Scope。不要绑定到无关用户。

### 3.4 REST 验收清单

使用对应的 FlashTrade 测试用户身份依序验证：

1. `GET /api/v1/portfolio/positions`
2. `GET /api/v1/orders?paginated=true`
3. `GET /api/v1/trades?brokerName=TASTYTRADE`
4. `POST /api/v1/trade/order/preview`：请求必须带 `side` 和 `positionEffect`。依次预检 `BUY/OPEN`、`BUY/CLOSE`、`SELL/OPEN`、`SELL/CLOSE`，核对券商返回的 Dry Run 校验结果；卖出开仓还要求 Sandbox 账户具备做空权限。
5. 仅在 Sandbox 中，用最小数量、有效参数和唯一 `clientOrderId` 调用 `POST /api/v1/trade/order`；核对订单状态，再按需调用 `DELETE /api/v1/trade/order/{externalOrderId}`。

服务端按已验证的 Adapter 能力拒绝不支持的动作，不会将其发送给券商；当前只有 Tastytrade Adapter 声明支持四种买卖开平动作。预检不通过时不要尝试直接下单。生产环境只读验收不执行上述真实订单场景。

若请求超时、断网或结果未知，先查询订单列表与状态，不要重复提交。Sandbox 的 REST 行情路由返回 502 属已知限制，不代表账户/订单 API 失败。不要为此在 staging 混用 Production 凭证。

记录构建提交、测试时间、API 操作名和错误码；不记录 Token、完整账户号、完整交易请求。验收后将模式改回 `MOCK`，并把准入变量恢复为 `MOCK`。

## 4. Production 部署与只读验收

### 4.0 运维执行顺序与后台配置边界

外部 Tastytrade OAuth 应用/Grant 建好后，**仍不能只在 FlashTrade 后台填一个 Tastytrade 账户号**。完整流程按顺序执行：

| 负责人 | 必须完成的事项 |
|---|---|
| 账户所有者 | 在 Production 建 OAuth 应用并创建 personal Grant；确认该账户属于 Grant 持有人 |
| 运维 | 将 Client Secret/Refresh Token 写入服务器 Secret 文件；用 `prod` profile、Production URL 部署 API；先保持券商模式 `MOCK` |
| 运维 | 经过审批后将 `PRODUCTION` 纳入部署准入，并确认 Production Secret 可用 |
| `SUPER_ADMIN` | 从 Production Grant 发现账户，在 FlashTrade 创建 `LIVE` 本地账户并绑定给正确的账户所有者/公司 |
| 账户所有者 / 验收人 | 做只读验证并记录 Go/No-Go；真实下单另行审批 |

Client Secret/Refresh Token 不在管理界面输入或回显，只由运维通过服务器 Secret 管理。FlashTrade 后台配置的是**运行模式和本地账户映射**，不是 Tastytrade OAuth 凭证。

### 4.1 准备 Secret 文件

Production Compose 的 Secret 源文件相对于 `flash-trade-api/docker/docker-compose.prod.yml` 所在目录解析。首次部署在服务器上运行：

```bash
cd /opt/flashtrade/app/FlashTrade/flash-trade-api/docker
sh ./create-prod-secrets.sh
```

脚本生成 DB、Redis、JWT Secret，并为 Tastytrade Client Secret/Refresh Token 创建空占位文件。通过 Production Secret Manager 将 Production 凭证安全写入：

```text
secrets/tastytrade_client_secret.txt
secrets/tastytrade_refresh_token.txt
```

只检查文件非空和权限，不要打印文件内容：

```bash
test -s secrets/tastytrade_client_secret.txt
test -s secrets/tastytrade_refresh_token.txt
chmod 700 secrets
chmod 600 secrets/*.txt
```

已有数据库/Redis 部署不要重新生成或覆盖 DB、Redis、JWT Secret：前两者必须与服务端当前凭证一致，JWT Secret 变更会使登录令牌失效。先完成受控轮换和恢复验证，再替换 Secret。

### 4.2 以 MOCK 启动

1. 确认数据库备份可恢复、部署版本已审批、TLS 反向代理/CORS/可信代理配置已核验。生产启动默认保持 `APP_BROKER_ALLOWED_MODES=MOCK`，`TASTYTRADE_MARKET_STREAM_ENABLED=false`。
2. 在生产目录检查 Compose 合并配置：

   ```bash
   cd /opt/flashtrade/app/FlashTrade/flash-trade-api/docker
   docker compose -f docker-compose.yml -f docker-compose.prod.yml config
   ```

3. 如果是首次安装且尚未创建平台超级管理员，先按[通用生产差距文档的首次管理员流程](../../FlashTrade阶段0现状与差距追踪.md)完成一次性引导。然后按以下顺序启动依赖、迁移和一个 API 实例：

   ```bash
   cd /opt/flashtrade/app/FlashTrade/flash-trade-api/docker
   docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d mysql redis
   docker compose -f docker-compose.yml -f docker-compose.prod.yml run --rm flyway
   docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build flashtrade-api
   docker compose -f docker-compose.yml -f docker-compose.prod.yml ps
   docker compose -f docker-compose.yml -f docker-compose.prod.yml logs --tail=100 flashtrade-api
   ```

   不要运行会删除卷或清空数据库的命令。
4. 检查 `docker compose ps` 和 API 启动日志，确认 profile 为 `prod`、MySQL/Redis/Flyway 可用、Secret 文件读取正常；日志中不得出现凭证。首次开放前确认没有绑定到 `SANDBOX` 或 `LIVE` 环境的账户。

### 4.3 显式开放并绑定 LIVE 账户

只有完成审批、写入正式 Secret 后执行。生产 profile 白名单只允许 Tastytrade；其它券商仍为 `MOCK`。Tastytrade REST 路由由本地账户的 `apiEnvironment=LIVE` 决定，不通过全局运行配置切换。

1. 在受控部署环境将准入变量设为 `APP_BROKER_ALLOWED_MODES=MOCK,SANDBOX,PRODUCTION`，仅重建 API，以支持按绑定账户环境路由：

   ```bash
   cd /opt/flashtrade/app/FlashTrade/flash-trade-api/docker
   APP_BROKER_ALLOWED_MODES=MOCK,SANDBOX,PRODUCTION \
     docker compose -f docker-compose.yml -f docker-compose.prod.yml \
     up -d --force-recreate flashtrade-api
   ```

   这是单次 Compose 命令示例；若未在部署环境持久配置此变量，每次重建 API 都必须再次显式传入。
2. 使用 `SUPER_ADMIN` 调用 `GET /admin/broker-accounts/discover/tastytrade?apiEnvironment=LIVE`，确认只返回 Production Grant 持有人可访问的账户。账户发现是只读操作，不会自动创建或绑定。
3. 确认账户所有者对应的 FlashTrade `userId` 和公司 Scope，然后由 `SUPER_ADMIN` 通过管理端 `POST /admin/broker-accounts` 创建本地账户：

   ```json
   {
     "userId": 123,
     "brokerName": "TASTYTRADE",
     "accountNo": "<Production account number>",
     "accountType": "<CASH or MARGIN, matching the discovered account>",
     "status": "ACTIVE",
     "apiEnvironment": "LIVE"
   }
   ```

   使用创建响应中的本地账户 `id`，调用 `POST /admin/broker-accounts/user/{userId}/bind/{accountId}` 完成绑定。券商的 `accountNo` 与 FlashTrade 的本地账户 `id` 是不同字段，不要互换；账户号只通过受控管理端提交，不写进工单或日志。
4. 用账户所有者的登录身份执行只读验收，按 4.4 的清单检查。发现、创建、绑定券商账户需要 `SUPER_ADMIN`。每次请求仍由后端校验部署准入、账户环境和相应凭证。

### 4.4 只读验收与真实交易边界

使用账户所有者的 FlashTrade 身份依序验收：

- `GET /api/v1/portfolio/positions`
- `GET /api/v1/orders?paginated=true`
- `GET /api/v1/trades?brokerName=TASTYTRADE`
- `POST /api/v1/trade/order/preview`：Dry Run 不提交订单，但仍访问真实账户；只有账户所有者和变更审批方允许时才执行。

确认资源归属、数据映射、分页、错误状态与审计记录。401 检查 Production Grant/Secret 和 URL；403 检查账户归属及 `read`/`trade` Scope，不得绕过授权；429 按退避策略处理。DXLink Stream 在完成独立验收前保持关闭。

完成标准：Production 准入包含 `PRODUCTION`；本地账户环境为 `LIVE` 且绑定到授权的账户所有者和正确 Scope；只读接口按预期返回该账户数据；OAuth 刷新通过；日志和工单未泄露凭证或完整账户号。管理端的全局运行配置不是账户级环境的验收依据。

**Production 配置完成不代表已经验证真实交易。真实下单不是本 Runbook 的自动验收步骤。**只有账户所有者明确授权，且风控、审计、告警、人工复核及未知结果处置流程已验证后，才能另立变更审批。订单超时、断网或 5xx 导致结果未知时，先查订单状态，不得盲目重放。

## 5. 回退与凭证事件处理

1. 正常停用：先停止新的外部交易操作，再将 `APP_BROKER_ALLOWED_MODES` 恢复为 `MOCK` 并重建 API；确认 LIVE/SANDBOX 请求被部署准入拒绝后，管理员可将相关账户环境改为 `MOCK` 或停用账户。不要依赖全局 Tastytrade 模式切换来停用账户路由。
2. 配置丢失/错误：服务端会拒绝切换到对应的 Sandbox/Production 模式；已存模式在主机或凭证静态配置不匹配时有效模式回退为 `MOCK`。
3. Secret 泄露或 Grant 撤销：立即在 Tastytrade 撤销对应 Grant；如 Client Secret 泄露则轮换 OAuth 应用 Secret，并按影响范围重建 Grants；更新 Secret Manager 文件后重新走 OAuth 验证和变更审批。
4. 不要用删除数据库/Redis 卷作为回退手段。保留审计记录与故障时间线，不保留 Token 或完整敏感请求。

## 6. 生产就绪状态

仓库已具备生产模式白名单、OAuth 刷新准入、Secret 文件接入、Sandbox 隔离 profile、请求限速及订单/账户 Adapter。以下仍需外部完成，不能仅凭单元测试宣称上线：

- 运维创建并安全配置 Production OAuth personal Grant。
- 在隔离 Sandbox 账户执行本 Runbook 的端到端验收。
- 在授权的生产账户执行只读验收并由组织完成 Go/No-Go；生产账户环境以 `apiEnvironment=LIVE` 和部署准入为准。
- 如服务其他用户，取得 Tastytrade trusted third-party verification，并实现经评审的多用户授权与 Token 生命周期管理。
