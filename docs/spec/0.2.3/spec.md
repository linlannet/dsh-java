# DeepSeek Harness Java v0.2.3 需求规格

> 版本：`v0.2.3` | 主线：移动端接入（移动设备访问开关 + 设备配对重构回归 + 微信小程序登录） | 基线：v0.2.2 | 迭代二：参考源平台能力对齐（§8）
>
> **版本范围声明**：v0.2.3 全部设计与任务统一纳入本版本，与本规格同目录归档。四件套分别为 `docs/spec/0.2.3/spec.md`（本需求规格）、`design.md`（技术方案）、`tasks.md`（任务清单）、`release-v0.2.3-development-notes.md`（开发说明）。
>
> **历史背景**：移动设备配对功能曾在 v0.2.2 修订期（2026-11-05 ~ 11-06）整体下线；v0.2.3 按**聚合建模 + DTO 命名规范 + 移动访问开关默认关闭**的新架构重构回归，并新增微信小程序登录。下线记录见 `CHANGELOG.md` v0.2.2 修订记录。
>
> **依赖新增声明**：本版本**不新增任何第三方依赖**（小程序登录使用 JDK 内置 `java.net.http.HttpClient` 与 Jackson，均为既有能力）。
>
> **数据声明**：本版本**不新增数据库表**。设备凭据与小程序会话均为进程内存储（`ConcurrentHashMap`），为最小闭环实现；数据库持久化（`device_credential` 表等）留待后续版本，见"当前边界"。
>
> **本阶段边界**：本文档仅定义"做什么（What）"与验收标准，不包含类签名、算法与部署实现等"怎么做（How）"细节。
>
> **迭代二声明**：§8 为 v0.2.3 迭代二新增范围（参考源 `v0.2.2-alpha.3` ~ `v0.2.2-rc.2` 升级项对齐），与迭代一（§5 移动端接入）并行归档于本版本；其技术方案见 `design.md` 第三章、任务见 `tasks.md` 第十一节。迭代二仍遵守**不新增 Maven 模块、不新增数据库表**的边界，第三方依赖以复用既有能力为准。
>
> **迭代三声明**：§9 记录参考源 `dsh-v0.2.3-alpha.2` 至 `dsh-v0.2.3-alpha.3` 的增量与 Java 落地状态，技术方案见 `design.md` 第四章、任务见 `tasks.md` 第十二节。本轮已完成 Document 工具契约、非法工具参数与安全重试、Inbox 恢复与持久化屏障、进程内 Subagent 模型路由及 MCP 生命周期固化；明确标注的延期项不计入完成范围。全程未新增 Maven 模块、第三方依赖或数据库表。

---

# **1. Component Positioning**

## **1.1 Core Responsibility**

本组件负责让 DeepSeek Harness Java 以**受控开关 + 一次性配对码**的方式接受移动设备（手机端 App / 小程序）接入：

1. **移动设备访问开关**：宿主默认拒绝一切移动端接入，须由桌面端显式开启；
2. **设备配对与凭据生命周期**：桌面端生成一次性配对码，移动端以"配对码 + 设备指纹"换取设备级长期凭据（token），支持设备列表、吊销、凭据轮换；
3. **设备级 Bearer Token 鉴权**：`devt_` 前缀的设备 token 无需主 API Key 即可通过宿主统一鉴权拦截器，吊销后立即失效；
4. **微信小程序登录**：以 `wx.login` 临时 code 经微信 `jscode2session` 接口换取 `openid`，签发短期会话令牌（`mini_` 前缀，2 小时）。

## **1.2 Core Inputs**

1. **移动访问开关指令**：来自桌面端控制台/ API 的开关查询与设置请求（`{ enabled: boolean }`）。
2. **配对码生成请求**：桌面端发起，无参数。
3. **配对请求**：来自移动端，含一次性 `pairingCode`、设备名 `deviceName`（1–40 字符）、设备指纹 `fingerprint`（客户端生成，服务端只存摘要）。
4. **设备管理指令**：设备列表查询、按 `deviceId` 吊销、按 `deviceId` 轮换凭据。
5. **鉴权请求**：宿主拦截器对 `Authorization: Bearer devt_...` 的校验委托。
6. **小程序登录请求**：来自小程序端，含 `wx.login` 返回的临时 `code`。
7. **外部配置信号**：`dsh.miniapp.wechat.appid` / `dsh.miniapp.wechat.secret`（经环境变量 `DSH_MINIAPP_WECHAT_APPID` / `DSH_MINIAPP_WECHAT_SECRET` 注入）。

## **1.3 Core Outputs**

1. **开关状态响应**：设置/查询后的移动访问启用状态。
2. **配对码响应**：6 位数字码、过期时间戳（ISO-8601）、有效期秒数（600 秒）。
3. **配对响应**：服务端签发的 `deviceId`（`dev-` 前缀 16 位十六进制）、设备名、设备级 token（`devt_` 前缀，**仅签发时返回一次**）、签发时间。
4. **设备列表响应**：已配对设备清单（`deviceId`、`deviceName`、指纹摘要、创建/最近活跃时间）。
5. **轮换响应**：新 token（旧 token 立即失效）。
6. **小程序登录响应**：会话令牌（`mini_` 前缀）与过期时间戳（2 小时）。
7. **内存持久化记录**：设备凭据聚合（仅存 token 的 SHA-256 摘要）。

## **1.4 Responsibility Boundaries**

本组件**不负责**：

1. **设备凭据的数据库持久化**：v0.2.3 为进程内内存实现，重启即丢；数据库仓储为后续版本任务。
2. **设备 token 的细粒度权限**：设备 token 仅作身份准入（等价主 Key 放行），不做按设备的能力裁剪。
3. **微信开放平台侧的注册与审核**：小程序 AppID/AppSecret 的申请、域名白名单配置由用户在微信公众平台完成。
4. **小程序会话的数据库持久化**：`mini_` 会话为内存存储，重启失效后由小程序端重新登录。
5. **openid 与业务账号的绑定**：本版本仅完成登录换取会话令牌，不建立 openid ↔ 用户档案的映射。
6. **移动端 App / 小程序前端实现**：属 `dsh-mobile` 等姊妹仓库范围。
7. **配对码的跨实例共享**：内存实现不支持多实例部署下的配对码共享。
8. **设备指纹的生成规范**：指纹由客户端生成，服务端只存 SHA-256 摘要（截取前 32 hex），不校验其生成方式。

---

# **2. Domain Terminology**

**移动设备访问开关（mobileAccess）**
:: 宿主级布尔开关，默认 `false`。关闭时：生成配对码与配对请求均被拒绝（错误码 `40300`），且关闭动作会**清空全部未消费配对码**。

**设备（Device）**
:: 一次成功配对后由服务端签发的移动端身份，聚合根为 `DeviceCredentialAggregate`，拥有 `deviceId`、`deviceName`、指纹摘要、token 摘要与时间戳。

**设备标识（deviceId）**
:: 设备稳定唯一标识，配对成功时生成，形如 `dev-<16位hex>`；吊销后不可复用。

**设备指纹（fingerprint）**
:: 由移动端客户端生成的设备稳定标识；服务端只保存其 SHA-256 摘要的前 32 个十六进制字符，**不保存原文**。同一指纹已存在配对时拒绝重复配对（`40003`）。

**设备级 Token（device token）**
:: 形如 `devt_<deviceId>_<uuid><uuid>` 的长期凭据，**仅配对成功或轮换时返回一次**；服务端只保存其 SHA-256 摘要。轮换后旧 token 立即失效。

**一次性配对码（pairingCode）**
:: 桌面端生成的 6 位数字码，10 分钟有效、一次性消费（成功配对即删除）；关闭移动访问时全部清空。

**配对尝试限流（attempt window）**
:: 按设备指纹摘要限流的滑动窗口：60 秒内最多 10 次配对尝试，超出返回 `42900`。

**小程序会话令牌（mini session token）**
:: 形如 `mini_<随机>_<uuid>` 的短期凭据，2 小时有效；由登录签发，进程内存储。

**jscode2session**
:: 微信登录凭证校验接口（`https://api.weixin.qq.com/sns/jscode2session`），以 `appid` + `secret` + 临时 `js_code` 换取 `openid` 与 `session_key`；本项目只消费 `openid`，不使用 `session_key`。

---

# **3. Roles and Boundaries**

## **3.1 Core Roles**

1. **桌面端操作者**：通过控制台开启/关闭移动访问、生成配对码、管理已配对设备（查看、吊销、轮换）。
2. **移动端用户**：在手机 App 或微信小程序中输入配对码完成配对，或通过 `wx.login` 静默登录。
3. **平台运维**：通过环境变量注入微信小程序凭据（AppID/AppSecret）。

## **3.2 External Systems**

