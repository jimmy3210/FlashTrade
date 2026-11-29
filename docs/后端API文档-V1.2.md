# FlashTrade 后端 API 文档

**版本**: 1.2  
**日期**: 2026-07-26  
**状态**: 一对一绑定 + 交易端账户查询完整实现

> **历史版本说明**：本文是 2026-07-26 的 V1.2 快照，不是当前 API 契约。尤其不要把旧示例中的 `LIVE` 默认值或客户端直连券商端点用于现行实现。当前 Tastytrade 环境由管理端券商账户的 `apiEnvironment` 选择（`MOCK`/`SANDBOX`/`LIVE`），并由服务端部署准入和对应 Secret 限制；参见 [Tastytrade 账户说明](./api/tastytrade/accounts.md)、[生产接入 Runbook](./api/tastytrade/production-setup.md) 和 [MOCK/Sandbox 测试说明](./api/tastytrade/mock-and-sandbox-test-plan.md)。

**响应格式状态**：当前后端及 Flutter/Web 自有客户端已按 V1 `code/message/data` 契约迁移；`code` 使用稳定业务码，HTTP 状态独立表达，错误 `data` 包含 `fieldErrors` 和服务端生成/验证的 `traceId`。本文件中早期端点示例可能保留历史包装，实际响应以 API 规格书及运行代码为准。完整 API 回归和已部署调用方升级仍待验收。

---

## 📌 API 总览

### 基础信息
- **基础 URL**: `http://localhost:8080/api/v1`
- **认证**: JWT Bearer Token (`Authorization: Bearer {token}`)
- **响应格式**: JSON
- **默认时区**: UTC (数据库 CURRENT_TIMESTAMP)

---

## 🔐 认证

### 获取 Token
```http
POST /auth/login
Content-Type: application/json

{
  "username": "trader01",
  "password": "password123"
}
```

**响应** (200 OK):
```json
{
  "success": true,
  "data": {
    "token": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...",
    "username": "trader01",
    "role": "ROLE_TRADER"
  }
}
```

**所有 API 调用均需在请求头中包含**:
```
Authorization: Bearer {token}
```

---

## 1️⃣ 交易操作 API

### 1.1 下单 / Place Order

```http
POST /v1/trade/order
Authorization: Bearer {token}
Content-Type: application/json

{
  "symbol": "AAPL",
  "side": "BUY",
  "quantity": 10,
  "limitPrice": 150.50,
  "clientOrderId": "order_20260726_001"
}
```

**Query 参数**:
- `accountId` (string, required): 目标交易账户 ID

**请求体**:
```typescript
{
  symbol: string;           // 股票代码（NASDAQ/NYSE）
  side: "BUY" | "SELL";     // 买入/卖出
  quantity: number;          // 数量
  limitPrice?: number;       // 限价（若为 0 则市价）
  clientOrderId?: string;    // 客户端订单 ID（用于幂等）
}
```

`clientOrderId` 可选，建议每个订单请求提供不超过 100 个字符的唯一 ID。服务端按用户、账户和券商保存该 ID；相同 ID 的成功重试返回已有委托，不会再次下单。券商明确拒绝时，订单会以 `REJECTED` 状态保存在订单列表中，接口返回失败及拒绝原因；只有请求结果确实无法确认时才返回 HTTP 409（`ORDER_RESULT_UNCONFIRMED`）。客户端不得自动重放结果未知的订单。明确拒绝后可使用新的 ID 发起新的订单请求。未提供 `clientOrderId` 时不提供请求幂等保证。

**响应** (200 OK):
```json
{
  "success": true,
  "data": {
    "externalOrderId": "123456789",
    "status": "SUBMITTED",
    "symbol": "AAPL",
    "side": "BUY",
    "quantity": 10,
    "limitPrice": 150.50,
    "filledQuantity": 0,
    "avgFillPrice": null,
    "createdAt": "2026-07-26T10:30:45Z"
  }
}
```

**错误响应** (400/401/500):
```json
{
  "success": false,
  "error": "用户未绑定券商账户",
  "errorCode": "RESOURCE_NOT_FOUND"
}
```

