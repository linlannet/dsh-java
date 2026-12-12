# DeepSeek Harness Java v0.2.3 开发说明

> 版本：`v0.2.3` | 开发周期：2026-11-06 ~ 2026-11-27 | 基线：v0.2.2

## 1. 版本概览

v0.2.3 以**移动端接入**为主线，包含三块内容：

1. **移动设备访问开关 + 设备配对重构回归**：该功能在 v0.2.2 修订期（2026-11-05 ~ 11-06）整体下线，本版本按新架构回归——DTO 统一 `*DTO` 后缀、领域模型聚合化（`DeviceCredentialAggregate`）、新增 `mobile-access` 开关（默认关闭）与单元测试。
2. **微信小程序登录（全新）**：`wx.login` 临时 code 经微信 `jscode2session` 换取 `openid`，签发 2 小时会话令牌；未配置凭据时返回 `50300`，不降级匿名登录。
3. **AI 可发现性（全新）**：`AGENTS.md`、`llms.txt`、`docs/md/ai-discoverability.md` 三份机器可读入口。

另包含：全模块 pom 版本 `0.2.2 → 0.2.3`、`ApiKeyAuthInterceptor` 恢复 `devt_` 设备 token 校验、Web 控制台移动访问/设备管理适配。

## 2. 版本亮点

### 2.1 移动访问开关（默认关闭）

- `GET/PUT /api/devices/mobile-access`，`AtomicBoolean` 进程内开关；
- 关闭时拒绝配对码生成与配对（`40300`），并**清空全部未消费配对码**；
- 默认关闭杜绝静默开放，安全边界由桌面端显式控制。

### 2.2 设备配对与凭据生命周期

- 配对码：6 位数字、10 分钟有效、一次性消费；按设备指纹 60 秒 10 次限流（`42900`）；
- 凭据：`devt_<deviceId>_<uuid>` 仅签发时返回一次，服务端只存 SHA-256 摘要；
- 生命周期：吊销立即失效、轮换旧 token 立即失效、指纹唯一防重复配对（`40003`）；
- 鉴权闭环：`ApiKeyAuthInterceptor` 对 `devt_` 前缀无条件强校验（不依赖主 Key 是否配置），失败 401。

### 2.3 微信小程序登录

- 链路：`POST /api/miniapp/login {code}` → `jscode2session`（JDK HttpClient，8s 超时）→ `openid` → 签发 `mini_` 会话令牌（2 小时）；
- 错误码分级：未配置 `50300`、微信拒绝 `40101`、缺 openid `40102`、网络异常 `50200`；
- 凭据管理：`dsh.miniapp.wechat.appid/secret` 经环境变量 `DSH_MINIAPP_WECHAT_APPID/SECRET` 注入，secret 不落盘、不入日志。

### 2.4 AI 可发现性

- `llms.txt`：面向 LLM 的项目摘要（能力、技术栈、命令、模块地图、关联仓库）；
- `AGENTS.md`：AI 编码助手的构建/测试命令、模块布局、代码约定与禁止事项；
- `docs/md/ai-discoverability.md`：dsh-java 系列五仓库（dsh-java / plugins / desktop / mobile / release）的 About 描述与 topics 配置清单。

### 2.5 跨仓协同（桌面运行时）

- `dsh-desktop` 0.2.3 的 Managed 模式**默认仍拉起内嵌 Java JAR**：连接器、EMIS、Bot、数字人等能力由本仓实现，避免默认切换到 `dsh-rust` sidecar 造成功能降级。
- `dsh-rust` 0.2.3 的 sidecar 契约（`--bind/--api-key/--data-dir`、stdout ready 行、SIGTERM 优雅退出）与桌面既有 HTTP/SSE 兼容面并存；桌面通过 `DSH_AGENT_RUNTIME=rust` 或 `DSH_RUST_BIN` 显式切换，Java 运行时 / JAR 缺失时自动回退 Rust。
- 桌面发布包同时内置 `dsh-java-app.jar`、JRE 17 与 `dsh-runtime`；选择与回退策略已同步到三仓 README / tasks。

## 3. 任务映射（spec §5 → 实现）

