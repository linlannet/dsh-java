# DeepSeek Harness Java 参考源 0.3.0-rc.4 对齐设计

> 基线：`dsh-v0.2.3-alpha.4`（da0d984253）→ `dsh-v0.3.0-rc.4`（9e7a095561），1193 提交 / 899 非合并提交，8676 文件（+266135/−175006）。
> 参考工程 `linlants/deepseek-harness` 已于 2026-12-23 快进同步。

## 1. 适用性判定与总体策略

- 提交类型分布：fix 289 / feat 153 / test 100 / docs 98 / refactor 92 / chore 32 / perf 20 / ci 20 / release 8。
- 变更热点：`.agents/notes` 归档/文档、`apps/web/tests`、`packages/computer-use/*`（CUA 全家）、`packages/experimental/inspector`、`client-ui-forge`/`client-ui-connectors`、`app-cast`、`frame-forwarding`、`session-controller`、`device-hub`、`client-ui-exec-host`、`deepseek-chat-import`、`liveshare`、`ui-plugin-manager`。
- **判定**：0.3.0 为大版本演进，主体是 CUA 默认开启与内置化、exec-host 远程执行主机、客户端/桌面 UI、DeepSeek 账号聊天导入与 IM；Java 内核可对齐的**行为级净增量集中在 session fork 存储边界、用户问答超时、PTC Node API 收敛与进度更新提示**四项。
- 策略：采纳 4 项（§2），上游已移除/已满足项记录结论（§3），其余按口径排除（§4）。不新增 Maven 模块、第三方依赖与数据库表。

## 2. 采纳项设计

### 2.1 Session fork 仅基于已存储事件

- 上游：
  - `adc8554c03`：`ReadonlySessionData.fork` 拒绝位于或超过 `persistedEventCount` 的截点（`SessionForkError/INVALID_BOUNDARY`），`endSeq = at + 1`；崩溃会话读取时内存补写的 `interrupted` `turn/end` 不再被继承，默认截点回退到最近已存储的已结束轮次。
  - `e5d6e6ce96`：持久化层 `parentSource = { sessionId, endSeq, continuation }`，创建前要求父会话存在且至少存储 `endSeq` 个事件，父过短报 `SESSION_FORK_PREFIX_NOT_PERSISTED`；`checkForkSource` 保证继续段从 `endSeq` 连续，`inheritedEventCount` 与 `endSeq` 不一致报 `SESSION_FORK_INHERITED_COUNT_MISMATCH`。
- dsh-java 现状：`SessionForkService` 显式前缀重载直接落盘；inclusive seq 重载用 `readAll` 过滤 `seq ≤ inclusiveSeq`，越界按实际最大截取、≤0 返回空前缀（0.2.3 迭代四口径）。
- 设计：
  - 新增 `SessionForkError extends HarnessError`（`net.linlan.dsh.domain.session.event.model.error`），常量 `INVALID_BOUNDARY`、`SESSION_FORK_PREFIX_NOT_PERSISTED`、`SESSION_FORK_PREFIX_MISMATCH`。
  - `SessionForkService.fork(parentId, inclusiveSeq, ...)`：先读父已存储事件，截点必须等于某个已存储事件 seq（即 `event.seq() == inclusiveSeq`），否则 `INVALID_BOUNDARY`；前缀取 `seq ≤ inclusiveSeq`，随后走同一校验与落盘路径。Java 无“内存补写”事件源，但“不在已存储集合中的 seq”同样被拒绝，等价覆盖崩溃补写 closer 场景。
  - `SessionForkService.fork(parentId, prefix, ...)`：落盘前读父已存储事件并校验——`prefix.size() > stored.size()` → `SESSION_FORK_PREFIX_NOT_PERSISTED`；`prefix[i].seq() != i` 或 `!prefix[i].equals(stored[i])` → `SESSION_FORK_PREFIX_MISMATCH`。
  - `SessionHeader.forFork` 不变：`seedLength = prefix.size()` 即 `endSeq`，天然满足 `inheritedEventCount == endSeq`，无需新表或存储格式变更。
  - 不迁移：上游 `parentSource.continuation` 的存储层共享模型（Java 由 `createSession + appendBatch` 复制前缀，语义等价）；`session.fork` header 去掉 `parentSession`（Java 以 header 记录 fork 来源，形态差异记录不迁移）；`sidechat.fork`（侧会话排除）。
