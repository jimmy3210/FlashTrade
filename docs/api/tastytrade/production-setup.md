# Tastytrade Sandbox 与 Production 运维 Runbook

本文说明 Tastytrade 环境隔离和账户级 OAuth 配置。Sandbox/Production 环境由各券商账户记录决定，不设部署级环境准入开关。管理端具体页面和按钮见[账户与凭证操作步骤](./flashtrade-web-steps.md)。

> **重要：**仓库没有真实 Sandbox/Production 端到端验收记录。不得据此宣称生产交易已就绪；未经账户所有者和变更审批人明确授权，不连接真实账户、不提交真实订单。

## 1. 环境与授权边界

| 环境 | REST API | FlashTrade 账户环境 | 凭证范围 |
|---|---|---|---|
| Sandbox | `https://api.cert.tastyworks.com` | `SANDBOX` | Sandbox OAuth 应用、Grant、测试账户 |
| Production | `https://api.tastyworks.com` | `LIVE` | Production OAuth 应用、Grant、真实账户 |
| 本地测试桩 | 不调用真实 Tastytrade API | `MOCK` | 不接受 Tastytrade OAuth 凭证 |

- Tastytrade Sandbox 与 Production 的券商账户、OAuth 应用、Grant、Client Secret 和 Refresh Token 必须彼此独立，不能交叉使用。FlashTrade 按券商账户隔离凭证和业务记录；生产部署的数据存储须与本地/开发部署分开。
- Tastytrade personal Grant 仅能访问 Grant 所有者的账户。需要服务其他 Tastytrade 用户时，必须先完成供应商第三方应用审核，并实现多用户独立授权与撤销；当前系统不支持该能力。
- 每个 Tastytrade 券商账户的 `api_environment` 决定其 API 路由：`MOCK` 使用本地测试桩，`SANDBOX` 使用 Sandbox，`LIVE` 使用 Production。账户凭证按账户和环境分别加密保存。
- 账户环境不受 Spring Profile 或全局运行模式限制。开发、测试和生产部署只要配置有效的官方 API 地址，并为具体账户录入有效的对应环境凭证，就可以使用该环境。
- 其他券商尚未实现对应的账户级环境与凭证流程，仍只允许 `MOCK`。
- 在开发或测试部署配置有效的 Production 凭证，同样可能访问真实账户并产生真实交易；测试必须使用 mock/test 凭证和隔离环境，不得配置真实账户凭证。
- `MOCK` 只代表 Adapter 下游测试桩，不是模拟交易撮合或真实券商环境。

## 2. 准备 Tastytrade 应用与 Grant

为 Sandbox 和 Production 分别准备独立 OAuth 应用和 personal Grant：

1. 在相应供应商环境创建/选择专用 OAuth 应用，并按本系统实际调用配置 `read`、`trade` scopes。
2. 按 Tastytrade 要求启用 2FA。
3. 记录 Client ID 供供应商侧管理；将只显示一次的 Client Secret 和对应 personal Grant Refresh Token 通过安全渠道交给获授权的 FlashTrade `SUPER_ADMIN`。
4. 确认 Client Secret 与 Refresh Token 属于同一环境、同一 OAuth 应用/Grant。Client ID 不需要输入到 FlashTrade 表单。
5. 不要将凭证放入 Git、Compose 环境值、`.env`、CI 输出、镜像、普通日志或聊天中。

