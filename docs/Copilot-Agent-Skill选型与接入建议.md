# Copilot / Agent Skill 选型与接入建议

## 结论

`implementation-quality-loop` 可以作为 FlashTrade 开发流程的参考，但它不是当前 Copilot SDK 会话中已安装、可直接调用的 Skill。调研的上游仓库 [pbredenberg/agent-sdlc](https://github.com/pbredenberg/agent-sdlc) 面向 Cursor 和 Claude Code，包含一组工作流提示和 Agent 工具；不建议把整套插件直接安装到 FlashTrade。

对本项目最实用的做法是采用精简、项目化的质量闭环，并继续以本仓库的 Copilot 指令、后端/前端 instructions 和 Prompt 为准。当前已有配置见 [README 的 Copilot 项目指令与 Prompt](../README.md#copilot-项目指令与-prompt)。

## 调研范围与限制

- 检视上游仓库 README、Skills 目录及与质量、测试、安全、规划、数据库、运维相关的 Skill 定义。
- 上游目录列有 23 个 Skills，以下说明是面向 FlashTrade 的适用性判断，不是对上游内容的逐字复述。
- 上游内容可能持续变化；下表链接指向其 `main` 分支。
- 本次只调研和评估，没有安装插件、运行脚本或修改项目配置来接入这些 Skills。

## 推荐采用的轻量质量闭环

将 `implementation-quality-loop` 的核心步骤用于编码任务：

1. 明确用户目标、验收行为和变更边界；遇到关键行为歧义时先澄清。
2. 查阅适用的项目指令、实现、调用方和相邻测试，确认权威业务入口与安全边界。
3. 做满足目标的最小改动，沿用项目已有架构、命名和测试模式。
4. 执行覆盖变更的最小充分测试、分析或构建；记录准确命令与结果。
5. 根据失败证据修复根因并重新验证，不把未运行的检查报告为通过。
6. 汇报实现、验证结果、未解决风险和安全边界。

这套闭环与现有项目约定基本一致。**不要照搬上游中会自动创建/删除计划文件或要求创建 Git commit 的分支**：除非用户明确要求，否则不提交、不删除用户文件，也不擅自创建执行计划。任何导入的 Skill 都必须服从本仓库与当前会话的指令。

## 23 个 Skills 对 FlashTrade 的适用性

| Skill | 建议 | 对本项目的判断 |
| --- | --- | --- |
| [implementation-quality-loop](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/implementation-quality-loop) | **推荐借鉴** | 采用上面的验收—实现—验证—汇报闭环；不采用自动提交、删除计划文件等副作用。 |
| [api-test-suite-builder](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/api-test-suite-builder) | **适配后使用** | 可借鉴接口测试场景拆分；生成的测试技术必须改为 Spring Boot、JUnit、MockMvc 等项目现有模式，不能直接套用 Node/Python 工具链。 |
| [security-change-review](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/security-change-review) | **仅作辅助** | 账户、认证、授权、交易或敏感数据变更可用作检查清单；不得替代项目安全指令及专门的安全审查流程。 |
| [qa-acceptance-validator](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/qa-acceptance-validator) | **按需使用** | 对高风险或跨模块需求，可核对验收标准和验证证据；普通改动与质量闭环、CI 有较多重叠。 |
| [architecture-slice-planner](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/architecture-slice-planner) | **按需使用** | 适合跨后端、Flutter、管理端和 Mock 的较大功能拆分；小型缺陷修复不需要额外规划流程。 |
| [observability-designer](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/observability-designer) | **按需使用** | 新增关键路径的日志、指标、追踪或告警时参考；遵循项目脱敏、审计和数据保留要求，不预设项目采用某个监控平台。 |
| [database-designer](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/database-designer) | **谨慎按需使用** | 可参考建模和索引分析；必须按 MySQL、JPA 和现有 schema 验证，不能照搬其他数据库的 SQL 或通用迁移约定。 |
| [migration-architect](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/migration-architect) | **谨慎按需使用** | 数据库迁移规划时可辅助识别升级影响；已执行的 Flyway 脚本不可修改，结构变更须新增后续迁移，并检查升级与回滚影响。 |
| [devops-operations-readiness](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/devops-operations-readiness) | **按需使用** | Docker、CI、部署或运维准备任务可参考；固定镜像 digest、BuildKit 缓存和 Compose 等项目规则优先。 |
| [agile-product-owner](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/agile-product-owner) | **按需使用** | 用户故事、优先级或验收条件整理时有用；不必把日常工程任务改造成 Sprint/Story 流程。 |
| [business-analyst-requirements-pack](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/business-analyst-requirements-pack) | **按需使用** | 需求来源分散或约束不清时，可用来区分事实、假设、范围和待确认问题；不应让模板增加无关文档负担。 |
| [gherkin-scenario-writer](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/gherkin-scenario-writer) | **按需使用** | 需要业务验收场景或 BDD 时使用；项目未要求所有测试都采用 Gherkin，不应强制新增 Feature 文件和工具链。 |
| [pr-review-expert](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/pr-review-expert) | **按需使用** | PR 审查任务可参考其影响面和兼容性检查；本仓库已有只读审查 Prompt 和代码审查能力，不必重复安装。 |
| [pr-packager](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/pr-packager) | **按需使用** | 用户要求准备 PR 描述、风险和测试计划时有用；不得自行创建 PR、推送或夸大未执行的验证。 |
| [release-manager](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/release-manager) | **按需使用** | 版本发布、变更日志和发布准备任务可参考；不应自动改版本、创建分支或触发部署。 |
| [execution-plan-author](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/execution-plan-author) | **仅用户要求时使用** | 只用于明确要求编写执行计划的任务；计划目录和格式需先与项目现有文档约定对齐。 |
| [execution-plan-dispatcher](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/execution-plan-dispatcher) | **不默认启用** | 要求按计划调度新 Agent，并将计划文件删除和 Git commit 作为完成条件；与本项目默认的工作区保护和不擅自提交规则冲突。 |
| [agents-md-author](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/agents-md-author) | **暂不需要** | 仓库已有 `.github/copilot-instructions.md`、路径匹配 instructions 和 Prompt；另建 `AGENTS.md` 可能造成多份规则重复或冲突。确有其他 Agent 运行时需求时再评估。 |
| [agent-designer](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/agent-designer) | **非日常需要** | 仅在明确设计多 Agent 系统、协作协议或 Agent 评估机制时使用；不能作为普通代码任务的默认流程。 |
| [orchestrator-prompt](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/orchestrator-prompt) | **非日常需要** | 用于生成长期运行的仓库编排 Agent 提示；当前项目已有明确的 Copilot 指令和委派规则，不需要重复生成一套总控规则。 |
| [sdlc](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/sdlc) | **不建议整体引入** | 完整生命周期流程对日常小步修改偏重，且可能带入额外 Agent、计划文件和提交约定。 |
| [workflow-orchestrator-routing](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/workflow-orchestrator-routing) | **不建议默认引入** | 会把任务导向上游特定编排体系；项目现有任务委派规则和工具能力应优先。 |
| [gitops-workflow](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/gitops-workflow) | **当前不适用** | 面向 GitOps 工作流；项目现有部署和 CI 方式不应因引入 Skill 而迁移。 |
| [istio-traffic-management](https://github.com/pbredenberg/agent-sdlc/tree/main/skills/istio-traffic-management) | **当前不适用** | 面向 Istio 流量管理；当前项目没有采用 Istio 的架构需求。 |

“不建议默认引入”不表示这些 Skills 在其目标任务中没有价值，而是指不应作为 FlashTrade 每个开发任务都自动执行的常驻流程。

## 接入边界与冲突处理

1. **不是可直接调用的 Copilot Skill。** 上游插件面向 Cursor/Claude Code；当前仓库的 `.github/prompts/` 是 Copilot Chat 可选用的 Prompt 模板，两者不是同一安装机制。
2. **不需要整包安装。** 如未来需要接入，应逐个审查 Skill 的指令、工具调用、脚本和文件副作用，再决定是否改写成项目 Prompt 或 instructions；不直接执行第三方安装脚本。
3. **项目规则优先。** FlashTrade 的安全、架构、测试、Docker、Flyway 和工作区保护规则高于导入的通用建议。不得以“Skill 要求”为由绕过授权、连接真实账户、执行真实交易、清空数据卷或修改已执行迁移。
4. **不重复维护通用流程。** 现有单元测试 Prompt、只读代码审查 Prompt 和路径匹配 instructions 已覆盖常见需求。新增 Prompt 应有明确缺口，并限定适用范围。
5. **安全审查保持原流程。** 外部 Skill 的安全检查清单不替代针对安全审查请求的专用审查能力，也不能把前端限制或设计说明当成后端安全控制已验证的证据。

## 建议

当前不安装整套 `agent-sdlc`。在现有指令下采用上述轻量质量闭环；仅在需要时借鉴 API 测试、安全变更审查、验收验证、数据库迁移和运维准备等专项 Skill。若后续要将其中某项固化为仓库 Prompt，再针对该项单独评审并验证。