---

### 1.2 撤单 / Cancel Order

```http
DELETE /v1/trade/order/{externalOrderId}
Authorization: Bearer {token}

?accountId=123456789
```

**Path 参数**:
- `externalOrderId` (string, required): 券商侧委托 ID

**Query 参数**:
- `accountId` (string, required): 交易账户 ID

**响应** (200 OK):
```json
{
  "success": true,
  "data": null
}
```

---

### 1.3 查询委托状态 / Order Status

```http
GET /v1/trade/order/{externalOrderId}/status
Authorization: Bearer {token}

?accountId=123456789
```

**Path 参数**:
- `externalOrderId` (string, required): 委托 ID

**Query 参数**:
- `accountId` (string, required): 交易账户 ID

**响应** (200 OK):
```json
{
  "success": true,
  "data": {
    "externalOrderId": "123456789",
    "status": "FILLED",
    "symbol": "AAPL",
    "side": "BUY",
    "quantity": 10,
    "filledQuantity": 10,
    "avgFillPrice": 150.45,
    "createdAt": "2026-07-26T10:30:45Z",
    "updatedAt": "2026-07-26T10:35:22Z"
  }
}
```

---

### 1.4 ⭐ 获取用户当前账户 / Current Account (NEW)

```http
GET /v1/trade/current-account
Authorization: Bearer {token}
```

**用途**: 客户端查询用户当前绑定的券商账户及其 API 环境配置

**响应** (200 OK):
```json
{
  "success": true,
  "data": {
    "id": 1,
    "companyId": 2,
    "companyName": "Example Company",
    "brokerId": 2,
    "brokerCode": "ETRADE",
    "brokerName": "E*TRADE",
    "accountNo": "•••••6789",
    "accountType": "CASH",
    "status": "ACTIVE",
    "apiEnvironment": "LIVE",
    "devAccountId": 10,
    "currentBindingUsername": "trader01",
    "currentBindingUserId": 5
  }
}
```

**关键字段说明**:
- `accountNo`: 仅显示脱敏账号；完整账号不通过交易端当前账户接口返回
- `apiEnvironment`: `"MOCK"`（仅本地模拟）| `"SANDBOX"`（沙箱）| `"LIVE"`（生产）；Tastytrade 账户必须由管理端显式设置
- `currentBindingUsername`: 当前使用该账户的用户名（通常与 username 相同）
- `status`: "ACTIVE" | "SUSPENDED" | "CLOSED"

**错误响应** (404):
```json
{
  "success": false,
  "error": "用户未绑定券商账户",
  "errorCode": "RESOURCE_NOT_FOUND"
}
```

---

### 1.5 一键平仓 / Close All Positions

预览和执行均由服务端读取券商持仓；客户端持仓快照不作为下单依据。`accountId` 可选，如提供必须是当前用户绑定的本系统账户 ID。实际支持范围由券商适配器的持仓、订单预览、平仓方向和下单能力共同决定；不支持的适配器会在提交前拒绝。

#### 预览

```http
POST /api/v1/trade/positions/close-all/preview
Authorization: Bearer {token}
Content-Type: application/json

{
  "clientOperationId": "a1b2c3d4e5f6478899aabbccddeeff00"
}
```

预览会逐笔请求券商订单预览，不提交订单。响应包含账户当前所有非零持仓对应的市价 `DAY` 平仓计划及持仓指纹：

```json
{
  "success": true,
  "data": {
    "clientOperationId": "a1b2c3d4e5f6478899aabbccddeeff00",
    "snapshotFingerprint": "<sha256>",
    "orders": [
      {
        "symbol": "AAPL",
        "side": "SELL",
        "positionEffect": "CLOSE",
        "quantity": 10,
        "orderType": "MARKET",
        "timeInForce": "DAY"
      }
    ]
  }
}
```

客户端必须展示完整订单清单并取得用户明确确认后，才能调用执行接口。券商预览失败、存在其他未完成/结果未知的订单，或持仓数量不能安全表示为整数时，服务端拒绝生成计划。

