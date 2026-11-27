# FlashTrade lib 依赖版本更新履历

**记录日期**：2026-11-20
**更新范围**：只记录已落盘到清单或锁文件并完成验证的版本变更。
**升级策略**：优先修补安全线和兼容补丁，不跨主要框架迁移线。

## 1. flash-trade-api

| 依赖或工具 | 升级前 | 升级后 | 方向 | 升级原因 | 验证结果 | 备注 |
|---|---|---|---|---|---|---|
| Spring Boot | 3.5.7 | 3.5.16 | 上升 | 采用同一主线的安全补丁，修补框架和 BOM 间的问题，避免跳到尚需迁移评审的 4.x | `mvn test`：166 项，0 失败、0 错误、0 跳过 | 不能视为长期支持线；Spring Boot 4.x 仍为后续独立迁移 |
| JJWT | 0.12.6 | 0.13.0 | 上升 | 更新 JWT API 和实现库，同时保留现有 `jti`、Refresh Token、轮换、黑名单语义 | API 认证和会话定向测试随全量套件通过 | 真实 Redis/数据库会话与旧客户端兼容仍需端到端验证 |
| SpringDoc OpenAPI | 2.8.6 | 2.10.1 | 上升 | 更新 Spring 3.x 的兼容安全补丁线，暂不跳到需要独立评估的 3.x | API 全量测试通过 | 已保留 Swagger/OpenAPI 接口测试项 |
| Lombok | 1.18.46 | 1.18.48 | 上升 | 使用与 Java 21 更新的注解处理器补丁 | Java 21 编译和 166 项测试通过 | 无实体或业务逻辑变更 |
| Resilience4j Spring Boot 3 | 2.2.0 | 2.2.0（先尝试 2.4.0 后回退） | 降级/回退 | 2.4.0 与 Spring Cloud 2025.0.0/Spring 6.2 混合后出现 `RxJava3FallbackDecorator` 缺失，容器无法启动；恢复全线 2.2.0 | 回退后全量 167 项通过；容器健康、登录、刷新、登出和 `/me` 冒烟通过 | 不与 Spring Cloud BOM 混合主次版本 |
| Logstash Logback Encoder | 8.0 | 9.0 | 上升 | 更新结构化日志编码器版本 | API 全量测试通过 | 需继续验证脱敏字段、JSON 日志和 trace/MDC |
| Fastjson2 | 2.0.45 | 2.0.66 | 上升 | 更新序列化依赖补丁线，降低已知或潜在反序列化风险 | API 全量测试通过 | 未直接选择 Android/平台专用构件；仍需验证任意字段反序列化和异常响应 |
| Maven Compiler Plugin | 3.13.0 | 3.16.0 | 上升 | 更新 Java 21 编译插件，补齐构建工具安全和兼容性 | Maven 编译和测试通过 | Maven 版本仍需按最低版本规则固定 |
| JaCoCo Maven Plugin | 未明确固定，实际解析 0.8.16 | 0.8.16 | 固定补充 | 消除隐式插件版本，固定覆盖率工具版本 | API 测试和 JaCoCo 报告成功 | 使用现有覆盖率规则，不改变最低覆盖率门槛 |
| `/api/v1/auth/me` 认证主体处理 | 无空主体判空，空主体可能进入会话 DTO | 增加判空并抛出 `UNAUTHORIZED` | 修正 | 修复升级后/异常场景下空认证主体可能产生 500 或异常响应 | Auth 定向测试 12 项通过；全量 167 项通过 | 应继续通过真实启动后的 HTTP `/me` 验证 |
| Spring Cloud | 2025.0.0 | 2025.0.0 | 不变 | 与 Spring Boot 3.5.16 协调线兼容，未单独升级 | Maven 全量测试通过 | 后续 Spring Boot 4.x 迁移时须同一评审 |
| QuickFIX/J | 2.3.1 | 2.3.1 | 不变 | 属 FIX 协议主兼容范围，本轮不跨到 3.x | 未新增/破坏现有 FIX 测试 | 3.0.2 保持为独立迁移候选 |
| Flyway runtime/plugin | runtime 11.7.2；plugin 10.5.0 | runtime 11.7.2；plugin 10.5.0 | 不变 | 已在隔离 MySQL 完成迁移验证，但主版本工具升级需回归迁移和升级历史 | V1–V28 隔离迁移未因本轮依赖升级重跑；仍保持先前成功证据 | 后续升级须包含新建库、升级库、回滚兼容和数据保留 |
| Micrometer Tracing Brave | 1.5.5 | 1.5.5 | 不变 | 未与 Spring Boot 主线一起单独跨版本 | 未升级 | 与目标 Spring Boot 版本统一评审 |

