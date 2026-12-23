# 版本

> 各版本详情见 `docs/md/release-vX.Y.Z-development-notes.md`；以下按 7 个模块记录包级功能更新。
## 版本号：0.3.0
- 更新日期：2026-12-23
- 详情：docs/0.3.0/spec.md、docs/0.3.0/design.md、docs/0.3.0/tasks.md、docs/0.3.0/collaboration.md
- 参考源：`dsh-v0.2.3-alpha.4`（da0d984253）→ `dsh-v0.3.0-rc.4`（9e7a095561），1193 提交 / 899 非合并提交 / 8676 文件
- 契约版本：1.0.0（独立于产品版本）

- **版本联动（六仓统一 0.2.3 → 0.3.0）**：
  - **dsh-java**：根 pom + 8 个子模块 + 4 个示例/archetype 插件共 12 个 pom、15 处版本声明升至 0.3.0（含插件对 `dsh-java-types` 的依赖版本）；Web 控制台 `app.js` 品牌版本、`AGENTS.md`、`llms.txt` 同步；`docs/0.3.0/` 归档
  - **dsh-rust / dsh-desktop / dsh-java-plugins / dsh-java-release**：版本声明与产物同步 0.3.0；**dsh-mobile**：壳版本 0.2.2 → 0.3.0；契约版本统一保持 1.0.0
- **参考源 0.3.0-rc.4 内核对齐（dsh-java 内核 4 项）**：
  - Session fork 仅基于已存储事件：新增 `SessionForkError`（`INVALID_BOUNDARY`、`SESSION_FORK_PREFIX_NOT_PERSISTED`、`SESSION_FORK_PREFIX_MISMATCH`）；`SessionForkService` 的 inclusive seq 截点必须是父已存储事件，显式父前缀须等于父已存储日志从 seq 0 起的连续前缀，校验先于 `createSession`
  - 阻塞式用户提问超时：新增 `UserQuestionError`（`BAD_TIMEOUT`、`ASK_TIMED_OUT`）；`UserQuestionRequest` 增加可选 `timeoutMs`（1..2147483647）；`InMemoryUserQuestionGateway` 到期失败并移除待回答项、拒绝迟到回答，支持 `holdTimeout` / `watchTimeout`；`AskUserTool` 将错误码映射为工具失败码
  - PTC `disableNodeApi`：`PtcSecurityPolicy` 新增 `disableNodeApi`（默认 false，新增 `defaultsWithNodeApiDisabled()`），`PtcSecurityValidator` 在该选项下额外拒绝 `require`/`import`/`process`/`globalThis`/`WebAssembly`/`eval`/`Function`
  - 多步工具执行进度更新提示：`ScopedSystemPromptAssembler` 默认注册 `behavior:progress-updates` 段落（位于 persona 之后、可移除）
  - 上游已移除/已满足项（session/page、fork origin、workflow/Ralph 模型工具、chat preset、bash description、ripgrep 退出码、MCP 探针、pi-ai 目录等）记录于 `docs/0.3.0/spec.md` §6；CUA / exec-host / Client / IM / telemetry 等延续排除口径
- **跨仓协同对账（dsh-java × dsh-rust）**：
  - 新增 `docs/0.3.0/collaboration.md`（4+2 采纳项对照、行为一致性核对、差异登记、桌面策略与后续待办）
  - 双运行时冒烟（18091/18092，均以 0.3.0 产物）：`/api/harness/questions/runtime/pending` 与 `/approvals/runtime/pending` 信封均为 `code=00000`、`data=[]`；既有差异（Rust 独有 `/health`、`info` ok/success、`config/effective` 体结构）未变
- **验证**：
  - 全量 `mvn test` 2302 个（0 failure / 0 error / 3 skipped，12 个 reactor 模块 SUCCESS）通过；打包产物 `dsh-java-app-0.3.0-exec.jar`
  - 未新增 Maven 模块、第三方依赖或数据库表；契约（`contracts/v1` 与既有端点/DTO/SSE）不变

## 版本号：0.2.3
- 更新日期：2026-11-27；alpha.3 增量修订：2026-12-02；alpha.4 增量修订：2026-12-11；实现收口与文档归档：2026-12-12
- 详情：docs/0.2.3/release-v0.2.3-development-notes.md

