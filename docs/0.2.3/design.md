# DeepSeek Harness Java v0.2.3 实现方案文档

> 版本：`v0.2.3` | 主线：移动端接入（移动设备访问开关 + 设备配对重构回归 + 微信小程序登录） | 基线：v0.2.2
>
> 本方案将 `spec.md` 的 §5.1–§5.7 能力领域、§8 参考源平台能力对齐与 §6 数据约束转化为分层落位、接口清单与实现细节。 **不新增 Maven 模块、不新增第三方依赖、不新增数据库表。** 第四章记录 alpha.3 待评审增量，未批准前沿用同一边界。

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能（可直接复用的存量骨架）

| 存量能力 | 复用方式 |
| --- | --- |
| `Response<T>` 响应封装（api 模块） | 全部新接口沿用统一响应结构，错误码/文案风格一致 |
| `ApiKeyAuthInterceptor` + `WebMvcConfig`（trigger） | 拦截器重新注入 `IDeviceApi`，恢复 `devt_` 前缀设备 token 校验分支 |
| ArchUnit 分层守护（`TriggerArchitectureTest`） | 持续约束 trigger→api/case 的依赖方向（v0.2.2 修订期修复的基础） |
| JDK `HttpClient` + Jackson | 小程序登录的 HTTP 与 JSON 处理，零新增依赖 |
| 内存仓储风格（`ConcurrentHashMap`） | 设备凭据与小程序会话的进程内存储 |
| 控制台外壳（原生 JS + `app.js`/`app.css`） | 移动访问开关与设备管理面板的落点 |

### 1.1.2 v0.2.2 修订期下线 → v0.2.3 重构回归差异表

| 维度 | v0.2.2（下线前） | v0.2.3（回归后） |
| --- | --- | --- |
| DTO 命名 | `DevicePairRequest` / `DevicePairResult`（无后缀） | `DevicePairRequestDTO` / `DevicePairResponseDTO`，全量 `*DTO` 后缀 |
| 领域模型 | `DeviceCredential`（record 直用） | `DeviceCredentialAggregate`（聚合命名，包路径 `domain/device/model/aggregate`） |
| 访问控制 | 无开关，`/api/devices/*` 常开 | `mobileAccess` 默认关闭，关闭时拒绝并清空配对码 |
| 仓储 | `InMemoryDeviceRepository`（`infrastructure/device/`） | `DeviceRepository`（`infrastructure/adapter/repository/`，明确"最小闭环，后续替换"注记） |
| 开关契约 | 无 | `IDeviceApi.getMobileAccess/setMobileAccess` + `MobileAccessDTO`，`GET/PUT /api/devices/mobile-access` |
| 测试 | 无 | `DevicePairingUseCaseTest` |
| 小程序登录 | 无 | 全新链路（见 §2.4） |

### 1.1.3 需要新增的功能或接口

- **api**：`IDeviceApi`（8 方法）、`IMiniAppApi`（2 方法）、`DeviceDTO`/`DevicePairRequestDTO`/`DevicePairResponseDTO`/`DevicePairingCodeDTO`/`MobileAccessDTO`/`MiniAppLoginRequestDTO`/`MiniAppLoginResponseDTO`
- **case**：`DevicePairingUseCase`（设备用例 + 单测）、`MiniAppLoginUseCase`（小程序用例）
- **domain**：`IDeviceRepository`、`DeviceCredentialAggregate`
- **infrastructure**：`DeviceRepository`
- **trigger**：`DeviceController`（6 端点）、`MiniAppController`（1 端点）、`ApiKeyAuthInterceptor` 恢复设备 token 校验
- **app**：`application.yml` 的 `dsh.miniapp.wechat.*` 配置；`app.js`/`app.css` 控制台适配
- **仓库根**：`AGENTS.md`、`llms.txt`、`docs/md/ai-discoverability.md`

## 1.2 存量功能详细分析（本版本涉及的横切点）

### 1.2.1 ApiKeyAuthInterceptor 鉴权链

既有链路：静态资源放行 → 提取 `X-API-Key` 或 `Bearer` → 主 Key 比对 → 未配置主 Key 放行（本地开发）。本版本在"主 Key 比对"之前恢复 `devt_` 分支：携带 `devt_` 前缀时无条件走 `IDeviceApi.validateDeviceToken`（摘要比对），失败 401，成功放行；不校验主 Key。

### 1.2.2 分层依赖约束

`trigger → api ← case → domain ← infrastructure`。本版本所有触发层类只 import api 契约；case 用例实现 api 接口并依赖 domain 端口；infrastructure 实现 domain 仓储。

---

# 二、增量设计方案

## 2.1 实现模型

### 2.1.1 上下文视图

```plantuml
@startuml
!theme plain
rectangle "dsh-java v0.2.3" {
  rectangle "trigger" {
    rectangle "DeviceController\n/api/devices" as DC
    rectangle "MiniAppController\n/api/miniapp" as MC
    rectangle "ApiKeyAuthInterceptor\n(devt_ 校验)" as AI
  }
  rectangle "api（契约）" {
    rectangle "IDeviceApi / IMiniAppApi\n+ 7 个 DTO" as API
  }
  rectangle "case（用例）" {
    rectangle "DevicePairingUseCase" as DUC
    rectangle "MiniAppLoginUseCase" as MUC
  }
  rectangle "domain" {
    rectangle "DeviceCredentialAggregate\nIDeviceRepository" as DOM
  }
  rectangle "infrastructure" {
    rectangle "DeviceRepository（内存）" as REPO
  }
}
actor Ops
actor Mobile
cloud "微信" as WX

Ops --> DC : 开关/配对码/设备管理
Mobile --> MC : wx.login code
Mobile --> DC : 配对请求
MC --> API
DC --> API
AI --> API : validateDeviceToken
API <-- DUC
API <-- MUC
DUC --> DOM
MUC --> WX : jscode2session
DOM <- REPO
@enduml
```

### 2.1.2 状态与并发模型

- **mobileAccess**：`AtomicBoolean`，进程内开关；`setMobileAccess(false)` 时附带 `pairingCodes.clear()`。
- **pairingCodes**：`ConcurrentHashMap<String, Long>`（码 → 过期时间戳）；生成前执行 `purgeExpiredCodes()` 惰性清理；配对成功 `remove(code)` 实现一次性消费。
- **attempts**：`ConcurrentHashMap<指纹摘要, AttemptWindow(startedAt, count)>`；60 秒滑动窗口，超 10 次（`MAX_ATTEMPTS_PER_WINDOW`）拒绝 `42900`。
- **mini sessions**：`ConcurrentHashMap<String, Long>`（token → 过期时间戳）；校验时惰性清除过期条目。

## 2.2 接口清单

### （1）对外契约 `IDeviceApi`（8 方法，均返回 `Response<T>`）

| 方法 | 说明 |
| --- | --- |
| `getMobileAccess()` | 读取开关 |
| `setMobileAccess(MobileAccessDTO)` | 设置开关（关闭时清空配对码） |
| `createPairingCode()` | 生成 6 位一次性码（600s），`DevicePairingCodeDTO(code, expireAt, expireInSec)` |
| `pair(DevicePairRequestDTO)` | 消费配对码 → `DevicePairResponseDTO(deviceId, deviceName, token, issuedAt)` |
| `listDevices()` | `List<DeviceDTO>`（不含 token） |
| `revoke(String deviceId)` | 吊销设备 |
| `rotate(String deviceId)` | 轮换凭据，旧 token 即时失效 |
| `validateDeviceToken(String token)` | 摘要比对，供拦截器委托 |

### （2）对外契约 `IMiniAppApi`（2 方法）

| 方法 | 说明 |
| --- | --- |
| `login(MiniAppLoginRequestDTO)` | code 换 2h 会话令牌 → `MiniAppLoginResponseDTO(token, expireAt)` |
| `validateSession(String token)` | 会话有效性校验 |

