# FlashTrade 管理端：Tastytrade 账户与凭证操作

本文按管理端页面说明创建、编辑、关闭 Tastytrade 券商账户时需要填写的字段和系统行为。Tastytrade Client Secret 与 personal Grant Refresh Token 随**单个券商账户**保存；不再有全局“券商配置/运行配置”页面。

> **范围与状态：**当前账户级 OAuth 凭证录入仅实现 Tastytrade。E*TRADE、Schwab、Tastyworks 等券商的账户级环境、凭证存储与验证流程尚未实现，代码和产品文档以 TODO 标记；不要将其他券商凭证填入 Tastytrade 字段。真实 Sandbox/Production 端到端验收尚未完成。

## 开始前

请准备：

- FlashTrade `SUPER_ADMIN` 管理员账号。
- 对应 Tastytrade 环境的账户号。
- 同一环境、同一 OAuth 应用/Grant 的 **Client Secret** 和 **Refresh Token**。Tastytrade 登录密码、Client ID 都不是本表单中的凭证。
- API 部署已开放目标环境，且 `BROKER_DEV_ACCOUNT_ENCRYPTION_KEY_FILE` 指向稳定的 32 字节 AES-GCM 加密密钥。Sandbox 与 Production 必须使用各自的 Tastytrade 应用、Grant、账户和 API 环境。

Refresh Token 是 Tastytrade personal Grant 签发的授权凭证，不是 FlashTrade 登录 Token，也不是 Tastytrade 登录密码。Tastytrade 的 `GRANTS` 列表中 `G...` 是 Grant ID，不是 Refresh Token；表单应填写 Grant 创建结果卡片中单独标注的 `REFRESH TOKEN`，建议用旁边的 **Copy** 复制完整值。当前 FlashTrade 不提供自动跳转授权或创建 Grant 的页面；需先由账户所有者在 Tastytrade 创建 Grant，再复制 Refresh Token 到表单。保存时后端会自动用 Client Secret 和 Refresh Token 换取短期 Access Token、验证账户归属，再按券商账户 ID 和环境加密保存。后续 Access Token 到期也由系统自动刷新，管理员不需要手动处理 Access Token。请求失败时不要盲目重复操作，先刷新账户列表确认结果。

## 新建 Tastytrade 账户

1. 登录 FlashTrade 管理端。
2. 在左侧导航 **“券商与账户”** 下点击 **“券商账户”**。
3. 在 **“券商账户管理”** 页面点击 **“新建券商账户”**。
4. 在表单填写：

   | 字段 | 填写内容 |
   |---|---|
   | 所属公司 | 选择账户所属且已启用的公司 |
   | 券商 | 选择 `Tastytrade` |
   | 账户号 | 手动填写 Tastytrade Sandbox 或 Production 账户号；系统会校验该授权是否包含它 |
   | 账户类型 | 选择 `现金账户` 或 `保证金账户` |
   | 账户状态 | 选择 `启用` |
   | 开发者账号 | 可选；不需要时留空 |
   | API 环境 | 本地默认开发环境应显示 `MOCK` 和 `SANDBOX`；`LIVE` 仅在受控 Production 部署开放时显示 |

5. 当 **API 环境**选择 `SANDBOX` 或 `LIVE` 时，页面会显示两个密码字段：
   - **Client Secret**：粘贴此环境 OAuth 应用的 Client Secret。
   - **Refresh Token**：粘贴同一环境、同一应用 Grant 创建结果中的 `REFRESH TOKEN`。不要填 `GRANTS` 列表中的 Grant ID（`G...`）。

   两项必须同时填写。`MOCK` 不显示或提交 Tastytrade OAuth 凭证。开发环境不会开放 `LIVE`。若本地开发环境重启 API 后仍只有 `MOCK`，请检查是否设置了 `APP_BROKER_ALLOWED_MODES=MOCK`；该变量需包含 `SANDBOX`。不要尝试通过全局模式或 Swagger 修改。