1. **微信登录凭证校验服务**：`api.weixin.qq.com/sns/jscode2session`。
2. **宿主鉴权拦截器（ApiKeyAuthInterceptor）**：统一校验 `X-API-Key` / `Bearer` / `devt_` 凭据。
3. **Agent 运行期（宿主）**：设备 token 与小程序令牌通过后的既有 API 能力。

## **3.3 Interaction Context**

```plantuml
@startuml
!theme plain
rectangle "dsh-java v0.2.3\n(移动端接入：设备配对 + 小程序登录)" as System <<component>>

actor "桌面端操作者" as Ops
actor "移动端用户" as Mobile
cloud "微信 jscode2session" as WeChat

Ops --> System : 开关/配对码/设备管理
Mobile --> System : 配对请求 / wx.login code
System --> WeChat : appid+secret+js_code
WeChat --> System : openid / errcode
Mobile --> System : Bearer devt_... / mini_...
@enduml
```

---

# **4. DFX Constraints**

## **4.1 Performance**

1. **配对码过期惰性清理**：生成配对码前须清理已过期条目，避免无界增长。
2. **会话表有界性**：设备凭据表与小程序会话表须提供过期/删除路径，不得永久累积。
3. **token 校验开销**：`devt_` 校验为内存摘要比对，不得引入额外 IO。

## **4.2 Reliability**

1. **一次性消费**：配对码成功消费后必须立即删除，重放无效。
2. **轮换即失效**：轮换凭据后旧 token 必须立即无法通过校验。
3. **吊销即失效**：吊销设备后其 token 必须立即无法通过校验。
4. **开关联动**：关闭移动访问必须同时清空全部未消费配对码。
5. **登录失败可诊断**：微信接口返回 `errcode` 非零、缺少 `openid`、网络异常时，必须返回区分度明确的错误码（`40101`/`40102`/`50200`）并记录日志。

## **4.3 Security**

1. **凭据不明文落库**：token 与指纹均只保存 SHA-256 摘要；明文 token 仅在响应中出现一次。
2. **默认关闭**：移动访问默认 `false`，杜绝静默开放。
3. **AppSecret 仅服务端**：微信 `secret` 仅允许经环境变量在服务端注入，禁止出现在前端、日志或 API 响应中。
4. **限流防爆破**：按指纹 60 秒 10 次的配对尝试限流，防止配对码被暴力枚举。
5. **鉴权闭环**：`devt_` 请求纳入统一拦截器；校验失败返回 401。

## **4.4 Maintainability**

1. **分层落位不越界**：聚合/值对象落于 domain，用例落于 case，控制器与拦截器落于 trigger，仓储落于 infrastructure，契约落于 api。
2. **DTO 命名规范**：对外 DTO 统一 `*DTO` 后缀（本版本修正 `DevicePairRequest`/`DevicePairResult` 等历史命名）。
3. **端口隔离**：trigger 与 case 依赖 api 契约，不得反向依赖 domain 端口（ArchUnit `triggerMustOnlyDependOnApiAndCase` 持续守护）。
4. **错误信息可读**：面向用户的错误为中文可读提示 + 稳定错误码。

## **4.5 Compatibility**

1. **不新增 Maven 模块**：全部新增包落在既有模块内。
2. **不新增第三方依赖**：HTTP 调用使用 JDK HttpClient，JSON 使用既有 Jackson。
3. **既有 API 不变**：不得变更既有控制器、DTO、端口的公开签名与语义。
4. **版本统一**：根 pom、7 个模块 pom、2 个插件 pom 统一升级为 `0.2.3`。
5. **README 稳定性**：README 不随版本承载变更明细，变更统一记录于 `CHANGELOG.md`。

---

# **5. Core Capabilities**

## **5.1 移动设备访问开关**

### **5.1.1 Business Rules**

1. **默认关闭**：应用启动后移动访问必须为关闭状态。
   a. Acceptance criteria: [全新启动查询开关] → [返回 false]
2. **显式开启/关闭**：桌面端必须能设置开关并得到设置后的状态。
   a. Acceptance criteria: [PUT mobile-access {enabled:true}] → [返回 true]
3. **关闭清空配对码**：关闭开关时必须清空全部未消费配对码。
   a. Acceptance criteria: [生成配对码后关闭开关再配对] → [配对失败 `40300`]
4. **关闭拒绝配对**：开关关闭时生成配对码与配对请求必须被拒绝。
   a. Acceptance criteria: [关闭状态请求配对] → [返回"移动设备访问未开启"（`40300`）]

### **5.1.2 Interaction Flow**

```plantuml
@startuml
actor Ops
participant "DeviceController" as C
participant "DevicePairingUseCase" as UC
Ops -> C : GET/PUT /api/devices/mobile-access
C -> UC : getMobileAccess / setMobileAccess
UC -> UC : AtomicBoolean 状态变更
alt 关闭
  UC -> UC : 清空 pairingCodes
end
UC --> C : 当前状态
C --> Ops : Response<Boolean>
@enduml
```

### **5.1.3 Exception Scenarios**

1. **请求体缺失**
   a. Trigger condition: `PUT mobile-access` 无请求体
   b. System behavior: 视为关闭（`enabled=false`）
   c. User perception: 返回 false

---

## **5.2 设备配对码与配对**

### **5.2.1 Business Rules**

1. **生成配对码**：开关开启时必须生成 6 位数字一次性配对码，10 分钟有效，响应含码、过期时间与有效期秒数。
   a. Acceptance criteria: [开关开启生成] → [返回 6 位码 + expireAt + expireIn=600]
2. **开关关闭拒绝生成**。
   a. Acceptance criteria: [开关关闭生成] → [`40300`]
3. **配对参数校验**：配对码、设备名（1–40 字符）、指纹均必填。
   a. Acceptance criteria: [缺任一参数] → [invalidArgument 提示]
4. **限流**：同一指纹 60 秒内最多 10 次配对尝试，超出返回 `42900`。
5. **一次性消费**：配对码无效/已使用返回 `40001`；过期返回 `40002`；成功即删除。
6. **指纹唯一**：同一指纹（摘要相同）已配对时拒绝重复配对，返回 `40003`。
7. **签发凭据**：配对成功必须生成 `dev-` 前缀 deviceId 与 `devt_` 前缀 token，保存摘要并**仅在本次响应返回 token 明文**。

### **5.2.2 Interaction Flow**

```plantuml
@startuml
actor Mobile
participant "DeviceController" as C
participant "DevicePairingUseCase" as UC
participant "IDeviceRepository" as Repo

Mobile -> C : POST /api/devices/pair
C -> UC : pair(pairingCode, deviceName, fingerprint)
UC -> UC : 开关检查 / 参数校验 / 限流
UC -> UC : 消费配对码（一次性）
UC -> Repo : findAll 指纹查重
UC -> Repo : save(DeviceCredentialAggregate)
UC --> C : DevicePairResponseDTO(deviceId, token)
C --> Mobile : 200（token 仅此一次）
@enduml
```

### **5.2.3 Exception Scenarios**

1. **配对码重放**
   a. Trigger condition: 同一配对码第二次提交
   b. System behavior: `40001` 配对码无效或已使用
   c. User perception: 明确失败提示
2. **重复配对**
   a. Trigger condition: 指纹摘要已存在
   b. System behavior: `40003` 该设备已配对，请先吊销后再配对
   c. User perception: 引导先吊销

---

## **5.3 设备凭据管理（列表 / 吊销 / 轮换）**

### **5.3.1 Business Rules**

1. **列表**：必须返回全部已配对设备（deviceId、deviceName、指纹摘要、createdAt、lastSeenAt），**不含 token 任何形态**。
2. **吊销**：按 deviceId 删除凭据记录；删除后 token 立即失效；空 deviceId 返回 invalidArgument。
3. **轮换**：按 deviceId 签发新 token（旧 token 立即失效），保留设备名、指纹摘要与 createdAt，更新 lastSeenAt；设备不存在返回 `40004`。

### **5.3.2 Exception Scenarios**

1. **轮换不存在的设备**
   a. Trigger condition: deviceId 未找到
   b. System behavior: `40004` 设备不存在
   c. User perception: 明确提示

---

## **5.4 设备级 Bearer Token 鉴权**

### **5.4.1 Business Rules**

1. **统一拦截**：`Authorization: Bearer devt_...` 必须经 `ApiKeyAuthInterceptor` 校验，**无论主 API Key 是否配置**。
2. **摘要比对**：校验必须以 token 的 SHA-256 摘要与仓储中 `tokenHash` 比对。
3. **失败即拒**：校验失败必须返回 401 与"Device credential revoked or invalid"。
4. **通过放行**：校验通过等同主 Key 放行，进入后续处理。

### **5.4.2 Exception Scenarios**

1. **吊销后访问**
   a. Trigger condition: 设备已吊销仍携带旧 token
   b. System behavior: 401
   c. User perception: 客户端引导重新配对

---

