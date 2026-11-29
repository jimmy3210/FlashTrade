# Tastytrade 订单接口说明

## 1. 下单前校验（Dry Run）

### 接口

```http
POST /accounts/{account_number}/orders/dry-run
```

### 作用

用于验证订单是否合法、是否足够买入力、是否可能被拒绝，不真正下单。

### 请求示例

```json
{
  "time-in-force": "Day",
  "order-type": "Limit",
  "price": 150.25,
  "price-effect": "Credit",
  "legs": [
    {
      "instrument-type": "Equity",
      "symbol": "AAPL",
      "quantity": 1,
      "action": "Sell to Close"
    }
  ]
}
```

### 响应示例

```json
{
  "data": {
    "order": {
      "account-number": "5WT00001",
      "status": "Received"
    },
    "warnings": [],
    "buying-power-effect": {
      "impact": "2.302",
      "effect": "Debit"
    }
  },
  "context": "/accounts/5WT00001/orders/dry-run"
}
```

## 2. 提交订单

### 接口

```http
POST /accounts/{account_number}/orders
```

### 示例：股票市价单

```json
{
  "time-in-force": "Day",
  "order-type": "Market",
  "legs": [
    {
      "instrument-type": "Equity",
      "symbol": "AAPL",
      "quantity": 100,
      "action": "Buy to Open"
    }
  ]
}
```

### 示例：股票期权限价单

```json
{
  "time-in-force": "Day",
  "order-type": "Limit",
  "price": 1.09,
  "price-effect": "Debit",
  "legs": [
    {
      "instrument-type": "Equity Option",
      "symbol": "AAPL  230818C00197500",
      "quantity": 1,
      "action": "Buy to Open"
    }
  ]
}
```

### 响应示例

```json
{
  "data": {
    "order": {
      "id": 771043,
      "status": "Routed",
      "order-type": "Limit"
    }
  },
  "context": "/accounts/5WT0001/orders/"
}
```

## 3. 撤单

### 接口

```http
DELETE /accounts/{account_number}/orders/{id}
```

### 响应示例

```json
{
  "data": {
    "id": 12345,
    "status": "Cancel Requested"
  },
  "context": "/accounts/5WT00001/orders/12345"
}
```

## 4. 改单（Cancel/Replace）

### 接口

```http
PUT /accounts/{account_number}/orders/{id}
```

### 请求示例

```json
{
  "time-in-force": "Day",
  "order-type": "Limit",
  "price": "3.0",
  "price-effect": "Credit",
  "legs": [
    {
      "instrument-type": "Equity Option",
      "symbol": "SPY   191018C00299000",
      "quantity": 1,
      "action": "Buy to Open"
    }
  ]
}
```

## 5. 复杂订单

### 接口

```http
POST /accounts/{account_number}/complex-orders
```

### 示例：OTOCO

```json
{
  "type": "OTOCO",
  "trigger-order": {
    "order-type": "Limit",
    "price": 157.97,
    "price-effect": "Debit",
    "time-in-force": "Day",
    "legs": [
      {
        "instrument-type": "Equity",
        "symbol": "AAPL",
        "action": "Buy to Open",
        "quantity": 100
      }
    ]
  },
  "orders": [
    {
      "order-type": "Limit",
      "price": 198.68,
      "price-effect": "Credit",
      "time-in-force": "GTC",
      "legs": [
        {
          "instrument-type": "Equity",
          "symbol": "AAPL",
          "action": "Sell to Close",
          "quantity": 100
        }
      ]
    }
  ]
}
```

### 取消复杂订单

```http
DELETE /accounts/{account_number}/complex-orders/{id}
```

## 6. 订单字段说明

### 订单类型

- `Limit`
- `Market`
- `Stop`
- `Stop Limit`
- `Notional Market`

## 7. 请求限制、重试与日志

Tastytrade 没有公布这些 REST 订单端点的固定每秒/每端点配额；服务端按动态阈值返回 429，官方资料没有说明 `Retry-After` 或剩余配额 Header。FlashTrade 不对下单、撤单、改单及复杂订单写操作施加本地速率限制，以免系统侧节流延迟交互交易。

