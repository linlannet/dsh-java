# 技术设计：dsh-java 0.2.2 下游工程版本联动升级

> 文档类型：技术设计（Design / HLD）
> 关联需求：`.codeartsdoer/specs/version_linkage/spec.md`
> 关联主工程版本：dsh-java 0.2.1 → 0.2.2
> 说明：本文档描述"如何实现"版本联动升级判定与执行，仅给出架构、契约、改动点与验收方案，不含具体业务代码。

---

# 一、需求与存量功能关系分析

本章节基于仓库实际扫描（`/Users/mac/Workspace/linlannet`）核验 spec.md 的结论。核验发现 **2 处需修正项**，已在表格后标注。

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
|---------|---------|---------|--------|
| 主工程版本基线（0.2.2） | dsh-java 顶层版本声明已为 0.2.2 | `dsh-java/pom.xml:6` | 100% |
| 契约包无变更判定依据 | CHANGELOG 明示 `dsh-java-types` 本版本无变更 | `dsh-java/CHANGELOG.md`（0.2.2 段） | 100% |
| 依赖边识别（坐标依赖） | plugins 4 个 plugin 子模块声明 `dsh-java-types` 依赖 | `dsh-java-plugins/*/*-plugin/pom.xml:46~48` | 100% |
| 依赖边识别（坐标依赖） | ontology 3 个模块声明 `dsh-java-types` 依赖 | `dsh-java-ontology/dsh-onto-base/pom.xml:44`、`dsh-onto-plugin/pom.xml:37`、`dsh-ontolab-siis/dsh-ontolab-siis-plugin/pom.xml:37` | 100% |
| 依赖边识别（构件内嵌） | desktop 内嵌主程序 JAR 且 copy 脚本已硬编码 0.2.2 | `../../../dsh-desktop`、`resources/agent/dsh-java-app.jar` | 75% |
| 依赖边识别（构件内嵌） | release 通过"取版本号最大"动态收集构件，无硬编码 | `dsh-java-release/package.sh`（`find_jar`/`sort\|tail -1`） | 75% |
| 契约引用（HTTP/SSE + 夹具） | desktop 契约测试按版本目录消费 canonical fixtures | `../../../dsh-desktop` | 100% |
| 契约引用（HTTP/SSE + 夹具） | mobile 契约测试内嵌镜像夹具 | `dsh-mobile/shared/src/commonTest/.../DshContractTest.kt:16` | 50% |
| 契约包发布基线 | 中央仓库发布插件已配置 | `dsh-java/pom.xml:187`（central-publishing-maven-plugin） | 100% |

### 1.1.2 需要扩展的功能

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
|---------|---------|---------|---------|
| 内嵌构件版本一致性 | desktop copy 脚本已引用 0.2.2，但版本声明仍为 0.2.1 | 输入：声明版本 0.2.1 vs 实际构件 0.2.2；边界：App.tsx 构建标识仍为 `20261015-0.2.1-alpha.3` | 统一 4 个声明载体 + 内嵌 JAR 至 0.2.2（见 2.1.3） |
| 发布包数据库副本同步 | release 内置 `db/dsh_java.sql` 副本仅 24 张表，缺 0.2.2 新增 `feishu_bot` | 主工程 schema 已达 31 张表 | **新增改动点**：按"下游存在主工程副本"规则纳入可选同步项（见 2.1.3、2.4） |
| 契约夹具版本化引用 | mobile 注释仍指旧路径 `docs/spec/contract/fixtures`，主工程已改为 `docs/spec/0.2.2/contract/fixtures` | 目录结构已版本化，新增 `feishu-bots.json` | 修正引用路径并评估是否同步新增夹具（见 2.4.6/2.4.7） |
| 版本声明一致性校验 | 各工程 CHANGELOG 版本位与 pom 存在偏差（ontology CHANGELOG 为 `0.2.1-2`，pom 为 `0.2.1`） | 多版本声明冲突场景 | 纳入一致性校验与"待统一"登记（见 2.1.3） |

### 1.1.3 需要新增的功能或接口

**A. 联动升级判定与执行能力（本组件核心能力，存量无实现）**

| 功能点 | 输入 | 输出 | 核心逻辑 | 依赖模块 |
|--------|------|------|---------|---------|
| 依赖边全量枚举 | 仓库根目录各工程 | 依赖边清单（工程/类型/坐标/版本） | 扫描所有 pom/json/toml 及内嵌构件 | 无（本地扫描） |
| 契约包变更核验 | 主工程 `dsh-java-types` 两版本源码/CHANGELOG | 是否有接口变更 | 以源码差异为准，不依赖日志结论 | dsh-java |
| 影响结论判定 | 版本位 + 契约包变更 + 依赖边类型 | 破坏性/兼容/无关 | 补丁位且契约包无变更 → 兼容；内嵌构件 → 破坏性 | 无 |
| 升级工单生成 | 影响结论 | 工程/文件类型/路径/数量/风险 | 范围最小化 + 逐项明确 | 无 |
| 一致性校验 | 各工程声明载体 | 一致性报告 | 红线校验 + 浮动版本禁止 | 无 |