### （3）触发层 REST

| 控制器 | 端点 | 委托 |
| --- | --- | --- |
| `DeviceController`（`/api/devices`） | `GET /mobile-access`、`PUT /mobile-access`、`POST /pairing-codes`、`POST /pair`、`GET /`、`DELETE /{deviceId}`、`POST /{deviceId}/rotate` | `IDeviceApi` |
| `MiniAppController`（`/api/miniapp`） | `POST /login` | `IMiniAppApi`（请求体缺失按 `code=null` 处理走校验） |

## 2.3 数据模型（进程内）

### 2.3.1 DeviceCredentialAggregate（聚合，record）

| 字段 | 说明 |
| --- | --- |
| `deviceId` | `dev-` + UUID 去 `-` 后前 16 位 |
| `deviceName` | 1–40 字符，trim 后保存 |
| `fingerprint` | 客户端指纹的 SHA-256 摘要前 32 hex |
| `tokenHash` | token 明文的 SHA-256 全量 hex |
| `createdAt` / `lastSeenAt` | ISO-8601 字符串 |

派生规则：`issueToken(deviceId) = "devt_" + deviceId + "_" + UUID.randomUUID() + UUID.randomUUID()`；`hash` 使用 JDK `MessageDigest(SHA-256)` + `HexFormat`，不可用时抛 `IllegalStateException`。

### 2.3.2 错误码表

| 错误码 | 场景 |
| --- | --- |
| `40300` | 移动设备访问未开启 |
| `40001` | 配对码无效或已使用 |
| `40002` | 配对码已过期 |
| `40003` | 该设备已配对（指纹重复） |
| `40004` | 设备不存在 |
| `42900` | 配对尝试过于频繁 |
| `50300` | 小程序登录未配置（appid/secret 缺失） |
| `40101` | 微信登录失败（errcode 非零） |
| `40102` | 微信未返回 openid |
| `50200` | 小程序登录请求异常 |

## 2.4 小程序登录链路

1. 配置读取：`@Value("${dsh.miniapp.wechat.appid:}")` / `secret`，均为空则登录直接 `50300`。
2. HTTP：静态 `HttpClient`（连接超时 5s），请求超时 8s；URL 参数经 `URLEncoder.encode(UTF_8)` 编码。
3. 响应解析：Jackson `readTree`；`errcode != 0` → `40101`（附 errmsg）；`openid` 空 → `40102`；异常 → `50200`（warn 日志）。
4. 签发：`"mini_" + RANDOM.nextInt(Integer.MAX_VALUE) + "_" + UUID.randomUUID()`，TTL 2 小时，存入会话表并返回 `expireAt`（ISO-8601）。

## 2.5 分层落位清单

| 层 | 包 / 文件 | 职责 |
| --- | --- | --- |
| api | `net.linlan.dsh.api`：`IDeviceApi`、`IMiniAppApi` | 对外契约 |
| api | `net.linlan.dsh.api.dto`：`DeviceDTO`、`DevicePairRequestDTO`、`DevicePairResponseDTO`、`DevicePairingCodeDTO`、`MobileAccessDTO`、`MiniAppLoginRequestDTO`、`MiniAppLoginResponseDTO` | 传输对象（Java 17 record） |
| case | `net.linlan.dsh.cases.device.DevicePairingUseCase` | 设备用例（含限流、配对码、token 生命周期） |
| case | `net.linlan.dsh.cases.miniapp.MiniAppLoginUseCase` | 小程序登录用例 |
| domain | `net.linlan.dsh.domain.device.model.aggregate.DeviceCredentialAggregate`、`domain.device.adapter.repository.IDeviceRepository` | 聚合与仓储端口 |
| infrastructure | `net.linlan.dsh.infrastructure.adapter.repository.DeviceRepository` | 内存仓储实现 |
| trigger | `net.linlan.dsh.trigger.http.DeviceController`、`MiniAppController`；`trigger.filter.ApiKeyAuthInterceptor` | REST 触发与鉴权 |
| app | `application.yml`（`dsh.miniapp.wechat.*`）、`static/app.js`、`static/app.css` | 配置与控制台 |
| 仓库根 | `AGENTS.md`、`llms.txt`、`docs/md/ai-discoverability.md` | AI 可发现性 |

## 2.6 测试策略

- **case 单元测试**：`DevicePairingUseCaseTest`——开关默认值与关闭拒绝（`40300`）、参数校验、配对码一次性/过期、指纹重复（`40003`）、限流（`42900`）、吊销后 token 失效、轮换后旧 token 失效、token 摘要校验。
- **架构守护**：既有 ArchUnit 规则回归（trigger 不依赖 domain/infrastructure）。
- **端到端（人工）**：桌面端开开关 → 生成配对码 → 移动端配对 → `devt_` 请求通过拦截器 → 吊销后 401；小程序真机 `wx.login` 链路。

## 2.7 风险与回滚

1. **内存态丢失**：设备凭据/小程序会话重启即丢（已知边界，数据库仓储为后续版本）。回滚成本低：重配对即可。
2. **单实例约束**：内存态不支持多实例；部署文档须注明。
3. **微信凭据泄露**：secret 仅经环境变量注入；代码与文档均不落盘。
4. **拦截器顺序**：`devt_` 分支位于主 Key 校验之前，未配置主 Key 时设备 token 依然强校验——保持 v0.2.2 修订前语义。

---

# 三、参考源平台能力对齐增量设计（迭代二）

## 3.1 适用性判定与总体策略

迭代二的参考源基线为 `dsh-v0.2.3-alpha.2`（2026-11-22）。对齐范围取 `v0.2.2-alpha.3` ~ `v0.2.3-alpha.1` 的 82 条升级项，按"Java 服务端是否存在对应体系"筛分为纳入、部分纳入与不纳入三组；`dsh-v0.2.3-alpha.3` 增量见第四章。

| 组 | 升级项 | 处理 |
| --- | --- | --- |
| 纳入 | `attachment-error-codes`、`experimental-tool-error-codes`、`shell-fs-tool-error-codes`、`terminal-backend-cleanup-error`、`web-fetch-transport-error-codes` | 统一到 `HarnessError` 与分类错误码 |
| 纳入 | `subagent-names`、`subagent-interrupt-default`、`subagent-model-selection-live-setting`、`subagent-initial-task-source`、`list-agents-capacity` | Subagent catalog、工具参数与运行期契约 |
| 纳入 | `office-kit-package`、`office-operation-tools`、`office-skill-resources`、`office-single-skill` | Office 工具化、配置收敛与单技能 |
| 纳入 | `web-search-billing`、`web-search-deepseek-model-default` | 计费模式、凭据来源与搜索路由 |
| 纳入 | `archive-worktrees`、`archive-worktrees-without-sandbox-policy`、`create-worktree-tool-merged`、`working-directory-tool-removed`、`workspace-write-boundary-follows-root` | 归档清理、工作树工具收敛与写入边界 |
| 纳入 | `runtime-context-reminders`、`system-prompt-integrations` | 上下文快照与系统消息章节累计 |
| 纳入 | `plugin-update-method` | Bundle 更新语义 |
| 纳入 | `deepseek-files-timeout`、`deepseek-request-auth`、`deepseek-refusal-code`、`deepseek-file-policy`、`pi-image-resize-defaults` | 上传超时、认证提供方、拒答码与图片上限 |
| 纳入 | `session-fork-source`、`compaction-summary-preview`、`session-query-inspect-session-removed`、`sdk-prompt-time-zone` | 会话 fork、压缩摘要与冷会话查询 |
| 纳入 | `ptc-output-limit`、`ptc-mcp-image-values`、`ptc-tool-result-inspection` | PTC/MCP 输入输出 |
| 纳入（新增能力面） | `cli-account`、`feishu`、`wecom`、`dingtalk`、`notion`、`linear`、`tencent-docs`、`tencent-meeting`、`mcp-account`、`upstream-skills`、`action-card-blocks`、`independent-action-cards` | 连接器插件与账号套件、Action 卡片 |
| 部分纳入 | `connection-page-peer`、`session-status-package`、`session-append-overloads`、`cua-agents-without-preset`、`ptc-inspect-output` | 仅服务端契约与装配部分 |
| 不纳入 | Cordis/包导出、Client/Desktop、macOS AX、Python/Node 运行时、Forge、账号、文档技能、Node 版本前置 | 见 `spec.md` §8.13 |