- **新增**：
  - **dsh-java-api**：
    - 企业身份 `EmisIdentityDTO`；`IMiniAppApi` 与 `MiniAppLoginRequestDTO`/`MiniAppLoginResponseDTO`
    - `IDeviceApi` 新增 `getMobileAccess`/`setMobileAccess`；新增 `MobileAccessDTO`，设备 DTO 统一 `*DTO` 后缀（`DevicePairRequestDTO`/`DevicePairResponseDTO`）
    - `IConnectorApi` 与 `ConnectorAssessmentDTO`/`ConnectorAccountStatusDTO`/`ConnectorDiagnosticDTO`：只交换状态、诊断与 OAuth 回调参数，不交换令牌
  - **dsh-java-domain**：
    - 设备凭据聚合 `DeviceCredentialAggregate`（仅保存 Token 的 SHA-256 摘要，不存明文）
    - 统一错误体系 `HarnessError`/`ToolArgsError`/`TerminalError`：CUA、浏览器、Worktree、Ralph、Hook、MCP、附件、Web 抓取与终端错误类接入；新增 `CUA_*`、`BROWSER_*`、`WORKTREE_NOT_GIT_REPO`、`RALPH_LOOP_*`、`HOOK_BLOCKED`、`MCP_RECONNECT_EXHAUSTED`、`CLEANUP_FAILED` 等码；`ToolCallExecutor.mapFailure` 在 `tool/result` 中保留 `error.name`/`error.code`，不再回落 `TOOL_ERROR`
    - `ToolExecutionResult` 新增结构化失败重载；`ToolErrorCodes` 新增 `TOOL_ERROR`、`MODEL_DOES_NOT_SUPPORT_IMAGES`
    - `WebFetchTool` 新增 `WEB_FETCH_DNS_FAILED` 等 7 个传输错误码
    - Office 工具化：新增 `document_render`/`document_convert`/`document_recalculate`（alpha.3 前分别为 `office_*`）；`OfficeSkill` 收敛为 `office` 单技能（`office-docx`/`office-pptx`/`office-xlsx` 内置），格式指导按需读取
    - Worktree：新增 `WorktreeArchiveCleaner`/`WorktreeArchivePolicy`/`IWorktreeCleanupPort` 归档清理与 `plugin:worktree/created` 事件；`EnterWorktreeTool` 成为正式工具，按 `IGitPort` 创建或进入同名工作树
    - `WorkspaceWritePolicy`：写入边界跟随 Session 当前目录并拒绝写入 `.git`
    - `RuntimeContextSnapshot` 统一 `runtime-context` 快照；`SessionStatus`/`SessionReadState`/`SessionReadingRegistry` 维护运行与阅读状态
    - `CompactionSummaryProjection` 从会话事件投影压缩摘要；`SessionHandle` 提供冷会话只读访问
    - `PluginBundleInfo`（`update=registry|git`）与 `PluginBundleUpdateService`
    - `CuaTool`/`CuaRunCodeTool` 与 `PtcProgramOutput`（`inspect(...)` 显式选择输出）
    - `ActionCardParser`（`domain.actioncard`）解析回答内 `action-card` 代码块，新旧轮次卡片互不影响
    - 连接器领域：`ConnectorAccountRegistry`/`ConnectorAccountService`/`IConnectorAccountPort`/`IConnectorTokenCache`/`ConnectorAssessmentCatalog`；评估目录覆盖 feishu、wecom、dingtalk、notion、linear、tencent-docs、tencent-meeting，逐项给出“接入/不接入/替代实现”结论
    - 基础 bundle 增加 `upstream-skills` 行与固定元数据（`upstream-skills.repository`、`upstream-skills.commit`）；不包含下载器
    - 工具执行环境声明：fs*/shell/lsp/terminal/cua/job_run/job_kill/`document_*` 等触本机内置工具显式声明 `BOUND`，其余沿用默认 `INDEPENDENT`；声明只进工具目录，注册、执行与模型可见 Schema 不变
    - 压缩交接收紧为要点式提示，保留未决工具调用、续跑锚点、上下文边界与未决问题约束（`BasicCompactionEngine`）
    - `ToolDeclarationGuard` 在请求头载荷构造边界跳过 `__proto__`/`constructor`/`prototype` 工具声明并记审计日志
  - **dsh-java-types**：
    - `ToolEnvironmentSupport` 枚举（`BOUND`/`EXPLICIT`/`INDEPENDENT`）与 `ToolDefinition.environmentMode()` 默认方法，对齐上游 alpha.4 工具环境元数据
  - **dsh-java-case**：
    - `MiniAppLoginUseCase`：以 `wx.login` 临时 code 调用 `jscode2session` 换取 `openid`，签发 2 小时 `mini_` 会话令牌；未配置 appid/secret 时返回 `50300`，不降级为匿名登录
    - `DevicePairingUseCase`：移动访问默认关闭，桌面端显式开启后完成配对并签发 `devt_` 令牌
    - `SessionForkService`：要求显式父前缀，先持久化父前缀再返回共享 fork；新增 inclusive event seq 重载（父前缀取序号 ≤ seq 的事件），越界按实际最大截取、seq ≤ 0 与空父会话为空前缀
    - `ConnectorAccountCaseImpl` 经 `ConnectorAccountFactory` 委托领域服务，满足用例层分层约束
  - **dsh-java-infrastructure**：
    - `DeviceRepository` 内存仓储（最小闭环实现，后续可替换为数据库仓储）
    - `LocalWebService` 按异常类型分类抓取失败；`LocalTerminalPort` 清理失败抛出 `CLEANUP_FAILED`
    - `DeepSeekAuthProvider` 收敛 DeepSeek 认证；`EncryptedConnectorTokenCache` 以 AES-GCM 在进程内缓存连接器令牌；`ConnectorBeanConfig` 装配账号注册表
    - `JGitWorktree` 实现工作树状态检查、移除与 `createWorktree`
    - `ToolCatalogGatewayService` 目录解析跳过 `__proto__`/`constructor`/`prototype` 危险工具名并去重
  - **dsh-java-trigger**：
    - `EmisOidcController`（`GET /api/emis/login|callback|me`、`POST /api/emis/logout`）：授权码 + PKCE + state，回调用 JWKS 验签 RS256 id_token，access/id_token 只存 `HttpSession`
    - `MiniAppController`（`POST /api/miniapp/login`）
    - `DeviceController` 新增 `GET/PUT /api/devices/mobile-access`
    - `ConnectorController`（`/api/harness/connectors`）：评估、账号列表/详情、连接、OAuth 回调、断开与刷新；OAuth 回调显式匿名，其余端点默认鉴权
    - `@RouteAuth`/`RouteAuthResolver`/`WebAuthProvider`/`DefaultWebAuthProvider`/`ConnectionOriginGuard`：未声明路由默认要求认证
  - **dsh-java-app**：
    - `application.yml` 新增 `dsh.miniapp.wechat.appid/secret`（`DSH_MINIAPP_WECHAT_APPID`/`DSH_MINIAPP_WECHAT_SECRET` 注入）、`dsh.emis.oidc.*`（client-secret 仅环境变量）与 `harness.auth.*`
    - 静态控制台新增连接器设置卡片（品牌、`zh-CN`/`en-US` 文案、功能预览、连接/断开/OAuth 跳转/诊断）；「个人登录」改为企业账号 SSO
  - **plugins/dsh-emis-plugin**：linlan-emis 企业身份鉴权插件（P0）：RS256 JWT + JWKS 本地验签，提供 `whoami`/`scope_check` 工具；拒绝 HS256，JWKS 不可达 fail-closed，不记录 token；已在根 `pom.xml` 注册模块
  - **plugins/dsh-connector-providers**：真实渠道 Provider 插件（P0）：实现 `IConnectorAccountPort` 注册飞书 / 企业微信 / 钉钉（`connectorId=feishu/wecom/dingtalk`），均为服务端取号——飞书 `app_id/app_secret` 换 `tenant_access_token`、企业微信 `corpid/corpsecret` 换 `access_token`、钉钉 `appKey/appSecret` 换 `accessToken`（新版 `/v1.0/oauth2/accessToken`）；统一用 JDK `HttpClient`、不引第三方 HTTP 依赖，令牌仅以 AES-GCM 缓存在服务端进程内、不进 DTO/日志；缺凭据分别抛 `FEISHU/WECOM/DINGTALK_CREDENTIALS_REQUIRED`，取号失败抛 `*_TOKEN_FETCH_FAILED`/`*_TOKEN_REJECTED`；入口类 `ConnectorProvidersPlugin` 统一注册，已在根 `pom.xml` 与 `harness.yml` preset 注册（`auto-start`）；Notion / Linear OAuth2 授权码连接器已实现：`connect()` 返回授权地址、`completeAuthorization(code,state)` 换令牌，Notion 支持远端吊销、Linear 无吊销端点，凭据未配置时不注册；复用 `ConnectorAccountRegistry`/`ConnectorAccountService` 作为通用账号注册表，令牌进入 `EncryptedConnectorTokenCache`
  - **文档与 AI 可发现性**：新增 `AGENTS.md`、`llms.txt`、`docs/md/ai-discoverability.md` 与 [docs/0.2.3/error-codes.md](docs/0.2.3/error-codes.md)（通用码、17 个子系统码表、旧→新映射）