## **5.5 微信小程序登录**

### **5.5.1 Business Rules**

1. **未配置拒绝**：`dsh.miniapp.wechat.appid` 或 `secret` 未配置时，登录必须返回 `50300`，**不得降级为匿名登录**。
   a. Acceptance criteria: [未配置 secret 调用登录] → [`50300` 小程序登录未配置]
2. **code 必填**：临时 code 为空返回 invalidArgument。
3. **jscode2session 调用**：必须以 URL 编码后的 appid/secret/code 请求微信接口，超时 8 秒。
4. **errcode 处理**：微信返回非零 `errcode` 时返回 `40101`（携带 errmsg）；缺少 `openid` 返回 `40102`；请求异常返回 `50200`。
5. **签发会话**：成功必须签发 `mini_` 前缀会话令牌，2 小时有效，响应含 token 与过期时间戳（ISO-8601）。
6. **会话校验**：必须提供令牌有效性校验能力（过期自动清除）。
7. **secret 不回显**：任何日志与响应不得出现 secret 明文。

### **5.5.2 Interaction Flow**

```plantuml
@startuml
actor "小程序" as MP
participant "MiniAppController" as C
participant "MiniAppLoginUseCase" as UC
cloud "api.weixin.qq.com" as WX

MP -> C : POST /api/miniapp/login {code}
C -> UC : login(request)
UC -> UC : appid/secret 配置检查
UC -> WX : jscode2session(appid, secret, js_code)
WX --> UC : openid / errcode
alt 成功
  UC -> UC : 签发 mini_ token（2h）
  UC --> C : MiniAppLoginResponseDTO(token, expireAt)
else 失败
  UC --> C : 40101 / 40102 / 50200
end
C --> MP : Response<...>
@enduml
```

### **5.5.3 Exception Scenarios**

1. **微信返回错误码**
   a. Trigger condition: `errcode != 0`（如 code 已使用）
   b. System behavior: `40101` 微信登录失败：<errmsg>
   c. User perception: 小程序提示重新登录
2. **微信网络异常**
   a. Trigger condition: 请求超时/连接失败
   b. System behavior: `50200` 小程序登录请求失败，记录 warn 日志
   c. User perception: 引导重试

---

## **5.6 v0.2.3 版本发布与工程治理**

### **5.6.1 Business Rules**

1. **版本统一升级**：根 pom、7 个模块 pom、2 个插件 pom 版本统一为 `0.2.3`。
   a. Acceptance criteria: [检查全部 pom] → [版本均为 0.2.3]
2. **CHANGELOG 分节**：`CHANGELOG.md` 必须存在 0.2.3 分节，区分"新增"与"更新"两类记录。
3. **四件套归档**：spec/design/tasks/release notes 归档于 `docs/spec/0.2.3/`。
4. **README 稳定**：README 不承载版本明细（v0.2.2 起约定），变更只进 CHANGELOG。

### **5.6.2 Exception Scenarios**

1. **版本遗漏**
   a. Trigger condition: 某模块 pom 版本未同步
   b. System behavior: 构建出现依赖版本不一致
   c. User perception: 构建失败，须补齐

---

## **5.7 AI 可发现性文档**

### **5.7.1 Business Rules**

1. **机器可读摘要**：仓库必须提供 `llms.txt`（面向 LLM 的项目摘要：定位、能力、技术栈、命令、模块、文档链接）。
2. **AI 编码助手约定**：仓库必须提供 `AGENTS.md`（构建/测试命令、模块布局、代码约定、禁止事项）。
3. **系列仓库清单**：必须提供 `docs/md/ai-discoverability.md`，记录 dsh-java 系列仓库（plugins/desktop/mobile/release）的 About 描述与 topics 建议。
4. **内容一致性**：`llms.txt` 与 `AGENTS.md` 中的版本号、命令须与实际一致。

---

# **8. 参考源升级项对齐（平台能力对齐 · 迭代二）**

> 来源：迭代二对齐参考源 tag `dsh-v0.2.3-alpha.2`（2026-11-22）。对齐基线取 `docs/upgrade-guide/v0.2.2-alpha.3/`、`v0.2.2-rc.1/`、`v0.2.2-rc.2/`、`v0.2.2-rc.3/`、`v0.2.2-rc.4/`、`v0.2.2-rc.5/`、`v0.2.3-alpha.1/` 共 82 条升级项中**适用于 Java 服务端**的部分。
> 说明：v0.2.2 已对齐 `v0.2.2-alpha.2` 的 3 条平台能力；§8.1–§8.12 对齐至 `v0.2.2-rc.2`，§8.14–§8.21 补齐 `v0.2.2-rc.3` 起新增的 40 条升级项（rc.3 22 条、rc.4 3 条、rc.5 14 条、alpha.1 1 条）。该范围仅描述迭代二；`dsh-v0.2.3-alpha.3` 增量见 §9。
> 版本联动：Java `0.2.3` 的迭代二实现对应参考源 tag `dsh-v0.2.3-alpha.2`；迭代三已跟踪 `dsh-v0.2.3-alpha.3`，但待评审/待实施项不计入已对齐范围。

## **8.1 统一错误码与 HarnessError 体系**

对应升级项：`attachment-error-codes`、`experimental-tool-error-codes`、`shell-fs-tool-error-codes`、`terminal-backend-cleanup-error`、`web-fetch-transport-error-codes`。

### **8.1.1 Business Rules**

1. **统一基类**：新增 `HarnessError` 作为可分类工具/后端错误基类，携带稳定 `code`、`name` 与可读消息；附件、CUA、浏览器、Worktree、Ralph、终端、OAR 子 agent、Liveshare、Hook 等错误均须继承。
   a. Acceptance criteria: [工具失败] → [结果含 `error.name` 与 `error.code`]
2. **禁止 UNKNOWN 丢失**：工具主体或模型请求失败时，持久化结果必须记录真实错误码，不得回落为 `UNKNOWN`。
   a. Acceptance criteria: [图像附件读取失败] → [`turn/end` 记录 `ATTACHMENT_READ_FAILED` 等真实码]
3. **附件错误码保持**：`AttachmentError` 的 `name` 与既有 `ATTACHMENT_*`、`INVALID_IMAGE`、`IMAGE_TOO_LARGE` 码不变，仅调整继承关系。
4. **Shell/FS 参数错误归并**：无沙箱执行器时传入 `sandbox_permissions`/`justification`、或 `enableRunInBackground=false` 时传入 `run_in_background=true`，统一报 `INVALID_ARGS`；消息以 `invalid arguments: ` 开头并点名涉事字段。
   a. Acceptance criteria: [无沙箱执行器 + sandbox_permissions] → [`INVALID_ARGS`]
5. **删除废弃码**：移除 `JOB_BACKGROUND_DISABLED`；`IMAGE_UNSUPPORTED_MODEL` 统一改为 `MODEL_DOES_NOT_SUPPORT_IMAGES`。
6. **Web 抓取传输分类**：本地 HTTP 抓取须区分 `WEB_FETCH_DNS_FAILED`、`WEB_FETCH_CONNECTION_REFUSED`、`WEB_FETCH_CONNECTION_TIMEOUT`、`WEB_FETCH_CERTIFICATE_INVALID`、`WEB_FETCH_CONNECTION_INTERRUPTED`、`WEB_FETCH_NETWORK_UNREACHABLE`，无法归类时回落 `WEB_FETCH_NETWORK_ERROR`；消息须包含故障类别、系统错误码与底层错误。
7. **终端清理失败**：`TerminalBackendCleanupError` 继承 `TerminalError`，`code=CLEANUP_FAILED`；Java 无 `AggregateError`，以 `cleanupFailure` 作为 `cause`、启动失败放入 suppressed，并通过 `isAggregate()`/`startFailure()` 暴露聚合语义。

> 完整码表与旧→新映射见 [error-codes.md](error-codes.md)。

## **8.2 Subagent 名称寻址与中断默认值**

对应升级项：`subagent-names`、`subagent-interrupt-default`。

### **8.2.1 Business Rules**

1. **目录与名称**：每个创建者的 `subagent/catalog` 内，新 subagent 拥有同级唯一名称；根为 `lead`，后代为 `reviewer/checker` 形式的路径名。
2. **控制工具按名称寻址**：`send_message` 与 `interrupt_agent` 参数由 `agent_id` 改为 `agent`，接受名称或 Session id；仍传 `agent_id` 必须参数校验失败。
   a. Acceptance criteria: [send_message 仅传 agent_id] → [参数校验失败]
3. **创建工具名称参数**：`subagent`、`subagent_fork`、`subagent_oar` 接受可选 `name`，返回 `started subagent <name>`，结果为 `{kind:'activation', name}`。
4. **列表契约**：`list_agents` 返回 `{capacity, agents}`——`capacity` 为共享容量（总数与上限），`agents` 为 `{name, status, description?}` 数组；不可读分支以 `corrupt`/`unsupported`/`unavailable` 表示；文本行为 `<name> [<status>] — <description>`。
   a. 修订说明：参考源 rc.5 `list-agents-capacity` 将原“直接返回数组”改为容量对象，本版按新契约实现，详见 §8.15。
