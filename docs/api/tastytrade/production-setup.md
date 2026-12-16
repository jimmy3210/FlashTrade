# Tastytrade Sandbox 与 Production 运维 Runbook

本文说明 Tastytrade 环境隔离、生产部署准入和账户级 OAuth 配置。管理端具体页面和按钮见[账户与凭证操作步骤](./flashtrade-web-steps.md)。

> **重要：**仓库没有真实 Sandbox/Production 端到端验收记录。不得据此宣称生产交易已就绪；未经账户所有者和变更审批人明确授权，不连接真实账户、不提交真实订单。

## 1. 环境与授权边界

| 环境 | REST API | FlashTrade 账户环境 | 凭证范围 |
|---|---|---|---|
| Sandbox | `https://api.cert.tastyworks.com` | `SANDBOX` | Sandbox OAuth 应用、Grant、测试账户 |
| Production | `https://api.tastyworks.com` | `LIVE` | Production OAuth 应用、Grant、真实账户 |
| 本地测试桩 | 不调用真实 Tastytrade API | `MOCK` | 不接受 Tastytrade OAuth 凭证 |

- Sandbox 与 Production 的账户、应用、Client Secret、Refresh Token、数据库及 Redis 必须隔离。
- Tastytrade personal Grant 仅能访问 Grant 所有者的账户。需要服务其他 Tastytrade 用户时，必须先完成供应商第三方应用审核，并实现多用户独立授权与撤销；当前系统不支持该能力。
- 单个券商账户的外部环境及 OAuth 凭证由 Web 管理端账户记录持有，不再由全局运行模式或共享凭证决定。部署准入是额外的硬性边界。
- 默认 `dev` Profile 对 Tastytrade 开放 `MOCK`/`SANDBOX`，对其他券商仅开放 `MOCK`；`test` Profile 强制 `MOCK`。`sandbox` Profile 限制到 `MOCK`/`SANDBOX`；`prod` Profile 仅能使用部署白名单批准的环境。
- `dev` 和 `sandbox` Profile 不开放 `LIVE`。Production 仅能在 `prod` Profile、`APP_BROKER_PRODUCTION_BROKERS` 包含 `TASTYTRADE` 且 `APP_BROKER_ALLOWED_MODES` 同时包含 `MOCK,PRODUCTION` 时选择。
- `MOCK` 只代表 Adapter 下游测试桩，不是模拟交易撮合或真实券商环境。

## 2. 准备 Tastytrade 应用与 Grant

为 Sandbox 和 Production 分别准备独立 OAuth 应用和 personal Grant：

1. 在相应供应商环境创建/选择专用 OAuth 应用，并按本系统实际调用配置 `read`、`trade` scopes。
2. 按 Tastytrade 要求启用 2FA。
3. 记录 Client ID 供供应商侧管理；将只显示一次的 Client Secret 和对应 personal Grant Refresh Token 通过安全渠道交给获授权的 FlashTrade `SUPER_ADMIN`。
4. 确认 Client Secret 与 Refresh Token 属于同一环境、同一 OAuth 应用/Grant。Client ID 不需要输入到 FlashTrade 表单。
5. 不要将凭证放入 Git、Compose 环境值、`.env`、CI 输出、镜像、普通日志或聊天中。