Sandbox 账户和 Grant 的自助开通能力取决于供应商当前页面状态。请先核对 [Sandbox account tools](https://developer.tastytrade.com/docs/sandbox/tools)；不可用时向 Tastytrade API Support 确认，不要用 Production 凭证代替。Production 应用流程见 [OAuth2 authentication](https://developer.tastytrade.com/docs/authentication/oauth2)。

## 3. 部署 API 与账户环境

Tastytrade URL 是非秘密部署配置；账户 OAuth 凭证在 Web 管理端按账户输入。环境选择不依赖部署级白名单。稳定的 AES-GCM 加密密钥由 Secret Manager 管理并以只读文件挂载。使用本仓库的 file-backed Compose 部署时，生产服务器上的密钥文件挂载到：

```text
SPRING_PROFILES_ACTIVE=prod
TASTYTRADE_PRODUCTION_BASE_URL=https://api.tastyworks.com
TASTYTRADE_SANDBOX_BASE_URL=https://api.cert.tastyworks.com
BROKER_DEV_ACCOUNT_ENCRYPTION_KEY_FILE=/run/secrets/broker_dev_account_encryption_key
TASTYTRADE_MARKET_STREAM_ENABLED=false
```

不要把 Client Secret 或 Refresh Token 作为 Tastytrade 环境变量或 Compose Secret 注入。加密密钥 Base64 解码后必须正好为 32 字节，并跨重启、升级和数据库迁移保持不变；丢失会导致账户凭证无法解密。生产数据库和 Redis 必须与本地/开发部署的数据存储隔离；同一部署内不同 Tastytrade 账户的凭证和业务记录按账户隔离。生产密钥必须与本地开发密钥分开，不能从开发机复制或写入 Git。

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

任何 Spring Profile 下，管理端都会提供 Tastytrade 的 `MOCK`、`SANDBOX`、`LIVE` 账户环境选项；对应官方 API 地址配置无效时，后端会拒绝该环境。选择 `SANDBOX` 或 `LIVE` 后，必须填写目标环境专属的 OAuth 凭证。后端验证凭证并确认授权账户包含输入的账户号后，才会加密保存；此后的券商请求仅根据该券商账户的环境和凭证路由。

## 4. 在管理端创建/配置账户

1. 以 `SUPER_ADMIN` 登录 FlashTrade 管理端，进入 **“券商与账户” → “券商账户” → “新建券商账户”**。
2. 选择账户所属公司、券商 `Tastytrade`，手动填写 Tastytrade 账户号和账户类型。
3. 在 **API 环境**选择 `MOCK`、`SANDBOX` 或 `LIVE`。Sandbox 与 Live 均可在任意部署中按账户配置；`LIVE` 会访问真实券商账户。
4. 在对应的 **Client Secret** 与 **personal Grant Refresh Token** 字段填写本账户、本环境、同一 Grant 的凭证，然后点击 **“保存”**。
5. 后端向目标环境的官方 OAuth Endpoint 验证凭证并获取临时 Access Token，再检查 Tastytrade 授权账户是否包含输入的账户号。通过后才使用部署加密密钥保存凭证。失败时不会创建账户或保存凭证。
6. 保存成功后在账户列表确认脱敏账号和环境。创建账户不会自动绑定用户；进入 **“券商与账户” → “账户绑定”**，为获授权且同公司的 FlashTrade 用户绑定账户。
7. 通过已绑定用户身份进行只读验收，并核对响应的账户归属、状态、时间和错误处理。未知请求结果要先查询状态，不要自动重放。

账户创建成功后，券商和环境永久固定，不受账户绑定或解除绑定用户影响。编辑时环境只读；同一固定环境的凭证字段留空表示保留当前凭证，轮换凭证时须同时填写两项。需要使用另一环境时，创建独立券商账户并为其配置对应凭证。停用账户会将状态设为 `CLOSED`，并在同一事务中删除该账户所有 Tastytrade OAuth 凭证。账号详情和列表均不会回显凭证。

账户创建时的环境选择、用户绑定和固定环境凭证轮换的逐字段操作说明见[管理端步骤](./flashtrade-web-steps.md)。`GET /admin/brokers/configs/TASTYTRADE` 返回官方 API 地址有效的账户环境选项，不提供全局运行模式或凭证操作。

## 5. 验收和回退

在隔离 Sandbox 账户中先验收只读持仓、订单和成交查询；如需验证交易写路径，另行审批，并仅在 Sandbox 使用最小测试数量，先执行预检，再检查订单状态。Sandbox 行情能力按供应商限制单独处理，不用 Production 凭证补测。

Production 首次开放仅按批准范围执行只读验收。真实下单不是本 Runbook 的默认验收步骤。订单提交超时、断网或响应丢失时，结果视为未知；先查询订单状态，禁止盲目重复提交。

停止某个账户的外部访问时，关闭该账户；不要把账户改为 `MOCK`。关闭账户会清除其凭证，此控制按账户生效，不会影响其他账户。发生凭证泄露时，立即在 Tastytrade 撤销受影响 Grant，必要时轮换 Client Secret，再在账户编辑页验证并保存相同环境的新凭证。开发和测试部署如配置了 Production 凭证，也必须按真实账户操作保护。

升级迁移 `V035` 会删除旧的全局 Tastytrade Sandbox OAuth 凭证表和全局券商运行配置表；旧全局凭证不会迁移到任何账户。升级后必须为需要使用的每个 Tastytrade 账户重新填写凭证。Flyway 已执行的迁移脚本不可修改。

## 6. 其他券商

目前只有 Tastytrade 实现账户级 API 环境路由、OAuth 凭证验证、加密存储及停用清理。E*TRADE、Schwab、Tastyworks 等没有与本流程对应的账户级实现。**TODO：**完成各券商 Adapter 授权设计、账户归属校验、Secret 生命周期、逐账户环境路由、审计和自动化测试前，不得将其状态描述为已支持 Sandbox/Production。
