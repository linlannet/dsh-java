# DeepSeek Harness Java 参考源 0.3.0-rc.4 对齐规格

> 对齐基线：参考源 `dsh-v0.2.3-alpha.4`（`da0d984253`，2026-12-05）→ `dsh-v0.3.0-rc.4`（`9e7a095561`，2026-12-17）。
> 区间统计：1193 个提交 / 899 个非合并提交，8676 个文件（+266135 / −175006）；途经 `v0.3.0-alpha.1`、`v0.3.0-rc.1`、`v0.3.0-rc.2`、`v0.3.0-rc.3`、`v0.3.0-rc.4`。
> 同步日期：2026-12-23。范围：dsh-java 内核（先于 dsh-rust / dsh-desktop / dsh-mobile / dsh-java-plugins）。跨仓对账见 `collaboration.md`。
> 状态：本轮采纳项已实施并通过全量回归；不新增 Maven 模块、第三方依赖或数据库表；2026-12-23 产品确认六仓统一升至 0.3.0（契约版本保持 1.0.0）。

## 1. 适用范围与判定口径

1. 仅采纳与 Java 内核（agent loop、tools、session、user-questions、PTC、system prompt）同构的**行为级净增量**。
2. 延续 0.2.3 的排除口径：Client/Desktop、CUA 桌面控制全家、IM bot 运行时、Forge、账号体系、llm-pi-ai 适配器、exec-host 远程执行主机、telemetry/product analytics、CI 审批策略、纯生成快照与内部重构。
3. 参考源已移除或已满足的能力在 §6/§7 标注结论，不做机械移植。

## 2. Session fork 仅基于已存储事件（已实施）

对应提交：`adc8554c03`（fork only at stored events）、`e5d6e6ce96`（fork continuation / stored prefix）、`0aca34db6b`；升级指南：`session-fork-stored-cut`、`session-persistence-fork-continuation`。

### 2.1 Business Rules

1. 按包含事件序号 fork 时，截点必须等于父会话的某个**已存储事件** seq；截点为负数、位于或超过已存储事件范围，或指向读取崩溃会话时在内存中补写的 `interrupted` `turn/end`，一律以 `SessionForkError/INVALID_BOUNDARY` 拒绝，不落盘子会话。
2. 显式父前缀 fork 时，父前缀必须等于父会话已存储日志从 seq 0 起的连续前缀：
   - 前缀长度超过父已存储事件数 → `SESSION_FORK_PREFIX_NOT_PERSISTED`；
   - 事件 seq 不从 0 连续，或与父已存储事件不相等 → `SESSION_FORK_PREFIX_MISMATCH`。
3. 校验失败一律发生在 `createSession` / `appendBatch` 之前；成功时仍先持久化父前缀再返回共享 fork，`SessionHeader.forFork` 的 `seedLength` 等于前缀长度（即 `endSeq`），不改表结构。
4. 本改动覆盖 0.2.3 迭代四的宽松口径（越界按实际最大截取、≤0 返回空前缀）；上游 rc.2 已明确收紧，本轮随之收紧。

### 2.2 Acceptance Criteria

1. [inclusiveSeq 指向已存储事件] → [子会话前缀包含该事件且仅含已存储事件]。
2. [inclusiveSeq 越界 / 负数 / 空父会话 / 崩溃内存补写事件] → [`INVALID_BOUNDARY`，无任何持久化写入]。
3. [父前缀长于父已存储事件] → [`SESSION_FORK_PREFIX_NOT_PERSISTED`，不创建子会话]。
4. [父前缀 seq 非 0 连续或内容与父存储不一致] → [`SESSION_FORK_PREFIX_MISMATCH`]。
5. [既有 fork 调用方] → [参数与返回值形态不变，兼容回归通过]。

## 3. 阻塞式用户提问超时（已实施）

对应提交：`c79e59dc25`、`c552bf2e6d`、`61b7ec9427`、`58bbb97548`、`04f04888bd`、`6ea9455a3d`；升级/包文档：`user-questions` README。