**总体策略**：优先收敛跨能力的错误码契约（一次改造覆盖全部工具），再做各能力域的参数/配置演进；所有破坏性改名在 Java 侧以**编译期失败**暴露，不做静默兼容。

## 3.2 统一错误码体系（HarnessError）

### 3.2.1 模型

```plantuml
@startuml
!theme plain
class RuntimeException
class HarnessError {
  +String code
  +String name()
  +String message
  +Throwable cause
}
class AttachmentError
class ToolArgsError
class TerminalError
class WebFetchError
class SubagentError
class OfficeKitError
RuntimeException <|-- HarnessError
HarnessError <|-- AttachmentError
HarnessError <|-- ToolArgsError
HarnessError <|-- TerminalError
HarnessError <|-- WebFetchError
HarnessError <|-- SubagentError
HarnessError <|-- OfficeKitError
@enduml
```

- **落位**：`dsh-java-domain` 新增 `domain/common/error` 公共异常包（现有错误类散落在各子系统，本版收敛出统一基类），`code` 为稳定字符串常量，`name()` 返回具体错误类名。
- **幂等映射**：工具执行管线（`ToolPipeline` / `ToolCallExecutor`）捕获 `HarnessError` 时写入 `tool/result.error = {name, code}`；非 `HarnessError` 才归为内部错误，禁止统一写成 `UNKNOWN`。
- **码表归属**：各子系统维护自己的常量类（附件、终端、Web、Subagent、Office），由 `ToolErrorCodes` 只保留通用码（`INVALID_ARGS`、`TOOL_TIMEOUT` 等）。

### 3.2.2 关键码变更

| 场景 | 旧行为 | 新行为 |
| --- | --- | --- |
| 无沙箱执行器收到 `sandbox_permissions` | `SANDBOX_ESCALATION_UNAVAILABLE` | `ToolArgsError` / `INVALID_ARGS` |
| `run_in_background` 不支持 | `JOB_BACKGROUND_DISABLED` | `ToolArgsError` / `INVALID_ARGS` |
| 模型不支持图片 | `IMAGE_UNSUPPORTED_MODEL` | `MODEL_DOES_NOT_SUPPORT_IMAGES` |
| 本地抓取网络失败 | `WEB_PROVIDER_ERROR` | `WEB_FETCH_*` 六类 + `WEB_FETCH_NETWORK_ERROR` |
| 终端启动与清理双失败 | `AggregateError` | `TerminalBackendCleanupError` / `CLEANUP_FAILED` |
| 图像附件读取失败 | `UNKNOWN` | `ATTACHMENT_*` / 图像准入码 |

### 3.2.3 兼容性

错误码是模型可见契约，属于**破坏性变更**：既有按旧码分支的测试、前端文案与外部脚本需同步更新；Java 侧通过常量类集中引用，避免字符串散落。

完整码表、子系统归属与旧→新映射见 [error-codes.md](error-codes.md)。

## 3.3 Subagent 名称寻址

### 3.3.1 领域模型

| 概念 | 设计 |
| --- | --- |
| 名称 | 同级唯一；根 `lead`；后代路径名 `reviewer/checker` |
| 目录 | 每个创建者持有 `subagent/catalog`，写入第 3 版载荷；旧条目继续以 Session id 作为名称 |
| 寻址 | `send_message`/`interrupt_agent` 的 `agent` 参数接受名称或 Session id；`agent_id` 参数删除 |
| 列表 | `{name, status, description?}`；`status` 取 `running`/`done`/`corrupt`/`unsupported`/`unavailable` |
| 激活结果 | `SubagentActivation` 新增必填 `name`；`SubagentActivationSpec` 接受可选 `name` |

### 3.3.2 落位

| 层 | 改动 |
| --- | --- |
| domain | `SubagentRegistry` 增加名称索引与同级唯一校验；`SubagentSessions` 维护名称 → Session id 映射；`SubagentActivation`/Spec 增加 `name` |
| domain/tool/subagent | `SendMessageTool`、`InterruptTool` 参数改为 `agent`；`ListAgentsTool` 返回结构化行；`SubagentTool` 增加可选 `name` |
| case | Team 任务投影把 `ownerId` 改为 `owner`，无主任务用 `unowned` 查询 |
| 持久化 | 目录载荷版本升到 3；对旧载荷按 Session id 兼容读取 |

> Java 适配：当前无持久化 `subagent/catalog`，名称索引落在 `InProcessSubagentDriver`（名称→会话 id、同级唯一、默认名称为会话 id），`listAgents` 直接投影；`reviewer/checker` 等路径名按字面键解析。

## 3.4 Office 工具化

| 工具 | 职责 | 复用 |
| --- | --- | --- |
| `document_render`（迭代二原名 `office_render`） | 文档渲染为可预览产物 | `OfficeToPdfService` / `LibreOfficeConverter` |
| `document_convert`（迭代二原名 `office_convert`） | 格式转换（docx/pptx/xlsx → PDF 等） | 同上 |
| `document_recalculate`（迭代二原名 `office_recalculate`） | 表格重算 | 既有文档转换端口扩展 |

- **技能收敛**：`OfficeSkill` 只保留 `office` 路由与 `office-docx/pptx/xlsx` 三个编写技能，删除 `office-render`、`office-recalculate`、`office-export-pdf` 技能动作。
- **配置**：新增 `dsh.office.output-directory`（默认 `$DSH_HOME/office-kit/outputs`）、`output-retention-ms`、`max-output-store-bytes`；删除 `skill-office.node/cli` 与 `DSH_BUNDLED_OFFICE_*`。
- **缺 Kit 行为**：转换器缺失时工具返回 `OfficeKitError(unavailable)`，不阻止应用启动。
- **安全**：Office 工具在 Host 进程内解析不可信文档，输入仍受文件系统后端授权约束；需在工具说明中标注该信任边界。

## 3.5 Web 搜索/抓取计费

- 配置模型：`dsh.web.search-billing` 与 `dsh.web.fetch-billing`，枚举 `auto|account|api-key`。
- 凭据解析改为**有序来源列表**：每项包含地址与凭据提供方；顺序即优先级，移除顶层 `baseURL`。
- 未识别的取消异常统一映射 `WEB_ABORTED`；凭据读取异常保留原始 `cause`。
- 失败分类沿用 §3.2.2 的 `WEB_FETCH_*` 码，工具结果与日志共用同一码。

## 3.6 Worktree 归档清理

1. `WorktreeTool.create` 成功后写 `plugin:worktree/created` 会话事件（目录、仓库、分支、创建 Session）。
2. 归档用例监听会话归档事件：按目录反查引用，确认无其他未归档 Session 引用后执行 `git status --porcelain`、子模块、锁与 HEAD 检查。
3. 满足干净条件时调用 `git worktree remove`（不带 `force`）；失败仅提示，不阻断归档。
4. 配置 `dsh.worktree.retain-on-archive` 默认 `false`；分支与提交始终保留。
5. 旧版本创建的工作树没有事件记录，不纳入清理。

## 3.7 运行时上下文提醒