6. 核对公司、券商、账户号尾号、账户类型和环境，然后点击表单底部 **“保存”**。
7. 后端验证授权和账户归属后加密保存凭证并创建本地账户。成功时页面提示 **“券商账户已创建”**，然后返回账户列表。列表仅显示脱敏账户号和环境，不显示凭证。

新建记录不会自动绑定 FlashTrade 用户。需要绑定时，另行进入 **“券商与账户” → “账户绑定”**，按账户归属公司选择用户和账户。

## 编辑账户或更换凭证

1. 进入 **“券商与账户” → “券商账户”**。
2. 在目标账户行点击 **“编辑”**。
3. 检查 **API 环境**：
   - 环境不变、仅修改账户资料：Client Secret 和 personal Grant Refresh Token 留空，后端保留该账户当前环境已保存的凭证。
   - 更新同一环境的凭证：两项都填入新值；后端验证成功后才替换。
   - 切换到 `SANDBOX` 或 `LIVE`：同时填写目标环境对应的两项凭证。不得把 Sandbox Secret/Refresh Token 用于 LIVE，反之亦然。
   - 切换到 `MOCK`：无需填写凭证。
4. 点击 **“保存”**。成功后凭证输入框会清空；账户列表仍只显示脱敏信息。

编辑页不会读取或回显已保存的 Client Secret、Refresh Token 或 Access Token。若验证失败，检查目标环境、账户号及凭证是否属于同一应用/Grant；不要把凭证贴到聊天、日志或工单中。

## 停用账户并删除凭证

1. 在 **“券商账户管理”** 列表找到目标账户。
2. 点击该行的 **“停用”**。
3. 在 **“停用券商账户”** 确认框核对账户尾号后点击 **“确认停用”**。

后端把账户状态改为 `CLOSED`，并在同一事务中删除该账户保存的所有 Tastytrade OAuth 凭证。页面提示停用成功后，列表状态应为 **“已关闭”**。停用是软关闭，不删除历史订单或券商账户记录。若停用请求超时，刷新列表核对状态后再处理。

## 券商环境和部署准入

- 用户请求使用账户记录中的 `api_environment`；Tastytrade 的 `MOCK`、`SANDBOX`、`LIVE` 选择不再由全局运行模式覆盖。
- 默认 `dev` Profile 的 Tastytrade 账户表单显示 `MOCK`/`SANDBOX`；`test` 仅显示 `MOCK`，开发/测试环境均不开放 `LIVE`。Production 需 `prod` Profile、`APP_BROKER_PRODUCTION_BROKERS` 白名单和显式模式准入；默认生产白名单仅含 Tastytrade。
- 部署准入仍由运维通过 `APP_BROKER_ALLOWED_MODES` 和 Spring Profile 控制，是后端硬性限制；账户表单只展示当前部署允许且 API 地址有效的环境。
- 管理端不提供修改部署白名单、API URL 或全局运行模式的页面。环境列表不等于真实券商 OAuth/交易已经完成验收。
- 当前其他券商没有账户级 OAuth 凭证录入、加密存储和端到端环境路由。**TODO：**分别完成其后端授权验证、账户归属校验、加密存储、编辑/删除清理、管理端页面和测试后，才开放相应环境。

## 旧全局配置处理

旧的全局 Tastytrade Sandbox 凭证不会迁移到任一账户；迁移 `V035` 会删除旧全局凭证表及全局券商运行配置表，并建立账户级凭证表。升级后如需继续使用 Tastytrade，须在对应账户的编辑页重新输入该账户和环境的 Client Secret 与 Refresh Token。请勿将旧全局 Secret 重新放回环境变量或 Compose 配置。

## 相关文档

- [Sandbox 环境与 OAuth 说明](./sandbox-env.md)
- [Sandbox 与 Production 运维 Runbook](./production-setup.md)