### 3.1 Business Rules

1. `UserQuestionRequest` 增加可选 `timeoutMs`（毫秒）；为空时沿用网关默认时长（`InMemoryUserQuestionGateway` 默认 300000ms）。
2. 显式时长必须是 1 至 2147483647 之间的正整数，否则以 `UserQuestionError/BAD_TIMEOUT` 拒绝；构造网关时的默认时长同样校验。
3. 阻塞提问在用户回答前到期时以 `UserQuestionError/ASK_TIMED_OUT` 失败；到期后问题立即从待处理列表移除，迟到回答返回 `false`，不再接受。
4. 提问所有者可调用 `holdTimeout(requestId)` 永久取消本次倒计时；`watchTimeout(requestId)` 返回剩余毫秒或 `held=true`（已 hold 时 `remainingMs=null`）。未知或已结束请求返回 `null`。
5. `ask_user_question` 工具的面板 Schema 不变（阻塞模式不向模型暴露 timeout 参数）；`UserQuestionError` 的错误码直接进入工具失败结果（`ASK_TIMED_OUT` / `BAD_TIMEOUT`），其余异常保持 `EXECUTION_ERROR`。

### 3.2 Acceptance Criteria

1. [timeoutMs 为 0 / 负数 / 超过平台上限] → [`BAD_TIMEOUT`，不注册待回答项]。
2. [阻塞提问到期无人回答] → [`ASK_TIMED_OUT`，待回答列表为空，迟到提交被拒绝]。
3. [holdTimeout 后超过原截止时间] → [提问保持待回答，随后提交的回答成功返回]。
4. [显式正数 timeoutMs] → [待回答元信息记录该时长，倒计时可观察，正常回答仍成功]。

## 4. PTC `disableNodeApi` 选项（已实施）

对应提交：`952a583c38`、`b213a353b1`、`ab46911c7c`、`ace7948fb2`、`c17ddd836d`、`a4dac6780c`、`c998873964`。

### 4.1 Business Rules

1. `PtcSecurityPolicy` 新增 `disableNodeApi`（默认 `false`），提供 `defaultsWithNodeApiDisabled()`；三参构造器保留并默认 `false`，既有策略行为不变。
2. `disableNodeApi=true` 时，`PtcSecurityValidator.validateScript` 除既有黑名单外，额外拒绝模块加载、Node 全局与字符串代码生成表面：`require(` / `require (`、`import ` / `import(` / `import{`、`process.` / `process[`、`globalThis`、`WebAssembly`、`eval(`、`Function(`，失败原因标注 `node api disabled`。
3. 该选项仅作接口面收敛，不替代 OS 文件与进程沙箱约束（与上游一致）。

### 4.2 Acceptance Criteria

1. [disableNodeApi=true 且脚本使用 require/import/process/globalThis/WebAssembly/eval/Function] → [校验失败]。
2. [disableNodeApi=true 且脚本仅用 console 与定时器] → [校验通过]。
3. [默认策略] → [`disableNodeApi=false`，行为与既有测试一致]。

## 5. 多步工具执行进度更新提示（已实施）

对应提交：`4ed4fe5b48`（`packages/context/progress-updates`）。

### 5.1 Business Rules

1. `ScopedSystemPromptAssembler` 默认注册 `behavior:progress-updates` 段落，固定文本：
   > Send the user a 1–2 sentence update before starting and at natural checkpoints so they can follow along. Say what you just found or finished, and what you're doing next.
2. 段落 order 为 1（紧随 `deployment:persona` order 0 之后）；可通过 `removeSection(PROGRESS_UPDATES_SECTION)` 卸载，卸载后不再出现在系统提示中。文本稳定，不影响 KV 前缀复用。

### 5.2 Acceptance Criteria

1. [默认装配] → [系统提示包含进度更新指引且位于 persona 之后]。
2. [移除段落] → [系统提示不再包含该文本]。