- **更新**：
  - **构建与发布**：改为双通道——默认 `mvn deploy` 发布到 GitHub Packages（`github` profile + distributionManagement，无需 GPG/Sonatype）；`mvn -Pcentral deploy` 保留原 Maven Central 发布（GPG + central-publishing 插件移入 `central` profile）。新增 `.github/workflows/publish.yml`（Release 触发默认 GitHub Packages，手动可选 central）与 `docs/md/publishing.md` 指南；archetype 模块两通道均跳过
  - **dsh-java-app**：EMIS「开启登录入口」勾选改为即时保存并提示，移除「保存设置」按钮（与 desktop 行为一致）
  - 全模块 pom 版本 `0.2.2` → `0.2.3`
  - `ApiKeyAuthInterceptor` 重新接入设备级 Bearer Token 校验（`devt_` 前缀，吊销后立即 401）
  - 工具目录收敛：移除 `create_worktree`、`working_directory` 与子代理 `cwd` 参数，统一由 `enter_worktree` 创建/进入并切换当前目录
  - Shell/FS 参数错误由 `MISSING_PARAM` 收敛为 `ToolArgsError`/`INVALID_ARGS`，统一 `invalid arguments: ` 前缀；修复缺省参数被当作字符串 `"null"` 继续执行
  - 子代理工具改由 `agent` 名称寻址并拒绝 `agent_id`；`list_agents` 返回 `{name, status, description?}`，运行期补充 `{capacity, agents}` 视图；初始委派消息来源改为父 agent 的 `agent-message`；模型选择每次调用实时读取宿主设置
  - `web_search`/`web_fetch` 支持 `auto|account|api-key` 计费与有序凭据；取消映射 `WEB_ABORTED`
  - DeepSeek：文件上传新增 `filesApiTimeoutMs`/`filesConnectTimeoutMs`，超时降级内联 data URL 并按 2 倍退避；拒答码改为 `CONTENT_REFUSED`；文件策略显式传入存储；图片编码增加硬上限与 `imageTargetBytes` 软目标
  - PTC/MCP：展示输出超限截断不终止程序；MCP 图片改用附件引用 + `Image` 值，不再透传 base64；对象/数组结果复用统一渲染文本
  - 系统提示章节按来源累计合并，并与 `runtime-context` 快照协同
  - 会话状态新增 `completionUnread`/`completionFailed`，`turn/end` 自动更新完成位置；`ISessionEventLogService.append` 新增事件数组重载（委托 `appendBatch`），单事件签名保持兼容
  - SDK prompt 未设置时区时上报 `ZoneId.systemDefault()`
  - 插件安装新增 `expectedPluginId`/`expectedVersion` 校验与 `unexpected-package` 错误码
  - 插件→连接器注册桥：`dsh-java-types` 新增标记 SPI `ConnectorAccountProvider`（仅 `connectorId()`，避免 types→domain 循环依赖），`PluginContext` 新增 `registerConnectorAccount` 默认方法；`IConnectorAccountPort` 继承该标记接口，`ConnectorAccountRegistry` 新增幂等 `unregister`（移除 provider 并清状态）；`SpringPluginContext` 实现注册并在插件停止/热重载时逆序回收，`JavaPluginRuntimeManager` 注入 registry；`harness.yml` 新增 `dsh-connector-providers` preset
  - Web 控制台（`app.js`/`app.css`）适配移动访问开关与设备管理面板；连接器页仅使用服务端返回的状态与诊断
  - Web 控制台连接器从插件页拆出为「扩展 → 连接器」独立菜单，8 个连接器品牌头像改为重新设计的 SVG 线性图标（飞书/企业微信/钉钉/Notion/Linear/腾讯文档/腾讯会议 + 通用回退）

  **alpha.3 无表变更增量（2026-12-02）**
  - Document：模型可见工具名迁移为 `document_render`/`document_convert`/`document_recalculate`，保留 `office` 技能与 Java 包/类名；不双注册旧别名，历史 `office_*` 事件仍可读取且回放不重新执行工具
  - `apply_patch`：新增多文件补丁工具（`*** Add File` / `*** Update File`（含 `*** Move to`）/ `*** Delete File`、`@@` 锚点、`*** End of File`）；预检失败整体不写盘，提交按序停止且不自动回滚；`harness.tools.fs.edit`/`apply-patch` 支持 `applyPatch = 显式值 ?: edit`，`edit=false` 的 minimal 组合不暴露 `fs_edit`/`apply_patch`
  - LLM 参数与重试：新增 `INVALID_TOOL_ARGUMENTS` 并纳入默认 normal 重试；DeepSeek/Anthropic 拒绝非法 JSON 和非 object arguments，合法 object 的字段错误仍为 `INVALID_ARGS`；失败尝试的工具 chunk 被隔离，自定义重试码保持不变
  - Session 恢复：复用既有事件实现 inbox claim 幂等归还、中断恢复和 fork 隔离；`step/start` 与 claimed 消息同批写入，关键路径增加持久化屏障，普通 assistant chunk 仍异步写入
  - 进程内 Subagent：支持实时 HostSettings 默认模型、显式 `provider`/`model` 路由和 `reasoning_effort`；显式路由校验唯一 enabled 设置并重建完整凭据，错误路由在启动前返回 `INVALID_ARGS`
  - MCP：固定独立 server 列表的顺序、同名替换、部分失败和关闭回收；修复 client 工厂异常中断后续 server，以及工具注册中途失败时的工具/连接泄漏
  - Notion / Linear Provider：新增 OAuth2 授权码连接器，复用 `ConnectorAccountRegistry` 状态机与 `EncryptedConnectorTokenCache`；`connect()` 返回授权地址、`completeAuthorization(code,state)` 换 access_token；Notion 支持远端吊销、Linear 无吊销端点；凭据未配置时不注册；通用 MCP 账号注册表复用既有连接器注册表，不再新增平行实现
  - 边界：未新增 Maven 模块、第三方依赖或数据库表；派生/冷归档表、损坏恢复与锁库、headless preset、模型切换压力检查、根工具注册表和 `mcpStartupTimeoutMs` 仍为后续专项