- `runtime-context` 消息统一由 `renderContextSnapshot()` 渲染，文本包在 `<system-reminder>...</system-reminder>`。
- 首份快照标注"介绍当前会话"；后续快照标注"覆盖摘要保留的上下文"。
- 清空提醒输出 `form=snapshot`、`sections=[]`。
- 旧快照缺少 `source.sections` 时，在下一次获准请求时刷新一次；不改写已有请求前缀，保证前缀缓存稳定。

## 3.8 Plugin Bundle 更新语义

- `BundleInfo` 增加可选 `update` 字段（`registry` / `git`），移除 `updatable`。
- `updateBundle` 支持 Git spec 指向同仓库较新提交；无法替换的 bundle 不返回 `update`。
- 管理错误新增 `unexpected-package`：带 `expected` 的安装若命中其他包或版本即失败。
- `plugin_manager` 工具契约不变，避免模型侧提示漂移。

## 3.9 DeepSeek 文件上传超时

- `filesApiTimeoutMs` 默认 20s（原 60s）；连接超时与请求超时分离配置。
- 超时后下一条需要上传图片的请求改用内联图片；连续超时按 2 倍退避跳过，成功后复位。
- 日志记录"上传超时 + 降级内联"事件，不记录图片内容。

## 3.10 WebServer 默认鉴权

- 路由注册模型增加 `auth` 维度，默认 `required`；静态资源、健康检查、连接页等公开路由必须显式 `anonymous`。
  - 实现：`@RouteAuth(REQUIRED|ANONYMOUS)` + `RouteAuthResolver`（方法注解优先、类注解回退、默认 `required`）；`harness.webserver.auth-default=anonymous` 用于回滚。
- Token 校验与 HTTP 登录交换从连接页逻辑中抽为认证提供方；Cookie 可同时认证页面与 API。
  - 实现：`WebAuthProvider` / `DefaultWebAuthProvider`，凭据顺序 `X-API-Key` → `Authorization: Bearer` → `harness.auth.cookie-name`（默认 `dsh_session`）。
- 连接监听器活动时，匿名路由也执行来源检查。
  - 实现：`ConnectionOriginGuard`，同源或 `harness.auth.allowed-origins` 白名单放行，其余 403；`harness.auth.connection-listener.enabled` 控制开关。
- 与现有 `ApiKeyAuthInterceptor` 的关系：拦截器继续负责 API Key/设备 token；`auth` 维度负责"路由是否允许匿名"，二者叠加而非替代。

## 3.11 会话状态与事件写入

- `SessionStatus` 从 `IDLE/RUNNING` 扩展为可表达宿主阅读态与完成未读态；新增 `completionUnread`、`completionFailed` 投影字段。
  - 实现：`domain/session/status/model/valobj/SessionStatus`（running/completionUnread/completionFailed）与 `SessionReadState`；`ConversationSessionSummaryVO` 输出两个投影字段。
- 宿主维护共享阅读记录：主视图切入会话自动清除手动未读标记；`mark(sessionId, unread)` 在 `readingReady` 前拒绝。
  - 实现：`SessionReadingRegistry` 内存记录；`turn/end` 更新完成位置，`mark`/`read`/`acknowledge` 单调推进阅读位置；首次会话查询调用 `ensureBaseline` 建立宿主基线。
- 事件存储接口 `append` 增加数组重载，内部按顺序批量落库并可重放；单事件签名保留。
  - 实现：`ISessionEventLogService.append(String, List<SessionEvent>)` 默认委托 `appendBatch`；`SessionEventLogService` 在写入后观察 `turn/end`（`Error` 记为失败）。

## 3.12 CUA / PTC 部分对齐

- **CUA**：未组合 preset 的 Agent 也注册 `cua_run_code`；按 `agentPreset` 决定暴露 `cua` 还是 `cua_run_code`；专用程序运行时缺失时创建 Agent 失败并给出可读原因。
  - 实现：`CuaTool`（`cua`）、`CuaRunCodeTool`（`cua_run_code`）；`AgentToolCatalog` 从 `SessionHeader.agentPreset` 选择（`cua` → 原始工具，其余/未组合 → 程序工具）；preset 要求 CUA 而 `IComputerUsePort` 为空时抛 `IllegalStateException("CUA program tool is unavailable")`。
- **PTC**：程序输出改为 `inspect(...)` 显式选择；CUA 观察方法与 `read_image` 返回可 `inspect` 的值/图片；不引入 scoped REPL 与 bootstrap v3。
  - 实现：`PtcProgramOutput` 按 inspect 调用顺序收集；字符串直出、`ImageAttachmentRef` 转 `ImageBlock`、其他值对象格式；返回值与末尾表达式不自动进入结果。

## 3.13 新增对齐项设计（rc.3 ~ alpha.2）

> 覆盖 `spec.md` §8.14–§8.21。原则同 3.1：只对齐 Java 服务端可承载的契约，不引入 Cordis、Forge、原生 CUA 与 Node/Python REPL 层。

### 3.13.1 会话 fork、压缩摘要与查询

- **fork 父前缀**：`SessionForkService`/`AgentFactory` 创建 fork 时要求显式父前缀；父前缀落盘后再创建共享 fork，避免历史分裂。
- **压缩摘要**：`CompactionSummaryProjection` 从 `SessionEventLog` 的压缩事件读取，移除独立查询分支。
- **冷会话查询**：移除 `inspectSession`；以 `SessionHandle`（只读）替代，调用方通过 `sessionQuery.open(sessionId)` 获取。
- **时区**：`SdkPromptContext` 未设置时区时注入 `ZoneId.systemDefault()`。

### 3.13.2 Subagent 运行期契约

- 初始委派任务落为 `agent-message`（`from=parent`），复用既有消息模型，不新增消息类型。
- 模型选择每次调用经 `SubagentModelResolver` 读取 `HostSettings`，不缓存到 Session。
- `ListAgentsTool` 输出 `{capacity:{total,limit}, agents:[...]}`，与 §8.2 名称寻址共用投影。

### 3.13.3 工作树与写入边界

- 删除 `CreateWorktreeTool` 与 `WorkingDirectoryTool` 注册；`EnterWorktreeTool` 内部按“同名存在则进入、否则创建”处理。
- `WorkspaceWritePolicy` 以 Session 当前工作目录为根；对 `.git` 目录增加显式拒绝分支。
- `WorktreeArchiveCleaner` 去掉“创建者只读跳过”条件；Git 调用固定走非沙箱适配器。

### 3.13.4 PTC / MCP 输入输出

- `PtcProgramOutput` 增加 `maxRenderBytes`，超限截断并附省略提示，程序执行不受影响。
- MCP 图片结果统一转 `ImageAttachmentRef`，程序侧暴露为 `Image` 值；禁止 base64 JSON 透传。
- 未修改的工具对象/数组复用 `ToolResultRenderer` 文本。

### 3.13.5 DeepSeek 认证、拒答与图片

- `DeepSeekAuthProvider` 负责凭据解析与请求签名，路由层不再读取密钥；缺失提供方时启动失败并给出配置指引。
- 拒答码常量改为 `CONTENT_REFUSED`；保留旧码在 `error-codes.md` 的映射表。
- `FilePolicy` 解析后随调用传入 `DeepSeekFileStore`；`ImageEncoder` 增加硬上限与 `imageTargetBytes` 软目标。

### 3.13.6 技能、推荐与 Action 卡片

- `OfficeSkill` 合并为单技能，格式指导作为按需读取资源；`ToolOfficeRegistrar` 仅在 `office` 加载后激活。
- 基础 bundle 增加 `upstream-skills` 行；`skill` 行禁用时该行置于等待态并记录启动警告。
- 移除推荐 bundle 与 `propose_action` 工具；`action-card` 代码块由 `ActionCardParser` 解析。

### 3.13.7 系统提示与上下文章节

- `SystemMessageAccumulator` 以来源为键累计章节，冲突时按“后写覆盖同来源、不覆盖他来源”合并。
- 与 `RuntimeContextSnapshot` 共用章节模型，避免两套快照语义。