5. **Team 负责人**：`team_task_list`/`team_task_update` 以 `owner`（名称）取代 `ownerId`；无主任务用 `unowned: true` 查询。
6. **目录载荷版本**：`subagent/catalog` 写入第 3 版载荷；`SubagentActivation` 新增必填 `name`，`SubagentActivationSpec` 接受可选 `name`。
7. **中断默认关闭**：内置组合（base、standard、ptc 等）的 subagent 控制工具默认 `interrupt=false`，模型不再获得 `interrupt_agent`；中断 API 本身仍可用。
   a. Acceptance criteria: [内置组合构建工具目录] → [无 interrupt_agent]

## **8.3 Office 能力工具化**

对应升级项：`office-kit-package`、`office-operation-tools`、`office-skill-resources`。

### **8.3.1 Business Rules**

1. **工具替代技能动作**：迭代二最初注册 `office_render`、`office_convert`、`office_recalculate`，alpha.3 已按 §9.2 更名为 `document_render`、`document_convert`、`document_recalculate`；不再注册 `office-render`、`office-recalculate`、`office-export-pdf` 技能。
   a. Acceptance criteria: [加载 Office 技能后的下一步] → [工具目录含 3 个 office_* 工具]
2. **技能收敛**：保留 `office` 路由技能；rc.5 起移除 `office-docx`、`office-pptx`、`office-xlsx` 三个独立技能，Word/PowerPoint/Excel 指导以精简正文内联到 `office` 技能，`tool-office` 默认仅在加载 `office` 时激活。
   a. Acceptance criteria: [技能清单] → [仅含 `office` 一个 Office 技能]
3. **配置收敛**：删除 `skill-office` 的 `node`/`cli` 配置键与 `DSH_BUNDLED_OFFICE_CLI`、`DSH_BUNDLED_OFFICE_NODE`、`DSH_BUNDLED_OFFICE_SKILLS`；`DSH_BUNDLED_PRIMARY_RUNTIME` 统一为 `DSH_PRIMARY_RUNTIME`。
4. **Python 环境声明**：`skill-office` 新增 `pythonEnvironment`，默认 `workspace-dependencies`；未挂载 workspace 依赖工具的组合须设为 `user`。
5. **转换治理**：`office-kit` 配置新增 `outputDirectory`（默认 `$DSH_HOME/office-kit/outputs`）、`outputRetentionMs`、`maxOutputStoreBytes`。
6. **缺 Kit 可诊断**：LibreOffice Kit 缺失时提供方仍注册，转换时返回 `OfficeKitError(unavailable)`，后续安装 Kit 无需重载提供方。
7. **技能内置加载**：Office 技能从包内 assets 加载，不再依赖外部 `office-skills/` 目录。

## **8.4 Web 搜索/抓取计费与凭据来源**

对应升级项：`web-search-billing`。

### **8.4.1 Business Rules**

1. **计费模式**：新增 `searchBilling` 与 `fetchBilling`，取值 `auto`（默认）/`account`/`api-key`；`auto` 下 DeepSeek 模型路由行为不变，其他会话在无密钥时改用已登录账号。
2. **凭据来源有序**：账号与 API 密钥来源各自携带地址，按列表顺序解析；顶层 `baseURL` 移除。
3. **显式覆盖优先**：非空 `*BaseURL`、`*ApiKeyEnv` 仍优先于计费模式。
4. **取消语义**：`AbortSignal` 取消时返回 `WEB_ABORTED`；凭据读取错误保留原始 `cause`。
5. **提供方不固定**（rc.4 `web-search-deepseek-model-default`）：交付组合不再固定搜索提供方；DeepSeek 模型会话使用旧版 Messages 搜索，而不是 DeepSeek Search API。Java 侧以“按模型路由选择搜索实现”落地。
   a. Acceptance criteria: [DeepSeek 模型会话发起 web_search] → [走 Messages 搜索实现]

## **8.5 Worktree 归档清理**

对应升级项：`archive-worktrees`。

### **8.5.1 Business Rules**

1. **创建记录**：工作树服务为每个创建的检出目录写入 `plugin:worktree/created` 会话事件。
2. **归档清理条件**：创建 Session 归档时，仅当无其他未归档 Session 引用、创建者策略非只读、且 Git 检查为干净（无跟踪改动/未跟踪文件/已初始化子模块/锁/分离 HEAD）时，执行不带 `force` 的 `git worktree remove`。
3. **保留语义**：分支与提交保留；`retainOnArchive` 默认关闭，开启后保留全部检出目录。
   a. Acceptance criteria: [干净工作树归档] → [目录删除、分支保留]
4. **失败提示**：Git 拒绝删除（如内嵌仓库）时保留目录，并在归档提示中显示清理失败。
5. **只读策略与沙箱**（rc.5 `archive-worktrees-without-sandbox-policy`）：创建者沙箱策略为只读的检出目录同样执行归档清理，且清理所用的 Git 命令不经沙箱执行。
   a. 修订说明：本节第 2 条“创建者策略非只读”不再作为跳过条件。

## **8.6 运行时上下文提醒**

对应升级项：`runtime-context-reminders`。

### **8.6.1 Business Rules**

1. **提醒包装**：新写入的 `runtime-context` 用户消息文本必须包在 `<system-reminder>` 内。
2. **快照语义**：首份快照介绍当前会话，不宣称覆盖更早上下文；后续快照明确覆盖摘要保留的上下文。
3. **清空标记**：清空提醒携带 `form: 'snapshot'` 与 `sections: []`。
4. **旧快照刷新**：缺少 `source.sections` 的旧快照或清空标记，在下一次获准请求时刷新一次，不改写既有请求前缀。

## **8.7 Plugin Bundle 更新语义**

对应升级项：`plugin-update-method`。

### **8.7.1 Business Rules**

1. **更新能力字段**：`BundleInfo.updatable` 由可选的 `BundleInfo.update` 取代，取值 `registry`（registry 有更新版本）或 `git`（固定到完整提交的 Git spec 有更新）；无法更新的 bundle 不含该字段。
2. **Git 更新**：`updateBundle` 在 `options.spec` 指向同一仓库较新提交时接受 `git` bundle。
3. **新错误码**：管理错误新增 `unexpected-package`；带 `expected` 的安装若装到其他包或版本，以该码失败。
4. **工具契约不变**：`plugin_manager` 工具不返回该字段。

## **8.8 DeepSeek 文件上传超时**

对应升级项：`deepseek-files-timeout`。

### **8.8.1 Business Rules**

1. **默认超时**：`filesApiTimeoutMs` 默认值由 60 秒调整为 20 秒。
2. **超时降级**：上传超时后，下一次需要上传图片的请求直接使用内联图片。
3. **退避与恢复**：连续超时使跳过的请求次数翻倍；上传成功后清零。

## **8.9 WebServer 默认鉴权**

对应升级项：`connection-page-peer`（仅服务端部分）。

### **8.9.1 Business Rules**

1. **默认要求认证**：路由注册默认 `auth: required`；公开路由必须显式声明 `anonymous`，禁止隐式公开。
   a. Acceptance criteria: [新增路由未声明 auth] → [默认要求认证]
2. **Cookie 与连接页**：Token 校验与 HTTP 登录交换独立为认证提供方；有效 Cookie 可认证页面；移除页面/API 的 `purpose` 区分。
3. **来源检查**：连接监听器活动时，来源检查同样作用于匿名路由。

## **8.10 会话状态与事件写入**

对应升级项：`session-status-package`（服务端投影部分）、`session-append-overloads`。

### **8.10.1 Business Rules**

1. **宿主阅读记录**：完成未读状态跟随宿主内存中、由所有前端共享的阅读记录；主视图切换到该会话时自动清除手动标记。
2. **失败标记**：新增必填 `completionFailed`，标记最近一轮失败的未读会话。
3. **显式标记**：新增 `mark(sessionId, unread)`；在 `readingReady` 报告取得宿主基线前调用必须拒绝。
4. **事件批量写入**：`Session.append` 同时支持单事件与事件数组两种签名；既有单事件调用保持兼容。
   a. Acceptance criteria: [批量 append 事件数组] → [按顺序写入并可重放]
5. **fork 共享父前缀**（rc.3 `session-fork-source`）：创建 fork 时除 `seed` 外须由调用方显式指定共享的父前缀；等父前缀持久化后再创建共享 fork。
   a. Acceptance criteria: [缺少父前缀创建 fork] → [调用失败并点名参数]
6. **压缩摘要读取**（rc.5 `compaction-summary-preview`）：压缩摘要统一从会话事件读取，不再依赖独立查询通道。