本轮未修改任何 Flyway 已执行迁移脚本。

## 2. flash-trade-mock

| 依赖或工具 | 升级前 | 升级后 | 方向 | 升级原因 | 验证结果 | 备注 |
|---|---|---|---|---|---|---|
| Spring Boot | 3.5.7 | 3.5.16 | 上升 | 与 API 保持同一框架补丁线，减少 mock 与正式 API 的行为差异 | `mvn test`：4 项，0 失败、0 错误、0 跳过 | 未升级业务状态机；失败场景闭环仍待实现 |

## 3. flash-trade-app

### 直接依赖

| 依赖 | 清单约束升级前 | 清单约束升级后 | 锁文件升级前 | 锁文件升级后 | 方向 | 升级原因 | 验证结果 | 备注 |
|---|---|---|---|---|---|---|---|---|
| dio | `^5.4.3` | `5.11.1` | 5.9.2 | 5.11.1 | 上升 | 采用最新兼容补丁线，覆盖公开安全公告并减少跨域重定向风险面的修补需求 | `flutter analyze`无问题；19 项测试通过 | 未引入 `dio_http2_adapter`；仍须禁止跨 Origin 重定向携带敏感头 |
| intl | `^0.20.2` | `0.20.3` | 0.20.2 | 0.20.3 | 上升 | 更新日期、数字和本地化兼容补丁 | analyze/test通过 | 无本地化键变更 |

### Flutter pub 锁文件随依赖解析的传递更新

| 依赖 | 升级前 | 升级后 | 方向 | 原因与影响 |
|---|---|---|---|---|
| matcher | 0.12.19 | 0.12.20 | 上升 | 测试工具链传递更新 |
| meta | 1.18.0 | 1.19.0 | 上升 | Flutter SDK 兼容传递更新 |
| test_api | 0.7.11 | 0.7.12 | 上升 | 测试框架传递更新 |
| vector_math | 2.2.0 | 2.4.4 | 上升 | Dart/Flutter SDK 传递更新 |

这些传递依赖随 Dio、intl 和 Pub 解析结果更新，不代表直接依赖主版本迁移。

### Flutter 辅助文件变化

| 文件 | 升级前 | 升级后 | 原因 | 验证 |
|---|---|---|---|---|
| `analysis_options.yaml` | 无明确构建目录排除 | 新增 `build/**`、Android、iOS、Web、Windows、macOS、Linux 排除 | `flutter pub add` 按 Flutter 工具更新分析配置，避免分析生成/平台目录 | `flutter analyze` 无问题 |
| 英文、日文、中文本地化生成文件 | 登录提示行内单行格式 | Dart formatter 将相关 getter拆成多行 | Flutter/Dart 依赖更新流程的格式化副作用，无文案语义变化 | 19 项测试及 analyze通过 |
| `untranslated_messages.json` | 既有状态 | 随当前本地化工具重新生成 | 本地化资源生成一致性更新 | 未新增业务文案 |

### 本轮明确不升级

| 依赖 | 当前 | 候选主版本 | 是否升级 | 原因 |
|---|---|---|---|---|
| flutter_secure_storage | 9.2.4 | 11.2.0 | 否 | 涉及 Android/iOS/macOS/Windows 凭证迁移和平台插件兼容，需独立验收 |
| flutter_riverpod / riverpod_annotation / riverpod_generator | 2.6.x | 3.5.x / 4.0.x | 否 | Provider 和代码生成 API 迁移范围较大 |
| go_router | 13.2.5 | 18.1.4 | 否 | 多主版本路由迁移，需验证深链接、重定向和 ShellRoute |
| fl_chart | 0.68.0 | 1.3.1 | 否 | 图表主版本和图表 API 迁移；当前首发实时 K 线不在范围 |
| Freezed / json_serializable / build_runner | 2.x / 6.x / 2.5.4 | 4.x / 6.15.2 / 2.17.1 | 否 | 不同时跨生成工具链，以免与实体模型回归耦合 |

## 4. flash-trade-web

