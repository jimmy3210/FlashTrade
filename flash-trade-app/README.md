# FlashTrade - 股票交易应用

FlashTrade 是一个与 Spring Boot 后端 API 联动的 Flutter 股票交易应用，灵感来源于 moomoo。支持 iOS、Android、macOS 和 Windows 的跨平台响应式界面。

---

## 功能概览

| 功能 | 说明 |
|------|------|
| 启动页 | 检查 Token 并自动登录，或跳转到登录页 |
| 登录 | JWT 认证，Token 安全存储与自动刷新 |
| 首页 | 总资产展示、持仓 Top 5、日收益柱状图 |
| 投资组合 | 持仓列表、市值与盈亏展示、交易入口 |
| 下单 | 市价/限价、买入/卖出、表单校验与确认对话框 |
| 订单历史 | 订单列表、成交历史、筛选与撤单 |

---

## 技术栈

| 类别 | 技术 |
|------|------|
| 框架 | Flutter 3.x |
| 状态管理 | Riverpod 2.x (`flutter_riverpod`) |
| HTTP 客户端 | Dio 5.x |
| 本地存储 | flutter_secure_storage 9.x |
| 路由 | go_router 13.x |
| 图表 | fl_chart 0.68.x |
| 格式化 | intl 0.19.x |

---

## 支持平台

| 平台 | 最低版本 | 导航方式 |
|------|----------|----------|
| iOS | 14 以上 | BottomNavigationBar |
| Android | 9 (API 28) 以上 | BottomNavigationBar |
| macOS | 10.15 (Catalina) 以上 | NavigationRail |
| Windows | Windows 10 (1903) 以上 | NavigationRail |

> 当屏幕宽度达到 800px 时，界面会自动切换为桌面布局（左侧导航栏）。

---

## 项目结构

```text
lib/
├── main.dart                    # 入口文件（ProviderScope）
├── app.dart                     # MaterialApp.router 与主壳组件
├── core/
│   ├── constants/
│   │   ├── api_constants.dart   # API 端点与 BaseURL 配置
│   │   └── app_colors.dart      # 主题颜色常量
│   ├── network/
│   │   ├── dio_client.dart      # Dio 单例封装
│   │   └── api_interceptor.dart # JWT 自动附加与刷新
│   └── storage/
│       └── secure_storage.dart  # flutter_secure_storage 封装
├── features/
│   ├── auth/                    # 登录与启动页
│   ├── home/                    # 仪表盘与日收益图
│   ├── portfolio/               # 持仓页面
│   ├── trade/                   # 下单页面
│   └── orders/                  # 订单历史与成交记录
└── shared/
    └── widgets/                 # 共享组件，如 PriceText、StatusBadge、StockCard
```

---

## 设置与运行

### 前置条件

- 已安装 Flutter 3.x SDK
- FlashTrade Spring Boot 后端服务已启动

### 安装依赖

```bash
flutter pub get
```

### 运行应用

```bash
# iOS 模拟器
flutter run -d ios

# Android 模拟器
flutter run -d android

# macOS 桌面
flutter run -d macos

# Windows 桌面
flutter run -d windows
```

---

## 本地开发与 Mock 测试

客户端通过 FlashTrade 后端 API 访问业务功能；本地测试时由后端 Mock 券商 API 返回模拟结果，不在 Flutter 客户端内直连券商 API。

```bash
# 先启动后端，再运行客户端
flutter run -d windows
# 或
flutter run -d macos
```

---

## API 连接地址

| 平台 | BaseURL |
|------|---------|
| Android 模拟器 | `http://10.0.2.2:8080` |
| iOS / macOS / Windows | `http://localhost:8080` |

---

## 主题颜色

| 用途 | 颜色 |
|------|------|
| 背景 | `#0D0D0D` |
| 卡片 | `#1A1A1A` |
| 涨 / 买 | `#00C853` |
| 跌 / 卖 | `#FF3D00` |
| 强调 | `#4A90E2` |

---

## 平台配置

### macOS

`flutter_secure_storage` 使用 macOS Keychain 存储敏感信息，项目已配置所需的 entitlements。

### Windows

`flutter_secure_storage` 使用 Windows Credential Manager，无需额外配置。

---

## 当前不支持

- 实时行情 WebSocket 推送
- K 线图
- 推送通知
- 生物识别登录
- Linux 桌面版
