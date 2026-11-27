# Tastytrade Sandbox Environment

## 1. 基本地址

- Sandbox REST API: `https://api.cert.tastyworks.com`
- Sandbox Account Streamer: `wss://streamer.cert.tastyworks.com`

Sandbox 与 Production 使用不同的账户、OAuth 应用和凭证，不可混用。

## 2. Sandbox 行为与限制

- Sandbox 支持 OAuth2、客户/账户管理、余额与持仓、订单提交/查询/撤单/改单、复杂订单校验和 Dry Run。
- Sandbox 行情为延迟数据，不提供真实市场数据。
- Sandbox 的成交规则属于测试系统行为，不代表真实市场撮合。
- Net liquidating value history 与部分 market metrics 不可用。

## 3. OAuth2 配置

请在部署环境或 Secret Manager 中配置 Sandbox 专用的 Client ID、Client Secret 和 Refresh Token。不得将凭证、Access Token 或账户识别信息写入源代码、文档、测试夹具或日志。

Sandbox Token endpoint:

```http
POST https://api.cert.tastyworks.com/oauth/token
Content-Type: application/json
```

请求 JSON 字段为 `grant_type=refresh_token`、`refresh_token` 和 `client_secret`。成功响应包含短期 `access_token` 与 `expires_in`；刷新不会轮换 Refresh Token。后续 REST 请求使用 `Authorization: Bearer <access_token>`。

## 4. Account Streamer

FlashTrade 已实现 Account Streamer 通知处理：通知仅触发 REST 同步，不直接更新本地账户账本。该 Stream 默认关闭 (`TASTYTRADE_ACCOUNT_STREAM_ENABLED=false`)；启用时要求服务端映射账户处于同一个非 Mock 环境。Sandbox 与 Production 混用时会安全停用单一 Stream。尚未使用真实 Sandbox/Production 账户完成联调；启用前仍须按官方当前协议和 [账户说明](./accounts.md) 执行隔离验收。

## 5. 安全处置

此文档曾包含 Sandbox 凭证类敏感信息，现已移除。若相关内容曾进入 Git 历史或其他副本，应立即在 Tastytrade 撤销并轮换相关凭证，并按仓库密钥事件流程清理历史；仅从当前文件删除不能使已泄露凭证失效。