## **8.11 CUA 工具暴露一致性**

对应升级项：`cua-agents-without-preset`（仅服务端装配部分）。

### **8.11.1 Business Rules**

1. **无 preset Agent**：未组合 Agent preset 的 Agent 仍须获得 `cua_run_code` 及其操作指引。
2. **按 preset 区分**：使用配置 preset 的 Agent 获得原始 `cua`，使用其他 preset 的获得 `cua_run_code`；`agentPreset: false` 全局注册原始 `cua`。
3. **运行期缺失可诊断**：专用程序运行时或工作目录服务不可用时，Agent 创建失败并返回可读原因（如 `CUA program tool is unavailable`）。

## **8.12 PTC 程序输出选择**

对应升级项：`ptc-inspect-output`（不包含 scoped REPL 与 bootstrap v3）。

### **8.12.1 Business Rules**

1. **显式输出**：程序通过 `inspect(...values)` 展示选定值；函数返回值与末尾表达式不再自动进入结果。
2. **逐项渲染**：每个 `inspect` 参数独立渲染，字符串直出，其他值使用对象格式；不限制预览深度、数组项数或字符串长度。
3. **图片输出**：截图与 `read_image` 在程序中返回 `Image`（`path`、`width`、`height`），通过 `inspect` 按输出顺序附加。
4. **CUA 观察返回值**：`getCapabilities`/`listApps`/`findApps`/`getState`/`getWindows`/`getAccessibilityTree` 将结果返回程序，不再默认输出。

## **8.13 不纳入本版的升级项**

以下升级项与 Java 服务端无对应体系，明确不纳入：

| 类别 | 升级项 | 原因 |
| --- | --- | --- |
| Cordis / 包导出 | `cordis-root-and-intercept-metadata`、`package-export-cleanup`、`cordis-inspect-tool`、`cordis-loader-entry-validation`、`profile-context-overlay-paths` | Java 无 Cordis 运行期与 npm 导出体系 |
| Client / Desktop UI | `chat-process-activity-context`、`window-drag-regions`、`client-module-metadata`、`terminal-bundle-sidebar-backend`、`shared-search-filter`、`client-hmr-plugin-events-stream`、`session-panel-entries`、`session-retain-conversation-facet`、`settings-section-plugins-page` | 客户端渲染与桌面窗口行为 |
| macOS 原生 CUA | `cua-ax-read-limits`、`cua-hover-ax-only`、`cua-native-platform`、`cua-partial-observations`、`cua-macos-provider`、`cua-activity-helper`、`cua-held-inputs`、`cua-system-input` | Java CUA 基于 AWT Robot，无 AX 树与 macOS 原生 helper |
| Python / Node 运行时 | `python-ptc-removal`、`ptc-bootstrap-protocol`、`ptc-scoped-repl-default`、`ptc-default-scoped-repl`、`node-24-22-3` | Java PTC 无 Node REPL bootstrap 与 Python 绑定层；Node 版本前置仅约束 TS 工具链 |
| Forge | `forge-change-request-overview`、`forge-pinned-diff`、`forge-review-reads`、`forge-command-rules`、`forge-provider-hosts`、`forge-rate-limited-failure` | Java 无 Forge 评审体系 |
| 账号体系 | `account-notification-fields`、`account-remote-provider` | Java 未实现 DeepSeek 账号与远程账号命名空间 |
| 文档技能 | `dsh-doc-skill` | 参考源内部文档工作流，不影响运行时能力 |

> 判定口径：以上项目的共同点是依赖 Cordis 运行期、客户端渲染、macOS 原生 CUA、Node/Python REPL 绑定或 Forge 评审；Java 服务端无对应体系，强行移植会引入不可维护的模拟层。

## **8.14 会话 fork、压缩摘要与冷会话查询**

对应升级项：`session-fork-source`、`compaction-summary-preview`、`session-query-inspect-session-removed`、`sdk-prompt-time-zone`。

### **8.14.1 Business Rules**

1. **fork 父前缀**：创建共享 fork 时由调用方传入父前缀，持久化完成后再创建 fork（与 §8.10 第 5 条一致）。
2. **压缩摘要来源**：压缩摘要只从会话事件投影，读取方不得再走独立查询。
   a. Acceptance criteria: [读取压缩摘要] → [返回事件投影结果]
3. **移除 `inspectSession`**：废弃 `ctx.sessionQuery.inspectSession`，冷会话读取统一走“预备 Session 对象 + 只读查询”；直接调用旧接口须编译期失败。
4. **时区上报**：未指定时区的 SDK prompt 向模型上报运行时进程时区，不再上报“时区不可用”。
   a. Acceptance criteria: [未设置时区的 prompt] → [请求含进程时区]

## **8.15 Subagent 运行期契约**

对应升级项：`subagent-model-selection-live-setting`、`subagent-initial-task-source`、`list-agents-capacity`。

### **8.15.1 Business Rules**

1. **初始任务来源**：可续聊子 agent 的初始委派任务记录为来自父 agent 的 `agent-message`，不得再记为 `user` 消息。
   a. Acceptance criteria: [子 agent 初始任务] → [来源为父 agent 的 agent-message]
2. **模型选择实时读取**：Subagent 模型选择在每次调用时读取宿主当前设置，不再使用 Session 创建时记录的策略。
3. **列表容量契约**：`list_agents` 返回 `{capacity, agents}`，`capacity` 含总数与上限（修订 §8.2.1 第 4 条）。
   a. Acceptance criteria: [工具调用] → [结果为容量对象而非裸数组]

## **8.16 工作树与写入边界收敛**

对应升级项：`create-worktree-tool-merged`、`working-directory-tool-removed`、`workspace-write-boundary-follows-root`、`archive-worktrees-without-sandbox-policy`。

### **8.16.1 Business Rules**

1. **工具合并**：移除模型工具 `create_worktree`；`enter_worktree` 负责创建工作树，或进入同名已有工作树。
   a. Acceptance criteria: [工具目录] → [不含 create_worktree]
2. **目录移动收敛**：移除模型工具 `working_directory` 及其包，并移除子代理工具的 `cwd` 参数；只有宿主操作可移动 Session 目录。
3. **写入边界**：`workspace-write` 边界跟随 Session 当前工作目录而非原始项目根，worktree 中的 Session 不得写入仓库 `.git` 目录。
   a. Acceptance criteria: [worktree 内 Session 写入 .git] → [拒绝]
4. **归档与沙箱解耦**：归档清理不因创建者只读策略跳过，Git 命令不经沙箱执行（见 §8.5 第 5 条）。

## **8.17 PTC 与 MCP 输入输出**

对应升级项：`ptc-output-limit`、`ptc-mcp-image-values`、`ptc-tool-result-inspection`。

### **8.17.1 Business Rules**

1. **输出截断**：程序展示输出超过上限时截断展示内容，程序本身继续执行；截断提示须可读。
   a. Acceptance criteria: [超限输出] → [被截断且程序未中断]
2. **MCP 图片值**：已接受的 MCP 图片块携带附件引用，并以 `Image` 值传给程序，不再以 base64 JSON 传递。
   a. Acceptance criteria: [MCP 返回图片] → [程序收到 Image 引用]
3. **结果渲染**：直接展示未修改的 PTC 工具对象/数组结果时使用工具渲染文本；自定义 Node bootstrap 须升级协议版本（Java 无此层，仅对齐渲染语义）。

## **8.18 DeepSeek 请求认证、拒答与文件策略**

对应升级项：`deepseek-request-auth`、`deepseek-refusal-code`、`deepseek-file-policy`、`pi-image-resize-defaults`。

### **8.18.1 Business Rules**

1. **认证提供方**：DeepSeek 模型路由与 Web 提供方须挂载独立认证提供方；移除路由内的凭据辅助函数、LLM 层的 API 密钥检查与配置导出。
   a. Acceptance criteria: [未挂载认证提供方] → [启动失败并给出可读原因]
2. **拒答错误码**：流式内容拒答的错误码由 `MALFORMED_RESPONSE` 改为 `CONTENT_REFUSED`。
   a. Acceptance criteria: [内容拒答] → [错误码 `CONTENT_REFUSED`]
3. **文件上传策略**：直接调用文件存储的代码须传入解析后的上传策略，不得使用隐式默认。
4. **图片体积上限**：请求图片在编码后执行字节硬上限；DeepSeek 软目标改用 `imageTargetBytes`。
   a. Acceptance criteria: [超限图片] → [编码失败或按上限压缩]

## **8.19 技能、推荐与 Action 卡片**

对应升级项：`office-single-skill`、`upstream-skills-base-row`、`personalized-recommendations-bundle-retired`、`independent-action-cards`、`action-card-blocks`。

### **8.19.1 Business Rules**

