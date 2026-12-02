# 0.2.3 错误码总表与迁移映射

> 适用范围：`dsh-java` 全部工具与子系统错误。实现基线为 `HarnessError` + `ToolExecutionResult.error={name, code}`。
> 本文覆盖 0.2.3 迭代二及 alpha.3 本轮已实施码（参考源对齐至 `dsh-v0.2.3-alpha.3`），新增错误码必须先更新本表。§5 仅记录仍未接入的延期码，不计入当前实现。

## 1. 命名契约

| 项 | 规则 |
| --- | --- |
| `name` | 具体错误类名（`HarnessError.errorName()`），如 `ToolArgsError` |
| `code` | 稳定大写下划线码，不随文案变化 |
| 参数错误 | 统一 `ToolArgsError` / `INVALID_ARGS`，消息前缀 `invalid arguments: ` 并点名字段 |
| 管线兜底 | 非 `HarnessError` 异常统一 `ToolInternalError` / `TOOL_ERROR` |
| 输出位置 | `ToolExecutionResult.Failure.error = {message, info:{name, code}}` |

## 2. 通用工具码（`ToolErrorCodes`）

| code | 触发场景 |
| --- | --- |
| `ABORTED` | 工具执行被取消 |
| `ABORTED_BEFORE_DISPATCH` | 派发前已取消 |
| `UNKNOWN_TOOL` | 工具名未注册 |
| `INVALID_ARGS` | 参数缺失/非法/不支持 |
| `INVALID_TOOL_OUTPUT` | 工具输出无法解析 |
| `TOOL_TIMEOUT` | 工具执行超时 |
| `TOOL_ERROR` | 非分类异常兜底 |
| `MODEL_DOES_NOT_SUPPORT_IMAGES` | 当前模型不支持图片输入 |

## 3. 子系统码表

### 3.1 附件与存储（`StorageException` / `AttachmentError`）

| code | 触发场景 |
| --- | --- |
| `MALFORMED_MEDIUM` | 存储介质格式非法 |
| `UNIT_NOT_FOUND` | 存储单元不存在 |
| `UNIT_ALREADY_OPEN` | 存储单元重复打开 |
| `BACKEND_NOT_FOUND` | 存储后端未注册 |
| `CLOSED` | 存储已关闭 |
| `ATTACHMENT_NOT_FOUND` | 附件哈希不存在 |
| `ATTACHMENT_READ_FAILED` | 附件读取失败 |
| `ATTACHMENT_MALFORMED` | 附件内容损坏 |

### 3.2 Web 抓取（`WebFetchError`）

| code | 触发场景 |
| --- | --- |
| `WEB_FETCH_DNS_FAILED` | 域名解析失败 |
| `WEB_FETCH_CONNECTION_REFUSED` | 连接被拒绝 |
| `WEB_FETCH_CONNECTION_TIMEOUT` | 连接/请求超时 |
| `WEB_FETCH_CERTIFICATE_INVALID` | TLS 证书校验失败 |
| `WEB_FETCH_CONNECTION_INTERRUPTED` | 连接中断 |
| `WEB_FETCH_NETWORK_UNREACHABLE` | 网络不可达 |
| `WEB_FETCH_NETWORK_ERROR` | 无法归类的传输错误 |
| `WEB_ABORTED` | 请求被取消（`CancellationException`） |

### 3.3 终端（`TerminalError`）

| code | 触发场景 |
| --- | --- |
| `TERMINAL_SESSION_NOT_FOUND` | 会话不存在 |
| `TERMINAL_SESSION_NOT_RUNNING` | 会话未运行却执行写入 |
| `CLEANUP_FAILED` | 进程终止/资源清理失败 |

`TerminalBackendCleanupError` 以 `cleanupFailure` 为 `cause`，同会话启动失败放入 suppressed，`isAggregate()` 表示双阶段失败。

### 3.4 桌面操作（`ComputerUseError`）

| code | 触发场景 |
| --- | --- |
| `CUA_EXECUTION_FAILED` | 截图/鼠标/键盘端口异常 |
| `CUA_EMPTY_RESULT` | 截图返回空 |

### 3.5 浏览器（`BrowserUseError`）

| code | 触发场景 |
| --- | --- |
| `BROWSER_EXECUTION_FAILED` | 导航/点击/输入端口异常 |
| `BROWSER_EMPTY_RESULT` | 截图返回空 |

### 3.6 Worktree

| code | 触发场景 |
| --- | --- |
| `WORKTREE_NOT_GIT_REPO` | 目标目录不是 Git 仓库 |

### 3.7 Ralph 循环（`RalphLoopError`）

| code | 触发场景 |
| --- | --- |
| `RALPH_LOOP_ALREADY_RUNNING` | 循环已运行仍启动 |
| `RALPH_LOOP_NOT_RUNNING` | 循环未运行仍推进 |