- **破坏性变更**：
  - 未声明 `@RouteAuth` 的路由默认要求认证（可用 `harness.webserver.auth-default=anonymous` 回滚）
  - Shell/FS 参数错误统一为 `INVALID_ARGS`
  - 新会话仅暴露 `document_*`，不再注册 `office_*` 工具别名；旧名称仅在历史 Session 事件读取中保留
  - 子代理工具不再接受 `agent_id`；移除 `create_worktree`/`working_directory`
  - `SessionStatus` 投影字段扩展

  **旧 → 新错误码映射**

  | 旧 | 新 | 范围 |
  | --- | --- | --- |
  | `MISSING_PARAM` | `INVALID_ARGS`（`ToolArgsError`） | Shell/FS 参数入口 |
  | `<field> parameter is required` | `invalid arguments: <field> is required` | Shell/FS 文案 |
  | `IMAGE_UNSUPPORTED_MODEL` | `MODEL_DOES_NOT_SUPPORT_IMAGES` | 图片输入 |
  | `JOB_BACKGROUND_DISABLED` | 删除 | 后台执行 |
  | `StorageException(UNIT_NOT_FOUND, "attachment not found")` | `AttachmentError(ATTACHMENT_NOT_FOUND)` | 附件读取 |
  | `IllegalArgumentException("terminal session not found")` | `TerminalError(TERMINAL_SESSION_NOT_FOUND)` | 终端 |
  | `IllegalStateException("terminal session is not running")` | `TerminalError(TERMINAL_SESSION_NOT_RUNNING)` | 终端 |
  | 清理失败 `cause=null` | `TerminalBackendCleanupError(CLEANUP_FAILED)` | 终端关闭 |
  | 未知异常 `name=code` | `ToolInternalError` / `TOOL_ERROR` | 工具管线 |
  | Hook 失败 `name=HOOK_BLOCKED` | `HookError` / `HOOK_BLOCKED` | 工具管线 |
  | Web 抓取返回 `Fetch error: ...` 成功文本 | `WebFetchError(WEB_FETCH_*)` | 本地抓取 |
  | `CancellationException` 归为网络错误 | `WEB_ABORTED` | Web 抓取取消 |
  | 完整工具参数非 JSON object 时归为 `MALFORMED_RESPONSE` | `INVALID_TOOL_ARGUMENTS` | DeepSeek/Anthropic 工具参数 |
  | 无凭据/账户缺失静默失败 | `WEB_CREDENTIAL_MISSING` / `WEB_ACCOUNT_UNAVAILABLE` | Web 计费 |

  **参考源对齐范围（文档更新，2026-11-25）**
  - 对齐基线由 `v0.2.2-rc.3` 推进至 `dsh-v0.2.3-alpha.2`（2026-11-22），升级指南覆盖 `v0.2.2-alpha.3` ~ `v0.2.3-alpha.1` 共 82 条
  - `docs/0.2.3/spec.md`：§8 新增 §8.14–§8.21（会话 fork/摘要、Subagent 运行期契约、工作树与写入边界、PTC/MCP 输入输出、DeepSeek 认证与拒答、技能与 Action 卡片、系统提示章节、连接器插件），并修订 §8.2/§8.3/§8.4/§8.5/§8.10 与 §8.13 排除表
  - `design.md`：新增 3.13 新增对齐项设计（含连接器评估表），3.14/3.15 落位与风险表补齐
  - `tasks.md`：新增并完成 11.13–11.20 任务组
  - `error-codes.md`：新增 3.18–3.22 码表（DeepSeek、会话、Subagent、PTC/MCP、连接器）与 5 条旧→新映射
  - 版本联动：Java `0.2.3` 对应参考源 tag `dsh-v0.2.3-alpha.2`；后续 Java 版本按主.次.修订对齐，不带 `alpha`/`rc` 后缀

  **连接器文档与注释（2026-11-28）**
  - `spec.md` §8.21 由“分期规划”更新为“P0 已实现”：账号契约、7 个端点、状态机、AES-GCM 令牌缓存、插件注册桥、飞书/企微/钉钉 Provider、评估目录、配置与 preset
  - `design.md` §3.13.8 补实现落位（api/domain/types/case/trigger/infra/plugins/app）、注册桥流程、Provider 取号端点与失败码；评估表结论改为“已实现/待接入/不接入”
  - `tasks.md` §11.20 更新为实际交付清单；Notion/Linear Provider 与 MCP 账号注册表均已落地（OAuth2 授权码、远端吊销差异、令牌加密缓存）
  - 全量打包验证：`mvn clean package` BUILD SUCCESS，12 个 reactor 模块全部 SUCCESS，2276 个测试（0 failure / 0 error / 3 skipped），产物 `dsh-java-app/target/dsh-java-app-0.2.3-exec.jar`（79M）
  - `error-codes.md` §3.22 补 14 个领域状态机码与 9 个 Provider 取号码，并标注可重试口径
  - `smoke.md` 新增 2026-11-28 连接器增量单测记录（Provider/domain/trigger，全部通过）；release notes 更新提供方限制与验证结论
  - 为 `ConnectorController`、`ConnectorApi`、`ConnectorAccountCaseImpl`、`ConnectorAccountRegistry`、三个 Provider `Config` 与 `ConnectorAssessmentCatalog` 补充 JavaDoc

  **参考源 alpha.4 增量（2026-12-11，迭代四）**
  - 对齐 `dsh-v0.2.3-alpha.4`（`da0d984253`）：`SessionForkService` 新增 inclusive event seq fork 重载（父前缀取序号 ≤ seq 的事件），既有列表参数重载保留，覆盖首/末事件、越界、seq ≤ 0 与空父会话边界
  - `dsh-java-types` 新增 `ToolEnvironmentSupport` 与 `ToolDefinition.environmentMode()`（默认 INDEPENDENT）；fs*/shell/lsp/terminal/cua/job_run/job_kill/document_* 等触本机工具显式声明 BOUND；仅为工具目录元数据，注册/执行行为与模型可见 `ToolSchema` 不变
  - `BasicCompactionEngine` 摘要提示收紧为要点式并保留未决工具调用、续跑锚点、上下文边界等交接约束
  - 新增 `ToolDeclarationGuard`：请求头工具声明与目录解析跳过 `__proto__`/`constructor`/`prototype` 并记审计日志
  - `spec.md` §9.7、`design.md` 第五章、`tasks.md` 第十三节、`smoke.md` 与 release notes 同步；聚焦测试 31 个、全量 `mvn test` 2276 个（0 failure / 0 error / 3 skipped）通过，未新增 Maven 模块、依赖或数据库表

  **实现收口与设计文件归档（2026-12-12）**
  - 对标参考源 `dsh-v0.2.3-alpha.4` 的实现全部收口：迭代四任务清单（§13）全勾选；仍有 14 项明确延期项（真机链路、设备凭据 DB 仓储、存储派生视图/冷归档/损坏恢复、headless preset、根工具注册表等）保持未完成状态，见 `tasks.md`
  - 归档已移除插件（CodeArts Doer）留下的设计文件：原 `.codeartsdoer/specs/` 下 5 个专项共 15 份 `design/spec/tasks` 拷贝至 `docs/0.2.0/codeartsdoer/`（deploy_skip_app、plugin_registry_fix、springboot_upgrade_3_5_16）与 `docs/0.2.2/codeartsdoer/`（version_linkage、sql_table_align）；`0.2.1` 的 design/spec 因 docs 已有更完整同名文件未重复归档

  **Notion / Linear 连接器能力补齐（2026-12-12，迭代五）**
  - Notion/Linear Provider 补齐 OAuth `refresh_token` 续期：`TokenClient.default refresh()` + 两个 `JdkHttpTokenClient` 的 `grant_type=refresh_token`（Notion Basic Auth / Linear 表单凭据），支持 refreshToken 轮换、明确 `REFRESH_UNSUPPORTED` 与可诊断失败码
  - `ConnectorAccountService` 新增 `addStatusListener`，状态落库后通知且监听器异常隔离；新增 `ConnectorMcpBridge`，CONNECTED 时以 `Authorization: Bearer` 连接 hosted MCP server（`mcp.notion.com` / `mcp.linear.app`）并把远端工具注册进共享 `ToolRegistry`，断开/失败撤销、启动恢复、同令牌幂等；令牌不进入状态 DTO 或日志
  - `spec.md` §10、`design.md` §六、`tasks.md` §14、`smoke.md` 同步；聚焦测试 36 个、全量 `mvn clean package` 2290 个（0 failure / 0 error / 3 skipped）通过。状态持久化/移动端/多实例共享仍为延期项