Sandbox 账户和 Grant 的自助开通能力取决于供应商当前页面状态。请先核对 [Sandbox account tools](https://developer.tastytrade.com/docs/sandbox/tools)；不可用时向 Tastytrade API Support 确认，不要用 Production 凭证代替。Production 应用流程见 [OAuth2 authentication](https://developer.tastytrade.com/docs/authentication/oauth2)。

## 3. 部署 API 与环境准入

Production 初始部署保持 `APP_BROKER_ALLOWED_MODES=MOCK`。Tastytrade URL 是非秘密部署配置；账户 OAuth 凭证在 Web 管理端按账户输入。稳定的 AES-GCM 加密密钥由 Secret Manager 管理并以只读文件挂载。使用本仓库的 file-backed Compose 部署时，生产服务器上的密钥文件挂载到：

```text
SPRING_PROFILES_ACTIVE=prod
APP_BROKER_ALLOWED_MODES=MOCK
TASTYTRADE_PRODUCTION_BASE_URL=https://api.tastyworks.com
TASTYTRADE_SANDBOX_BASE_URL=https://api.cert.tastyworks.com
BROKER_DEV_ACCOUNT_ENCRYPTION_KEY_FILE=/run/secrets/broker_dev_account_encryption_key
TASTYTRADE_MARKET_STREAM_ENABLED=false
```

不要把 Client Secret 或 Refresh Token 作为 Tastytrade 环境变量或 Compose Secret 注入。加密密钥 Base64 解码后必须正好为 32 字节，并跨重启、升级和数据库迁移保持不变；丢失会导致账户凭证无法解密。数据库和 Redis 使用独立生产数据，不与 Sandbox 共用。生产密钥必须与本地开发密钥分开，不能从开发机复制或写入 Git。

首次部署时，由有生产服务器权限的运维/部署负责人在**生产服务器的持久部署目录**初始化密钥；不要在本地生成后复制上去。[`create-prod-secrets.sh`](../../../flash-trade-api/docker/create-prod-secrets.sh) 会在 `flash-trade-api/docker/secrets/` 创建缺失的 Secret 文件；加密密钥通过 `openssl rand -base64 32` 生成，文件权限为 `600`、目录权限为 `700`，已存在的文件会保留。该脚本是 file-backed Compose 的初始化方式，不会自动将密钥备份到 Secret Manager；部署负责人须另行安全备份。

首次部署可在服务器按已审批流程运行，并在启动服务前校验密钥文件及解码长度（命令不输出密钥内容）：

```sh
cd /opt/flashtrade/app/FlashTrade/flash-trade-api/docker
sh ./create-prod-secrets.sh
test -f ./secrets/broker_dev_account_encryption_key.txt
decoded_bytes="$(base64 -d ./secrets/broker_dev_account_encryption_key.txt | wc -c | tr -d '[:space:]')"
test "$decoded_bytes" = 32
stat -c '%a %n' ./secrets/broker_dev_account_encryption_key.txt
docker compose -f docker-compose.yml -f docker-compose.prod.yml config
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d mysql redis
docker compose -f docker-compose.yml -f docker-compose.prod.yml run --rm flyway
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build flashtrade-api
docker compose -f docker-compose.yml -f docker-compose.prod.yml ps
```

此 Compose 配置从 `./secrets/broker_dev_account_encryption_key.txt` 读取生产密钥，并挂载到 API 的 `/run/secrets/broker_dev_account_encryption_key`。若本地与生产部署共用同一台主机，必须使用不同的部署目录/密钥源，不能让生产 Compose 读取本地开发密钥。

以上生成步骤**仅用于全新生产环境的首次初始化**。已有部署不要重新生成或覆盖 DB、Redis、JWT 或加密密钥；如果现有生产密钥文件缺失，先从 Secret Manager/备份恢复原密钥，不能直接运行脚本生成替代密钥，否则已存储的券商凭证无法解密。不得使用会删除卷或清空数据库的命令。生产 Swagger/OpenAPI 按当前生产配置关闭；账户配置和校验通过受控管理端完成。

只有完成审批、Sandbox 验收、账户所有者授权和凭证密钥恢复演练后，运维才可持久调整 `APP_BROKER_ALLOWED_MODES`（必须保留 `MOCK`，按需增加 `SANDBOX` 和/或 `PRODUCTION`）及 `APP_BROKER_PRODUCTION_BROKERS`（当前仅支持 Tastytrade），再按部署流程重建 API。Production API 开放 `PRODUCTION` 后，管理端账户页面才会出现 `LIVE`；LIVE 仍需在具体券商账户上单独选择并录入 Production 凭证。部署白名单只允许服务端处理对应环境，不会替任何账户创建、切换或绑定环境。

## 4. 在管理端创建/配置账户

1. 以 `SUPER_ADMIN` 登录 FlashTrade 管理端，进入 **“券商与账户” → “券商账户” → “新建券商账户”**。
2. 选择账户所属公司、券商 `Tastytrade`，手动填写 Tastytrade 账户号和账户类型。
3. 在 **API 环境**选择 `SANDBOX` 或 `LIVE`。开发环境默认显示 `MOCK`/`SANDBOX`、不显示 `LIVE`；Production 只有部署准入白名单和对应官方 API URL 有效时才显示 `LIVE`。
4. 在对应的 **Client Secret** 与 **personal Grant Refresh Token** 字段填写本账户、本环境、同一 Grant 的凭证，然后点击 **“保存”**。
5. 后端向目标环境的官方 OAuth Endpoint 验证凭证并获取临时 Access Token，再检查 Tastytrade 授权账户是否包含输入的账户号。通过后才使用部署加密密钥保存凭证。失败时不会创建账户或保存凭证。
6. 保存成功后在账户列表确认脱敏账号和环境。创建账户不会自动绑定用户；进入 **“券商与账户” → “账户绑定”**，为获授权且同公司的 FlashTrade 用户绑定账户。
7. 通过已绑定用户身份进行只读验收，并核对响应的账户归属、状态、时间和错误处理。未知请求结果要先查询状态，不要自动重放。

编辑时，同一环境的凭证字段留空表示保留当前凭证；更新凭证要同时填写两项；切换环境时需提供目标环境凭证。停用账户会将状态设为 `CLOSED`，并在同一事务中删除该账户所有 Tastytrade OAuth 凭证。账号详情和列表均不会回显凭证。

凭证、环境或绑定变更的逐字段操作说明见[管理端步骤](./flashtrade-web-steps.md)。`GET /admin/brokers/configs/TASTYTRADE` 仅提供部署允许的环境选项，不再提供全局运行模式或凭证操作。

## 5. 验收和回退

在隔离 Sandbox 账户中先验收只读持仓、订单和成交查询；如需验证交易写路径，另行审批，并仅在 Sandbox 使用最小测试数量，先执行预检，再检查订单状态。Sandbox 行情能力按供应商限制单独处理，不用 Production 凭证补测。

Production 首次开放仅按批准范围执行只读验收。真实下单不是本 Runbook 的默认验收步骤。订单提交超时、断网或响应丢失时，结果视为未知；先查询订单状态，禁止盲目重复提交。

停用外部环境时，先阻止新的外部操作，将部署准入恢复为 `MOCK` 并重建 API；再根据批准流程停用账户或切换到 Mock。停用/关闭 Tastytrade 账户会清除其凭证。泄露时立即在 Tastytrade 撤销受影响 Grant，必要时轮换 Client Secret，再在账户编辑页验证并保存新凭证。

升级迁移 `V035` 会删除旧的全局 Tastytrade Sandbox OAuth 凭证表和全局券商运行配置表；旧全局凭证不会迁移到任何账户。升级后必须为需要使用的每个 Tastytrade 账户重新填写凭证。Flyway 已执行的迁移脚本不可修改。

## 6. 其他券商

目前只有 Tastytrade 实现账户级 API 环境路由、OAuth 凭证验证、加密存储及停用清理。E*TRADE、Schwab、Tastyworks 等没有与本流程对应的账户级实现。**TODO：**完成各券商 Adapter 授权设计、账户归属校验、Secret 生命周期、逐账户环境路由、审计和自动化测试前，不得将其状态描述为已支持 Sandbox/Production。