- 边界：显式前缀为空且父会话为空列表时允许（等价 0 继承）；父会话 ID / fork ID 空白在读取前拒绝。

### 2.2 阻塞式用户提问超时

- 上游：`user-questions` 的 `ask({ timeoutMs })` 由 Host 控制阻塞超时：正整数且 ≤ 2147483647，否则 `BAD_TIMEOUT`；到期即使回答器忽略取消也以 `ASK_TIMED_OUT` 失败，问题不再接受回答；所有者通过 `watchTimeout` 观察剩余时长、`holdTimeout` 永久取消超时；`tool-ask-user` 阻塞模式 Schema 不变。
- dsh-java 现状：`UserQuestionGateway` 请求无时长字段；`InMemoryUserQuestionGateway.ask` 固定 `defaultTimeoutMs`（默认 300000ms），超时抛出无码 `RuntimeException`；`AskUserTool` 将所有异常映射为 `EXECUTION_ERROR`。
- 设计：
  - 新增 `UserQuestionError extends HarnessError`（`net.linlan.dsh.domain.agent.service.ask`），常量 `BAD_TIMEOUT`、`ASK_TIMED_OUT`。
  - `UserQuestionRequest` 增加 `Long timeoutMs` 分量并保留 `(questions, agentId)` 两参构造（兼容既有调用方）。
  - `InMemoryUserQuestionGateway`：
    - `validateTimeout(long)`：`1..2147483647`（`MAX_TIMEOUT_MS`），否则 `BAD_TIMEOUT`；构造器默认时长同样校验。
    - 待回答条目 `PendingEntry(meta, future, held)`；`ask` 以 50ms 切片等待，循环判断 `held` 与截止时间：到期抛 `ASK_TIMED_OUT`，`held` 后改为无时限等待；`finally` 移除 pending，迟到 `submitAnswer` 返回 `false`。
    - `holdTimeout(requestId)`、`watchTimeout(requestId) -> TimeoutView(remainingMs, held)`；`PendingQuestion` 元信息补充 `timeoutMs`、`deadlineEpochMs`（既有四字段不变）。
  - `AskUserTool`：先捕获 `UserQuestionError` 并以 `errorCode()` 作为失败码，其余异常保持 `EXECUTION_ERROR`；Schema 不变。
  - 不迁移：`askTimed()` 非阻塞继续与 `userQuestions` 投影、`user-question-reply` 迟到回复消息、`intent`（plan-review/approval）呈现意图、CUA 30s 自动拒绝——属独立产品面或桌面控制域，本轮不做。
- 边界：默认时长经构造器注入，若需超长等待（>24 天）须在请求上显式 `holdTimeout`；未提供任何回答器时行为由 `AskUserTool` 的 `isAvailable()` 既有路径处理。

### 2.3 PTC `disableNodeApi`

- 上游：`ptc-runtime-node` 的 `disableNodeApi` 配置（默认 false）把程序可见 API 面收敛为 ECMAScript 内建对象、定时器、`console`、`inspect`、`Image` 与宿主绑定，拒绝 `import`/`require`，并在 `scoped-repl`/`vm-script` 禁用字符串/Wasm 代码生成；`per-call` 模式下设为 true 在加载时拒绝。仅作接口面收敛，不是安全隔离。
- dsh-java 现状：`PtcSecurityPolicy(maxScriptLength, blockedEnvVars, blockedScriptPatterns)` 与 `PtcSecurityValidator` 以模式黑名单校验脚本与环境变量。
- 设计：
  - `PtcSecurityPolicy` 增加 `boolean disableNodeApi`（默认 false），保留三参构造；新增 `defaultsWithNodeApiDisabled()`。
  - `PtcSecurityValidator.validateScript` 在既有黑名单之后追加 Node 表面黑名单：`require(` / `require (`、`import ` / `import(` / `import{`、`process.` / `process[`、`globalThis`、`WebAssembly`、`eval(`、`Function(`，失败原因带 `node api disabled:` 前缀。
  - 不迁移：Node 进程内全局封印、bootstrap 协议 6、`per-call` 加载期拒绝、Python PTC 无对应选项——Java 的 Node PTC 以进程沙箱约束 OS 面，脚本面按本策略收敛。