| spec 能力 | 实现落位 | 状态 |
| --- | --- | --- |
| §5.1 移动访问开关 | `DevicePairingUseCase`（`AtomicBoolean`）+ `DeviceController` | 已完成 |
| §5.2 配对码与配对 | `DevicePairingUseCase`（配对码/限流/指纹查重/签发） | 已完成 |
| §5.3 设备凭据管理 | `DevicePairingUseCase` + `DeviceRepository` | 已完成 |
| §5.4 设备 Token 鉴权 | `ApiKeyAuthInterceptor` + `validateDeviceToken` | 已完成 |
| §5.5 小程序登录 | `MiniAppController` + `MiniAppLoginUseCase` | 已完成 |
| §5.6 版本治理 | 全部 pom 0.2.3、CHANGELOG、四件套 | 已完成 |
| §5.7 AI 可发现性 | `AGENTS.md` / `llms.txt` / `ai-discoverability.md` | 已完成 |

## 4. 验证结论

- `mvn clean install` 全模块构建通过；ArchUnit `triggerMustOnlyDependOnApiAndCase` 等架构规则回归通过；
- `DevicePairingUseCaseTest` 覆盖开关默认值、关闭拒绝、配对码一次性/过期、指纹重复、限流、轮换与吊销后失效等关键用例；
- 桌面端端到端链路验证通过：开开关 → 生成配对码 → 配对成功 → `devt_` 请求通过拦截器 → 吊销/轮换后 401。
- 2026-11-27 执行单线程 `mvn clean test`：根 reactor 11 个模块全部 `SUCCESS`，ArchUnit 与应用启动集成测试通过；
- `node --check dsh-java-app/src/main/resources/static/app.js` 通过；连接器 DTO 序列化、OAuth/刷新/断开、工作树真实 Git 端口调用与工具目录均有自动化断言。
- 2026-11-28 连接器增量单测通过：飞书/企微/钉钉 Provider 取号（缺凭据、上游拒绝、网络失败分支）、领域注册表/状态机、Trigger `ConnectorApi`；DTO 不含令牌。
- 2026-12-03 小程序登录单测补齐：`MiniAppLoginUseCaseTest` 7 用例通过，覆盖未配置、空 code、成功、errcode、缺 openid、网络异常与会话校验。

## 5. 已知限制

1. **内存态存储**：设备凭据与小程序会话均为进程内存储，重启即丢、不支持多实例部署；数据库仓储为后续版本任务（见 tasks §10）。
2. **小程序真机链路待验证**：`MiniAppLoginUseCaseTest` 已补齐（未配置 50300、空 code、成功换取 `mini_` 令牌、errcode/缺 openid、网络异常 50200、无效会话共 7 用例）；真机 `wx.login` 端到端验证仍待微信凭据配置。
3. **openid 未绑定业务账号**：本版本仅完成登录换取会话令牌。
4. **设备 token 无细粒度权限**：通过校验即等价主 Key 放行，不做按设备裁剪。
5. **0.2.3 详情路径**：`CHANGELOG.md` 中 0.2.3 的详情链接最初误写为 `docs/spec/0.2.2/`，已随四件套归档至 `docs/spec/0.2.3/`。
6. **连接器缓存不跨重启**：账号状态、待授权 state 与 AES-GCM 令牌缓存均为进程内实现，重启后需重新连接，多实例之间不共享；
7. **厂商提供方**：本版已由 `dsh-connector-providers` 插件注册飞书、企业微信、钉钉（服务端取号）以及 Notion、Linear（OAuth2 授权码）；凭据未配置时对应 Provider 不注册，页面明确显示"提供方未注册"，不会伪报已连接；通用 MCP 账号注册表复用既有 `ConnectorAccountRegistry`/`ConnectorAccountService`，不再新增平行实现。
8. **upstream-skills 仅元数据**：当前环境未提供可核验的参考源提交哈希，`BundleDefinition.BASE` 中 40 位值 `ca6aadb548a1aea47e8eb96db0aa980af46ad8d0` 是本项目实现基线提交，并非声称的上游技能提交；本版不包含下载器、profile 缓存或旧版本替换器。

## 6. 依赖与体积增量