**B. 各工程升级执行项**

| 工程 | 新增/扩展项 | 说明 |
|------|-----------|------|
| dsh-java-plugins | CHANGELOG 0.2.2 条目；版本对齐 | 存量已有 0.2.1 对齐记录可复用格式 |
| dsh-java-ontology | CHANGELOG 0.2.2 条目；版本对齐 | 同上，需同时修正 CHANGELOG 版本位偏差 |
| dsh-desktop | 版本声明统一 + 内嵌 JAR 重打包 + CHANGELOG | 需新增"声明-构件一致性"校验脚本 |
| dsh-java-release | CHANGELOG 条目 + dist 重建 + db 副本同步 | 需新增副本同步判定 |
| dsh-mobile | 契约夹具引用路径修正 + 回归验证 | 需新增夹具版本化引用策略 |

## 1.2 存量功能详细分析

### 1.2.1 契约包（`dsh-java-types`）依赖契约

- **接口契约**：下游以 `<dependency>` 声明 `net.linlan.dsh:dsh-java-types:<version>`，`<scope>provided</scope>`（运行期由宿主提供）。
- **业务规则**：0.2.1/0.2.2 两版本 CHANGELOG 均标注"本版本无变更"，源码与公开接口未变动 → 二进制兼容。
- **扩展点**：无接口级扩展点；下游插件通过 SPI 接口实现扩展（由契约包定义）。
- **约束**：不得使用 `LATEST`/`RELEASE`/版本区间等浮动版本（spec §4.2.2）；坐标依赖必须显式声明版本。

### 1.2.2 内嵌构件依赖（desktop）

- **接口契约**：非代码依赖，而是产物级"文件内嵌"——`resources/agent/dsh-java-app.jar` 与主工程 `dsh-java-app-*-exec.jar` 一一对应。
- **业务规则**：`package.json` 的 `agent:copy` 已引用 `dsh-java-app-0.2.2-exec.jar`，内嵌 JAR（82809167 字节）与主工程 0.2.2 产物哈希一致 → 构件已联动，但版本声明滞后。
- **扩展点**：`package.json` 的 `scripts.agent:verify` 已存在文件存在性校验钩子，可扩展为"哈希一致性"校验。
- **约束**：内嵌 JAR 必须来源于主工程对应版本构建产物（spec §4.3.2），不允许滞后。

### 1.2.3 内嵌构件依赖（release）

- **接口契约**：`package.sh` 从 `../dsh-java`、`../dsh-java-plugins` 的 `target` 目录收集构件，按"版本号最大"规则挑选（`find_jar` 内 `sort | tail -1`）。
- **业务规则**：无版本硬编码，天然选取最新构建 → 0.2.2 构建立即可打包 0.2.2 产物。
- **扩展点**：`--build` 参数已支持先构建再打包。
- **约束**：`db/dsh_java.sql` 为内置数据库初始化副本，属"下游存在主工程副本"，需按 spec §5.3.3 判定是否同步。

### 1.2.4 契约引用（mobile / desktop）

- **接口契约**：REST + SSE 直连主工程；契约以 `contractVersion` 字段标识，夹具位于 `dsh-java/docs/spec/<version>/contract/fixtures/*.json`。
- **业务规则**：desktop 契约测试同时读取 `0.2.2/` 与 legacy 路径（`contract.test.ts:18~19`）；mobile 为 KMP `commonTest`，因无通用文件 IO 采用**内嵌镜像**（`DshContractTest.kt:16`）。
- **扩展点**：夹具目录已按版本号组织，新增版本只需新增目录。
- **约束**：契约升级（`contractVersion` 变更）时必须人工同步 mobile 内嵌镜像，属"易遗漏点"。

> **核验修正记录（与 spec.md 对照）**
> 1. **spec §7 改动数量偏差**：spec 称 ontology"含版本号/依赖坐标的声明共 25 处"，实测 `dsh-java-ontology` 中 `<version>0.2.1</version>` 仅 **14 处**（11 个 pom：顶层 2 处自身版本 + 9 个子模块 parent 版本 + 3 处 `dsh-java-types` 依赖版本）。本设计以实测 **14 处**为准。
> 2. **spec §8.5 副本同步对象已确认存在**：`dsh-java-release/db/dsh_java.sql` 为真实存在的主工程数据库副本（24 张表，不含 `feishu_bot`），spec §8.5 提出的"初始化 SQL 副本同步"确有落点，本设计将其列为 release 的可选同步改动项。

---

# 二、增量设计方案

## 2.1 实现模型

### 2.1.1 上下文视图

本组件（版本联动升级引擎）不引入新的运行期服务，定位为**发布维护者驱动的离线判定与编排工具链**，其外部交互如下：

