# dsh-java 0.2.3 alpha.3 无表变更升级计划

## Context

上游 `deepseek-harness` 已同步至 `dsh-v0.2.3-alpha.3`（`841f76d3c5`），规格、设计、任务与错误码文档已经完成增量评估。下一步需要在 `dsh-java` 落地适用于 Java 服务端的功能，而不是只跟踪上游提交。

本轮范围已确认为“无表变更优先”：实施 Document 工具契约、非法工具参数与重试、恢复可靠性、Subagent 模型和可行的 MCP 增量。继续遵守不新增 Maven 模块、第三方依赖和数据库表；保留现有未提交文档改动，不触碰既有 JAR 修改与 `workspaces/`。

## 已核实的现状

- Office 三个模型可见名称仍为 `office_*`，引用只存在于工具类、技能正文/资源、测试和文档；未找到生产 `tool-office` 配置行。Java `office` 包和技能名无需移动。
- `Inbox.claim()` 会先持久化删除事件再移除内存消息，但回放只处理 inbox splice；进程在 claim 后、`step/start` 前退出时，输入不会自动回到队列。
- `PersistingSessionLog` 异步写库且只记录失败，恢复测试若不增加持久化屏障，无法证明崩溃后的输入可恢复。
- LLM 适配器目前把工具参数当普通文本累积；非法 JSON 不会产生 `INVALID_TOOL_ARGUMENTS`。默认 normal 重试只在已经转发内容前生效，因此还需防止失败尝试的工具 chunk 泄漏或重复。
- Subagent 工具只有 `prompt/run_in_background/name`，通常继承父 `AgentOptions`；已有 `SubagentModelResolver` 可实时读取 HostSettings，但尚未承担默认模型与显式选择的统一优先级。`ReactLoopAgent.buildRequest()` 还将 reasoning effort 硬编码为 `null`。
- Java MCP 已使用独立 `servers` 列表项，不是上游 `servers` 字典；无需再造一套配置。SDK server 没有对应的 `initialize` 处理链和首次连接等待集合，单独增加 `mcpStartupTimeoutMs` 字段不会形成真实能力。

## 实施范围

### 1. Document 工具契约与历史 Session 兼容

关键文件：

- `dsh-java-domain/.../domain/tool/office/OfficeRenderTool.java`
- `dsh-java-domain/.../domain/tool/office/OfficeConvertTool.java`
- `dsh-java-domain/.../domain/tool/office/OfficeRecalculateTool.java`
- `dsh-java-domain/.../domain/skill/office/OfficeSkill.java`
- `dsh-java-domain/src/main/resources/net/linlan/dsh/domain/skill/office/{docx,pptx,xlsx}.md`

步骤：

1. 将工具名改为 `document_render`、`document_convert`、`document_recalculate`，保持参数、结果、OfficeKit 端口和错误码不变。
2. 复用 `ToolOfficeRegistrar` 与 `SkillTool` 的现有按需注册机制；保留 Java 包名、`Office*` 类名和 `office` 技能名。
3. 更新技能正文、资源和真实存在的测试引用；不新增虚假的 `tool-document` 配置键。
4. 不双注册旧工具别名。增加历史事件 round-trip/`SessionLog.deriveMessages()` 测试，证明旧 `office_*` 调用和结果仍可读取，回放不会重新 dispatch 工具。

### 2. `INVALID_TOOL_ARGUMENTS` 与安全重试

关键文件：

- `dsh-java-domain/.../domain/llm/model/valobj/LlmErrorCodes.java`
- `dsh-java-infrastructure/.../adapter/llm/deepseek/DeepSeekAdapter.java`
- `dsh-java-infrastructure/.../adapter/llm/anthropic/AnthropicAdapter.java`
- `dsh-java-infrastructure/.../adapter/llm/InMemoryLlmRuntimePort.java`
- `dsh-java-domain/.../domain/llm/service/BlockAssembler.java`（仅按实际终态语义核对）

步骤：