## 版本号：0.2.2
- 更新日期：2026-11-02
- 详情：docs/0.2.2/release-v0.2.2-development-notes.md

- **dsh-java-app**：
  - 新增 `feishu_bot` 表迁移（`V20261102__feishu_bot.sql`）并同步 `schema.sql`（表数 30 → 31）
  - `harness.yml` 新增 `dsh.feishu.*` 配置项（启停开关与长连接/流式/配对参数）
- **dsh-java-trigger**：
  - 新增 `BotController`（`/api/harness/bots`：list/pairing/save/update/delete/enable/disable/test）
- **dsh-java-api**：
  - 新增 `IBotApi` 与 `FeishuBotDTO`/`FeishuBotSaveDTO`/`FeishuPairingDTO`/`FeishuPairingStartDTO`
  - 新增 `FeishuEnabledCondition` 条件装配开关
- **dsh-java-case**：
  - 新增 `FeishuBotUseCase`（Bot 生命周期）、`FeishuPairingUseCase`（一键配对）、`FeishuBotInboundHandler`（入站桥接与流式回发）
- **dsh-java-domain**：
  - 新增 `domain.bot` 聚合 `FeishuBotAggregate`、值对象、`FeishuEventDeduplicator`、4 端口与仓储接口
  - 新增 `LlmRequestPurposes` 用途声明值对象（`declare`/`require`/`isDeclared`/`declared`），`GenerateOptions` 构造期对 `purpose` 声明式校验（`null` 透传、未声明/空白抛 `IllegalArgumentException`）
  - `BasicCompactionEngine`/`PlannerService` 分别声明 `COMPACTION`/`COLLABORATION_PLANNING` 用途键
  - 调度工具组重构：`ScheduleTools` 由旧 `Create`/`ListAll`/`Delete` 改为 `schedule_create`/`schedule_list`/`schedule_view`/`schedule_edit` 四工具（`AgentToolCatalog` 条件注册）；新增 `SubagentSessions`（`child-` 前缀判定），子 agent 调用调度工具返回 `subagent_session`
  - 调度宿主全域：`ScheduleRecord` 改为按 `id` 全域管理（`sourceSessionId` 仅来源标注、跨会话可见）；`ScheduleTiming` 带类型（`AFTER`/`AT`/`EVERY`/`DAILY`/`WEEKLY`/`RRULE`）+ `RRule` 解析器（支持 `DTSTART`/`TZID`/`INTERVAL`/`BYDAY`/`BYHOUR`/`BYMINUTE`，显式拒绝 `COUNT`/`UNTIL`/`BYMONTH`）；`ScheduleKind` 由 RRULE `FREQ` 派生
  - `ScheduleService` 支持 `edit` 乐观并发（`expectedUpdatedAt` 不一致抛 `ScheduleConflictException`，码 `schedule_conflict`），`drive(now)` 推进重复任务 `nextAt`、一次性任务 `ended=true`；`InMemoryScheduleRepository` 按 `id` 寻址（standalone 仍为内存实现，不新增数据库表）