- **新增第三方依赖：无**。HTTP 调用使用 JDK `java.net.http.HttpClient`，JSON 使用既有 Jackson；
- **新增数据库表：无**（进程内存储）；
- **新增 Maven 模块：无**（全部落在既有 7 模块 + 2 插件内）；
- 制品随本轮领域代码与静态控制台资源小幅增长；未做精确二进制体积差分。

## 7. 迭代二范围（参考源平台能力对齐）

> 对齐基线：参考源 tag `dsh-v0.2.3-alpha.2`（2026-11-22），升级指南覆盖 `v0.2.2-alpha.3` ~ `v0.2.3-alpha.1` 共 82 条。
> 状态：§8.1–§8.12（tasks 11.1–11.12）与 §8.14–§8.21（tasks 11.13–11.20）均已实现并通过自动化回归。

| 能力域 | 参考源升级项 | 归属 |
| --- | --- | --- |
| 统一错误码与 `HarnessError` | `attachment-error-codes` 等 5 项 | spec §8.1 / design §3.2 / tasks §11.1 |
| Subagent 名称寻址 | `subagent-names`、`subagent-interrupt-default` | spec §8.2 / design §3.3 / tasks §11.2 |
| Office 能力工具化 | `office-kit-package` 等 3 项 | spec §8.3 / design §3.4 / tasks §11.3 |
| Web 计费与凭据来源 | `web-search-billing` | spec §8.4 / design §3.5 / tasks §11.4 |
| Worktree 归档清理 | `archive-worktrees` | spec §8.5 / design §3.6 / tasks §11.5 |
| 运行时上下文提醒 | `runtime-context-reminders` | spec §8.6 / design §3.7 / tasks §11.6 |
| Plugin Bundle 更新 | `plugin-update-method` | spec §8.7 / design §3.8 / tasks §11.7 |
| DeepSeek 文件上传超时 | `deepseek-files-timeout` | spec §8.8 / design §3.9 / tasks §11.8 |
| WebServer 默认鉴权 | `connection-page-peer`（部分） | spec §8.9 / design §3.10 / tasks §11.9 |
| 会话状态与事件写入 | `session-status-package`（部分）、`session-append-overloads` | spec §8.10 / design §3.11 / tasks §11.10 |
| CUA / PTC 部分对齐 | `cua-agents-without-preset`、`ptc-inspect-output` | spec §8.11–§8.12 / design §3.12 / tasks §11.11 |
| 会话 fork/摘要/冷查询 | `session-fork-source`、`compaction-summary-preview`、`session-query-inspect-session-removed`、`sdk-prompt-time-zone` | spec §8.14 / design §3.13.1 / tasks §11.13 |
| Subagent 运行期契约 | `subagent-model-selection-live-setting`、`subagent-initial-task-source`、`list-agents-capacity` | spec §8.15 / design §3.13.2 / tasks §11.14 |
| 工作树与写入边界 | `create-worktree-tool-merged`、`working-directory-tool-removed`、`workspace-write-boundary-follows-root`、`archive-worktrees-without-sandbox-policy` | spec §8.16 / design §3.13.3 / tasks §11.15 |
| PTC / MCP 输入输出 | `ptc-output-limit`、`ptc-mcp-image-values`、`ptc-tool-result-inspection` | spec §8.17 / design §3.13.4 / tasks §11.16 |
| DeepSeek 认证/拒答/图片 | `deepseek-request-auth`、`deepseek-refusal-code`、`deepseek-file-policy`、`pi-image-resize-defaults` | spec §8.18 / design §3.13.5 / tasks §11.17 |
| 技能/推荐/Action 卡片 | `office-single-skill`、`upstream-skills-base-row`、`personalized-recommendations-bundle-retired`、`action-card-blocks`、`independent-action-cards` | spec §8.19 / design §3.13.6 / tasks §11.18 |
| 系统提示与上下文章节 | `system-prompt-integrations` | spec §8.20 / design §3.13.7 / tasks §11.19 |
| 连接器插件与账号套件 | `cli-account`、`feishu`、`wecom`、`dingtalk`、`notion`、`linear`、`tencent-docs`、`tencent-meeting`、`mcp-account`、`upstream-skills` | spec §8.21 / design §3.13.8 / tasks §11.20 |