| 依赖或工具 | 清单约束升级前 | 清单约束升级后 | 锁文件升级前 | 锁文件升级后 | 方向 | 升级原因 | 验证结果 | 备注 |
|---|---|---|---|---|---|---|---|---|
| Vue | `^3.5.24` | `^3.5.46` | 3.5.45 | 3.5.46 | 上升 | 更新 3.5 补丁线；保持 Vue 3 主版本 | typecheck 和生产构建通过 | 暂不升级到 Vue 4 |
| Vue Router | `^4.6.4` | `^4.6.5` | 4.6.4 | 4.6.5 | 上升 | 更新路由补丁线 | typecheck/构建通过 | 暂不升级到 5.5.1 |
| Axios | `^1.13.2` | `^1.21.1` | 1.21.0 | 1.21.1 | 上升 | 更新 HTTP 客户端补丁线，验证认证刷新和 CSRF 的兼容性 | npm audit 0 漏洞；构建通过 | 需继续验证重定向和跨 Origin 请求头 |
| Vite | `^7.2.4` | `^7.3.8` | 7.3.7 | 7.3.8 | 上升 | 更新构建工具补丁线 | typecheck/生产构建通过 | 暂不升级到 Vite 8 |
| @vitejs/plugin-vue | `^6.0.1` | `^6.0.11` | 6.0.3 | 6.0.11 | 上升 | 与 Vite 7 和 Vue 3.5 保持兼容补丁线 | 构建通过 | 无插件 API 迁移 |
| vue-tsc | `^3.1.4` | `^3.3.14` | 3.2.2 | 3.3.14 | 上升 | 更新 Vue/TypeScript 类型检查工具 | 双 tsconfig typecheck通过 | 不同步升级 TypeScript 主版本 |
| @types/node | `^24.10.1` | `^24.19.2` | 24.10.7 | 24.19.2 | 上升 | 更新 Node 24 同主线类型补丁 | 构建通过 | TypeScript 未跳到 7 |
| TypeScript | `~5.9.3` | `~5.9.3` | 5.9.3 | 5.9.3 | 不变 | 保持和当前 Vue/Vite 插件兼容线 | typecheck通过 | 7.0.2 保持为主版本迁移候选 |
| Element Plus | `^2.14.8` | `^2.14.8` | 未提取本轮变化 | 未提取本轮变化 | 不变 | 本轮未升级 | npm audit无漏洞；构建通过 | 后续单独评估组件兼容性 |
| crypto-js | `^4.2.0` | `^4.2.0` | 未提取本轮变化 | 未提取本轮变化 | 不变 | 本轮未升级 | 构建通过 | 保持现有密码学用途审查 |

管理端生产构建生成了新 hash 的资源并复制到 API 静态目录。旧静态资源未进行破坏性清理；发布前应核对 [static/admin/](/G:/develop/github-workspace-tradex/FlashTrade/flash-trade-api/src/main/resources/static/admin) 中是否存在不再引用的旧资源。

## 5. CI / Dependabot / 工具链

| 项目 | 升级前 | 升级后 | 方向 | 原因 | 验证 |
|---|---|---|---|---|---|
| Dependabot | 未配置 | 已新增 `.github/dependabot.yml` | 新增 | 每周检查 Maven、npm、Pub、Docker 和 GitHub Actions 更新 | YAML解析通过 |
| GitHub Actions 定时检查 | 无安全 schedule | 每周一 03:17 UTC 定时触发完整 workflow | 新增 | 自动提醒并重跑后端、Mock、Flutter 和 Web 检查 | YAML解析通过；GitHub 实际定时运行历史仍需核对 |
| Maven 最低插件固定性 | JaCoCo 未固定版本 | JaCoCo 固定 `0.8.16` | 固定补充 | 构建可重复性和覆盖率工具兼容性 | Maven 测试及报告成功 |
| Node CI | Node 22 | Node 22 | 不变 | Node 22 仍在安全支持周期内，不直接跳到 24/26 | workflow 未改变 |
| Java CI | Java 21 | Java 21 | 不变 | 保持项目运行时和编译基线 | API/Mock Java 21测试通过 |

## 6. 本次未升级或降级

本轮没有任何安全库主动降级。

未升级项：

- Spring Boot 4.1/4.2
- Spring Framework 7/ Spring Security 主版本迁移
- SpringDoc 3.x
- QuickFIX/J 3.x
- Flyway 13.x
- Flutter Riverpod 3.x
- Flutter Secure Storage 11.x
- go_router 18.x
- Vue Router 5.x
- Vite 8.x
- TypeScript 7.x
- Spring Cloud 到与 Spring Boot 4 对应的新线

这些项没有因为列表中的“最新版本”而合并升级；需按独立迁移任务验证数据库、认证、路由、模型生成、协议和平台存储兼容性。

## 7. 本轮验证汇总

- API：`mvn test`，166 项通过，0 失败、0 错误、0 跳过。
- Mock：`mvn test`，4 项通过。
- Flutter：`flutter analyze` 无问题；19 项测试通过。
- Web：`npm audit --audit-level=high` 无漏洞；Vue 类型检查和 Vite 生产构建通过。
- 补丁格式：`git diff --check`通过。
- 未完成：真实数据库/Redis 登录会话、隔离库升级回归、API 调试启动、Web 浏览器端到端和交易未知状态闭环。