## 6. 上游已移除 / 已满足项（无需改动）

| 上游项 | 结论 |
| --- | --- |
| `session-fork-origin-removed`：fork 不再接受 `origin`，普通 fork header 不含 origin/parentSession | Java fork 无 `origin` 入参，`SessionHeader.forFork` 的 origin 恒为 null，已满足；header 保留 `parentSession` 作为 fork 来源标识（Java 无存储层 parentSource，形态差异不迁移） |
| `session-history-events`：移除 `session/page`，统一 `session/events` | Java 无 `session/page` 端点，历史读取仅有事件查询路径，已满足 |
| `workflow-ralph-removal`：移除 workflow/Ralph 模型工具与枢纽 | Java 的 `WorkflowCommandController` 为 REST 显式命令、`RalphLoopTool` 未注册进模型工具目录，模型工具面无 workflow/ralph；既有能力暂不随上游删除，待产品确认是否下线 |
| `agent-loop` 移除声明式 agents 配置并拒绝旧 `agents` 键 | Java 使用 Spring 装配与 YAML preset，无声明式 agents 配置键，不适用 |
| `chat-preset` 限定聊天模式仅 web_search/web_fetch 且省略工作目录提示 | Java 无内置 chat preset，不适用 |
| `tool-bash` 可选运行时描述（schema 必填、执行可省略） | Java 工具为 `shell_execute`（无 description 字段），形态差异不适用 |
| `tool-fs-search` ripgrep 退出码 2 保留部分结果 | Java `FsSearchTool` 为进程内文件遍历实现，无 ripgrep 退出码，不适用 |
| `mcp-client` 探针报告 authorization required | 上游该字段随后已 revert（`revert(mcp-client): drop the probe's authorization field`），不采纳 |
| `latest-reminder` 非法 timeZone 报 HarnessError | Java 时间上下文使用系统默认时区、无外部配置时区，不适用 |
| `session-controller` fork 来源 preset 拒绝码 / 共享 fork 编排 | Java fork 无 preset 校验与 sidechat 分支，不适用 |
| `pi-ai 1.10.0` 模型目录与 800 条目录调整、图片默认 2000px、Anthropic conversation updates | llm-pi-ai 适配器专属，延续排除；Java 自有 LLM 适配层 |
| `deepseek-model-listing` 仅列表变化时记日志 | Java `DeepSeekAdapter.listModels` 无加载日志，不适用 |

## 7. 排除项（延续既有口径）

1. **CUA 全家**：`cua-default-enabled`、`cua-*`、`computer-use-skill`、`app-cast`、`cua-animations`（桌面控制域，Java 无对应）。
2. **exec-host 远程执行主机**：`tool-exec-host`/`exec-host-policy`/`exec-host-ssh`/`client-ui-exec-host`/`workspaces`/allowed-hosts 等（实验性远程主机能力，超出 Java 内核）。
3. **Client / Desktop / Web UI**：plugin-manager 改版、sidechat、rewind 移除、Connectors 导入、DeepSeek 聊天导入、device-hub、liveshare、forge、inspector、telemetry/product analytics。
4. **IM / vendor**：Thread-as-Chat、adapter-lark/qq/telegram 等（Node 插件运行时）。
5. **内部重构与生成物**：session-projection/session-data/agent-loop-testkit 重构、类型目录、快照、CI 审批策略（`fix(approval)` 属 CI 扫描器）。
6. **Subagent 内部架构**：continuable providers 声明与 fork 创建收敛、本机子级沿用父执行主机（exec-host 依赖）——参考不移植。
7. **Office 预览帧上限与 libreoffice-kit 升级**：Java document 工具无原生预览画布，不适用。

## 8. 验证

- 聚焦测试 41 个通过：`SessionForkServiceTest` 10、`InMemoryUserQuestionGatewayTest` 5、`PtcSecurityValidatorTest` 18、`ScopedSystemPromptAssemblerWaterfallTest` 8。
- 全量回归见 `tasks.md` §5。