### 3.8 Hook（`HookError`）

| code | 触发场景 |
| --- | --- |
| `HOOK_BLOCKED` | PreToolUse Hook 阻止执行 |

### 3.9 MCP

| code | 触发场景 |
| --- | --- |
| `MCP_RECONNECT_EXHAUSTED` | 重连次数耗尽 |
| `MCP_CONNECT_FAILED` | 扩展连接失败 |
| `MCP_CONFIG_FAILED` | 扩展配置失败 |
| `MCP_ERROR` | MCP 适配器兜底 |
| `MCP_CALL_ERROR` | MCP 工具调用失败 |

### 3.10 Subagent

| code | 触发场景 |
| --- | --- |
| `BAD_ARGS` | 参数类型错误 |
| `MISSING_PROMPT` | 缺少 prompt |
| `SUBAGENT_ERROR` | 子代理执行失败 |

### 3.11 后台任务

| code | 触发场景 |
| --- | --- |
| `JOB_NOT_FOUND` | 任务不存在 |
| `JOB_NOT_RUNNING` | 任务未运行 |

### 3.12 文件系统

| code | 触发场景 |
| --- | --- |
| `NOT_FOUND` | 文件不存在 |
| `EMPTY_FILE` | 文件为空 |
| `NO_OP_EDIT` | old_string 与 new_string 相同 |
| `STRING_NOT_FOUND` | 待替换字符串不存在 |
| `PATCH_SYNTAX` | `apply_patch` 补丁语法错误（缺少 Begin/End、非法行前缀、空片段） |
| `PATCH_HUNK_MISMATCH` | 补丁片段在目标文件中无法匹配 |
| `PATCH_NOT_FOUND` | 更新/删除/移动的源文件不存在 |
| `PATCH_TARGET_EXISTS` | 新增或移动的目标文件已存在 |
| `PATCH_NOT_TEXT` | 目标文件包含 NUL 字节，不是文本文件 |
| `PATCH_SAME_TARGET` | 移动目标与源路径相同 |
| `PATCH_PATH_DENIED` | 写入/删除被工作区或 `.git` 边界拒绝 |

### 3.13 Shell

| code | 触发场景 |
| --- | --- |
| `COMMAND_BLOCKED` | 沙箱/守卫拦截命令 |

### 3.14 其他工具

| code | 触发场景 | 状态 |
| --- | --- | --- |
| `MISSING_PARAM` | 缺少参数 | 遗留码，仅存量工具使用；新代码用 `INVALID_ARGS` |
| `EXECUTION_ERROR` | 工具执行异常 | 遗留码，仅存量工具使用；新代码用 `HarnessError` 子类 |
| `INVALID_TODO` | todo 条目非法 | 保留 |
| `NO_CHANNEL` | 无用户问答通道 | 保留 |

### 3.15 Office Kit（`OfficeKitError`）

| code | 触发场景 |
| --- | --- |
| `OFFICE_KIT_UNAVAILABLE` | LibreOffice/soffice 未安装或不可执行 |
| `OFFICE_CONVERSION_FAILED` | 转换超时、非零退出、输出缺失或目录不可建 |
| `OFFICE_UNSUPPORTED_FORMAT` | 输入或目标格式不在支持列表 |
| `OFFICE_INPUT_NOT_FOUND` | 输入文件不存在 |

### 3.16 Web 计费与凭据（`WebBillingError`）

| code | 触发场景 |
| --- | --- |
| `WEB_CREDENTIAL_MISSING` | 计费模式没有可用凭据 |
| `WEB_ACCOUNT_UNAVAILABLE` | `account` 模式缺少账户凭据 |

### 3.17 插件管理（`PluginManagementError`）

| code | 触发场景 |
| --- | --- |
| `unexpected-package` | 带 expected 的安装命中其他包或版本 |

### 3.18 DeepSeek 请求与内容（`DeepSeekError` / `DeepSeekAuthError`）

| code | 触发场景 |
| --- | --- |
| `CONTENT_REFUSED` | 模型流式内容拒答（替代 `MALFORMED_RESPONSE`） |
| `DEEPSEEK_AUTH_MISSING` | 未挂载认证提供方或缺少凭据 |
| `DEEPSEEK_FILE_POLICY_INVALID` | 文件上传策略缺失或非法 |
| `IMAGE_TARGET_BYTES_EXCEEDED` | 编码后图片超过硬上限 |

### 3.19 会话查询与 fork（`SessionQueryError` / `SessionForkError`）

| code | 触发场景 |
| --- | --- |
| `SESSION_PARENT_PREFIX_REQUIRED` | 创建共享 fork 未提供父前缀 |
| `SESSION_QUERY_HANDLE_CLOSED` | 只读会话句柄已关闭 |
| `COMPACTION_SUMMARY_UNAVAILABLE` | 会话事件中无可用压缩摘要 |