### 3.13.8 连接器插件与账号套件（评估优先）

Java 侧不复用 Node CLI，按“官方 REST/协议优先、无法替代则不复刻”的原则评估：

| 连接器 | 上游形态 | Java 接入口径 | 本版结论 |
| --- | --- | --- | --- |
| Feishu | `lark-cli` + 技能 | 复用现有飞书 REST 接入，补账号注册表与插件页连接面 | 已实现 Provider |
| WeCom | CLI 账号套件 | 企业微信开放平台 REST（应用消息/通讯录） | 已实现 Provider（替代实现） |
| DingTalk | `dws.exe` | 钉钉开放平台 REST（`/v1.0/oauth2/accessToken`） | 已实现 Provider（替代实现） |
| Notion | 共享 MCP 管理器 | OAuth2 授权码连接器，复用账号注册表与加密缓存 | 已实现 Provider |
| Linear | 共享 MCP 管理器 | OAuth2 授权码连接器，复用账号注册表与加密缓存 | 已实现 Provider |
| Tencent Docs | CLI 账号套件 | 腾讯文档开放接口（能力受限） | 不接入（仅评估） |
| Tencent Meeting | `tmeet` CLI | 腾讯会议 REST（企业自建应用） | 不接入（仅评估） |
| MCP 账号 | `mcp-account` + OAuth | 复用 `ConnectorAccountRegistry`/`ConnectorAccountService` 作为通用账号注册表 | 已实施 |

- **账号套件**：`ConnectorAccountRegistry` + `ConnectorAccountService`，统一连接/断开/刷新与诊断；令牌只存服务端加密缓存。
- **插件页**：`IConnectorApi` 暴露连接状态、连接入口、断开与错误诊断；前端仅拿状态，不拿令牌。
- **upstream-skills**：仅作为技能来源元数据记录固定 commit，不引入 Node 下载器。

### 3.13.8.1 实现落位

| 层 | 文件 | 职责 |
| --- | --- | --- |
| api | `IConnectorApi`、`ConnectorAssessmentDTO`、`ConnectorAccountStatusDTO`、`ConnectorDiagnosticDTO` | 只交换状态/诊断/授权参数，不含令牌 |
| domain | `ConnectorAccountRegistry`、`ConnectorAccountService`、`ConnectorAccountState`、`ConnectorAccountStatus`、`ConnectorAssessmentCatalog`、`IConnectorAccountPort`、`IConnectorTokenCache`、`ConnectorConnection`、`ConnectorTokenGrant`、`ConnectorDiagnostic`、`ConnectorAccountException` | 注册表、状态机、评估目录与领域端口 |
| types | `ConnectorAccountProvider`、`PluginContext.registerConnectorAccount` | 跨层标记 SPI，避免 types→domain 循环依赖 |
| case | `IConnectorAccountCase`、`ConnectorAccountFactory`、`ConnectorAccountCaseImpl` | 用例编排与 DTO 映射 |
| trigger | `ConnectorController`、`ConnectorApi` | 7 个端点；OAuth 回调显式匿名，其余默认鉴权 |
| infrastructure | `EncryptedConnectorTokenCache`、`ConnectorBeanConfig`、`SpringPluginContext`、`JavaPluginRuntimeManager` | AES-GCM 缓存、装配、插件注册/热重载回收 |
| plugins | `dsh-connector-providers`（`ConnectorProvidersPlugin` + 飞书/企微/钉钉 Provider + Config + `plugin.yaml`） | 服务端取号 Provider |
| app | `harness.yml` preset、`static/app.js` 连接器卡片 | `auto-start` 注册与控制台入口 |

**注册桥流程**：

```text
插件 configure
  → context.registerConnectorAccount(provider)
  → 校验 provider instanceof IConnectorAccountPort
  → ConnectorAccountRegistry.register（重复 connectorId 拒绝）
  → 返回 AutoCloseable（加入 registrations）
插件停止/热重载
  → registrations 逆序 close
  → ConnectorAccountRegistry.unregister（幂等，移除 provider + 清状态）
```

**令牌与状态**：

1. `ConnectorAccountService.connect` 对服务端取号 Provider 直接返回 `authorized(grant)`；对 OAuth Provider 返回 `authorizationRequired(url, state)` 并保存 10 分钟待授权状态。
2. `completeAuthorization` 校验 `state` 一次性、`code` 非空；失败返回 `AUTHORIZATION_*` 诊断。
3. `status` 读取本地授予，过期时被动刷新；刷新失败进入 `ERROR`。
4. `EncryptedConnectorTokenCache` 使用 `AES/GCM/NoPadding`、12 字节随机 IV、128 位 tag、AAD=`connectorId`，Map 只保存随机 IV 与密文。
5. 密钥：`harness.connectors.token-encryption-key` 或 `DSH_CONNECTOR_TOKEN_KEY`；缺省随机密钥，故进程重启后令牌不可恢复。

**Provider 取号**：

| Provider | 凭据 | 端点 | 失败码 |
| --- | --- | --- | --- |
| Feishu | `appId/appSecret` | `open.feishu.cn/open-apis/auth/v3/tenant_access_token/internal` | `FEISHU_CREDENTIALS_REQUIRED`、`FEISHU_TOKEN_FETCH_FAILED`、`FEISHU_TOKEN_REJECTED` |
| WeCom | `corpId/corpSecret` | `qyapi.weixin.qq.com/cgi-bin/gettoken` | `WECOM_CREDENTIALS_REQUIRED`、`WECOM_TOKEN_FETCH_FAILED`、`WECOM_TOKEN_REJECTED` |
| DingTalk | `appKey/appSecret` | `api.dingtalk.com/v1.0/oauth2/accessToken` | `DINGTALK_CREDENTIALS_REQUIRED`、`DINGTALK_TOKEN_FETCH_FAILED`、`DINGTALK_TOKEN_REJECTED` |

三者均使用 JDK `HttpClient` 与既有 Jackson，不新增第三方 HTTP 依赖；无 refresh_token，到期以应用凭据重新取号。

**测试**：`FeishuAccountProviderTest`、`WeComAccountProviderTest`、`DingTalkAccountProviderTest`、`ConnectorAccountRegistryTest`、`ConnectorAccountServiceTest`、`ConnectorApiTest`、`SpringPluginContextTest`（注册与回收）。

**非目标**：数据库持久化、多实例共享缓存。

## 3.14 分层落位清单

| 层 | 包 / 文件 | 职责 |
| --- | --- | --- |
| domain | `domain/common/error/HarnessError.java` 及子系统错误类 | 统一错误基类与码表 |
| domain | `domain/agent/service/subagent/*`、`domain/tool/subagent/*` | 名称索引、catalog v3、工具参数、运行期模型选择与初始任务来源 |
| domain | `domain/document/office/*`、`domain/tool/office/*` | 三个 Office 工具、单技能与 Kit 治理 |
| domain | `domain/tool/web/*`、`domain/llm/*` | 计费模式、凭据来源、上传超时、认证提供方、拒答码与图片上限 |
| domain | `domain/tool/worktree/*`、`domain/session/*` | 工作树事件、归档清理、写入边界、阅读态、批量 append、fork 父前缀与压缩摘要 |
| domain | `domain/tool/ptc/*`、`domain/tool/mcp/*` | 输出截断、MCP 图片值、工具结果渲染 |
| domain | `domain/plugin/*`、`domain/skill/*` | Bundle 更新语义、upstream-skills 行、技能收敛 |
| domain | `domain/connector/*`、`domain/identity/*` | 连接器账号套件、MCP 账号与 OAuth、品牌与诊断 |
| case | `cases/plugin/*`、`cases/session/*`、`cases/agent/*`、`cases/connector/*` | 编排与投影、连接器连接/断开 |
| api | `api/**` 中受影响的 DTO / 接口 | 字段与参数契约、连接器账号 DTO |
| infrastructure | `adapter/*` | LibreOffice、HTTP、Git、事件存储、连接器 REST 端口与令牌缓存 |
| trigger | `trigger/**` | 路由 `auth` 声明与错误映射、连接器授权回调 |
| app | `application.yml` / `harness.yml` | 新增配置项与默认值 |