1. **Office 单技能**：移除三个独立编写技能，保留单一 `office` 技能并内联格式指导（修订 §8.3 第 2 条）。
2. **upstream-skills 基础行**：基础 bundle 新增 `upstream-skills` 行；禁用 `skill` 行的组合中该行保持等待状态，启动时输出一条警告。
3. **推荐 bundle 退役**：移除“个性化推荐”可选 bundle，改由 Web 组合自行挂载且默认开启，开关位于“设置 → 通用设置”。
4. **Action 卡片来源**：卡片由回答中的 `action-card` 代码块提出；移除 `propose_action` 工具、`queuedMessageLimit` 字段与卡片 `callId` 字段。
   a. Acceptance criteria: [回答含 action-card 块] → [生成可操作卡片]
5. **卡片生命周期**：后续轮次出现新卡片时，早先卡片仍可操作，不因新轮次失效。

## **8.20 系统提示与上下文章节**

对应升级项：`system-prompt-integrations`。

### **8.20.1 Business Rules**

1. **章节累计**：系统消息消费方必须累计各来源推送的章节更新，不得覆盖已有章节。
2. **来源通知**：消费方须识别各来源的通知语义，并与 §8.6 `runtime-context` 快照协同。
   a. Acceptance criteria: [多来源章节更新] → [合并后无丢失]

## **8.21 连接器插件与账号套件**

对应升级项：`cli-account 套件`、`feishu`、`wecom`、`dingtalk`、`notion`、`linear`、`tencent-docs`、`tencent-meeting`、`mcp-account`、`upstream-skills`（参考源 0.2.3 新增能力，非兼容性升级指南）。

### **8.21.1 实现状态**

P0 已落地：通用账号契约、评估目录、三个服务端取号 Provider（feishu/wecom/dingtalk）、插件注册桥、AES-GCM 令牌缓存与控制台页面。

| 连接器 | 结论 | 本版状态 |
| --- | --- | --- |
| Feishu | 接入（复用现有 REST 接入） | 已实现 Provider |
| WeCom | 替代实现（企业微信开放平台 REST） | 已实现 Provider |
| DingTalk | 替代实现（钉钉开放平台 REST） | 已实现 Provider |
| Notion | 替代实现（MCP 账号 + OAuth） | 已实现 Provider |
| Linear | 替代实现（MCP 账号 + OAuth） | 已实现 Provider |
| Tencent Docs | 不接入（能力受限，待企业接口授权） | 仅评估 |
| Tencent Meeting | 不接入（需企业自建应用） | 仅评估 |
| MCP 账号 | 通用账号注册表 + OAuth | 复用 ConnectorAccountRegistry（已实施） |

### **8.21.2 Business Rules**

1. **账号契约**：`IConnectorApi` 只交换评估、状态、诊断与 OAuth 回调参数；DTO 不含 accessToken/refreshToken/授权码。
2. **端点**：`GET /api/harness/connectors/assessments`、`GET /accounts`、`GET /accounts/{id}`、`POST /accounts/{id}/connect|disconnect|refresh`、`GET /accounts/{id}/oauth/callback`（显式匿名）；除回调外默认鉴权。
3. **状态机**：`DISCONNECTED`/`AUTHORIZATION_REQUIRED`/`CONNECTED`/`EXPIRED`/`ERROR`；诊断统一 `code/message/retryable`，message 不得携带令牌或第三方原始响应体。
4. **Provider**：飞书以 `app_id/app_secret` 换 `tenant_access_token`；企业微信以 `corpid/corpsecret` 换 `access_token`；钉钉以 `appKey/appSecret` 走 `/v1.0/oauth2/accessToken`；三者均为服务端取号，无浏览器 OAuth。
5. **注册桥**：`ConnectorAccountProvider`（types 标记接口，仅 `connectorId()`）→ `IConnectorAccountPort`（domain 行为端口）→ `PluginContext.registerConnectorAccount`；`ConnectorAccountRegistry.unregister` 幂等，插件停止/热重载时移除 Provider 并清状态。
6. **令牌缓存**：`EncryptedConnectorTokenCache` 以 AES-GCM 在进程内保存随机 IV + 密文，AAD 绑定 `connectorId`；密钥来自 `harness.connectors.token-encryption-key` 或 `DSH_CONNECTOR_TOKEN_KEY`，缺省使用随机会话密钥；令牌不落 DTO、日志与前端。
7. **OAuth 状态**：`state` 10 分钟 TTL、一次性消费；`connect` 返回 `AUTHORIZATION_REQUIRED` 且带 `authorizationUrl` 时才允许跳转；服务端取号 Provider 直接返回 `CONNECTED`。
8. **被动刷新**：读取状态时若本地授予已过期则调用 Provider 刷新；刷新失败进入 `ERROR` 并给出可重试诊断，不伪报已连接。
9. **评估目录**：7 项结论代码化（`ConnectorAssessmentCatalog`），提供 `zh-CN`/`en-US` 名称与功能预览；未注册 Provider 时页面显示“提供方未注册”，按钮禁用。
10. **配置**：`feishu.appId/appSecret/tokenEndpoint`、`wecom.corpId/corpSecret/tokenEndpoint`、`dingtalk.appKey/appSecret/tokenEndpoint`；插件配置缺失时回退 `DSH_FEISHU_*`/`DSH_WECOM_*`/`DSH_DINGTALK_*` 环境变量。
11. **插件 preset**：`harness.yml` 注册 `dsh-connector-providers`（`JAVA_NATIVE`、`auto-start: true`）；根 `pom.xml` 纳入模块。
12. **upstream-skills**：仅记录固定 commit 元数据，不引入下载器。

### **8.21.3 Acceptance Criteria**

1. [已配置飞书/企微/钉钉凭据] → [连接后状态 `CONNECTED`，诊断为空]
2. [缺少凭据] → [`*_CREDENTIALS_REQUIRED`，不发起外部请求]
3. [上游拒绝或网络失败] → [`*_TOKEN_REJECTED`/`*_TOKEN_FETCH_FAILED`，可重试标记正确]
4. [读取过期授予] → [被动刷新或进入 `EXPIRED`/`ERROR`]
5. [断开] → [本地密文缓存清理，状态 `DISCONNECTED`]
6. [OAuth 连接器回调] → [校验 state/code 后一次性消费，重复回调失败]
7. [插件停止/热重载] → [Provider 注销且状态清理，页面回到“提供方未注册”]
8. [检查 DTO/日志] → [不出现 accessToken/refreshToken/授权码]

> 实现细节见 `design.md` §3.13.8，任务与测试见 `tasks.md` §11.20，错误码见 `error-codes.md` §3.22。

# **9. 参考源 alpha.3 增量（迭代三）**

> 同步基线：参考源 `4b399c39a6`（`dsh-v0.2.3-alpha.2`）至 `841f76d3c5`（`dsh-v0.2.3-alpha.3`，2026-11-28），共 1150 个提交。同步日期：2026-12-02。
> 状态：本轮无表变更增量已实施并完成聚焦/Session 级验收；§9.2–§9.5 逐项标明最终语义，§9.1 存储专项及各节延期项不计入完成范围。既有“不新增 Maven 模块、第三方依赖和数据库表”的边界不变。

## **9.1 Session SQLite 存储与生命周期**

对应提交：`cbc6457226`、`9d2a72ff0f`、`febabea5cf`；升级指南：`sqlite-event-rows`。

**Java 已满足**：`SqliteSessionEventStore` 与 `harness_session_event_log` 已按每事件一行保存，序号、类型和时间为独立列，不存在 `frameEvents` 帧布局迁移问题。

**本轮延期，留待存储专项评审**：

1. **派生视图与版本迁移**：上游为模型调用、工具调用和上下文压缩增加派生表，并把 schema 从 1 升至 3；Java 须先评估现有表与查询是否确有需要，不得直接照搬上游 DDL 或把 `user_version=3` 当作 Java 目标。
2. **冷归档与压缩**：上游默认 `coldAfterDays=30`，`0` 表示全部内联，并支持按需存储压缩；Java 若采纳，须明确归档、恢复竞态和压缩期间读写规则。
3. **损坏恢复**：`recovery=replace` 仅针对不可读数据库，原文件移动到 `<name>.unreadable-<时间戳>` 后新建空库，不删除原字节；`recovery=report` 保持拒绝打开。
4. **锁库保护**：锁表示仍有活跃写者，超过 busy 超时后统一以 `SESSION_STORAGE_LOCKED` 失败，任何平台都不得替换锁库。
5. **迁移安全**：迁移前停止相关进程并备份 SQLite 主文件及 WAL/SHM；升级失败须保持原文件不变，回退只能使用备份。

以下验收留待存储专项，不属于本轮完成结论：[停进程备份后迁移] → [可升级并按备份回滚]；[坏帧/坏库] → [按 recovery 规则处理且不丢原字节]；[另一进程持锁] → [`SESSION_STORAGE_LOCKED` 且文件未移动]；[冷归档与压缩] → [事件可恢复、派生视图不丢]。