#### 执行

```http
POST /api/v1/trade/positions/close-all
Authorization: Bearer {token}
Content-Type: application/json

{
  "clientOperationId": "a1b2c3d4e5f6478899aabbccddeeff00",
  "snapshotFingerprint": "<sha256>"
}
```

执行前服务端重新读取持仓并比较指纹；持仓变化时拒绝执行，用户须重新预览和确认。订单按计划串行提交，并在首个拒绝或结果未知时停止后续提交。返回结果中的 `ACCEPTED` 仅代表券商受理，**不代表成交**；`UNKNOWN` 必须先核对券商订单，客户端不得自动重试。

#### 管理员代目标用户平仓

管理员在管理端按目标用户发起预览和确认。`userId` 仅用于指定目标用户，服务端会重新读取其当前绑定账户，不接受客户端传入券商账号作为授权依据。

```http
POST /positions/close_all/preview
POST /positions/close_all
```

超级管理员可跨公司；风险管理员只能操作当前分配公司的用户。管理员路径仅允许非生产环境，`LIVE` 一律拒绝。当前 Tastytrade 可按账户配置使用 `SANDBOX` 或 `MOCK`；E*TRADE、Schwab、Tastyworks 仅在券商运行模式和账户环境均为 `MOCK` 时开放，真实 SANDBOX 平仓尚未实现。执行前必须提交预览返回的 `clientOperationId` 和 `snapshotFingerprint`；服务端重新校验公司 Scope、绑定关系、运行环境、账户风险状态和持仓指纹，并记录操作者及执行结果。券商适配器不支持的账户会返回错误且不提交订单。`ACCEPTED` 仍不代表成交，结果未知时禁止盲目重试。

---

## 2️⃣ 管理员 API

### 2.1 券商账户列表 / Account List

```http
GET /admin/broker-accounts
Authorization: Bearer {token}
```

**权限**: `ROLE_ADMIN`

**响应** (200 OK):
```json
{
  "success": true,
  "data": [
    {
      "id": 1,
      "companyId": 2,
      "companyName": "Example Company",
      "brokerId": 2,
      "brokerCode": "ETRADE",
      "brokerName": "E*TRADE",
      "accountNo": "•••••6789",
      "accountType": "CASH",
      "status": "ACTIVE",
      "apiEnvironment": "LIVE",
      "devAccountId": 10,
      "currentBindingUsername": "trader01",
      "currentBindingUserId": 5
    },
    {
      "id": 2,
      "userId": 5,
      "username": "trader01",
      "brokerId": 3,
      "brokerCode": "SCHWAB",
      "brokerName": "Charles Schwab",
      "accountNo": "987654321",
      "accountType": "MARGIN",
      "status": "ACTIVE",
      "apiEnvironment": "SANDBOX",
      "devAccountId": 11,
      "currentBindingUsername": null,
      "currentBindingUserId": null
    }
  ]
}
```

**列表特性**:
- 返回调用者 Scope 内各公司的券商账户；账户与用户可独立存在
- `currentBindingUsername` 和 `currentBindingUserId` 表示当前绑定用户（均为 null 表示未绑定）
- 按 id 升序排列

---

### 2.2 创建券商账户 / Create Account

```http
POST /admin/broker-accounts
Authorization: Bearer {token}
Content-Type: application/json

{
  "companyId": 2,
  "brokerName": "E*TRADE",
  "accountNo": "123456789",
  "accountType": "CASH",
  "status": "ACTIVE",
  "devAccountId": 10,
  "apiEnvironment": "LIVE"
}
```

**请求体**:
```typescript
{
  companyId: number;                 // 所属公司 ID (required)
  brokerName: string;                // 券商名称 (required)
  accountNo: string;                 // 账户号 (required)
  accountType?: "CASH" | "MARGIN";   // 账户类型 (default: CASH)
  status?: "ACTIVE" | "SUSPENDED" | "CLOSED";  // 状态 (default: ACTIVE)
  devAccountId?: number;             // 开发者账号 ID (optional)
  apiEnvironment?: "MOCK" | "SANDBOX" | "LIVE";  // Tastytrade 必须显式指定；不默认 LIVE
}
```