1. 新增稳定错误码 `INVALID_TOOL_ARGUMENTS` 并加入 `DEFAULT_RETRYABLE_CODES`；自定义 `retryableCodes` 保持原列表。
2. 在 DeepSeek/Anthropic 完整工具块结束时，复用现有 Jackson `ObjectMapper` 校验 arguments：非法 JSON、数组、`null` 和标量均形成 LLM 参数错误；合法 object 继续进入工具体系。
3. 覆盖流式完成路径；多个非法调用保留首个错误。`MaxTokens`、Provider 原生错误、SSE `MALFORMED_RESPONSE` 和 `CONTENT_REFUSED` 的优先级不变。
4. 非法工具块不得作为成功 `BlockEnd` 进入 `ToolCallExecutor`。合法 object 缺字段仍为 `ToolArgsError/INVALID_ARGS`，不得误入 LLM 重试。
5. 调整 `InMemoryLlmRuntimePort` 的单次尝试转发：从首个工具块开始暂存后续 chunk，成功终态按序释放；可重试失败丢弃失败尝试并重试；非重试失败按序释放。已发布正文时禁止为重试制造重复正文，纯文本继续实时流式输出。
6. 增补 DeepSeek、Anthropic、运行时重试及工具错误边界测试，验证第二次请求、chunk 不泄漏、自定义策略不变和截断语义不回归。

### 3. Inbox 恢复、fork 隔离与持久化屏障

关键文件：

- `dsh-java-domain/.../domain/agent/service/Inbox.java`
- `dsh-java-domain/.../domain/agent/service/run/ReactLoopAgent.java`
- `dsh-java-domain/.../domain/agent/service/run/AgentRunFactory.java`
- `dsh-java-domain/.../domain/agent/service/run/PersistingSessionLog.java`
- `dsh-java-domain/.../domain/session/event/model/entity/SessionLog.java`
- `dsh-java-case/.../cases/session/SessionForkService.java`

步骤：

1. 复用现有 `agent/inbox/spliced`、`step/start`、`turn/end` 事件投影 pending/interrupted claim，不新增事件类型或表。
2. 为 Inbox 增加幂等归还/恢复操作：按消息 ID 去重并保持原顺序；`step/start` 结算 pending，Interrupted 收尾转为可恢复 claim，显式 `clear()` 不得被重新归还。
3. 收敛 `ReactLoopAgent` 的 turn 收尾顺序为“归还未结算 claim → 写 `turn/end` → 更新投影 → 发通知”，覆盖异常、取消、压缩失败和步数限制等出口。
4. 将 `step/start` 与 claimed `user/message` 作为同一批次追加，再结算 pending；保持 claim 通知位于首个 checkpoint/模型上下文快照之前。
5. resume 时仅处理 `SessionHeader.seedLength` 后的 live suffix：为悬空 turn 幂等追加 Interrupted closer，再创建 Inbox 并恢复中断 claim。fork 不为父 Session 合成 closer，父 claim 不复活，子 live claim 可恢复。
6. 为 `SessionLog` 增加默认空操作的持久化屏障，`PersistingSessionLog` 通过同一单线程 writer 等待此前写入完成并传播已发生的写失败。在首个模型请求前及失败归还收尾后调用；普通 assistant chunk 仍异步写入。
7. 屏障失败时停止后续模型/工具副作用。验收仅覆盖已提交事件批次，不宣称覆盖坏帧、物理坏库或锁库。

### 4. Subagent 默认模型、显式选择与 effort

关键文件：

- `dsh-java-domain/.../domain/agent/service/subagent/SubagentTool.java`
- `dsh-java-domain/.../domain/agent/service/subagent/SubagentModelResolver.java`
- `dsh-java-domain/.../domain/agent/service/subagent/SpawnInProcessProvider.java`
- `dsh-java-domain/.../domain/runtime/setting/service/AgentModelSettingResolver.java`
- `dsh-java-domain/.../domain/agent/service/run/tool/AgentToolCatalog.java`
- `dsh-java-infrastructure/.../config/AgentRunBeanConfig.java`
- `dsh-java-domain/.../domain/agent/service/run/ReactLoopAgent.java`

步骤：

1. 复用 HostSettings/`SubagentModelResolver` 的实时读取机制作为默认 Subagent 模型，不新增第二套默认 provider/model 配置，也不持久化 descriptor。
2. 为支持 `AgentOptions` 的进程内 Subagent 增加可选 `model`、`provider`、`reasoning_effort` 参数。`provider` 用于同名模型消歧；不完整、未知、禁用或歧义路由在启动子 Agent 前返回参数错误。
3. 优先级固定为：显式模型路由 > 默认 Subagent 模型 > 既有父 options 回退。仅设置 effort 时也先解析默认 Subagent 模型；显式路由未给 effort 时不继承父 effort。
4. 通过 `IModelSettingQueryService` 实时查找启用的精确渠道，重建完整 `AgentOptions`，包括 `channelCode/provider/model/baseUrl/apiKeyRef/protocol`，禁止跨路由复用父凭据。
5. 保留 `SpawnInProcessProvider.defaultOptionsSupplier` 作为无父 options 的既有回退；进程外 Claude/Codex/ACP 不宣称支持新参数。
6. 将 `ReactLoopAgent.buildRequest()` 的 effort 改为 `options.reasoningEffort()`，并测试默认继承、显式覆盖、仅 effort、运行时切换生效、错误路由不启动子 Agent，以及默认路由不出现在系统提示中。