## **9.2 工具命名、FS 默认开关与参数错误**

对应提交：`284670f1eb`、`e0c79d0cd1`、`50669559f5`。

1. **Document 工具改名（已实施）**：模型可见名称由 `office_render` / `office_convert` / `office_recalculate` 改为 `document_render` / `document_convert` / `document_recalculate`；参数、结果、OfficeKit 端口、错误码和 `office` 技能激活语义不变。Java 包名与 `Office*` 类名保持不变，不双注册旧工具别名。仓库不存在生产 `tool-office` 配置行，因此未新增无实际消费者的 `tool-document` 键。
   - 历史 Session 中的 `office_*` 调用与结果仍可由事件存储和 `SessionLog.deriveMessages()` 原样读取；回放只重建消息，不重新 dispatch 工具。
2. **`apply_patch`（已实施）**：新增 `apply_patch` 多文件补丁工具，支持 `*** Add File` / `*** Update File`（含 `*** Move to`）/ `*** Delete File`、`@@` 锚点与 `*** End of File`；预检阶段校验全部片段与目标状态，任一失败则整体拒绝且不写盘；提交阶段按补丁顺序执行，首个失败即停止且不自动回滚。开关满足 `applyPatch = 显式值 ?: edit`，`edit=false` 且未显式开启 `applyPatch` 的 minimal 组合不暴露 `fs_edit` 与 `apply_patch`；写入与删除仍受工作区与 `.git` 边界约束。
3. **非法工具参数（已实施）**：DeepSeek/Anthropic 在完整工具块结束时校验 arguments；非法 JSON、数组、`null` 和标量均以 `INVALID_TOOL_ARGUMENTS` 形成 LLM 参数错误，不再归为 `MALFORMED_RESPONSE`，也不进入 `ToolCallExecutor`。多个非法调用保留首个错误，Provider 原生错误、`MaxTokens`、SSE `MALFORMED_RESPONSE` 与 `CONTENT_REFUSED` 的既有优先级不变。
   - 合法 JSON object 缺字段或不符合具体工具约束时仍返回 `ToolArgsError/INVALID_ARGS`，不触发 LLM 参数重试。
   - 默认 normal 重试策略包含 `INVALID_TOOL_ARGUMENTS`，显式 `retryableCodes` 保持原列表；失败尝试的工具 chunk 不泄漏，重试不重复已发布正文。

Acceptance criteria：[新会话激活 office 技能] → [仅暴露三个 `document_*` 工具]；[读取旧 `office_*` 事件] → [调用与结果原样保留且不重新执行]；[完整参数不是 object] → [`INVALID_TOOL_ARGUMENTS` 且按策略安全重试]；[合法 object 缺字段] → [`INVALID_ARGS` 且不误入 LLM 重试]。

## **9.3 恢复可靠性**

对应提交：`da3ba0f245`、`02282f5d8d`；升级指南：`headless-session-preset`。

1. **Inbox claim 恢复（已实施）**：复用 `agent/inbox/spliced`、`step/start`、`turn/end` 投影 pending/interrupted claim，不新增事件类型或表。未结算 claim 在异常、取消、压缩失败和步数限制等出口按消息 ID 幂等归还并保持原顺序，随后写入 `turn/end`；显式 `clear()` 的消息不得复活。
2. **fork 隔离（已实施）**：resume 只处理 `SessionHeader.seedLength` 后的 live suffix，为悬空 turn 幂等补 Interrupted closer 后恢复 claim；fork 不为父 Session 合成 closer，父 claim 不复活，子 live claim 可恢复。
3. **持久化屏障（已实施）**：`step/start` 与 claimed `user/message` 同批追加，首个模型请求前及失败归还收尾后等待此前事件写入完成。普通 assistant chunk 仍异步写入；屏障失败阻止后续模型/工具副作用。验收边界仅为已提交事件批次，不包含坏帧、物理坏库或锁库恢复。
4. **模型切换压力检查（延期）**：Java 当前没有与上游同构的模型切换压力检查，本轮未伪造 pre-step 迁移；既有 claim 通知位于首个 checkpoint/模型上下文快照之前。
5. **Headless preset 恢复（延期）**：按 Session ID 经 agent preset 注册表恢复及关闭轮次状态释放留待独立专项。

Acceptance criteria：[claim 后中断并恢复] → [输入仅恢复一次]；[恢复崩溃父 Session 的 fork] → [父 claim 不复活]；[step 前失败] → [归还先于 `turn/end` 且持久化屏障完成后停止]；[显式 clear] → [输入不归还]。

## **9.4 Subagent 模型配置**

对应提交：`04a735f556`、`315d12af70`。

1. **运行期解析（已实施）**：不把模型选择持久化到 descriptor；共享 `SubagentModelResolver` 每次委派实时读取 HostSettings 当前默认模型。
2. **路由优先级（已实施）**：显式模型路由 > 默认 Subagent 模型 > 父 `AgentOptions`；无父配置且无 resolver 时保留 `SpawnInProcessProvider.defaultOptionsSupplier` 回退。仅设置 `reasoning_effort` 时也先解析默认 Subagent 模型。
3. **显式路由（已实施）**：进程内工具暴露可选 `provider`、`model`、`reasoning_effort`；`provider` 与 `model` 必须同时提供，并经 `IModelSettingQueryService.queryAll()` 精确匹配唯一 enabled 路由。不完整、未知、禁用或歧义路由在 provider 启动前返回 `INVALID_ARGS`。选中后重建 channel/provider/model/baseUrl/apiKey/protocol，不复用父凭据；未显式给 effort 时清空继承 effort。
4. **边界**：`ReactLoopAgent` 将 `options.reasoningEffort()` 传入模型请求；默认路由不出现在系统提示中。进程外 Claude/Codex/ACP 不暴露或接受新参数，Plugins 设置页不纳入 Java 服务端任务。

Acceptance criteria：[运行时切换 HostSettings] → [下一次进程内委派使用新默认模型]；[显式覆盖] → [使用目标路由完整凭据]；[错误/歧义路由] → [参数错误且子 Agent 未启动]；[仅 effort] → [默认模型与规范化 effort 同时生效]。

## **9.5 SDK / MCP 条件对齐**

对应提交：`2501b2c24b`、`720075b06e`。仅在 Java 对外协议确有对应字段时纳入：

1. **`mcpStartupTimeoutMs`（延期）**：Java SDK server 当前没有对应的 initialize 处理链与首次连接等待集合，单独增加字段不会形成真实能力，本轮不实施。
2. **独立 server 配置行（已固化现有形态）**：Java 继续使用 `harness.extensions.mcp.servers` 的 `List<McpServer>` 独立配置行，不增加平行 `servers` 字典或合并层。按列表顺序逐个连接；同名替换先回收旧工具与 client；工厂、连接或工具注册失败记录错误且不影响后续 server，部分注册失败回滚已注册工具并断开 client；应用关闭统一 `disconnectAll` 回收工具和连接。

Acceptance criteria：[多 server 含部分失败] → [顺序调用且其余 server 正常注册]；[同名替换] → [旧工具不可见且旧 client 已断开]；[注册中途失败] → [无残留工具或连接状态]；[ContextClosedEvent] → [全部工具 disposer 与 client 回收]。

## **9.6 专项评估与暂不纳入**

1. **根工具注册表**：`tool-registry-roots` 将执行器改为根注册表并引入 `INVALID_TOOL_COMPOSITION`、`TOOL_REGISTRY_UNAVAILABLE`。Java 虽有 `ToolRegistry`，但接口与 Cordis 根/作用域模型不同，须专项设计，不做包名和 API 的机械替换。
2. **time-context 记录**：上游为持久化的 `source.kind=time-context` 用户消息增加 `<system-reminder>` 外框；Java 当前由 `TimeContextInjector` 注入系统提示，无对应持久化记录，不直接迁移。未来若持久化该消息，读取方按 `source.kind` 识别并兼容旧记录。
3. **workspace-changes**：Java 未实现对应改动快照组件，`timeoutMs 30000→3000` 暂不纳入。
4. **后续独立提案**：侧会话、云 ASR/TTS、实验 IM 涉及权限、隐私、计费或独立产品面，不标记为已同步。
5. **继续排除**：Client/Desktop/Forge/React iframe、原生 CUA、Node bundle、纯版本/锁文件/生成快照、CI、test-only 与无行为重构。

---

## **9.7 参考源 alpha.4 采纳项**

对应上游 `dsh-v0.2.3-alpha.3`→`dsh-v0.2.3-alpha.4`（`da0d984253`）。本版只采纳 4 项行为级净增量，均为无表变更、无新模块/依赖的对齐：

