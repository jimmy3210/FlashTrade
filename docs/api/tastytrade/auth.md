# Tastytrade OAuth2 / Token 说明

## 1. OAuth2 基础

tastytrade 采用 OAuth2 进行身份认证，所有 API 请求都需要使用 `access_token`。

## 2. 创建 OAuth 应用

开发者需要在 tastytrade 账户中创建 OAuth Application，获得：

- `client_id`
- `client_secret`

## 3. 生成 Grant

账户所有者在 Tastytrade 用户门户为 OAuth 应用创建 personal Grant 后，会得到 `refresh_token`。Grant 列表中的 `G...` 是 Grant ID，用于管理或撤销 Grant，不是 `refresh_token`；应复制创建结果中单独标注的 `REFRESH TOKEN`。它是授权凭证，不是 Tastytrade 登录密码，也不是 FlashTrade 管理员登录会话的 Refresh Token。

当前 FlashTrade 管理端没有跳转到 Tastytrade 的 OAuth 授权/Grant 创建页面；管理员需要先在 Tastytrade 完成 Grant，再把 Refresh Token 与同一应用的 Client Secret 一起填入对应券商账户。personal Grant 只授权其所有者的账户。

## 4. 获取 Access Token

### 接口

```http
POST https://api.tastyworks.com/oauth/token
```

Sandbox：

```http
POST https://api.cert.tastyworks.com/oauth/token
```

### 请求体

```json
{
  "grant_type": "refresh_token",
  "refresh_token": "<refresh_token>",
  "client_secret": "<client_secret>"
}
```

请求需设置 `Content-Type: application/json` 和 `User-Agent: product/version`。个人 Grant 仅能访问该用户自己的账户；若要为其他用户提供授权，需先完成 Tastytrade 第三方应用认证。

FlashTrade 在保存账户凭证时会自动调用所选环境的 Token Endpoint，换取短期 Access Token 并验证账户归属；后续 Access Token 到期也由后端使用已保存的凭证自动刷新。管理员不需要手动获取或填写 Access Token。

### 响应示例

```json
{
  "access_token": "eyJhbGciOi...",
  "token_type": "Bearer",
  "expires_in": 900
}
```

## 5. 使用 Authorization Header

```http
Authorization: Bearer <access_token>
User-Agent: your-client/1.0
```

## 6. 注意事项

- FlashTrade 仅使用 OAuth2；不支持已停用的旧 Session/API Key Bearer 登录方式
- Access Token 通常 15 分钟有效
- 失效后需要重新获取
- Refresh Token 长期有效；刷新不会轮换 Refresh Token
- `client_secret` 需要妥善保管
- 建议先在 Sandbox 环境测试