## 3.15 兼容性、风险与回滚

| 风险 | 影响 | 缓解 |
| --- | --- | --- |
| 错误码改名破坏既有断言/脚本 | 中 | 码表集中管理；在 CHANGELOG 列出旧→新映射 |
| Subagent 参数改名 | 中 | 编译期暴露；文档与工具 schema 同步；不保留 `agent_id` 兼容 |
| Office 工具依赖 LibreOffice Kit | 高 | 缺失时返回 `unavailable`，不影响启动；文档标注部署前置 |
| Worktree 自动清理误删 | 高 | 仅清理干净树、无其他引用；默认不强制删除；`retainOnArchive` 可全局保留；只读策略不再豁免，需在归档前确认无未提交内容 |
| WebServer 默认 required | 中 | 上线前逐路由核对 `anonymous` 声明；本地开发使用既有 API Key |
| 上下文提醒改动前缀 | 低 | 旧快照仅刷新一次，不改写既有前缀 |
| `list_agents` 返回结构变更 | 中 | 编译期暴露；工具 schema 与快照同步更新 |
| 移除 `create_worktree`/`working_directory` | 中 | 提示词与工具文档同步；保留 Host 侧目录移动能力 |
| 连接器令牌与 OAuth | 高 | 令牌只存服务端会话/加密缓存；不落前端、不入日志；按连接器逐个灰度 |
| 搜索提供方路由切换 | 低 | 配置开关回退；按模型判定，默认行为保持 |

**回滚**：所有能力按配置开关可回退（`dsh.office.enabled`、`dsh.worktree.retain-on-archive`、`dsh.web.search-billing`、`dsh.webserver.auth-default`、`dsh.connector.<name>.enabled`），回滚不需要数据库变更。

---

# 四、参考源 alpha.3 增量设计（迭代三，本轮无表变更已实施）

## 4.1 适用性判定与实施边界

同步范围为 `4b399c39a6..841f76d3c5`（`dsh-v0.2.3-alpha.2` → `dsh-v0.2.3-alpha.3`）。本章记录 Java 实际落地设计；延期能力只保留边界，不计入实现结论。

| 上游能力 | Java 落地状态 | 设计处理 |
| --- | --- | --- |
| SQLite 每事件一行 | 已满足 | 保留 `SqliteSessionEventStore` / `harness_session_event_log` 行式存储 |
| `office_*` → `document_*` | 已实施 | 仅迁移模型可见名称与技能文本，保留 Java 包名、`Office*` 类名和 `office` 技能 |
| 非法工具参数与安全重试 | 已实施 | 适配器校验完整 arguments，运行时暂存失败尝试的工具 chunk |
| Inbox 恢复与持久化屏障 | 已实施 | 复用既有事件投影和单线程 writer，不新增事件或表 |
| Subagent 默认/显式模型 | 已实施（仅进程内） | 实时 HostSettings 默认路由，显式路由精确查询并重建 options |
| SDK / MCP 启动配置 | 部分固化 | 保留独立 server 列表并补齐回收；不增加无行为支撑的启动等待字段 |
| 根工具注册表 | 延期 | 已有轻量 `ToolRegistry`，不机械替换为 Cordis 根/作用域模型 |
| time-context 持久化消息 | 不适用 | Java 由 `TimeContextInjector` 注入系统提示，无对应记录 |

“不新增 Maven 模块、第三方依赖和数据库表”的边界继续有效。派生/冷归档表、物理损坏恢复、锁库保护、headless preset 注册表、模型切换压力检查和 `mcpStartupTimeoutMs` 均为后续专项。

## 4.2 Session 存储增量（延期）

现有事件行布局无需迁移。派生视图、冷归档/压缩、不可读文件的 `replace|report`、`SESSION_STORAGE_LOCKED` 与迁移回滚不在本轮实施；未来若确有需要，须先单独评审数据约束、双库迁移、写租约/恢复竞态和备份回滚，再修改 DDL。上游 schema 1→3 不作为 Java 目标版本。

## 4.3 工具与错误契约

### 4.3.1 Document 名称与历史事件

| 原模型可见名称 | 当前名称 | 落位 |
| --- | --- | --- |
| `office_render` | `document_render` | `OfficeRenderTool`、技能正文与测试 |
| `office_convert` | `document_convert` | `OfficeConvertTool`、技能正文与测试 |
| `office_recalculate` | `document_recalculate` | `OfficeRecalculateTool`、技能正文与测试 |

`ToolOfficeRegistrar` 和 `SkillTool` 继续按需注册；不保留旧名称的运行时别名。历史 `office_*` 仅是事件数据，JSONL 等事件存储反序列化后经 `SessionLog.deriveMessages()` 原样派生为调用/结果消息，不进入工具 dispatch。仓库没有生产 `tool-office` 配置行，故不新增 `tool-document` 配置键。

### 4.3.2 参数错误与单次尝试缓冲

1. DeepSeek/Anthropic 复用现有 Jackson `ObjectMapper`，在完整工具块结束时要求 arguments 为 JSON object；非法 JSON、数组、`null` 和标量形成 `INVALID_TOOL_ARGUMENTS`，多个错误保留首个。
2. 合法 object 继续进入工具体系，缺字段等仍由 `ToolArgsError/INVALID_ARGS` 处理。Provider 原生错误、`MaxTokens`、SSE `MALFORMED_RESPONSE` 和 `CONTENT_REFUSED` 的分类与优先级不变。
3. `DEFAULT_RETRYABLE_CODES` 加入 `INVALID_TOOL_ARGUMENTS`；自定义 `retryableCodes` 不合并、不改写。
4. `InMemoryLlmRuntimePort` 从单次尝试的首个工具块开始暂存后续 chunk：成功终态按序释放；可重试失败丢弃该失败尝试并重试；非重试失败按序释放。正文已发布时不得为重试再次发布相同正文，纯文本仍实时流式输出。

### 4.3.3 apply_patch 多文件补丁

1. `ApplyPatchTool` 注册名 `apply_patch`，参数仅 `input`（补丁文本）。解析器 `PatchParser` 按 Codex 风格处理 `*** Begin Patch`/`*** End Patch`、`*** Add File`、`*** Update File`（可带 `*** Move to`）、`*** Delete File`、`@@` 锚点与 `*** End of File`；语法错误返回 `PATCH_SYNTAX`。
2. `PatchText` 仅做纯文本应用，匹配顺序为精确 → 忽略行尾空白 → 忽略首尾空白 → 标点归一化；失败不返回部分结果。Java 侧 `IFsPort.read` 已按行读取，CRLF 在进入匹配前归一为 LF。
3. 预检阶段按补丁顺序模拟全部操作（新增/更新/删除/移动），检查文件存在性、文本性、目标冲突与片段匹配；任一拒绝则整体返回 `Patch rejected before any change`，不产生任何写入。
4. 预检通过后按顺序提交：新增/更新/移动写入预检结果文本，删除调用新增的 `IFsPort.delete`；首个失败即停止，后续操作标记未执行，不自动回滚（与上游语义一致）。写入与删除沿用 `WorkspaceWritePolicy` 的工作区与 `.git` 边界，拒绝时返回 `PATCH_PATH_DENIED`。
5. 开关：`harness.tools.fs.edit`、`harness.tools.fs.apply-patch` 经 `FsToolProperties` 绑定，`FsToolConfig.resolve` 实现 `applyPatch = 显式值 ?: edit`。`edit=false` 且未显式开启 applyPatch 时不注册 `fs_edit` 与 `apply_patch`；显式 `apply-patch=true` 可在 `edit=false` 时单独暴露补丁工具。