**响应** (200 OK):
```json
{
  "success": true,
  "data": {
    "id": 3,
    "companyId": 2,
    "companyName": "Example Company",
    "brokerId": 2,
    "brokerCode": "ETRADE",
    "brokerName": "E*TRADE",
    "accountNo": "123456789",
    "accountType": "CASH",
    "status": "ACTIVE",
    "apiEnvironment": "LIVE",
    "devAccountId": 10,
    "currentBindingUsername": null
  }
}
```

**验证规则**:
- ✅ companyId 必须指向有效且启用的公司
- ✅ 创建账户不会创建当前绑定；未绑定账户仍归属于该公司
- ✅ brokerName 必须匹配 t_broker 中的 broker_code 或 broker_name
- ✅ accountNo 在同一券商内不能重复
- ✅ devAccountId 必须属于该券商
- ✅ Tastytrade 的 apiEnvironment 只能是 "MOCK"、"SANDBOX" 或 "LIVE"；创建时不可省略并隐式落到 LIVE
- ✅ accountType 只能是 "CASH" 或 "MARGIN"

---

### 2.3 更新券商账户 / Update Account

```http
PUT /admin/broker-accounts/{id}
Authorization: Bearer {token}
Content-Type: application/json

{
  "companyId": 2,
  "brokerName": "E*TRADE",
  "accountNo": "123456789",
  "accountType": "MARGIN",
  "status": "ACTIVE",
  "devAccountId": 10,
  "apiEnvironment": "SANDBOX"
}
```

**Path 参数**:
- `id` (number, required): 账户 ID

**请求体**: 同创建接口

**验证规则**:
- ✅ companyId 必须与账户原所属公司一致；普通更新不得转移账户公司归属
- ✅ 账户更新不创建或切换当前绑定；绑定只通过专用绑定接口完成
- ✅ 并发创建冲突由券商账户号唯一约束兜底，返回 `INVALID_ARGUMENT`

**响应** (200 OK): 同创建接口

---

### 2.4 删除/停用账户 / Delete Account

```http
DELETE /admin/broker-accounts/{id}
Authorization: Bearer {token}
```

**Path 参数**:
- `id` (number, required): 账户 ID

**响应** (200 OK):
```json
{
  "success": true,
  "data": null
}
```

**说明**: 不是硬删除，而是将 status 标记为 "CLOSED"

---

### 2.5 ⭐ 查询用户当前账户 / User's Current Account (NEW)

```http
GET /admin/broker-accounts/user/{userId}/current
Authorization: Bearer {token}
```

**Path 参数**:
- `userId` (number, required): 用户 ID

**用途**: 管理员查询某个用户当前绑定的券商账户

**响应** (200 OK):
```json
{
  "success": true,
  "data": {
    "id": 1,
    "companyId": 2,
    "companyName": "Example Company",
    "brokerId": 2,
    "brokerCode": "ETRADE",
    "brokerName": "E*TRADE",
    "accountNo": "•••••6789",
    "accountType": "CASH",
    "status": "ACTIVE",
    "apiEnvironment": "LIVE",
    "devAccountId": 10,
    "currentBindingUsername": "trader01",
    "currentBindingUserId": 5
  }
}
```

普通账户响应只返回脱敏账号；用户、公司和当前绑定字段分别描述不同关系，不再将用户标识作为账户所有权字段。

**错误响应** (404):
```json
{
  "success": false,
  "error": "用户未绑定券商账户: 5",
  "errorCode": "RESOURCE_NOT_FOUND"
}
```

---

### 2.6 ⭐ 为用户设置/切换账户 / Bind Account to User (NEW)

```http
POST /admin/broker-accounts/user/{userId}/bind/{accountId}
Authorization: Bearer {token}
```

**Path 参数**:
- `userId` (number, required): 用户 ID
- `accountId` (number, required): 要绑定的账户 ID

