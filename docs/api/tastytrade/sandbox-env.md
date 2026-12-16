# Tastytrade Sandbox 环境说明

本文说明如何使用 Tastytrade 官方 Sandbox 工具创建测试用户、账户和 OAuth 凭证，以及 Sandbox 的技术边界和 FlashTrade 账户级配置。FlashTrade 管理端的具体页面、输入字段、按钮、编辑和停用步骤见[FlashTrade 管理端操作说明](./flashtrade-web-steps.md)。

> **接入状态：**代码包含 Tastytrade OAuth、REST Adapter 和账户级凭证存储；仓库尚无真实 Sandbox 端到端验收记录。配置完成不等于已验证连接或交易。

## Sandbox 与 Production 隔离

| 项目 | Sandbox | Production |
|---|---|---|
| REST API | `https://api.cert.tastyworks.com` | `https://api.tastyworks.com` |
| FlashTrade 账户环境 | `SANDBOX` | `LIVE` |
| OAuth 凭证 | Sandbox 专用应用和 personal Grant | Production 专用应用和 personal Grant |
| 数据 | 模拟资金，数据可能重置 | 真实账户与真实订单 |

- Sandbox 与 Production 的账户、OAuth 应用、Client Secret、Refresh Token、数据库及缓存必须隔离，不能混用。
- Tastytrade personal Grant 只授权 Grant 所有者的账户。创建 FlashTrade 券商账户时，后端使用临时 Access Token 查询授权账户，并确认所填账户号属于该 Grant。
- Tastytrade OAuth 应用需按实际调用启用 `read`、`trade` scopes，并按供应商要求启用 2FA。Client Secret 和 personal Grant Refresh Token 都是敏感凭证。
- 官方 Sandbox 工具的账户、应用和 Grant 功能可能变化。请先核对 [Sandbox account tools](https://developer.tastytrade.com/docs/sandbox/tools) 的当前状态；不要用 Production Grant 替代暂不可用的 Sandbox 凭证。
- 官方 Sandbox 的 REST `/market-data` 与 `/market-metrics` 路由返回 HTTP 502，不提供 REST 行情快照。官方仅记录过一次带 Customer record 的 Sandbox 账户通过 `GET /api-quote-tokens` 获得 demo 级别、`/delayed` DXLink 行情流的观察；这不是稳定可用性保证。FlashTrade 开发和 Sandbox profile 默认启用 DXLink 行情流，但这不代表 Sandbox 一定能提供行情。Sandbox 账户只接受本环境 DXLink 报价；没有有效、未过期的 bid/ask 时，Tastytrade 订单会在发送前被拒绝，不会改用 Production 行情或 Sandbox REST。

## 创建 Sandbox 用户、账户和 OAuth 凭证

以下流程对应 Tastytrade 官方 [Sandbox account tools](https://developer.tastytrade.com/docs/sandbox/tools)。官方工具的可用功能和页面可能变化；以页面当前提示及官方文档为准。Sandbox 用户与 Production 用户相互独立，不要使用真实账户密码或 Production 凭证。

### 1. 创建或登录 Sandbox 用户

1. 打开官方 Sandbox account tools 页面。
2. 如果尚无 Sandbox 用户，填写邮箱、用户名和密码并创建用户。用户名仅可使用小写字母和数字，且不能使用邮箱地址；密码至少 12 个字符。
3. 已有 Sandbox 用户则直接登录。页面提示登录后会将会话 Token 暂存在浏览器内存中，刷新页面会退出登录。

登录密码只发送给 Sandbox 服务，不应写入文档、工单、代码或日志。不要与 Production 密码复用。

### 2. 创建客户记录和模拟入金账户

1. 在页面中创建 Customer record；如果页面显示记录已存在，可跳过。
2. 创建 funded account，选择账户类型（Individual）和账户模式（Margin 或 Cash），并填写模拟入金金额（USD）。
3. 等待账户创建完成。页面提示通常需要约 15–30 秒；创建的资金为模拟资金，不会进入真实市场。
4. 需要补充测试资金时，在 Add more funds 区域选择目标 Sandbox 账户并填写金额。

可以为同一 Sandbox 用户创建多个测试账户。记录账户号和账户模式供后续配置使用，但不要把真实账户信息混入 Sandbox 配置。

### 3. 创建或复用 OAuth 应用

1. 在 OAuth application 区域创建应用，填写应用名称和完整 Redirect URI。仅本地开发时可使用 localhost URI。
2. 按实际测试需求选择 scopes：`read` 用于读取，`trade` 用于提交或修改订单，`openid` 用于 ID Token。只授予需要的权限。
3. 保存并妥善保管应用的 `client_id` 和 `client_secret`。

页面可能限制每个 Sandbox 用户只能拥有一个 personal application，且不能删除。若提示已有应用，不要重复尝试创建；复用页面列出的应用。若遗失 Client Secret，使用该应用的 **New secret** 功能生成新密钥，并在使用该应用的集成中更新密钥。

### 4. 创建 personal Grant

1. 在应用下创建 Grant，确认授权范围符合测试需要。
2. 注意区分两个值：`GRANTS` 列表中以 `G...` 显示的是 **Grant ID**，用于识别或撤销 Grant，不是 OAuth `refresh_token`；创建 Grant 后单独显示的 `REFRESH TOKEN` 才是实际凭证。
3. 使用 `REFRESH TOKEN` 旁的 **Copy** 复制完整值并安全保存，再与该应用的 Client Secret 配套使用。不要将 Grant ID、Client ID 或 Access Token 填入 FlashTrade 的 Refresh Token 字段。
4. 撤销 Grant 会使其 Refresh Token 失效；需要恢复授权时，创建新的 Grant 并更新使用该凭证的集成。

连接 FlashTrade 时，需要同一 Sandbox OAuth 应用的 `client_secret` 和 personal Grant `refresh_token`，并使用 Sandbox 账户号。`client_id` 可用于识别应用；不要将 Client Secret、Refresh Token 或 Access Token 粘贴到聊天、截图、源代码或普通日志。个人 Grant 仅授权其所有者的账户。

### 5. 验证账户事件流（可选）

Account streamer 面板连接 `wss://streamer.cert.tastyworks.com`：输入或选择账户号后连接，页面发送 `connect`，并每 30 秒发送 heartbeat。成功连接表示该 WebSocket 会话已建立，不代表订单 API 或 FlashTrade 集成已通过端到端验收。可在其他受控测试客户端执行测试操作并观察状态通知；未经测试负责人批准，不要提交测试订单。

Market data 面板需要调用方提供 DXLink URL、短期行情 Token 和标的代码。官方 Sandbox 文档称 REST `/market-data` 与 `/market-metrics` 路由始终返回 HTTP 502；另有一次带 Customer record 的账户通过 `GET /api-quote-tokens` 获取 demo 级别、`/delayed` DXLink feed 的观察，但未保证普遍可用或报价时效。不要使用 Production Token 填入 Sandbox 工具，也不要将 Token 写入文档。连接失败可能与 URL、Token 或浏览器 CSP 有关，不能据此断定账户或 OAuth 配置无效。

## FlashTrade 账户级 OAuth 流程

1. 管理员在 **“券商账户 → 新建券商账户”** 选择 Tastytrade 和 `SANDBOX` 或 `LIVE` 环境，填写账户号、该环境的 Client Secret 和 personal Grant Refresh Token。
2. 后端向所选官方 OAuth Token Endpoint 发送 `grant_type=refresh_token` 请求，取得短期 Access Token；随后使用该临时 Token 检查账户归属。
3. 验证成功后，后端使用 `BROKER_DEV_ACCOUNT_ENCRYPTION_KEY_FILE` 提供的 AES-GCM 密钥，将 Client Secret 和最新 Refresh Token 按券商账户 ID 与环境加密保存。凭证不进入响应 DTO、浏览器本地存储或普通日志。
4. 后续 REST 请求按账户当前 `api_environment` 读取对应凭证；Access Token 在服务端 Redis 短期缓存。刷新 Refresh Token 时，只有数据库中的当前凭证仍与刷新请求一致才更新，避免覆盖并发轮换。
5. 编辑账户时，同环境凭证字段留空表示保留当前已保存的凭证；更换凭证需同时填写两项。停用/关闭账户会在同一数据库事务中删除该账户所有 Tastytrade OAuth 凭证。

一个 DXLink/account stream 可供多个 Tastytrade 账户共享：`MOCK` 账户会排除在外；其余启用账户必须处于相同外部环境并保存相同 OAuth Grant 指纹，否则流会安全禁用。行情订阅与推送也按 `api_environment` 过滤，Sandbox 报价不会发送给 `LIVE` 或 `MOCK` 账户。

## 部署准入与环境

- `APP_BROKER_ALLOWED_MODES` 与 Spring Profile 是服务端部署硬性准入边界，不是账户配置，也不能由前端绕过。
- 默认 `dev` Profile 对 Tastytrade 开放 `MOCK`/`SANDBOX`（由 `APP_BROKER_ALLOWED_MODES` 控制，默认值为 `MOCK,SANDBOX`），对其他券商仍只开放 `MOCK`；`test` Profile 强制 `MOCK`。`sandbox` Profile 限制为 `MOCK`/`SANDBOX`；`prod` Profile 只为部署白名单中的券商开放被批准的外部环境。
- `dev` 和 `sandbox` Profile 均不开放 `LIVE`。Production 仅能在 `prod` Profile、券商在 `APP_BROKER_PRODUCTION_BROKERS` 白名单内且 `APP_BROKER_ALLOWED_MODES` 明确批准时选择。
- API 地址必须匹配 Tastytrade 官方 HTTPS 主机；Sandbox 与 Production Token 请求分别校验 host。
- `GET /admin/brokers/configs/TASTYTRADE` 仅返回部署可用的账户环境选项，不再读取或修改全局模式和凭证。没有对应环境选项时，请由运维检查 Profile、`APP_BROKER_ALLOWED_MODES` 和 API URL。
- 生产默认只允许 `MOCK`。开放 `SANDBOX` 或 `PRODUCTION` 前，必须有变更审批、账户所有者授权、密钥保护、风控和未知结果处置方案。

## 加密密钥和旧配置

账户级 Tastytrade 凭证需要稳定的 `broker_dev_account_encryption_key` Secret。密钥 Base64 解码后必须正好为 32 字节，并在 API 重启、升级和数据库迁移期间保持不变；丢失会导致已保存凭证不可解密。密钥应由 Secret Manager 保护和备份，不能写入仓库、日志或客户端。

旧的全局 Sandbox OAuth 凭证不会迁移到任何券商账户。Flyway `V035` 删除旧全局 OAuth 凭证表和全局券商运行配置表，创建账户级凭证表。升级后必须在每个需要接入的 Tastytrade 账户编辑页重新提供 Client Secret 和 Refresh Token；不要恢复旧的 Tastytrade 环境变量回退方式。

## 其他券商

只有 Tastytrade 已实现上述账户级 OAuth 流程。E*TRADE、Schwab、Tastyworks 等没有与本流程对应的账户级凭证录入、验证、加密存储和清理。**TODO：**完成各自适配器的账户级环境路由、安全边界、测试和文档前，不应将 Tastytrade 的凭证流程套用到其他券商。

## 官方资料

- [Sandbox](https://developer.tastytrade.com/docs/sandbox)
- [Sandbox account tools](https://developer.tastytrade.com/docs/sandbox/tools)
- [OAuth2 authentication](https://developer.tastytrade.com/docs/authentication/oauth2)
- [Quickstart](https://developer.tastytrade.com/docs/get-started)
- [Production 与 Sandbox Runbook](./production-setup.md)