- **dsh-java-infrastructure**：
  - 新增飞书适配器 `FeishuWsGateway`（WebSocket 长连接）、`FeishuMessagingClient`（IM 出站）、`FeishuPairingClient`（设备授权）、`FeishuBotRepository`/`IFeishuBotDao`/`FeishuBotPO`
  - 新增 `FeishuBeanConfig` 条件装配（`dsh.feishu.enabled`）
  - 引入 `com.larksuite.oapi:oapi-sdk:2.8.3`、`com.larksuite.oapi:larksuite-oapi-shaded-protobuf:2.4.6`
  - `DeepSeekAdapter` 改用 `LlmRequestPurposes.COMPACTION` 常量判定加 `x-dsh-compact` 头
- **dsh-java-types**：本版本无变更

- **备注**：
  - 除飞书主线外，本版本同步对齐参考源 `v0.2.2-alpha.2` 升级指南的平台能力（`llm-request-purpose-declarations` / `schedule-agent-tools` / `schedule-remote-host-tasks`）；另三条升级项（`context-menu-target` / `forge-git-permissions` / `sdk-run-commands`）在本项目无对应体系，不适用。
  - 平台能力对齐不引入新的第三方依赖，不新增 Maven 模块，不新增数据库表（调度在 standalone 模式仍为内存实现）。

### 修订记录（2026-11-05 ~ 2026-11-06）

- **移除移动端设备配对功能**（功能未上线，整体下线；0.2.3 已按聚合 + DTO 规范重构回归，见上方版本条目）：
  - **dsh-java-api**：删除 `IDeviceApi`、`DeviceDTO`、`DevicePairingCodeDTO`、`DevicePairRequest`、`DevicePairResult`
  - **dsh-java-trigger**：删除 `DeviceController`（`/api/devices/*` 全部端点）
  - **dsh-java-case**：删除 `DevicePairingUseCase`
  - **dsh-java-infrastructure**：删除 `InMemoryDeviceRepository`
  - **dsh-java-domain**：删除 `DeviceCredential`、`IDeviceRepository`
  - **dsh-java-trigger**：`ApiKeyAuthInterceptor` 同步移除 `devt_` 前缀设备 Token 校验分支（改为无参构造）
- **架构修复**：`FeishuInboundConfig#feishuInboundHandler` 返回类型由 domain 端口 `IFeishuInboundHandler` 改为 case 层 `FeishuBotInboundHandler`（实现该端口），消除 trigger→domain 分层违规，修复 ArchUnit `triggerMustOnlyDependOnApiAndCase` 测试失败
- **发布配置**：`plugins/dsh-plugin-archetype` 增加 `skipPublishing=true`，`mvn deploy` 不再发布该模块（`central-publishing-maven-plugin` 0.10.0 忽略 `maven.deploy.skip`，必须用其自身的 `skipPublishing` 排除）
- **SQL 脚本**：`lead` 关键字调整为 `leader`；0.2.1 设计文件更新并标记完成