**请求体**: 无 (空 POST)

**用途**: 
1. 为用户首次绑定账户
2. 为用户切换到其他账户

**处理流程**:
1. 验证用户已启用且归属有效启用公司
2. 验证账户存在、状态为 ACTIVE，且属于与用户相同的启用公司
3. 检查该账户是否已被其他用户绑定
4. 在事务中删除用户的旧绑定记录
5. 写入新绑定记录 (`t_user_broker_account_binding`)

绑定表的用户主键及账户唯一约束共同保证两端各最多一个当前绑定；切换不会变更账户所属公司。

**响应** (200 OK):
```json
{
  "success": true,
  "data": {
    "id": 2,
    "companyId": 2,
    "companyName": "Example Company",
    "brokerId": 3,
    "brokerCode": "SCHWAB",
    "brokerName": "Charles Schwab",
    "accountNo": "•••••4321",
    "accountType": "MARGIN",
    "status": "ACTIVE",
    "apiEnvironment": "SANDBOX",
    "devAccountId": 11,
    "currentBindingUsername": "trader01",
    "currentBindingUserId": 5
  }
}
```

**错误响应** (400):
```json
{
  "success": false,
  "error": "该券商账户已被其他用户绑定",
  "errorCode": "INVALID_ARGUMENT"
}
```

**错误响应** (400):
```json
{
  "success": false,
  "error": "券商账户非活跃状态，无法绑定: CLOSED",
  "errorCode": "INVALID_ARGUMENT"
}
```

### 2.7 解除用户当前账户绑定

```http
DELETE /admin/broker-accounts/user/{userId}/bind/{accountId}
Authorization: Bearer {token}
```

仅 `SUPER_ADMIN` 可调用。`accountId` 是发起解绑时页面显示的当前账户 ID，用于避免旧页面状态误解绑用户后来切换的新账户。

- 从 `t_user_broker_account_binding` 删除匹配的用户/账户关系，保留券商账户记录、公司归属、订单和历史数据。
- `t_broker_account.company_id` 表示账户的租户归属；用户的当前绑定只由绑定表表示。
- 用户已无当前绑定时幂等成功。
- 当前绑定已变为其他账户时返回 `INVALID_STATE`；调用方应重新读取绑定状态，不应自动重试。
- 解绑后用户没有可用的当前券商账户，交易请求仍由后端按现有规则拒绝。

**成功响应** (200):
```json
{
  "success": true,
  "data": null
}
```

### 2.8 揭示完整券商账户号

```http
GET /admin/broker-accounts/{id}/reveal-account-number
Authorization: Bearer {token}
```

仅 `SUPER_ADMIN` 可调用。该接口只返回指定账户的完整账号，不返回其他账户字段；调用会记录在管理 API 审计日志中，响应设置 `Cache-Control: no-store`。常规账户列表、详情、创建、更新、绑定及当前账户查询响应中的 `accountNo` 均为脱敏值。账户号不可通过编辑接口修改。

**成功响应** (200):
```json
{
  "code": "SUCCESS",
  "message": "请求成功",
  "data": "完整券商账户号"
}
```

---

## 3️⃣ 用户管理 API

当前管理端使用 `/users`。列表和详情允许平台管理员，以及有明确公司 Scope 的 `ROLE_ADMIN` / `ROLE_COMPANY_ADMIN`；服务端按 `users.company_id` 过滤，跨公司详情按未找到处理，无公司 Scope 默认拒绝。创建、更新、停用和密码修改仅允许 `ROLE_SUPER_ADMIN`。

```http
GET /users
Authorization: Bearer {token}
```

### 3.1 用户详情

```http
GET /users/{id}
Authorization: Bearer {token}
```

### 3.2 创建 / 更新用户

```http
POST /users
PUT /users/{id}
Authorization: Bearer {token}
Content-Type: application/json
```

```json
{
  "username": "trader01",
  "companyId": 42,
  "password": "<initial-password>"
}
```