```plantuml
@startuml
skinparam componentStyle rectangle

actor "发布维护者" as RM
actor "下游工程维护者" as DM

component "版本联动升级引擎\n(离线工具链)" as SYS {
}

component "dsh-java 主工程\n(0.2.2 / 契约包/exec JAR)" as MAIN
component "dsh-java-plugins (0.2.1)" as PLG
component "dsh-java-ontology (0.2.1)" as ONT
component "dsh-desktop (0.2.1)" as DSK
component "dsh-mobile" as MOB
component "dsh-java-release (0.2.1)" as REL

cloud "Maven Central" as MC
cloud "GitHub Releases" as GH

RM --> SYS : 提交版本变更(0.2.1→0.2.2)\n[手动, 每次发布]
SYS --> MAIN : 读取版本/CHANGELOG/契约源码差异\n[文件级只读]
SYS --> PLG : 扫描 pom 坐标依赖\n[文件级只读]
SYS --> ONT : 扫描 pom 坐标依赖\n[文件级只读]
SYS --> DSK : 扫描 package.json/Cargo.toml/tauri.conf.json + 内嵌 JAR\n[文件级只读]
SYS --> MOB : 扫描契约夹具引用\n[文件级只读]
SYS --> REL : 扫描打包脚本收集规则 + db 副本\n[文件级只读]
SYS --> RM : 受影响清单 + 升级工单\n[交付物]
RM --> DM : 下发工单\n[异步]
DM --> PLG : 改 pom 版本/CHANGELOG\n[手动]
DM --> ONT : 改 pom 版本/CHANGELOG\n[手动]
DM --> DSK : 改声明 + 重打包内嵌 JAR\n[手动]
DM --> REL : 重建 dist + 同步副本\n[手动]
DM --> MOB : 回归契约测试\n[手动]
SYS --> MAIN : 一致性校验(声明 vs 构件哈希)\n[校验]
MAIN --> MC : 发布契约包/插件瘦 JAR 0.2.2\n[mvn deploy]
DM --> GH : 发布桌面/移动端产物\n[手动]

@enduml
```

通信协议说明：本组件与各工程间均为**文件系统级只读扫描**（无网络协议）；与 Maven Central 的交互为 `mvn deploy`（HTTPS + GPG 签名）；桌面/移动产物经 GitHub Releases 分发（HTTPS）。

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
skinparam componentStyle rectangle

package "版本联动升级引擎" {
  [依赖边扫描器\nDependencyEdgeScanner] as SCAN
  [契约包变更核验器\nContractVerifier] as VERIFY
  [影响判定器\nImpactDecider] as DECIDE
  [工单生成器\nTicketGenerator] as TICKET
  [一致性校验器\nConsistencyChecker] as CHECK
  [发布编排器\nReleaseOrchestrator] as ORCH
}

database "工程元数据\n(扫描缓存/声明清单)" as META

SCAN --> META : 写入依赖边清单
VERIFY --> META : 写入契约变更结论
DECIDE --> META : 读取依赖边 + 契约结论
DECIDE --> META : 写入影响结论
TICKET --> META : 读取影响结论\n生成改动项
CHECK --> META : 读取声明清单\n校验红线
ORCH --> CHECK : 发布前强制校验
ORCH --> META : 读取工单状态

note right of SCAN
  扫描 5 类载体:
  pom / package.json
  / Cargo.toml / tauri.conf.json
  / 内嵌构件 / 契约夹具
end note

note right of CHECK
  红线校验:
  1) 版本一致性
  2) 禁止浮动版本
  3) 内嵌 JAR 哈希一致
end note
@enduml
```

**模块职责**

| 组件 | 职责 | 依赖关系 |
|------|------|---------|
| DependencyEdgeScanner | 枚举仓库根目录下各工程，识别坐标依赖/构件内嵌/契约引用三类依赖边 | 无外部依赖，只读文件 |
| ContractVerifier | 核验 `dsh-java-types` 两版本源码/公开接口差异 | 只读主工程 |
| ImpactDecider | 依据版本位 + 契约变更 + 依赖边类型输出"破坏性/兼容/无关" | 依赖 SCAN、VERIFY |
| TicketGenerator | 按范围最小化生成升级工单（工程/文件类型/路径/数量/风险） | 依赖 DECIDE |
| ConsistencyChecker | 校验版本一致性红线、浮动版本禁止、内嵌 JAR 哈希一致 | 依赖 META |
| ReleaseOrchestrator | 编排发布顺序（契约包 → 插件瘦 JAR → 桌面/移动产物），发布前强制校验 | 依赖 CHECK |

**配置项**

| 配置项 | 默认值 | 取值策略 |
|--------|--------|---------|
| `upgrade.baseline` | `0.2.2` | 每次发布由发布维护者指定 |
| `contract.artifact` | `net.linlan.dsh:dsh-java-types` | 唯一被下游坐标依赖的产物，固定 |
| `roots` | `dsh-java-plugins` 等 5 个衍生工程目录 | 仓库根目录扫描，排除 `dsh-ontology` |
| `embedded.jar.source` | `dsh-java/dsh-java-app/target/dsh-java-app-{ver}-exec.jar` | 桌面内嵌 JAR 唯一合法来源 |
| `publish.channels` | `maven-central,github-releases` | 见 2.1.3 发布渠道矩阵 |
| `db.sync.enabled` | `false` | release 数据库副本同步开关（见 2.4.5） |

> 组件仅显示接口，依赖调用频率：SCAN/VERIFY 为一次性全量扫描（每版本 1 次），CHECK 每次发布前执行，ORCH 按发布次序串行执行。

### 2.1.3 实现设计文档

#### （1）联动升级主流程

```plantuml
@startuml
start
:提交版本变更(0.2.1 → 0.2.2);
:全量枚举依赖边(5 个衍生工程);
if (存在依赖边?) then (否)
  :判定"无关", 移出升级清单;
  stop