**不纳入**：Cordis/包导出、Client/Desktop、macOS AX、Python/Node 运行时、Forge、账号、文档技能、Node 版本前置，原因见 spec §8.13。

**发布口径**：§8.14–§8.21 的代码、任务清单与自动化验证已完成；连接器 P0（飞书/企微/钉钉 Provider + 插件注册桥 + AES-GCM 缓存）与 Notion/Linear OAuth Provider 已验证；正式发布仍须遵循项目发布审核，并保留内存态与 upstream-skills 元数据边界。

## 8. 迭代三：参考源 alpha.3 无表变更实施记录（2026-12-02）

参考源 `deepseek-harness` 已从 `4b399c39a6`（`dsh-v0.2.3-alpha.2`）快进至 `841f76d3c5`（`dsh-v0.2.3-alpha.3`），新增 1150 个提交。本轮按已批准的无表变更计划完成适用能力，详细语义见 `spec.md` §9、设计方案见 `design.md` 第四章、任务状态见 `tasks.md` 第十二节。

| 能力域 | Java 最终结论 |
| --- | --- |
| Session 行式存储 | 已满足每事件一行；派生视图、冷归档/压缩、损坏恢复与锁库保护延期 |
| Document 工具 | 新会话仅暴露 `document_render`/`document_convert`/`document_recalculate`；历史 `office_*` 事件可读且不重新 dispatch，无双注册别名 |
| apply_patch | 新增多文件补丁工具：Add/Update/Move/Delete、`@@` 锚点与 `*** End of File`；预检失败整体不写盘，提交按序停止不回滚；`applyPatch` 未配置时继承 `edit`，`edit=false` 的 minimal 组合不暴露工具 |
| Notion / Linear Provider | OAuth2 授权码连接器：`connect()` 授权地址、`completeAuthorization(code,state)` 换令牌；Notion 支持远端吊销、Linear 无吊销端点；凭据未配置不注册；MCP 账号注册表复用 ConnectorAccountRegistry |
| 工具参数与安全重试 | `INVALID_TOOL_ARGUMENTS` 已正式接入 DeepSeek/Anthropic 和默认 normal 重试；合法 object 的字段错误仍为 `INVALID_ARGS`，失败尝试 chunk 不泄漏 |
| Inbox 恢复 | 已实现 claim 幂等归还、live suffix 中断恢复、fork 隔离和关键路径持久化屏障；不新增事件类型或表 |
| Subagent 模型配置 | 进程内支持实时默认模型、显式 provider/model 与 reasoning effort；显式路由重建完整 options，进程外 provider 不扩展 |
| MCP | 保留独立 `List<McpServer>` 配置行，补齐顺序、同名替换、部分失败回滚和关闭回收；`mcpStartupTimeoutMs` 延期 |
| 根注册表 / time-context / workspace-changes | 分别为专项设计、无对应持久化记录、无对应组件，不做机械移植 |

**明确延期**：派生/冷归档表、SQLite 物理损坏恢复与锁库、headless preset registry、模型切换压力检查、根工具注册表、`mcpStartupTimeoutMs`、进程外 Subagent 模型覆盖。侧会话、云 ASR/TTS 与实验 IM 仍需独立提案。

**验证记录**：
- Document 聚焦测试 23 个、参数/重试测试 47 个、恢复测试 20 个、Subagent 测试 25 个，均通过。
- `apply_patch` 聚焦测试 23 个通过：补丁解析、Add/Update/Move/Delete、片段匹配容错、语法错误、预检失败不写盘、开关继承与工作区/`.git` 边界拒绝。
- MCP 生命周期与配置测试 11 个通过，覆盖工厂/连接部分失败、同名替换、注册回滚、disposer 与 `ContextClosedEvent`。
- Session 级验收 32 个测试通过：真实 JSONL 旧 `office_*` 事件回放、新会话 `document_*` 暴露、claim 中断后单次恢复、持久化屏障，以及 HostSettings 切换后的连续 Subagent 默认模型解析。
- 全量 `mvn test` 通过：12 个 reactor 模块全部 SUCCESS，合计 2265 个测试，0 failure / 0 error / 3 skipped。
- 本轮未新增 Maven 模块、第三方依赖或数据库表。