用户管理接口只负责用户资料，不创建或更新券商账户绑定。旧请求中的 `accountUserId`、`brokerName` 字段已废弃；任一字段提供非空值都会返回 `INVALID_ARGUMENT`。券商账户须通过 `POST /admin/broker-accounts` 创建，再通过 `POST /admin/broker-accounts/user/{userId}/bind/{accountId}` 绑定或切换。`companyId` 必须指向已启用公司；创建和更新都必填。变更公司归属只允许平台管理员；用户当前已绑定账户时，须先经唯一绑定入口解除绑定，否则更新返回 `INVALID_ARGUMENT`。公司变更写入操作审计。用户始终以 `ROLE_TRADER` 创建；更新保留现有角色，不接受客户端角色字段。密码不会写入审计内容。

用户选择公司可调用 `GET /api/v1/admin/companies?page=0&size=100`，并按分页读取全部公司；仅已启用公司可用于创建或变更归属。

### 3.3 停用用户 / 重置密码

```http
POST /users/status
POST /users/{id}/password
Authorization: Bearer {token}
```

上述写操作仅允许 `ROLE_SUPER_ADMIN`。旧用户若 `company_id` 未完成可信映射，将不会出现在公司管理员的列表中。

### 3.4 用户响应字段

成功响应使用统一的 `code/message/data` 契约；`data` 为 `UserAdminDto`：

```typescript
interface UserAdminDto {
  userId: number;
  username: string;
  accountUserId: string | null; // 当前绑定的券商账户号，脱敏显示；未绑定时为 null
  brokerName: string | null;
  companyId: number | null;
  companyName: string | null;
  role: string;
  deleteFlag: 0 | 1;
}
```

---

## 📊 数据模型参考

### BrokerAccountDto (券商账户数据传输对象)

```typescript
interface BrokerAccountDto {
  id: number;                              // 账户 ID
  userId: number;                          // 创建者用户 ID
  username: string;                        // 创建者用户名
  brokerId: number;                        // 券商 ID
  brokerCode: string;                      // 券商代码 (ETRADE/SCHWAB/TASTYTRADE/TASTYWORKS)
  brokerName: string;                      // 券商名称
  accountNo: string;                       // 脱敏账户号；完整值需调用 SUPER_ADMIN 揭示接口
  accountType: "CASH" | "MARGIN";          // 账户类型
  status: "ACTIVE" | "SUSPENDED" | "CLOSED";  // 账户状态
  apiEnvironment: "MOCK" | "SANDBOX" | "LIVE"; // Tastytrade 账户环境；仅作展示，交易仍调用 FlashTrade API
  devAccountId?: number;                   // 开发者账号 ID
  currentBindingUsername?: string;         // 当前使用者用户名 (null=未绑定)
  currentBindingUserId?: number;           // 当前使用者 ID (null=未绑定)
}
```

### OrderRequest (下单请求)

```typescript
interface OrderRequest {
  symbol: string;              // 股票代码
  side: "BUY" | "SELL";        // 买入/卖出
  positionEffect?: "OPEN" | "CLOSE"; // 可省略；省略时后端按券商当前持仓推断
  orderType: "MARKET" | "LIMIT";
  quantity: number;            // 数量
  limitPrice?: number;         // 限价单价格
  timeInForce?: string;        // 有效期，默认 DAY
  clientOrderId?: string;      // 客户端订单 ID (用于幂等)
}
```

省略 `positionEffect` 时，后端按券商当前持仓和买卖方向判定。若订单数量跨越现有反向持仓，服务端先提交平仓单；券商受理后（尚不代表成交）再提交剩余开仓部分，期间仓位可能暂时偏离预期。第一笔失败或结果未确认时，不提交第二笔。

### PlaceOrderResult (下单结果)

```typescript
interface PlaceOrderResult {
  externalOrderId: string;     // 券商侧委托 ID
  status: string;              // 委托状态
  symbol: string;
  side: "BUY" | "SELL";
  quantity: number;
  filledQuantity: number;      // 已成交数量
  avgFillPrice?: number;       // 平均成交价
  createdAt: string;           // 创建时间 (ISO8601)
  updatedAt?: string;          // 更新时间 (ISO8601)
}
```