### 5. MCP 现有能力固化

关键文件：

- `dsh-java-domain/.../domain/tool/mcp/McpBootstrap.java`
- `dsh-java-infrastructure/.../config/HarnessExtensionsProperties.java`
- `dsh-java-infrastructure/.../config/McpBootstrapConfig.java`

步骤：

1. 将现有 `List<McpServer>` 确认为 Java 的独立 server 配置行，不增加平行字典或合并层。
2. 增加多 server 顺序、同名替换、部分失败、工具注册 disposer 和应用关闭回收测试。
3. 只修复测试暴露的问题，重点检查同名替换前回收旧工具/client，以及部分注册失败时清理已注册工具和 client，避免旧注册复活或泄漏。
4. 本轮不修改 `InitializeParams`，不增加无行为支撑的 `mcpStartupTimeoutMs`。

## 明确不做

- 不新增完整 `apply_patch` 工具；该能力是独立文件修改功能，不用空壳工具或四个配置键伪造完成状态。
- 不实施派生表、冷归档/压缩、SQLite 物理损坏恢复、`SESSION_STORAGE_LOCKED` 和根工具注册表。
- 不机械实现上游 headless preset registry 或模型切换压力检查；Java 当前没有同构组件，文档改记为不适用/后续专项。
- 不扩展进程外 Subagent 的模型覆盖，不增加 `list_subagent_models` 或客户端设置页。
- 不实现缺少服务端 initialize 与首次连接协调基础的 `mcpStartupTimeoutMs`。

## 验证

按阶段运行聚焦测试，新增测试优先放入现有测试类；确需新类时与同包测试风格一致。

```bash
mvn -pl dsh-java-domain -am -Dtest=OfficeToolsTest,ToolOfficeRegistrarTest,AgentToolCatalogTest test -Dsurefire.failIfNoSpecifiedTests=false
mvn -pl dsh-java-infrastructure -am -Dtest=DeepSeekAdapterAcceptanceTest,InMemoryLlmRuntimePortTest,LlmRetryPolicyTest,LlmRetryInterceptorTest,ToolCallExecutorTest test -Dsurefire.failIfNoSpecifiedTests=false
mvn -pl dsh-java-case,dsh-java-infrastructure -am -Dtest=InboxRecoveryTest,ReactLoopAgentRecoveryTest,PersistingSessionLogTest,AgentRunFactoryRecoveryTest,SessionForkServiceTest test -Dsurefire.failIfNoSpecifiedTests=false
mvn -pl dsh-java-infrastructure -am -Dtest=SubagentDelegationContractTest,SubagentToolModelSelectionTest,AgentModelSettingResolverTest,ReactLoopAgentRequestTest test -Dsurefire.failIfNoSpecifiedTests=false
mvn -pl dsh-java-infrastructure -am -Dtest=McpBootstrapTest,McpServerConfigTest test -Dsurefire.failIfNoSpecifiedTests=false
mvn test
git diff --check
```

另执行一次真实 Session 验证：旧 `office_*` 事件可读取，新会话只暴露 `document_*`；模拟 claim 后中断并恢复，输入只出现一次；运行时切换 HostSettings 后，下一次进程内 Subagent 使用新默认模型。

## 文档收口

仅在实现和对应测试实际完成后更新：

- `docs/spec/0.2.3/spec.md`：记录 Document、参数错误、恢复和 Subagent 的 Java 最终语义；MCP server 行标为现有形态并固定测试；延期/不适用项保持明确状态。
- `docs/spec/0.2.3/design.md`：补充 claim 状态转换、持久化屏障、重试 chunk 缓冲和 Subagent 路由优先级，只记录真实执行结果。
- `docs/spec/0.2.3/tasks.md`：按最小验收项分别勾选；`apply_patch`、§12.2 存储专项、根注册表和 SDK 等待不得勾选。
- `docs/spec/0.2.3/error-codes.md`：将已实现的 `INVALID_TOOL_ARGUMENTS` 移入正式码表，说明与 `INVALID_ARGS`、`MALFORMED_RESPONSE` 的边界；其余待接入码保持原状。
- `CHANGELOG.md` 与 `release-v0.2.3-development-notes.md`：记录真实功能变化、兼容策略和验证范围，不把延期能力写成已发布。