## 4.4 恢复、Subagent 模型与 MCP

### 4.4.1 Claim 状态与持久化顺序

1. `claim` 通过 inbox splice 删除队列消息并形成 pending；`step/start` 与 claimed `user/message` 作为同一批次追加后结算 pending。
2. 未进入 step 的 pending 在失败/取消等收尾阶段按消息 ID 幂等归还，保持原顺序；顺序固定为“归还未结算 claim → 写 `turn/end` → 更新投影 → 发通知”。显式 `clear()` 不进入归还集合。
3. resume 仅检查 `seedLength` 后的 live suffix，悬空 turn 幂等追加 Interrupted closer，再创建 Inbox 并恢复 interrupted claim。fork 的父前缀不补 closer，因此父 claim 不复活，子 live claim 可独立恢复。
4. `SessionLog.awaitPersistence()` 默认为空操作；`PersistingSessionLog` 通过同一单线程 writer 提交屏障，等待此前写入并传播已发生的写失败。首个模型请求前及失败归还收尾后调用，普通 assistant chunk 仍异步写入；屏障失败停止后续模型/工具副作用。

### 4.4.2 进程内 Subagent 路由

优先级固定为“显式路由 > 实时 `SubagentModelResolver` 默认模型 > 父 options”，仅 effort 也先解析默认模型；无父配置和 resolver 时保留 provider 默认 options supplier。显式 `provider + model` 经 `IModelSettingQueryService.queryAll()` 精确匹配唯一 enabled 项，未知、禁用、不完整和歧义均在启动前返回 `INVALID_ARGS`。

显式路由重建完整 `AgentOptions`，包括 channel/provider/model/baseUrl/apiKey/protocol，禁止跨路由复用父凭据；未给 effort 时清空继承值。`ReactLoopAgent.buildRequest()` 使用 `options.reasoningEffort()`。进程外 provider 不暴露或接受这些参数，默认路由也不进入系统提示。

### 4.4.3 MCP 生命周期

`HarnessExtensionsProperties.Mcp.servers` 继续表示独立 `List<McpServer>` 配置行，无字典合并层。`McpBootstrap.connectAll` 顺序调用 `connectAndRegister`：同名替换先执行旧 disposer 并断开旧 client；client 工厂创建也纳入失败隔离；所有工具注册成功后才发布 client/disposer 状态。注册中途失败逐个回收本次已注册工具并断开 client，随后继续后续 server。`McpBootstrapConfig` 在 `ContextClosedEvent` 调用 `disconnectAll`。不修改 `InitializeParams`，不增加 `mcpStartupTimeoutMs`。

## 4.5 验证策略与范围

- Document/参数：工具目录与旧 Session 回放；DeepSeek、Anthropic、默认/自定义重试、失败 chunk 隔离和工具错误边界。
- 恢复：claim 归还顺序与幂等、崩溃恢复、父 Session fork、失败收尾顺序和持久化屏障写失败传播。
- Subagent：默认继承、显式覆盖、仅 effort、运行时切换、错误路由不启动 provider、默认路由不进入提示。
- MCP：多 server 顺序、工厂/连接部分失败、同名替换、注册回滚、工具 disposer 和应用关闭回收。
- Session 级验收：真实 JSONL 事件存储读取旧 `office_*`，新会话仅暴露 `document_*`；中断 claim 恢复后输入仅一次；HostSettings 切换后的连续委派使用新模型。
- 延期项不执行虚假验收：存储专项、headless preset、模型切换压力检查、根注册表和 MCP 启动等待仍待各自实施。

# 五、参考源 alpha.4 增量设计（迭代四）

> 基线：`dsh-v0.2.3-alpha.3`（841f76d3c5）→ `dsh-v0.2.3-alpha.4`（da0d984253），737 提交 / 4005 文件（+141102/−30538）。
> 参考工程 `linlants/deepseek-harness` 已于 2026-12-10 快进同步。

## 5.1 适用性判定与总体策略

- 提交类型分布：feat 84 / fix 171 / refactor 76 / test 85 / docs 78 / perf 21 / release 2 / chore 8；packages 内目录分布：experimental 886、client 630、session 167、core 167、api 105、fs 69、llm 68、subagent 58 等。
- **判定**：alpha.4 主体为 session 架构治理重构（data-backed Session 构造 API、移除 legacy 构造器、共享 Session fixtures、投影注册表旁挂 session data service）与桌面/实验侧扩展（CUA、remote-config、desktop 发布），**行为级净增量小**。
- 策略：采纳 4 项（§5.2）；参考 2 项不移植、作为 §12.2 派生视图评审的上游输入（§5.3）；其余按口径排除（§5.4）。不新增 Maven 模块、第三方依赖与数据库表。

## 5.2 采纳项设计

### 5.2.1 Session fork inclusive-seq 语义对齐

- 上游：`feat(session): fork session data at an inclusive event seq`（898bf5a364）——fork 边界由"包含事件序号"定义：读取只读会话数据声明 fork，持久化侧经 sessionData 服务实现，进程内 fork 父前缀经 readEvents 读取。
- dsh-java 现状：`SessionForkService.fork(parentSessionId, parentPrefix, forkSessionId, cwd, agentPreset)` 由调用方显式传父前缀事件列表，`SessionHeader.forFork` 记录 `parentPrefixLen = prefix.size()`。
- 设计：新增按 inclusive event seq 的重载 `fork(parentSessionId, inclusiveSeq, forkSessionId, cwd, agentPreset)`——内部按 seq 读取父前缀（事件 seq ≤ inclusiveSeq，即"包含"边界）后委托既有列表参数重载，语义与上游一致；列表参数重载保留，原调用方零改动（兼容不破坏）。`SessionHeader.forFork` 的 parentPrefixLen 语义即包含序号长度，无需改表结构。
- 边界：seq ≤ 0 或越界返回空前缀（等价空 fork）；seq 超过当前最大 seq 时按实际最大截取并保留原语义（不抛错，与读端 readAll 的宽松口径一致）。

### 5.2.2 工具 environmentMode 声明

- 上游：`feat(tools): declare each tool's environmentMode`（a6ed4eae37）——`ToolDefinition.environmentMode: 'bound' | 'explicit' | 'independent'`；file/search/shell/run_code 读写调用所在机器（bound/explicit），planning/question/session/subagent/web 等不触机器（independent）；**运行时行为零变化**（harness 仍在宿主执行），纯元数据声明，为远程执行环境铺路。
- dsh-java 设计：`dsh-java-types` 新增枚举 `ToolEnvironmentSupport { BOUND, EXPLICIT, INDEPENDENT }`；`ToolDefinition` 增加默认方法 `default ToolEnvironmentSupport environmentMode() { return ToolEnvironmentSupport.INDEPENDENT; }`；内置工具逐个显式声明（见落位表），插件工具（`PluginToolDefinition`/`McpToolAdapter`）默认 INDEPENDENT、可由实现覆盖。
- 落位表（BOUND = 触本机文件系统/进程/桌面；INDEPENDENT = 不触机器）：

| BOUND | INDEPENDENT |
| --- | --- |
| FsReadTool / FsGrepTool / FsSearchTool / FsReadImageTool / FsWriteTool / FsEditTool / StrReplaceEditorTool / ApplyPatchTool | AskUserTool / ExitPlanModeTool / TodoWriteTool / GoalTools |
| ShellExecuteTool / LspTool / EnterWorktreeTool / TerminalTools | JobListTool / JobOutputTool / ScheduleTools |
| CuaTool / CuaRunCodeTool / JobRunTool / JobKillTool | SkillTool / ExtensionTools / WebSearchTool / WebFetchTool / SessionSearchTool |
| OfficeConvertTool / OfficeRenderTool / OfficeRecalculateTool（`document_*`） | SubagentTool / PluginStatusTool / McpToolAdapter / PluginToolDefinition |