### BrokerOrder (委托详情)

```typescript
interface BrokerOrder {
  externalOrderId: string;
  status: string;              // PENDING | PARTIALLY_FILLED | FILLED | CANCELED | REJECTED
  symbol: string;
  side: "BUY" | "SELL";
  quantity: number;
  filledQuantity: number;
  avgFillPrice?: number;
  createdAt: string;
  updatedAt?: string;
}
```

---

## ⚙️ 技术细节

### 事务保证

**账户绑定操作** (`POST /admin/broker-accounts/user/{userId}/bind/{accountId}`) 使用 `@Transactional`:
```
START TRANSACTION;
  DELETE FROM t_user_broker_account_binding WHERE user_id = ?;              -- 解绑旧账户
  INSERT INTO t_user_broker_account_binding (user_id, broker_account_id)
    VALUES (?, ?);                                                           -- 绑定新账户
COMMIT;
```

**失败时**自动回滚，保证一致性。

### 数据库约束

```sql
CREATE TABLE t_user_broker_account_binding (
    user_id BIGINT NOT NULL PRIMARY KEY,
    broker_account_id BIGINT NOT NULL UNIQUE,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (broker_account_id) REFERENCES t_broker_account(id) ON DELETE CASCADE
);
```

- 用户 ID 主键保证每个用户最多一个当前绑定；账户 ID 唯一约束保证每个账户最多绑定给一个用户。
- 外键保证绑定记录只能指向存在的用户和账户。

### 查询优化

**列表查询包含 3 个 LEFT JOIN** 以一次性获取完整信息:
```sql
SELECT a.*, c.name AS company_name, b.*, u_bind.username AS current_binding_username
FROM t_broker_account a
LEFT JOIN t_broker b ON a.broker_id = b.id                -- 券商信息
LEFT JOIN t_company c ON a.company_id = c.id              -- 账户所属公司
LEFT JOIN t_user_broker_account_binding binding
  ON a.id = binding.broker_account_id                     -- 当前绑定关系
LEFT JOIN users u_bind ON binding.user_id = u_bind.id
  AND u_bind.company_id = a.company_id                    -- 同公司当前绑定用户
```

---

## 🔍 常见错误码

| 错误码 | HTTP | 说明 | 示例 |
|--------|------|------|------|
| RESOURCE_NOT_FOUND | 404 | 资源不存在 | 用户/账户 ID 不存在 |
| INVALID_ARGUMENT | 400 | 参数不合法 | Tastytrade 环境值不是 MOCK/SANDBOX/LIVE |
| UNAUTHORIZED | 401 | 认证失败 | Token 无效或过期 |
| FORBIDDEN | 403 | 权限不足 | 非 ADMIN 用户访问管理接口 |
| CONFLICT | 409 | 业务冲突 | 账户已被他人绑定 |
| INTERNAL_ERROR | 500 | 服务器错误 | 数据库操作失败 |

---

## 📋 API 版本历史

### v1.2 (2026-07-26) - 一对一绑定新增
- ✅ `GET /v1/trade/current-account` - 客户端查询当前账户
- ✅ `GET /admin/broker-accounts/user/{userId}/current` - 查询用户绑定账户
- ✅ `POST /admin/broker-accounts/user/{userId}/bind/{accountId}` - 为用户绑定/切换账户
- ✅ BrokerAccountDto 新增 `currentBindingUsername` 字段

### v1.1 (2026-07-24) - API 环境支持
- ✅ 账户 CRUD 的环境字段须按实际券商契约处理；Tastytrade 使用 MOCK/SANDBOX/LIVE，且不存在默认 LIVE
- ✅ 数据库 V17 迁移

### v1.0 (2026-07-20) - 初始版本
- ✅ 基础券商账户 CRUD
- ✅ 下单、撤单、委托查询

---

**API 文档完成日期**: 2026-07-26  
**最后更新**: 一对一绑定系统完整实现