### 2.4 多步工具执行进度更新提示

- 上游：`packages/context/progress-updates` 插件在挂载作用域注册 `behavior:progress-updates` 系统提示词段落，位于人设前缀之后，固定文本提示模型在开始与自然检查点发送 1–2 句进度；卸载插件即移除段落。
- dsh-java 现状：`ScopedSystemPromptAssembler` 构造时固定注册 `harness:identity`（-100）与 `deployment:persona`（0），其余上下文由 `AgentRunBeanConfig` 等装配。
- 设计：在 `ScopedSystemPromptAssembler` 新增常量 `PROGRESS_UPDATES_SECTION`、`PROGRESS_UPDATES_ORDER = 1`、`PROGRESS_UPDATES_TEXT`，构造时默认注册；通过既有 `removeSection` 可关闭。文本与上游中文文档引用的英文原文一致。

## 3. 上游已移除 / 已满足项

| 上游项 | Java 结论 |
| --- | --- |
| `session-fork-origin-removed` | 无 `origin` 入参；`SessionHeader.forFork` origin 恒 null。保留 header.parentSession 作为来源标识 |
| `session-history-events` | 无 `session/page` 端点，已满足 |
| `workflow-ralph-removal` | 模型工具面无 workflow/ralph；REST Workflow 命令与 `RalphLoopTool` 暂保留，待产品确认下线 |
| 声明式 agents 配置移除 | Java 无该配置键，不适用 |
| chat preset 工具收敛 / 省略工作目录提示 | Java 无内置 chat preset，不适用 |
| bash 可选运行时描述 | Java `shell_execute` 无 description 字段，形态差异不适用 |
| fs-search ripgrep 退出码 2 部分结果 | Java 进程内遍历，无 ripgrep，不适用 |
| MCP 探针 authorization 字段 | 上游随后 revert，不采纳 |
| latest-reminder 时区错误码 | Java 用系统默认时区，不适用 |
| fork 来源 preset 拒绝码 | Java 无 preset 校验，不适用 |
| pi-ai 1.10.0 目录 / 图片 2000px / Anthropic conversation updates | pi-ai 专属，排除 |
| DeepSeek 模型列表变化日志 | Java 无加载日志，不适用 |

## 4. 排除项与口径

| 上游变更 | 排除理由 |
| --- | --- |
| CUA 全家（cua/cua-macos/cua-windows/cua-animations/app-cast/computer-use-skill/cua-default-enabled） | 桌面控制域，延续排除 |
| exec-host 系列（tool-exec-host / exec-host-policy / exec-host-ssh / client-ui-exec-host / allowed-hosts / workspaces） | 实验性远程执行主机，超出 Java 内核 |
| Client/Desktop/Web UI（plugin-manager 改版、sidechat、rewind 移除、connectors 导入、deepseek-chat-import、device-hub、liveshare、forge、inspector、telemetry） | 前端/桌面/账号/遥测域 |
| IM / vendor（Thread-as-Chat、adapter-lark/qq/telegram） | Node 插件运行时 |
| session-projection/session-data/agent-loop-testkit 重构、生成目录与快照、CI 审批策略 | 内部重构或工程治理，无行为净增量 |
| Subagent continuable providers / 执行主机继承 | 内部架构且依赖 exec-host |
| Office 预览帧上限、libreoffice-kit 0.2.5 | Java document 工具无原生预览画布 |

## 5. 验证策略与范围

- fork：已存储截点（首/中/末事件）、越界/负数/空父/崩溃补写事件拒绝、前缀超长与内容不匹配拒绝、空白 ID 前置拒绝、持久化顺序（父校验先于 createSession）。
- 问答：非法时长 `BAD_TIMEOUT`、到期 `ASK_TIMED_OUT` 且拒绝迟到回答、`holdTimeout` 持续等待并接受迟到回答、`watchTimeout` 剩余时长、显式时长记录、未知请求拒绝。
- PTC：disableNodeApi 拒绝 require/import/process/globalThis/WebAssembly/eval/Function，允许 console/定时器；默认策略不变。
- 提示：progress-updates 位于 persona 之后且可移除。
- 全量：`mvn test` 回归；CHANGELOG 与 `tasks.md` 记录结果。