### 3.20 Subagent 运行期（`SubagentError` 扩展）

| code | 触发场景 |
| --- | --- |
| `SUBAGENT_MODEL_UNAVAILABLE` | 运行期读取的宿主模型不可用 |
| `SUBAGENT_CAPACITY_EXCEEDED` | 并发子 agent 超过共享容量 |
| `LIST_AGENTS_EMPTY_CAPACITY` | 容量信息缺失或不可读 |

### 3.21 PTC / MCP 输入输出（`PtcRuntimeError` / `McpError` 扩展）

| code | 触发场景 |
| --- | --- |
| `PTC_OUTPUT_TRUNCATED` | 展示输出超过上限被截断（程序继续执行） |
| `PTC_MCP_IMAGE_INVALID` | MCP 图片块无法转为附件引用 |
| `PTC_RESULT_RENDER_FAILED` | 工具对象/数组结果渲染失败 |

### 3.22 连接器与账号

**通用契约码（对外）**

| code | 触发场景 |
| --- | --- |
| `CONNECTOR_NOT_CONFIGURED` | 连接器缺少应用凭据或端点 |
| `CONNECTOR_AUTH_FAILED` | 授权失败（用户拒绝、回调校验失败） |
| `CONNECTOR_TOKEN_EXPIRED` | 令牌过期且被动刷新失败 |
| `CONNECTOR_NETWORK_ERROR` | 连接器上游网络不可达 |
| `CONNECTOR_UNSUPPORTED` | 该连接器在 Java 侧未接入或能力不支持 |
| `MCP_OAUTH_REQUIRED` | 需要用户重新授权 MCP 账号（契约预留，本版未实现） |
| `MCP_ACCOUNT_NOT_FOUND` | MCP 账号不存在或已登出（契约预留，本版未实现） |

**领域状态机码（`ConnectorAccountException.code`）**

| code | 触发场景 | 可重试 |
| --- | --- | --- |
| `AUTHORIZATION_CODE_REQUIRED` | OAuth 回调缺少 code | 否 |
| `AUTHORIZATION_NOT_STARTED` | 未发起连接就收到回调 | 否 |
| `AUTHORIZATION_EXPIRED` | OAuth state 超过 10 分钟 | 是 |
| `AUTHORIZATION_STATE_MISMATCH` | state 不匹配 | 否 |
| `AUTHORIZATION_FAILED` | Provider 用 code 换令牌失败 | 视 cause |
| `CONNECT_FAILED` | 连接过程异常 | 视 cause |
| `REFRESH_FAILED` | 刷新过程异常 | 视 cause |
| `DISCONNECT_FAILED` | 断开过程异常 | 视 cause |
| `NOT_CONNECTED` | 无本地授予却要求刷新/断开 | 否 |
| `OAUTH_UNSUPPORTED` | Provider 不支持 OAuth | 否 |
| `REFRESH_UNSUPPORTED` | Provider 不支持被动刷新 | 否 |
| `TOKEN_CACHE_UNAVAILABLE` | 密文缓存解密或读取失败 | 否 |
| `TOKEN_NOT_FOUND` | 缓存中无对应授予 | 否 |
| `EMPTY_PROVIDER_RESULT` | Provider 返回空结果 | 否 |

**Provider 取号码**

| code | 触发场景 |
| --- | --- |
| `FEISHU_CREDENTIALS_REQUIRED` | 飞书 `appId/appSecret` 未配置 |
| `FEISHU_TOKEN_FETCH_FAILED` | 飞书取号网络/响应解码失败（网络与 5xx 可重试） |
| `FEISHU_TOKEN_REJECTED` | 飞书返回非零 code 或缺少 tenant_access_token（不可重试） |
| `WECOM_CREDENTIALS_REQUIRED` | 企业微信 `corpId/corpSecret` 未配置 |
| `WECOM_TOKEN_FETCH_FAILED` | 企业微信取号网络/响应解码失败（网络与 5xx 可重试） |
| `WECOM_TOKEN_REJECTED` | 企业微信返回非零 errcode 或缺少 access_token |
| `DINGTALK_CREDENTIALS_REQUIRED` | 钉钉 `appKey/appSecret` 未配置 |
| `DINGTALK_TOKEN_FETCH_FAILED` | 钉钉取号网络/响应解码失败（网络与 5xx 可重试） |
| `DINGTALK_TOKEN_REJECTED` | 钉钉返回非零 code 或缺少 accessToken（4xx 不可重试、5xx/429 可重试） |

### 3.23 LLM 工具参数（`LlmErrorCodes` / `ToolArgsError`）