- INDEPENDENT 为接口默认值，未触机器的内置工具无需逐个覆写；BOUND 工具必须在实现中显式声明。
- `ToolRegistry` 不改变注册与执行行为，声明只进工具目录（由 `all()` 暴露），不加入发给模型的 `ToolSchema`；`CuaRunCodeTool` 按上游 run_code 归 BOUND。

### 5.2.3 compaction checkpoint handoff 约束保留对齐

- 上游：`feat(compaction): simplify checkpoint handoff instruction` + `fix(compaction): retain checkpoint handoff constraints`——简化交接指令表述但**保留全部交接约束**。
- dsh-java 对应：实际生成摘要请求的 `BasicCompactionEngine.compactNow()` 系统提示（不是 `ReactLoopAgent`，后者只负责触发压缩并记录日志）——对齐"简化表述、约束不减"：指令收紧为要点式，约束项（未决工具调用 unresolved tool calls、续跑锚点 resume anchors、上下文边界 context boundaries、关键决策与未决问题）逐条保留。纯提示词调整，无接口变化。

### 5.2.4 session-store 工具历史声明原型名防护

- 上游：`fix(session-store): guard tool history declarations against prototype names`——会话存储的工具历史声明读取时过滤 `__proto__`/`constructor`/`prototype` 等原型键，防原型链污染进入工具目录。
- dsh-java 对应：会话事件回放构建工具声明（`tool_catalog` 读取与 JSON 反序列化入口）处增加键名白名单校验——JSON 键等于原型危险名时跳过该声明并记审计日志。Java 反序列化本身不受原型污染影响，此防护针对"声明内容入库后再导出/回放"的一致性边界。

## 5.3 参考不移植（§12.2 评审输入）

- **projection apply functions**（读会话状态经投影 apply 函数）与 **SessionDataService 旁挂投影注册表**：上游把"读状态"收敛为投影函数应用。作为 §12.2"派生视图评审"的上游形态参考——评审派生视图必要性时按此形态比选，本轮不移植。
- **data-backed Session 构造 API + 共享 fixtures**：上游架构内部治理（构造器收敛、测试夹具统一），dsh-java 的 Session 构造形态不同，不移植。
- **fork 数据服务化**：上游 fork 经 sessionData 服务实现；dsh-java 由 `SessionForkService` + `ISessionEventLogService` 承担同语义，形态差异记录不迁移。

## 5.4 排除项与口径

| 上游变更 | 排除理由 |
| --- | --- |
| CUA 全家（cua/cua-macos/cua-windows 十余项） | 桌面控制域，Java 服务端无对应（延续 alpha.2 起的 CUA 排除口径） |
| IM bot 运行时管理（Telegram MTProto、bot QR 绑定、运行时注册） | Node 插件形态违背"REST 优先、不引入 Node CLI"；dsh-java 连接器收敛为三家取号 Provider |
| llm-pi-ai 1.7.0/1.8.0 升级系列 | TS 适配器专属，dsh-java 自有 LLM 适配层 |
| remote-config / desktop 发布 / packaging | desktop 侧域 |
| sidechat 侧会话 fork | 既有口径：独立提案不纳入本次 |
| experimental session auto-resume | 实验性 bundle |
| agent-preset refused-profile skill | 低相关，评估后不做 |
| `fix(llm-deepseek): INVALID_TOOL_ARGUMENTS` | dsh-java §12.3 已实现同款语义，跳过 |

## 5.5 验证策略与范围

- fork：inclusive 边界（首事件/末事件/越界/空 seq/最大 seq 截断）+ 既有调用方兼容回归。
- environmentMode：内置工具声明完备性（注册表内每个工具显式或默认）、Schema 导出快照无破坏、枚举序列化。
- 小项：checkpoint handoff 约束要点完整（文案对比测试或评审确认）、原型名过滤单测。
- 全量：`mvn test` 回归；smoke.md 补录 alpha.4 增量回归；CHANGELOG/release-notes 补记。

## 6. Notion / Linear 连接器能力补齐（2026-12-12）

### 6.1 背景与判定

上游 `dsh-v0.2.3-alpha.4` 的 Notion/Linear 是共享 MCP 体系里的 connector 插件：插件只注册 MCP server、系统提示片段与账号展示，授权/令牌/状态由共享 `mcp-client` + `mcp-account` 提供，工具的真实能力来自 hosted MCP server（`https://mcp.notion.com/mcp`、`https://mcp.linear.app/mcp`）。Java 侧 0.2.3 已实现账号授权层（OAuth2 授权码、state 校验、加密缓存、REST 与 UI 状态），但缺两项闭环能力，本轮补齐；移动端/多实例状态持久化属延期项，不在本轮。

### 6.2 Token 刷新

- `IConnectorAccountPort.refresh(current)` 已在通用服务实现（状态过期被动刷新、显式 `/refresh` 端点）；缺的是两个 Provider 的具体刷新实现，此前继承默认 `REFRESH_UNSUPPORTED`。
- `TokenClient` 增加 `default Token refresh(String refreshToken)`（默认抛 `REFRESH_UNSUPPORTED`，不破坏现有 lambda 注入的测试）；`JdkHttpTokenClient` 按 `grant_type=refresh_token` 实现 POST，Notion 用 Basic Auth、Linear 用表单携带 clientId/clientSecret，与各自 `exchange()` 的认证方式一致。
- Provider 的 `refresh(current)`：无 refreshToken 明确抛 `REFRESH_UNSUPPORTED`（请重新授权）；成功时以新 accessToken 与轮换后的 refreshToken 产出 `ConnectorConnection.authorized(...)`，由 `ConnectorAccountService.apply()` 统一写回加密缓存并更新状态；`expires_in <= 0` 时 `expiresAt = null`（长期令牌）。错误码分别为 `NOTION_TOKEN_REFRESH_FAILED` / `LINEAR_TOKEN_REFRESH_FAILED`，5xx/429 标记可重试。

### 6.3 MCP 工具能力

- 不改 `McpServerConfig` 等公共 record；在基础设施层新增 `ConnectorMcpBridge`，把"已连接连接器账号"桥接为共享 `ToolRegistry` 中的 MCP 工具。
- `ConnectorAccountService` 增加只读的状态监听器注册点 `addStatusListener(Consumer<ConnectorAccountStatus>)`，在状态落库后通知；不改变现有构造器与返回语义，监听器异常被隔离，不影响账号操作。
- `ConnectorMcpBridge` 订阅状态变更：对 `notion`/`linear` 的 `CONNECTED`，从 `IConnectorTokenCache` 取 token，以 `Authorization: Bearer <accessToken>` 构造 `McpServerConfig`（streamable-http，端点为 hosted MCP URL），调用 `McpRuntime.connect()` 使 `McpBootstrap` 把远端工具以 `mcp__<connector>__<tool>` 注册进共享工具目录；`DISCONNECTED` 或刷新失败时 `disconnect()` 撤销工具。应用启动时恢复已连接账号，避免重启后工具缺失。
- 令牌只经 headers 传入 `HttpMcpClient`，不进入日志、状态 DTO 或 SSE 事件；连接失败记录日志但不阻断连接器的账号状态变更。

### 6.4 验证

- Provider 单测覆盖 refreshToken 缺失、刷新成功（含轮换）、HTTP 失败映射与 JDK 客户端请求体/认证头；账号服务单测覆盖状态监听器通知与异常隔离。
- Bridge 单测覆盖 CONNECTED 注册工具、DISCONNECTED 撤销工具、无令牌跳过、启动恢复、连接失败不影响账号状态。
- 全量 `mvn clean package` 回归；`smoke.md`、CHANGELOG、release notes 同步。
