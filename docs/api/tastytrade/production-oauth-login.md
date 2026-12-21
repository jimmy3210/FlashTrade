# Tastytrade Production API：获取凭证并登录

本文只说明如何在 Tastytrade 官网取得 Production OAuth 凭证，以及如何用凭证换取 Access Token 并验证 API 登录；不涉及任何第三方系统的配置。

## 1. Production 环境信息

- Production API：`https://api.tastyworks.com`
- Token Endpoint：`https://api.tastyworks.com/oauth/token`
- Sandbox 使用独立环境和凭证：`https://api.cert.tastyworks.com`

不要把 Sandbox 的 Client Secret、Refresh Token 或 Access Token 用于 Production，反之亦然。

## 2. 创建 OAuth 应用并取得 Client Secret

1. 登录 [Tastytrade 账户门户](https://my.tastytrade.com)。
2. 打开 **Manage → My Profile → API → OAuth Applications**。
3. 选择 **+ New OAuth client**。
4. 按页面要求填写应用名称和完整的 Redirect URI。
5. 申请所需 Scope。读账户资料通常需要 `read`；执行交易需要 `trade`；按需选择 `openid`。
6. 创建后记录页面显示的 **Client ID** 和 **Client Secret**。
7. 在离开创建页面前安全保存 Client Secret：该值只显示一次。

若遗失 Client Secret，可在 OAuth Application 页面使用 **Regenerate** 生成新值；重新生成会使该应用现有 Grant 失效，需要重新创建 Grant 并更新使用该凭证的客户端。

## 3. 创建 Personal Grant 并取得 Refresh Token

个人应用访问自己的账户时：

1. 在 **OAuth Applications** 列表找到刚创建的应用；
2. 点击 **Manage**；
3. 选择 **Create Grant**；
4. 按页面流程完成授权并安全保存显示的 **Refresh Token**。

Grant 列表中的 Grant ID 不是 Refresh Token。复制明确标为 Refresh Token 的值。

Personal Grant 只授权创建它的 Tastytrade 用户自己的账户。若要让其他 Tastytrade 用户授权应用，需要先完成 Tastytrade 的第三方应用审核，并使用 Authorization Code 授权流程；不能用个人 Grant 代替。

使用 `read` 或 `trade` 等敏感 Scope 时，账户需要启用双重验证（2FA）。

## 4. 用 Refresh Token 换取 Access Token

使用 Production Token Endpoint。`User-Agent` 必须采用 `产品名/版本` 格式。

```powershell
$body = @{
    grant_type    = "refresh_token"
    refresh_token = "<PRODUCTION_REFRESH_TOKEN>"
    client_id     = "<PRODUCTION_CLIENT_ID>"
    client_secret = "<PRODUCTION_CLIENT_SECRET>"
} | ConvertTo-Json

$tokenResponse = Invoke-RestMethod `
    -Method Post `
    -Uri "https://api.tastyworks.com/oauth/token" `
    -Headers @{ "User-Agent" = "my-tastytrade-client/1.0" } `
    -ContentType "application/json" `
    -Body $body

$accessToken = $tokenResponse.access_token
```

`client_id` 可选；若传入，必须与该 Refresh Token 所属应用匹配。不要把上述占位符替换后的命令保存到共享脚本、Shell 历史、日志或仓库中。

成功响应包含 `access_token`、`token_type` 和 `expires_in`。Access Token 有效期约 15 分钟；到期后使用同一 Refresh Token 重新换取，不需要重新登录 Tastytrade 网页。常规刷新不会轮换 Refresh Token。

## 5. 验证 API 登录

用 Access Token 调用只读账户接口：

```powershell
Invoke-RestMethod `
    -Method Get `
    -Uri "https://api.tastyworks.com/customers/me/accounts" `
    -Headers @{
        "Authorization" = "Bearer $accessToken"
        "User-Agent"    = "my-tastytrade-client/1.0"
        "Accept"        = "application/json"
    }
```

成功返回当前授权用户可访问的账户，说明 OAuth API 认证可用。此步骤只验证身份认证与账户可见性，不会提交订单。

## 6. 凭证保管与失效处理

- Client Secret、Refresh Token 和 Access Token 都是敏感凭证；不要发给他人、贴入聊天、提交 Git 或写入普通日志。
- Access Token 是短期凭证；不要将其当成长期登录凭证保存或共享。
- Refresh Token 若遗失或泄露，在 Tastytrade 门户删除对应 Grant，再创建新 Grant；更新客户端保存的凭证。
- 若 Client Secret 重新生成，原有 Grant 会失效；重新创建 Grant 后再验证。
- `401` 通常表示 Token 缺失、无效或过期；重新换取 Access Token 后再验证。
- `403` 表示身份验证通过但 Scope 不足，或该 Grant 无权访问请求的账户/资源。
- 所有 API 请求（包含 OAuth Token 请求）均须带 `User-Agent`。

## 官方资料

- [OAuth2 authentication](https://developer.tastytrade.com/docs/authentication/oauth2/)
- [Get Started](https://developer.tastytrade.com/docs/get-started/)