## 版本号：0.2.1
- 更新日期：2026-10-12 - 2026-10-16
- 详情：docs/0.2.1/release-v0.2.1-development-notes.md

- **dsh-java-app**：
  - 新增 checkpoint 与 workspace 表迁移（`V20261011__checkpoint.sql`、`V20261011__workspace.sql`）
  - fat jar 改用 exec 分类器并跳过上传（`classifier=exec`、`attach=false`）
  - 补充应用上下文冒烟测试 5 个
- **dsh-java-trigger**：本版本无变更
- **dsh-java-api**：本版本无变更
- **dsh-java-case**：本版本无变更
- **dsh-java-domain**：
  - 新增 LLM 重试策略与错误分类（`LlmRetryPolicy` / `RetryableErrorClassifier` / `LlmErrorCodes`）
  - 新增上下文注入链（AgentsMd / FileReference / SessionSnapshot / Time / Tmux）与 Slash 命令
  - 新增压缩：`CompactCommand`、`ToolResultPruner`、`ImageOffloader`
  - 新增护栏：`DuplicateToolGuard`、`PerToolDeadlinePolicy`、`SandboxPolicyInjector`
  - 新增 Codex Hook 协议桥接与进程内子代理驱动
  - 新增会话检查点（`CheckpointStrategy` / `CheckpointSnapshot`）与快照策略
  - 新增会话全文检索契约（`SessionSearchProvider` / `SessionFullTextIndex`）
  - 新增 OTel 遥测导出链路（`OtelService` / `SessionTelemetryExporter` / `OtlpBuffer`）
  - 新增统计、标题、大纲三类会话投影
  - 新增 MCP Resource 发现能力（`McpResourceDiscovery` / `IMcpResourcePort`）
  - 新增 Glob、Grep、Schedule 工具与 `ToolPresentation` 值对象
  - 新增网页搜索（Exa / Perplexity）与 Typert、PTC 沙箱 Node 进程
  - 新增 LSP stdio Provider 与 Profile Bundle 装配
  - 新增内容寻址附件存储与 Workspace 聚合实体
- **dsh-java-infrastructure**：
  - 新增 PiAi 协议 LLM 适配器（`PiAiAdapter`）
  - 新增 Lucene 9.11.1 会话全文索引（`LuceneSessionSearchIndex`）
  - 新增 OTLP HTTP 遥测导出器（`OtlpHttpExporter`）
    - 按 `dsh.otel.enabled=true` 条件装配，端点由 `dsh.otel.exporter.otlp-endpoint` 配置（默认 `http://127.0.0.1:4318/v1/traces`）
    - 修复导出器无默认构造器导致 Spring 上下文启动失败的问题
  - 新增检查点与工作区 JDBC 仓储（`JdbcCheckpointRepository` / `JdbcWorkspaceRepository`）
  - 新增 Exa 与 Perplexity 网页搜索 HTTP 适配
  - 新增 Typert 生成器（ts-morph）、PTC 沙箱 Node 进程与 MCP stdio 资源端口
  - 新增 SHA-256 内容寻址存储实现
- **dsh-java-types**：本版本无变更
- **备注**：
  - 全量 pom 发布元数据对齐 GitHub 仓库，POM 版本统一为 0.2.1
  - Dockerfile 与打包脚本同步指向 `*-exec.jar`
  - 全量测试：domain 564 + infrastructure 53 + app 5 = 622 通过，0 回归

## 版本号：0.2.0
- 更新日期：2026-10-11
- 详情：docs/md/release-v0.2.0-development-notes.md

1. 前后端工程合并
2. 调整pom文件内路径
3. 修改CHANGELOG.md文件
4. 按app、trigger、api、case、domain、infrastructure、types七个包补充版本更新

- **dsh-java-app**：新增 token_snapshot 表及建表迁移
- **dsh-java-trigger**：本版本无变更
- **dsh-java-api**：本版本无变更
- **dsh-java-case**：本版本无变更
- **dsh-java-domain**：
  - LLM 生成服务接入 waterfall
  - 新增重放感知 Token 快照与计量
  - 新增 MCP 自动重连与重连策略
  - 新增模块级 HMR 与运行时解析
  - 扩展 SDK 会话、工具与资源查询
- **dsh-java-infrastructure**：
  - 新增 Token 快照 JDBC 仓储
  - 新增进程内运行时解析适配器
  - Stdio 传输新增请求处理器路由
- **dsh-java-types**：本版本无变更
- **备注**：全模块包路径统一迁移

## 版本号：0.1.9
- 更新日期：2026-10-05
- 详情：docs/md/release-v0.1.9-development-notes.md

- **dsh-java-app**：补充 Sonatype 发布元数据
- **dsh-java-trigger**：本版本无变更
- **dsh-java-api**：本版本无变更
- **dsh-java-case**：本版本无变更
- **dsh-java-domain**：
  - 新增 Scope 路由与事件分发
  - 新增 Waterfall 拦截链执行器
  - 工具执行改为五阶段管线
  - 会话格式升级至 V4 迁移链
  - 新增投影框架与写后合流缓存
  - 新增 LLM Stream Waterfall 链路
- **dsh-java-infrastructure**：
  - 会话存储实现持久化 Seam
  - 新增持久化契约测试用例
- **dsh-java-types**：本版本无变更