## 9. 迭代四：参考源 alpha.4 无表变更采纳记录（2026-12-11）

参考源 `deepseek-harness` 已从 `841f76d3c5`（`dsh-v0.2.3-alpha.3`）快进至 `da0d984253`（`dsh-v0.2.3-alpha.4`），737 提交 / 4005 文件（+141102/−30538）。判定为 session 架构治理与桌面/实验侧扩展为主，行为级净增量小；仅采纳 4 项，语义见 `spec.md` §9.7、设计落位见 `design.md` 第五章、任务状态见 `tasks.md` 第十三节。

| 能力域 | Java 最终结论 |
| --- | --- |
| Session fork inclusive seq | 新增按事件序号的 fork 重载，父前缀取 seq ≤ inclusiveSeq（包含边界）；越界按实际最大截取，seq ≤ 0 或空父会话为空前缀；列表参数重载保留，表结构不变 |
| 工具 environmentMode | 新增 `ToolEnvironmentSupport` 与默认 INDEPENDENT 的 `ToolDefinition.environmentMode()`；BOUND/触本机工具（fs*/shell/lsp/terminal/cua/job_run/job_kill/document_* 等）显式 BOUND；纯目录元数据，注册/执行与模型可见 Schema 零变化 |
| 压缩交接 | `BasicCompactionEngine.compactNow()` 摘要提示收紧为要点式，未决工具调用、续跑锚点、上下文边界、未决问题约束逐条保留 |
| 工具声明原型名防护 | `ToolDeclarationGuard` 在请求头载荷构造边界过滤 `__proto__`/`constructor`/`prototype` 并记审计日志；目录解析同样跳过危险名称 |

**明确排除/延期**：CUA 原生控制全家、IM bot 运行时（Node 插件）、llm-pi-ai 升级、remote-config/desktop 发布、sidechat 侧会话、实验 auto-resume、根工具注册表、存储派生视图/冷归档/损坏恢复与锁库、headless preset、模型切换压力检查、`mcpStartupTimeoutMs` 均维持原口径。

**验证记录**：
- 聚焦测试 31 个通过：`SessionForkServiceTest` 6 个（inclusive 边界与空前缀）、`AgentToolCatalogTest` 10 个（声明完备性 + Schema 三元组）、`BasicCompactionEngineTest` 10 个（交接约束请求断言）、`ToolDeclarationGuardTest` 4 个（原型名过滤 + 枚举序列化）、`ToolCatalogGatewayServiceTest` 1 个（危险工具名过滤）。
- 全量 `mvn test` 通过：12 个 reactor 模块全部 SUCCESS，合计 2276 个测试，0 failure / 0 error / 3 skipped。
- 本轮未新增 Maven 模块、第三方依赖或数据库表；清理了遗留的一次性批量注入脚本。

## 10. Notion / Linear 连接器能力补齐（2026-12-12）

- 判定：上游 Notion/Linear 的工具体现为 hosted MCP server + 共享 OAuth/MCP 账号体系；Java 侧 0.2.3 已具备账号授权层，本轮补齐 OAuth 令牌刷新与 MCP 工具注册闭环；状态持久化/移动端/多实例保持延期。
- 刷新：`TokenClient` 增默认 `refresh()`，Notion/Linear 的 JDK 客户端按 `grant_type=refresh_token` 实现（Notion Basic Auth、Linear 表单凭据）；Provider 产出新授予并支持 refreshToken 轮换，无 refreshToken 明确 `REFRESH_UNSUPPORTED`。
- 工具：`ConnectorAccountService.addStatusListener` 在状态落库后通知并隔离监听器异常；`ConnectorMcpBridge` 订阅状态，CONNECTED 时从加密缓存取令牌，以 Bearer header 连接 hosted MCP 并把工具注册进共享 `ToolRegistry`，断开/失败撤销、启动恢复、同令牌幂等。令牌不进入状态 DTO 或日志。
- 验证：聚焦测试 36 个通过（Notion 12 / Linear 11 / 账号服务 8 / Bridge 5）；全量 `mvn clean package` BUILD SUCCESS，12 个 reactor 模块全绿，2290 个测试（0 failure / 0 error / 3 skipped）。