1. **Session fork inclusive seq（已实施）**：`SessionForkService.fork(parentSessionId, inclusiveSeq, forkSessionId, cwd, agentPreset)` 按事件序号 ≤ inclusiveSeq 读取父前缀（包含边界）；既有列表参数重载保留。边界：seq ≤ 0 或空父会话得到空前缀；seq 超过最大序号按实际最大截取，不抛错；`parentPrefixLen` 即包含序号长度，不改表结构。
2. **工具 environmentMode 声明（已实施）**：`ToolEnvironmentSupport { BOUND, EXPLICIT, INDEPENDENT }` 与 `ToolDefinition.environmentMode()` 默认 INDEPENDENT；触本机文件/进程/桌面的内置工具显式声明 BOUND（fs*/shell/lsp/terminal/cua/job_run/job_kill/document_* 等）。纯元数据：注册、执行与模型可见 Schema 零变化。
3. **压缩交接约束保留（已实施）**：`BasicCompactionEngine.compactNow()` 摘要提示收紧为要点式，未决工具调用、续跑锚点、上下文边界与未决问题约束逐条保留。
4. **工具声明原型名防护（已实施）**：会话请求头工具声明反序列化/回放统一跳过 `__proto__`/`constructor`/`prototype` 键并记录审计日志；工具目录解析同时跳过原型危险名称，避免声明污染导出/回放链路。

Acceptance criteria：[inclusiveSeq=2 且父事件 seq=1/2/3] → [fork 前缀含 seq=1/2]；[seq=0 或越界] → [空前缀 / 按实际最大截取]；[注册表内工具] → [BOUND 显式声明或默认 INDEPENDENT 且 Schema 形状不变]；[含原型键的历史声明] → [跳过该声明并写入审计日志]。

---

## 附：v0.2.3 能力清单与版本范围汇总

| 序号 | 能力领域 | 归属环节 | 说明 |
| --- | --- | --- | --- |
| 1 | 移动设备访问开关 | §5.1 | 默认关闭、显式开启、关闭清空配对码 |
| 2 | 设备配对码与配对 | §5.2 | 6 位一次性码（600s）、限流、指纹唯一、签发凭据 |
| 3 | 设备凭据管理 | §5.3 | 列表（不含 token）、吊销、轮换即失效 |
| 4 | 设备级 Token 鉴权 | §5.4 | `devt_` 统一拦截、摘要比对、吊销即 401 |
| 5 | 微信小程序登录 | §5.5 | jscode2session、`mini_` 会话（2h）、未配置 50300 |
| 6 | 版本发布与工程治理 | §5.6 | pom 统一 0.2.3、CHANGELOG、四件套归档 |
| 7 | AI 可发现性文档 | §5.7 | `llms.txt`、`AGENTS.md`、ai-discoverability.md |
| 8 | 统一错误码与 HarnessError | §8.1 | 真实错误码落结果、Shell/FS/Web/Terminal 分类码 |
| 9 | Subagent 名称寻址 | §8.2 | 名称/路径寻址、catalog v3、中断默认关闭 |
| 10 | Office 能力工具化 | §8.3 / §9.2 | 当前为 `document_render`/`document_convert`/`document_recalculate`；旧 `office_*` 仅用于历史事件 |
| 11 | Web 计费与凭据来源 | §8.4 | `searchBilling`/`fetchBilling`、有序凭据 |
| 12 | Worktree 归档清理 | §8.5 | `plugin:worktree/created`、干净树清理、分支保留 |
| 13 | 运行时上下文提醒 | §8.6 | `<system-reminder>` 包装、快照/清空语义 |
| 14 | Plugin Bundle 更新语义 | §8.7 | `BundleInfo.update`、`unexpected-package` |
| 15 | DeepSeek 文件上传超时 | §8.8 | 默认 20s、超时内联降级 |
| 16 | WebServer 默认鉴权 | §8.9 | 默认 required、显式 anonymous |
| 17 | 会话状态与事件写入 | §8.10 | 阅读记录、`completionFailed`、批量 append |
| 18 | CUA / PTC 部分对齐 | §8.11–§8.12 | 无 preset Agent 的 `cua_run_code`、`inspect` 输出 |
| 19 | 会话 fork/压缩摘要/冷会话查询 | §8.14 | 父前缀、摘要由事件投影、移除 `inspectSession`、时区上报 |
| 20 | Subagent 运行期契约 | §8.15 | 初始任务为 agent-message、模型选择实时读取、`list_agents` 容量对象 |
| 21 | 工作树与写入边界 | §8.16 | 移除 `create_worktree`/`working_directory`、写入边界跟随 Session 目录 |
| 22 | PTC 与 MCP 输入输出 | §8.17 | 输出截断不断执行、MCP 图片以 Image 值传递 |
| 23 | DeepSeek 认证/拒答/文件策略 | §8.18 | 认证提供方、`CONTENT_REFUSED`、上传策略与图片上限 |
| 24 | 技能、推荐与 Action 卡片 | §8.19 | Office 单技能、upstream-skills 行、推荐 bundle 退役、action-card 块 |
| 25 | 系统提示与上下文章节 | §8.20 | 章节累计与来源通知合并 |
| 26 | 连接器插件与账号套件 | §8.21 | 账号契约/状态机/加密缓存、feishu/wecom/dingtalk Provider、插件注册桥 |
| 27 | Session 存储与生命周期 | §9.1 | 事件行存储已满足；派生视图、冷归档、恢复与锁库保护待评审 |
| 28 | Document 工具与参数错误 | §9.2 | `document_*`、历史事件兼容、`INVALID_TOOL_ARGUMENTS` 与 `apply_patch` 已实施 |
| 29 | 恢复可靠性 | §9.3 | inbox claim、fork 与持久化屏障已实施；模型切换压力检查、headless preset 延期 |
| 30 | Subagent 模型配置 | §9.4 | 进程内实时默认模型、显式路由与 effort 已实施；进程外覆盖不纳入 |
| 31 | SDK / MCP 增量 | §9.5 | 独立 server 列表与生命周期已固化；`mcpStartupTimeoutMs` 延期 |
| 32 | 根注册表与 time-context | §9.6 | 专项评估，不做机械移植 |
| 33 | alpha.4 增量采纳 | §9.7 | fork inclusive seq、environmentMode、交接约束、原型名防护 |
| 34 | Notion/Linear 能力补齐 | §10 | OAuth token 刷新 + hosted MCP 工具注册进共享工具目录 |

> **参考源对齐基线**：迭代二实现对应 `dsh-v0.2.3-alpha.2`；§8.1–§8.12 覆盖至 `v0.2.2-rc.2`，§8.13–§8.21 覆盖 `v0.2.2-rc.3`~`v0.2.3-alpha.2`。迭代三已同步 `dsh-v0.2.3-alpha.3`（`841f76d3c5`），迭代四已同步 `dsh-v0.2.3-alpha.4`（`da0d984253`）；§9 中标注“已实施/已固化”的项目属于本轮验收结论；存储专项、headless preset、模型切换压力检查、根注册表与 MCP 启动等待等延期项不改变其未完成状态。
>
> **与 v0.2.2 修订记录的关系**：v0.2.2 修订期曾下线移动设备配对（原 `DevicePairRequest`/`DevicePairResult` 命名、`InMemoryDeviceRepository`、无开关控制）；v0.2.3 重构回归后 DTO 统一 `*DTO` 后缀、聚合建模（`DeviceCredentialAggregate`）、新增移动访问开关与单元测试。

## 10. Notion / Linear 连接器能力补齐（2026-12-12）

### 10.1 Business Rules

1. Notion/Linear 账号授权后必须支持以 `refresh_token` 续期；无 refreshToken 时明确返回 `REFRESH_UNSUPPORTED`，不得伪造成功状态或泄漏第三方原始错误。
2. 已连接账号的工具能力由 hosted MCP server 提供，工具以 `mcp__notion__*` / `mcp__linear__*` 注册进共享 `ToolRegistry`；账号断开或刷新失败时撤销对应工具。
3. OAuth 令牌只作为 `Authorization: Bearer` 请求头传给 MCP 客户端，不进入状态 DTO、日志或 SSE 事件。
4. 状态持久化、移动端与多实例共享属延期项，本版保持进程内。

### 10.2 Acceptance Criteria

1. [刷新] Provider 拥有 refreshToken 时成功换新令牌与过期时间，轮换后 refreshToken 写回；无 refreshToken 返回明确错误码；HTTP 失败映射为可诊断错误。
2. [工具] Notion/Linear 账号变为 CONNECTED 后，共享工具目录出现对应 `mcp__*` 工具；DISCONNECTED 后工具被撤销；无令牌不注册。
3. [隔离] 监听器异常或 MCP 连接失败不影响账号 connect/completeAuthorization/disconnect 的状态结果；令牌不出现在对外 DTO 与日志。
4. [回归] 全量 `mvn clean package` 通过，新增单测覆盖刷新与桥接。