else (是)
endif
:核验契约包 dsh-java-types 是否变更;
note right
  以源码差异为准,
  不依赖 CHANGELOG 结论
end note
:判定版本位(补丁位);
:输出逐工程影响结论;
if (依赖边 = 构件内嵌?) then (是)
  :升级建议 = 必须升级;
else (坐标依赖/契约引用)
  :升级建议 = 建议升级(版本对齐);
endif
:生成升级工单(工程/文件/数量/风险);
:各工程调整声明并构建;
if (构建通过?) then (否)
  :中止该工程发布,
  回退至升级前版本声明;
  stop
else (是)
endif
:发布顺序编排;
note right
  1) 契约包 0.2.2
  2) 插件瘦 JAR 0.2.2
  3) 桌面/移动产物
end note
:一致性校验(声明 vs 构件哈希);
if (校验通过?) then (否)
  :阻断发布, 输出不一致明细;
  stop
else (是)
endif
:发布完成, 更新工单状态;
stop
@enduml
```

#### （2）各模块升级的具体步骤与改动点

**① dsh-java-plugins（坐标依赖，建议升级 · 版本对齐）**

| 改动项 | 文件类型 | 路径 | 数量 | 说明 |
|--------|---------|------|------|------|
| 依赖坐标版本 | maven pom | 4 个 `*-plugin/pom.xml` 的 `<version>`（`dsh-java-types` 依赖） | 4 处 | `0.2.1` → `0.2.2`，保持 `scope=provided` |
| 工程版本声明 | maven pom | 顶层 + 4 聚合模块 + 4 plugin 子模块 + 4 app 子模块的 parent/自身 `<version>` | 13 处 | `0.2.1` → `0.2.2`（顶层 `pom.xml:8` 等） |
| CHANGELOG | markdown | `dsh-java-plugins/CHANGELOG.md` | 1 个 | 新增 "0.2.2 与 dsh-java 对齐" 条目 |

合计：13 个 pom / **17 处**版本声明 + 1 个 CHANGELOG。
执行方式：Maven 生态建议用 `mvn versions:set -DnewVersion=0.2.2` 统一顶层及子模块版本，再用 `versions:use-dep-version` 定向更新 `dsh-java-types` 依赖，避免手工遗漏。

**② dsh-java-ontology（坐标依赖，建议升级 · 版本对齐）**

| 改动项 | 文件类型 | 路径 | 数量 | 说明 |
|--------|---------|------|------|------|
| 依赖坐标版本 | maven pom | `dsh-onto-base/pom.xml:45`、`dsh-onto-plugin/pom.xml:38`、`dsh-ontolab-siis/dsh-ontolab-siis-plugin/pom.xml:38` | 3 处 | `0.2.1` → `0.2.2`，保持 `provided` |
| 工程版本声明 | maven pom | 顶层 + dsh-ontolab-siis 顶层 + 9 个子模块 parent/自身 `<version>` | 11 处 | `0.2.1` → `0.2.2` |
| CHANGELOG | markdown | `dsh-java-ontology/CHANGELOG.md` | 1 个 | 新增 0.2.2 条目；**同时修正**版本位偏差（当前为 `0.2.1-2`，需与 pom 对齐） |

合计：11 个 pom / **14 处**版本声明（**实测修正**，spec §7 的"25 处"为高估）+ 1 个 CHANGELOG。

**③ dsh-desktop（构件内嵌，必须升级 · 声明-构件统一）**

| 改动项 | 文件类型 | 路径 | 数量 | 说明 |
|--------|---------|------|------|------|
| 版本声明 | package.json | `../../../dsh-desktop` | 1 处 | `0.2.1` → `0.2.2` |
| 版本声明 | Cargo.toml | `../../../dsh-desktop` | 1 处 | `0.2.1` → `0.2.2` |
| 版本声明 | tauri.conf.json | `../../../dsh-desktop` | 1 处 | `0.2.1` → `0.2.2` |
| 构建标识 | tsx | `../../../dsh-desktop` | 1 处 | `UI_BUILD_ID` 更新为 0.2.2 构建标识 |
| 默认版本常量 | tsx | `../../../dsh-desktop` | 1 处 | `useState("0.2.1")` → `"0.2.2"` |
| CHANGELOG | markdown | `../../../dsh-desktop` | 1 个 | 新增 0.2.2 条目 |
| 内嵌 JAR | binary | `../../../dsh-desktop` | 1 个 | 与主工程 0.2.2 exec JAR 哈希比对，不一致则重新 `agent:copy` |

合计：**7 类文件**（与 spec §7 一致）。执行顺序：先更新声明 → 重新执行 `agent:copy` 拉取 0.2.2 exec JAR → 哈希校验 → Tauri 重新打包。
> 注：`package.json:13` 的 `agent:copy` 已硬编码 0.2.2 路径，属"已部分完成联动"，需确保构建产物可获取。

**④ dsh-java-release（构件内嵌，建议升级 · 重新打包）**

| 改动项 | 文件类型 | 路径 | 数量 | 说明 |
|--------|---------|------|------|------|
| CHANGELOG | markdown | `dsh-java-release/CHANGELOG.md` | 1 个 | 新增 0.2.2 重新打包条目 |
| dist 重建 | 产物目录 | `dsh-java-release/dist/`（`dsh-java-app.jar` + `apps/` + `plugins/` + `start.sh` + `workspaces/`） | 1 套 | 执行 `./package.sh --build` 收集 0.2.2 构件 |
| 根目录缓存 JAR | binary | `dsh-java-release/dsh-java-app.jar` | 1 个 | 随重新打包刷新 |
| 数据库副本同步 | sql | `dsh-java-release/db/dsh_java.sql` | 1 个（**可选**） | 当前 24 张表、缺 `feishu_bot`；是否同步见 2.4.5 |

合计：CHANGELOG 1 个 + dist 产物重建 + 可选 SQL 副本同步。

**⑤ dsh-mobile（契约引用，建议升级 · 回归优先）**

| 改动项 | 文件类型 | 路径 | 数量 | 说明 |
|--------|---------|------|------|------|
| 契约夹具引用路径 | kotlin | `dsh-mobile/shared/src/commonTest/.../DshContractTest.kt:16` | 1~2 处 | 路径由 `docs/spec/contract/fixtures` 修正为 `docs/spec/0.2.2/contract/fixtures` |
| 新增夹具镜像 | kotlin | 同上（如需覆盖 `feishu-bots.json`） | 0~1 处 | `contractVersion` 未变更时可不新增 |
| 回归验证 | —— | REST + SSE 契约测试 | 1 轮 | 执行 `DshContractTest`，确认 `contractVersion=1` 未破坏 |

**⑥ dsh-ontology（无关）**：无版本声明、无任何依赖边，**不纳入升级清单**。

#### （3）版本一致性保障机制

| 机制 | 触发时机 | 判定规则 | 违规处置 |
|------|---------|---------|---------|
| 版本一致性红线 | 发布前 | 被判定"需升级"工程的全部声明载体必须等于基线 `0.2.2` | 阻断发布，列不一致位置（文件+行号） |
| 禁止浮动版本 | 扫描期 | 依赖坐标不得出现 `LATEST`/`RELEASE`/`[`,`(` 区间 | 标记违规并阻断 |
| 内嵌 JAR 一致性 | 桌面打包后 | `resources/agent/dsh-java-app.jar` 哈希 == 主工程 `dsh-java-app-0.2.2-exec.jar` 哈希 | 阻断桌面端发布 |
| 声明-构件一致性 | desktop 打包前 | 声明版本 == 内嵌构件版本（从主工程 exec JAR 派生） | 标记"版本滞后"，要求重构建 |
| 契约包先发布 | 下游发布前 | `net.linlan.dsh:dsh-java-types:0.2.2` 已在目标仓库可解析 | 阻断下游发布，等待契约包 |

#### （4）验证 / 验收方案

| 验证层次 | 命令/方法 | 通过标准 |
|---------|----------|---------|
| 单工程构建 | `mvn -f dsh-java-plugins/pom.xml clean package -DskipTests`；`mvn -f dsh-java-ontology/pom.xml ...` | 构建成功，编译错误数 0 |
| 依赖树校验 | `mvn dependency:tree -Dincludes=net.linlan.dsh:dsh-java-types` | 输出 `dsh-java-types:0.2.2:provided`，无 0.2.1 残留 |
| 声明一致性 | 扫描各 pom/json/toml 的版本号 | 全部等于 `0.2.2`，无混用 |
| 内嵌产物校验 | `shasum -a 256` 比对内嵌 JAR 与主工程 exec JAR | 哈希完全一致 |
| 契约回归 | 运行 desktop `tests/unit/contract.test.ts` 与 mobile `DshContractTest` | 全部通过，`contractVersion` 未破坏 |
| 发布产物校验 | 检查 Maven Central / GitHub Releases 产物 | 坐标 `net.linlan.dsh:*:0.2.2` 可解析 |

#### （5）发布渠道矩阵

| 工程 | 产物 | 发布渠道 | 发布方式 | 前置条件 |
|------|------|---------|---------|---------|
| dsh-java（types） | 契约包瘦 JAR | Maven Central | `central-publishing-maven-plugin`（GPG 签名） | 无（首发） |
| dsh-java（app） | exec fat JAR | 不发布（`attach=false`） | —— | —— |
| dsh-java-plugins | plugin 瘦 JAR + app exec JAR | Maven Central（瘦 JAR）；exec JAR 打渠道 | `central-publishing-maven-plugin` | 契约包 0.2.2 已发布 |
| dsh-java-ontology | 各模块 JAR | Maven Central | 同上 | 契约包 0.2.2 已发布 |
| dsh-desktop | 桌面安装包（dmg/msi 等） | GitHub Releases | Tauri 打包 + 上传 | 内嵌 JAR 为 0.2.2 |
| dsh-mobile | 移动端安装包 | GitHub Releases | Gradle 打包 + 上传 | 契约回归通过 |
| dsh-java-release | `dist/` 运行目录 | GitHub Releases / 内部归档 | `./package.sh --build` | 上述构件就绪 |

#### （6）风险与回滚策略

| 风险 | 等级 | 缓解措施 | 回滚策略 |
|------|------|---------|---------|
| 契约包 0.2.2 未发布/不可解析 | 高 | 发布前探测 `net.linlan.dsh:dsh-java-types:0.2.2` 可用性 | 暂缓下游升级，保持 0.2.1（二进制兼容） |
| 下游升级后编译/测试失败 | 中 | 升级前在分支执行全量构建 | `mvn versions:set` 回退至 0.2.1，记录失败原因 |
| 内嵌 JAR 与主工程不一致 | 高 | 发布前哈希强制校验 | 重新 `agent:copy` 并重打包，禁止发布滞后产物 |
| desktop 声明与构件版本混用 | 中 | 一致性校验红线阻断 | 统一回退至 0.2.1 声明或全部升至 0.2.2 |
| release db 副本与主工程 schema 漂移 | 低 | 可选同步（见 2.4.5） | 维持现状，standalone 模式自动建表兜底 |
| 发布渠道凭据/签名失效 | 中 | 沿用既有 GPG 凭据，不新增明文凭据 | 改用备用渠道或顺延发布窗口 |

## 2.2 接口设计

### 2.2.1 总体设计

本组件为离线工具链，接口为**能力级契约**，按生命周期分为三类：

| 接口 | 分类 | 稳定性 | 说明 |
|------|------|--------|------|
| `scan_dependency_edges` | 判定接口 | 稳定 | 全量枚举依赖边 |
| `verify_contract_package` | 判定接口 | 稳定 | 核验契约包变更 |
| `decide_impact` | 判定接口 | 稳定 | 输出影响结论 |
| `generate_ticket` | 执行接口 | 稳定 | 生成升级工单 |
| `check_consistency` | 校验接口 | 稳定 | 红线校验 |
| `package_release` | 执行接口 | 实验 | 编排发布 |

接口变更策略：判定类接口遵循向后兼容（新增字段不破坏调用方）；执行类接口 `package_release` 随发布流程演进，标注为实验级。

### 2.2.2 接口清单

**① scan_dependency_edges**

- **接口签名**：`scan_dependency_edges(roots: ProjectRoot[]) -> DependencyEdge[]`
- **业务说明**：枚举仓库根目录下所有衍生工程，识别坐标依赖/构件内嵌/契约引用三类依赖边。
- **前置条件**：`roots` 非空且均为有效工程目录。
- **后置条件**：返回全量依赖边清单，无依赖边工程不出现（或标记为"无关"）。
- **异常映射**：`DEP_UNREADABLE`（工程无 pom/json/toml）→ 标记"待人工确认"；`DEP_MULTI_VERSION`（多声明载体版本冲突）→ 记录冲突明细。
- **调用示例**：输入 `roots = [dsh-java-plugins, dsh-java-ontology, dsh-desktop, dsh-mobile, dsh-java-release]`，输出每条依赖边含 `source`、`targetCoordinate`、`type`、`currentRefVersion`。

**② verify_contract_package**

- **接口签名**：`verify_contract_package(artifact: string, from: Version, to: Version) -> ContractChangeResult`
- **业务说明**：以 `dsh-java-types` 两版本源码/公开接口差异为唯一判定依据（不依赖 CHANGELOG 结论）。
- **前置条件**：两版本源码均可获取。
- **后置条件**：`changed = false` 表示二进制兼容。
- **异常映射**：`CONTRACT_SRC_UNAVAILABLE` → 降级为"待人工核验"。
- **调用示例**：`verify_contract_package("net.linlan.dsh:dsh-java-types", "0.2.1", "0.2.2")` → `changed=false`。

**③ decide_impact**

- **接口签名**：`decide_impact(edge: DependencyEdge, versionBump: VersionBump, contract: ContractChangeResult) -> ImpactDecision`
- **业务说明**：综合版本位、契约变更、依赖边类型输出"破坏性/兼容/无关"。
- **前置条件**：`edge` 已识别，`contract` 已核验。
- **后置条件**：返回 `{impact, upgradeAdvice}`。
- **异常映射**：`VERSION_MISMATCH`（补丁位却含公开 API 变更）→ 输出风险提示并建议改用次版本位。
- **调用示例**：坐标依赖 + 补丁位 + 契约无变更 → `impact=兼容, upgradeAdvice=建议升级`；构件内嵌 → `impact=破坏性, upgradeAdvice=必须升级`。

**④ generate_ticket**

- **接口签名**：`generate_ticket(decisions: ImpactDecision[]) -> UpgradeTicket[]`
- **业务说明**：按范围最小化生成工单，逐项明确文件类型/路径/数量/风险；"建议升级/无需升级"须附不升级风险说明。
- **前置条件**：`decisions` 已确定。
- **后置条件**：每个"需升级"工程产出改动项清单。
- **异常映射**：`TICKET_HARDCODED`（版本硬编码于非声明文件）→ 标注"易遗漏点"；`TICKET_COPY_EXISTS`（下游存在主工程副本）→ 标注"副本同步"。
- **调用示例**：输出如 2.1.3(2) 各表所示。

**⑤ check_consistency**

- **接口签名**：`check_consistency(baseline: Version, artifacts: ArtifactRef[]) -> ConsistencyReport`
- **业务说明**：执行版本一致性红线、浮动版本禁止、内嵌 JAR 哈希一致性三类校验。
- **前置条件**：各工程已调整声明。
- **后置条件**：`pass = true` 方可进入发布。
- **异常映射**：`REDLINE_VERSION_MIX`、`REDLINE_FLOATING_VERSION`、`REDLINE_JAR_HASH` → 阻断并输出位置。
- **调用示例**：`check_consistency("0.2.2", [...])` → 列出任一不等于 0.2.2 的声明位置及行号。

**⑥ package_release**（实验级）

- **接口签名**：`package_release(order: PublishStep[]) -> ReleaseReceipt`
- **业务说明**：按"契约包 → 插件瘦 JAR → 桌面/移动产物"顺序编排发布，发布前强制调用 `check_consistency`。
- **前置条件**：`check_consistency` 通过，且前置渠道产物可用。
- **后置条件**：产物发布成功，工单状态置为"发布完成"。
- **异常映射**：`PUBLISH_PREREQ_MISSING`（契约包 0.2.2 不可用）→ 阻断下游；`PUBLISH_FAILED` → 中止并提示失败模块。
- **调用示例**：`package_release([contract, plugins, ontology, desktop, mobile, release])`。

## 2.3 数据模型

### 2.3.1 设计目标

- 支撑"依赖边 → 影响结论 → 升级工单 → 一致性校验"的完整链路；
- 术语与 spec.md §2/§6 严格一致（版本声明、依赖边、升级基线、契约包）；
- 支持多版本声明载体与冲突登记；支持"待确认"状态回退到人工判定；
- 与存量数据兼容：模型直接映射现有 pom/json/toml 文件结构，不引入额外持久化表。

### 2.3.2 模型实现

```plantuml
@startuml
hide methods
skinparam classAttributeIconSize 0

class VersionDeclaration {
  projectName
  carrierType
  carrierPath
  currentVersion
  targetVersion
  consistencyState
}
note right of VersionDeclaration
  carrierType ∈ {pom, package.json,
  Cargo.toml, tauri.conf.json, 内嵌引用}
  consistencyState ∈ {一致, 待统一}
end note

class DependencyEdge {
  sourceProject
  targetCoordinate
  edgeType
  currentRefVersion
}
note right of DependencyEdge
  edgeType ∈ {坐标依赖, 构件内嵌, 契约引用}
  坐标依赖禁止浮动版本
end note

class ImpactDecision {
  impact
  upgradeAdvice
  rationale
}
note right of ImpactDecision
  impact ∈ {破坏性, 兼容, 无关}
  upgradeAdvice ∈ {必须升级, 建议升级, 无需升级}
end note

class UpgradeTicket {
  projectName
  acceptanceState
}
note right of UpgradeTicket
  acceptanceState ∈ {待处理, 构建通过, 发布完成}
end note

class ChangeItem {
  fileType
  filePath
  changeCount
  description
}

class ConsistencyReport {
  pass
  violationType
  violationLocation
}

VersionDeclaration "1..*" -- "1" DependencyEdge : 声明版本
DependencyEdge "1" --> "1" ImpactDecision : 判定
ImpactDecision "1" --> "1" UpgradeTicket : 生成
UpgradeTicket "1" *-- "1..*" ChangeItem : 包含
UpgradeTicket "1" --> "1" ConsistencyReport : 校验
VersionDeclaration "0..*" --> "1" ConsistencyReport : 校验输入

@enduml
```

**关系与生命周期说明**

- `VersionDeclaration` 与 `DependencyEdge` 为 1..* : 1（一个工程可有多个声明载体，指向同一条坐标依赖）。
- 每个"需升级"工程对应 1 个 `UpgradeTicket`，含 1..* 个 `ChangeItem`（组合关系，随工单销毁）。
- `ConsistencyReport` 为校验产物，一次发布对应一份；任一红线违规即 `pass=false`。
- 对象创建：由扫描器创建 `VersionDeclaration`/`DependencyEdge`；销毁：判定完成后元数据缓存可释放。
- 持久化策略：模型落档为设计/工单文档（本目录），不新增数据库表；与存量 pom/json 文件为"源-视图"映射关系。

## 2.4 待确认模糊点的设计决策

| 序 | 模糊点 | 设计决策 / 建议默认值 | 依据 |
|----|--------|----------------------|------|
| 1 | 下游同步升级强制级别 | **契约包无变更 → 强制级别为"建议升级"**；plugins/ontology 允许短期停留 0.2.1（provided 运行期由宿主提供），但发布一致性检查将"版本对齐"作为发布 checklist 项。强制升级仅限内嵌构件（desktop）。 | spec §4.5.2、§5.2.4、§5.2.5 |
| 2 | 契约包 0.2.2 中央仓库可用性 | **发布前置探测**：在 `package_release` 之前探测 `net.linlan.dsh:dsh-java-types:0.2.2` 可解析性；不可用则阻断下游并提示。默认假设"主工程已发布 0.2.2"。 | spec §5.4.1.2、§5.4.3.1 |
| 3 | desktop 版本基线不一致 | **统一升至 0.2.2**：4 个声明载体（package.json/Cargo.toml/tauri.conf.json/App.tsx/UpdateStatusBadge.tsx）全部由 0.2.1 升至 0.2.2，与已内嵌的 0.2.2 构件对齐。 | spec §4.5.3、§5.4.1.5 |
| 4 | 发布渠道范围 | **双渠道**：契约包/插件瘦 JAR → Maven Central；桌面/移动安装包 → GitHub Releases；release dist → GitHub Releases/内部归档。默认两条路径都覆盖。 | spec §3.2、§6.1 |
| 5 | 主工程新增表/配置的下游同步 | **默认不强制同步**（`db.sync.enabled=false`）。但 release 存在主工程副本 `db/dsh_java.sql`，故将其列为**可选同步项**：如 release 以 standalone/H2 交付，则应补 `feishu_bot` 表以与主工程 schema（31 表）一致。 | spec §5.3.4、§5.3.3.1 |
| 6 | 契约夹具的版本化 | **采用版本化目录**：mobile 引用修正为 `docs/spec/0.2.2/contract/fixtures`（与 desktop `contract.test.ts` 一致）；`contractVersion` 未变更时夹具可不新增镜像，如后续契约升级需固化到对应版本目录。 | spec §5.1.1.4、存量 desktop 测试实践 |
| 7 | 版本位口径 | **本期不修订**，维持 0.2.2 补丁位；但追加设计建议：自 0.3.0 起，凡含新增公开能力（如飞书接入）或新增模块，应改用次版本位（y），以消除后续判定歧义。 | spec §2、§5.2.3.2 |
| 8 | groupId / 包路径差异 | **以仓库实际为准**：groupId = `net.linlan.dsh`、base package = `net.linlan.dsh`。历史上下文所述 `com.howai` / `com.howai.dsh` 视为过时，不适用于本次及后续联动升级。 | 实测 `dsh-java/pom.xml:6` 及各模块 pom |

---

## 附：设计产出与需求覆盖对照

| 需求章节 | 设计覆盖位置 |
|---------|-------------|
| §5.1 依赖关系识别 | 2.1.2（扫描器）、2.2.2①②、2.3.2（DependencyEdge） |
| §5.2 版本变更影响判定 | 2.1.3(1)、2.2.2③、2.3.2（ImpactDecision） |
| §5.3 升级范围与内容确定 | 2.1.3(2)、2.2.2④、2.3.2（UpgradeTicket/ChangeItem） |
| §5.4 版本联动执行与发布 | 2.1.3(3)(4)(5)(6)、2.2.2⑤⑥、2.3.2（ConsistencyReport） |
| §6 数据约束 | 2.3.2 |
| §7 实测依赖方清单 | 1.1、2.1.3(2)（含 2 处修正） |
| §8 待确认模糊点 | 2.4 |