## 版本号：0.1.8
- 更新日期：2026-09-28
- 详情：docs/md/release-v0.1.8-development-notes.md

- **dsh-java-app**：新增全局 CORS 与运行期配置
- **dsh-java-trigger**：
  - 新增运行期问答等 10 个控制器
  - 增量批处理与 SSE 心跳保活
- **dsh-java-api**：
  - 新增运行期问答契约与 DTO
  - 请求响应新增推理力度与工件
- **dsh-java-case**：
  - 新增运行期问答用例链路
  - 支持会话恢复与工件收集回传
- **dsh-java-domain**：
  - 新增 cwd 感知与路径解析
  - 新增审批感知 FS 与 Shell
  - 工具执行支持超时取消
  - 新增沙箱额外可写根目录
  - OpenAI 兼容端点 URI 统一解析
- **dsh-java-infrastructure**：
  - 新增扩展管理与 MCP 运行时
  - 新增数字人、协作与审批网关
  - 会话事件支持批量写入
- **dsh-java-types**：工具运行上下文新增工件记录

## 版本号：0.1.7
- 更新日期：2026-09-25
- 详情：docs/md/release-v0.1.7-development-notes.md

- **dsh-java-app**：本版本无变更
- **dsh-java-trigger**：
  - 新增统一网关 SSE 流接口
  - 新增插件库存查询接口
  - 修正工具结果事件状态透传
- **dsh-java-api**：
  - 新增网关流与插件库存契约
  - 工具结果 DTO 新增三个字段
- **dsh-java-case**：新增插件库存查询用例组装
- **dsh-java-domain**：
  - 会话事件格式升级到 v3
  - 新增单会话写租约保护
  - 新增会话投影缓存机制
  - 新增 Token 用量计量服务
- **dsh-java-infrastructure**：
  - 会话存储兼容旧头自动迁移
  - 新增插件清单与 JAR 元数据
- **dsh-java-types**：本版本无变更

## 版本号：0.1.6
- 更新日期：2026-09-12
- 详情：docs/md/release-v0.1.6-development-notes.md

- **dsh-java-app**：控制台支持模型渠道管理与发现
- **dsh-java-trigger**：
  - 新增模型设置与渠道模板接口
  - 新增上游模型发现接口
- **dsh-java-api**：任务响应新增实际渠道字段
- **dsh-java-case**：
  - 新增模型设置与发现流水线
  - 插件激活后校验运行状态
- **dsh-java-domain**：
  - 新增模型设置服务与生命周期
  - 新增模型渠道路由解析服务
- **dsh-java-infrastructure**：
  - 新增模型设置仓储实现
  - 新增多协议 LLM 适配器工厂
- **dsh-java-types**：本版本无变更

## 版本号：0.1.5
- 更新日期：2026-09-10
- 详情：docs/md/release-v0.1.5-development-notes.md

- **dsh-java-app**：
  - 控制台支持 @插件提及与回填
  - 修正系统提示词输出要求
- **dsh-java-trigger**：新增插件命令接口访问鉴权
- **dsh-java-api**：本版本无变更
- **dsh-java-case**：派发节点解析提及生成优先级
- **dsh-java-domain**：
  - 新增插件 ID 字符集安全校验
  - 工具重复注册改为幂等处理
  - 插件描述写入前做提示词清洗
- **dsh-java-infrastructure**：本版本无变更
- **dsh-java-types**：本版本无变更

## 版本号：0.1.4
- 更新日期：2026-09-09 至 2026-09-10
- 详情：docs/md/release-v0.1.4-development-notes.md

- **dsh-java-app**：启动时执行插件状态对账修复
- **dsh-java-trigger**：新增插件产物分析与配置接口
- **dsh-java-api**：新增插件候选与安装相关 DTO
- **dsh-java-case**：新增插件候选解析与配置用例
- **dsh-java-domain**：新增 plugin_status 状态查询工具
- **dsh-java-infrastructure**：
  - 插件配置持久化到数据库
  - 连接池增加快速失败治理配置
- **dsh-java-types**：本版本无变更

## 版本号：0.1.3
- 更新日期：2026-09-08
- 详情：docs/md/release-v0.1.3-development-notes.md

- **dsh-java-app**：
  - 配置收敛至 harness.yml 统一管理
  - 控制台新增工具卡片与会话管理
- **dsh-java-trigger**：新增有效配置查询诊断接口
- **dsh-java-api**：新增有效配置查询相关契约
- **dsh-java-case**：
  - 新增有效配置查询用例
  - 新增 MCP 与技能运行时装配
- **dsh-java-domain**：新增有效配置端口与工具目录
- **dsh-java-infrastructure**：
  - 新增 HTTP MCP 客户端适配
  - 新增配置校验与脱敏端口
- **dsh-java-types**：插件 SPI 新增 PluginContext 入口

## 版本号：0.1.2
- 更新日期：2026-09-05
- 详情：docs/md/release-v0.1.2-development-notes.md（待补齐，当前内容取自架构图）

- **dsh-java-app**：Web 控制台新增工具卡片与渲染
- **dsh-java-trigger**：19 个 REST 控制器接入 API Key
- **dsh-java-api**：契约按命令与查询分离隔离
- **dsh-java-case**：引入 factory + node 用例编排
- **dsh-java-domain**：Agent 生命周期、事件溯源与工具审批
- **dsh-java-infrastructure**：新增 MySQL/H2 持久化与模型适配
- **dsh-java-types**：插件 SPI 契约包对外提供

## 版本号：0.1.1
- 更新日期：2026-09-03

- 搭建初步框架，包含 7 个模块的代码结构
- 梳理plugin的实现逻辑


## 版本号：0.1.0

- 更新日期：2026-09-01
- 初始化版本