| code | 触发场景与边界 | 默认 normal 重试 |
| --- | --- | --- |
| `INVALID_TOOL_ARGUMENTS` | DeepSeek/Anthropic 完整工具 arguments 不是合法 JSON object，包括非法 JSON、数组、`null` 和标量；不进入 `ToolCallExecutor`，多个非法调用保留首个错误 | 是 |
| `INVALID_ARGS` | arguments 已是合法 JSON object，但缺少具体工具字段或违反工具参数约束；由工具体系返回 | 否 |
| `MALFORMED_RESPONSE` | SSE/协议等其他响应解析失败，不再覆盖完整工具 arguments 非 object 的场景 | 保持既有策略 |

显式 `retryableCodes` 不被默认列表改写；Provider 原生错误、`MaxTokens` 和 `CONTENT_REFUSED` 仍按各自既有优先级处理。

## 4. 旧 → 新映射

| 旧 | 新 | 范围 | 说明 |
| --- | --- | --- | --- |
| `MISSING_PARAM` | `INVALID_ARGS`（`ToolArgsError`） | Shell/FS 全部参数入口 | 消息统一 `invalid arguments: <field> is required` |
| `<field> parameter is required` | `invalid arguments: <field> is required` | Shell/FS | 文案规范 |
| `IMAGE_UNSUPPORTED_MODEL` | `MODEL_DOES_NOT_SUPPORT_IMAGES` | 图片输入 | 仓库内无旧码调用点，仅统一常量 |
| `JOB_BACKGROUND_DISABLED` | 删除 | 后台执行 | 仓库内无调用点 |
| `StorageException(UNIT_NOT_FOUND, "attachment not found")` | `AttachmentError(ATTACHMENT_NOT_FOUND)` | 附件读取 | 保持 `StorageException` 父类兼容 |
| `IllegalArgumentException("terminal session not found")` | `TerminalError(TERMINAL_SESSION_NOT_FOUND)` | 终端 | 统一分类 |
| `IllegalStateException("terminal session is not running")` | `TerminalError(TERMINAL_SESSION_NOT_RUNNING)` | 终端 | 统一分类 |
| 清理失败 `cause=null` | `TerminalBackendCleanupError(CLEANUP_FAILED)` | 终端关闭 | `cause` + suppressed 聚合启动/清理失败 |
| 未知异常 `name=code` | `ToolInternalError` / `TOOL_ERROR` | 工具管线 | 保留原始 message 与 cause |
| Hook 失败 `name=HOOK_BLOCKED` | `HookError` / `HOOK_BLOCKED` | 工具管线 | name 与 code 分离 |
| Web 抓取返回成功文本 `Fetch error: ...` | `WebFetchError(WEB_FETCH_*)` | 本地抓取 | 失败不再伪装为成功结果 |
| `MALFORMED_RESPONSE`（内容拒答） | `CONTENT_REFUSED` | DeepSeek 流式响应 | 拒答与其他解析失败区分 |
| `MALFORMED_RESPONSE`（完整工具参数非 JSON object） | `INVALID_TOOL_ARGUMENTS` | DeepSeek/Anthropic 工具参数 | 合法 object 的字段错误仍为 `INVALID_ARGS` |
| `list_agents` 裸数组 | `{capacity, agents}` | Subagent 列表 | 结构破坏性变更，编译期暴露 |
| `create_worktree` 工具 | 删除，由 `enter_worktree` 承载 | 工作树 | 提示词与工具 schema 同步 |
| `working_directory` 工具 / 子代理 `cwd` | 删除 | 工作树 | 目录移动仅宿主可操作 |
| 图片无体积上限 | `imageTargetBytes` + 编码后硬上限 | 图片输入 | 超限压降或失败 |

## 5. alpha.3 待接入码（当前未实现）

| code | 上游语义 | Java 状态与入口 |
| --- | --- | --- |
| `SESSION_STORAGE_LOCKED` | SQLite 超过 busy 超时仍被活跃进程持有；任何平台均不得替换锁库 | 待评审，见 spec §9.1 / tasks §12.2 |
| `INVALID_TOOL_COMPOSITION` | 引入或读取冲突的根工具注册表 | 仅根注册表专项评估，见 spec §9.6 / tasks §12.7 |
| `TOOL_REGISTRY_UNAVAILABLE` | 没有可用根工具注册表；上游替代 `TOOL_EXECUTOR_UNAVAILABLE` | 仅根注册表专项评估，当前不改名 |

## 6. 约束

1. 新增子系统错误必须继承 `HarnessError`，错误码以常量形式定义在错误类上。
2. 新增参数校验必须抛 `ToolArgsError`，不得新增 `MISSING_PARAM`、`BAD_ARGS` 等同类码。
3. 新增执行失败不得新增 `EXECUTION_ERROR`，应落到具体子系统错误类或 `ToolInternalError`。
4. 码表变更须同步本文件与 `CHANGELOG.md`。