- 订单请求形状另有限制，不应与每秒配额混淆：股票、期货与加密货币订单为单腿；股票期权和期货期权订单最多 4 腿；一个 HTTP 请求只针对一个账户。
- 明确收到 Tastytrade 上游 429 时，订单写操作最多重试 3 次，退避约为 1、2、4 秒并带抖动；其他订单拒绝/校验类 4xx 不重试。本地限速拒绝不会自动重试。
- 订单写操作遇到网络错误、超时或 5xx 时不自动重放，因为券商可能已处理请求但响应未到达。必须查询订单状态后再决定后续操作。
- 对带 `clientOrderId` 的下单，服务会在调用券商前将订单意图以 `UNKNOWN` 状态提交到 MySQL；收到带券商订单号的成功响应后再更新为 `PENDING`。网络异常或结果未知时，该记录会持久保留；同一幂等 ID 的后续请求会被拒绝重提，不依赖 Redis 锁的有效期。此记录不会自动与券商对账，需先在券商订单历史中人工核实：若订单已被接受，应跟进原订单；仅确认原请求未被接受后，才可使用新幂等 ID 重提。
- Flutter 客户端会在发送请求前将待确认标记写入按登录用户名隔离的安全存储；结果未知时会暂停后续下单，应用重启或退出登录后仍保留该标记。用户须刷新订单列表并在券商端核对，再显式解除保护；安全存储不可用时不会发送订单。
- 订单列表/详情读取本地按每 3 秒最多 1 次节流；被本地拒绝或上游返回 429 时会明确记录，不会显示为下单成功。
- 系统日志记录 `orders.submit`、`orders.cancel`、`orders.replace`、`orders.preview`、`orders.list` 等脱敏操作名、尝试次数、状态和耗时，不记录账户号、订单号、令牌或订单正文。

重试仅对明确的 429 写请求和安全读取请求适用；不将券商未公布的 REST 配额误写成固定上限。更多规则见[券商 API 请求限速规则](../broker-api-request-limits.md)及官方 [Rate limits & backoff](https://developer.tastytrade.com/docs/guides/rate-limits-and-backoff.md)、[Idempotency & retries](https://developer.tastytrade.com/docs/guides/idempotency-and-retries.md)。

## FlashTrade Adapter 当前接入

- 股票下单、Dry Run、撤单、单笔订单状态查询、改单和复杂订单提交/撤销已接入 Adapter。
- `POST /api/v1/trade/order` 必须提供 `side`（`BUY`/`SELL`）；省略 `positionEffect` 时，后端读取当前券商持仓，以多仓为正、空仓为负推断开平。反向订单不超过现有持仓时按 `CLOSE` 提交；超过时拆为 `CLOSE` 和剩余数量的 `OPEN`，先提交平仓单，收到券商受理后再提交开仓单。受理不代表成交，期间仓位可能暂时偏离预期；第一笔失败或结果未确认时不会提交第二笔。旧 API 客户端仍可显式传 `positionEffect`。
- 动作映射为 `BUY+OPEN` → `Buy to Open`、`BUY+CLOSE` → `Buy to Close`、`SELL+OPEN` → `Sell to Open`、`SELL+CLOSE` → `Sell to Close`。自动推断使用券商实时持仓，不使用本地或客户端缓存；持仓/订单读取无效或存在同标的未完成订单时安全拒绝下单。
- 订单动作会在服务端按券商 Adapter 能力校验；未声明支持的动作在执行 Dry Run/下单前拒绝，不会调用券商。当前 Tastytrade Adapter 声明支持上述四种动作；其他 Adapter 在完成对应映射和验证前保持拒绝。
- Tastytrade Dry Run 仍会检查具体账户的权限、购买力、持仓及订单数量限制；预检拒绝时不会提交真实订单。开空仓须由账户本身具备相应交易权限。
- Tastytrade 下单必须提供客户端生成的 `clientOrderId`；同一订单意图在结果未确认时重试须复用原 ID，编辑订单意图后须使用新 ID。
- 业务端点为 `/api/v1/trade/order/preview`、`PUT /api/v1/trade/order/{externalOrderId}`、
  `/api/v1/trade/complex-order` 和 `DELETE /api/v1/trade/complex-order/{externalComplexOrderId}`。
- Adapter 的订单模型按 Tastytrade `data.items`、`data.order` 和 `legs` 响应解析；成交优先从各 `legs[].fills[]` 映射，并保留对应 leg 的标的与买卖方向。旧的单腿订单级 `fills[]` 响应仍兼容；无法归属到具体 leg 的多腿订单级成交不会被错误展开。
- 真实账户仍被部署配置的 `MOCK` 模式禁用；上述 REST 调用未在 Sandbox 或生产凭证下联调。

### 价格影响

- `Debit`
- `Credit`

### Time In Force

- `Day`
- `GTC`
- `GTD`
- `Ext`
- `GTC Ext`
- `Ext Overnight`
- `GTC Ext Overnight`

### Leg 字段

- `instrument-type`
- `symbol`
- `quantity`
- `action`
