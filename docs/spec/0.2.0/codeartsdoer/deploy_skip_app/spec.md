# dsh-java-app 模块 fat jar 跳过上传配置 需求规格

> 版本：0.2.0（修订版，覆盖上一版"跳过整个模块 deploy"方案） | 归档目录：`.codeartsdoer/specs/deploy_skip_app/`
> 适用项目：dsh-java（多模块 Maven 项目，groupId=net.linlan.dsh，version=0.2.0）
> 发布目标：Maven Central（central.sonatype.org），通过 `central-publishing-maven-plugin` 0.10.0
> 修订动机：上一版方案误将"跳过整个 dsh-java-app 模块 deploy"作为目标，导致 sources jar、javadoc jar、pom 一并被跳过上传。本版纠正为：**仅跳过 fat jar（Spring Boot repackage 产物，≈30MB）的远程上传，保留 sources jar、javadoc jar、pom 的正常上传**。

---

# **0. 背景与动机**

## **0.1 问题背景**
dsh-java 项目通过根 pom.xml 中的 `central-publishing-maven-plugin`（版本 0.10.0，`<extensions>true</extensions>`，第 171-180 行）将构建产物发布至 Maven Central 快照仓库 `https://central.sonatype.com/repository/maven-snapshots/`。

其中 `dsh-java-app` 模块作为 Spring Boot 应用装配层，通过 `spring-boot-maven-plugin` 的 `repackage` goal（dsh-java-app/pom.xml 第 79-89 行）生成可执行 fat jar。该 fat jar 包含全部运行时依赖，实测体积约 30MB（`dsh-java-app-0.2.0.jar` = 31,250,482 字节）。

dsh-java-app 模块同时产出以下附产物（由根 pom 全局插件生成，体积小）：
- `dsh-java-app-0.2.0-sources.jar`（156,891 字节，≈153KB，由 `maven-source-plugin` 生成）
- `dsh-java-app-0.2.0-javadoc.jar`（117,625 字节，≈115KB，由 `maven-javadoc-plugin` 生成）
- `dsh-java-app-0.2.0.pom`（模块描述文件）

## **0.2 动机**
Maven Central（central.sonatype.org）对发布账号存在空间/产物数量限额。dsh-java-app 的 fat jar（≈30MB）作为应用装配产物，包含全部运行时依赖，并不适合作为被其他工程依赖的库构件发布到中央仓库；其持续上传将快速消耗空间限额，且对下游消费者无实际依赖价值。

然而，dsh-java-app 的 **源码包（sources）、文档包（javadoc）和 pom 描述文件** 体积小、具备明确的下游消费价值（IDE 源码关联、API 文档查阅、依赖元数据），**应当继续正常上传**至 Maven Central。

因此需要在 `mvn clean deploy` 时**仅跳过 dsh-java-app 模块 fat jar 的远程上传**，同时：
- 保留该模块 sources jar、javadoc jar、pom 的正常远程上传；
- 保证 `mvn clean install` 的本地编译、测试、安装行为完全不受影响（fat jar 仍在本地 target/ 生成并安装至 ~/.m2）。

## **0.3 当前状态**
| 产物 | 文件名 | 体积 | `mvn clean deploy` 当前行为 | `mvn clean install` 当前行为 |
|------|--------|------|------------------------------|------------------------------|
| fat jar | dsh-java-app-0.2.0.jar | ≈30MB | 上传至 central.sonatype.org | 安装至 ~/.m2 |
| sources jar | dsh-java-app-0.2.0-sources.jar | ≈153KB | 上传至 central.sonatype.org | 安装至 ~/.m2 |
| javadoc jar | dsh-java-app-0.2.0-javadoc.jar | ≈115KB | 上传至 central.sonatype.org | 安装至 ~/.m2 |
| pom | dsh-java-app-0.2.0.pom | 小 | 上传至 central.sonatype.org | 安装至 ~/.m2 |
| 其余 8 个模块 | — | — | 全部正常上传 | 全部正常安装 |

补充现状：
- 根 pom 未显式配置 `maven-deploy-plugin`，deploy 生命周期由 `central-publishing-maven-plugin`（`<extensions>true</extensions>`）接管。
- 根 pom 全局配置了 `maven-source-plugin`（attach-sources，package 阶段）、`maven-javadoc-plugin`（attach-javadocs）、`maven-gpg-plugin`（sign-all-artifacts，verify 阶段），对所有模块生效。
- dsh-java-app/pom.xml 配置了 `spring-boot-maven-plugin` 的 `repackage` execution（无 classifier，fat jar 直接替换主 jar）。

## **0.4 目标状态**
| 产物 | 文件名 | `mvn clean deploy` 目标行为 | `mvn clean install` 目标行为 |
|------|--------|------------------------------|------------------------------|
| fat jar | dsh-java-app-0.2.0.jar | **不上传**至 central.sonatype.org | 安装至 ~/.m2（行为不变） |
| sources jar | dsh-java-app-0.2.0-sources.jar | **正常上传**至 central.sonatype.org | 安装至 ~/.m2（行为不变） |
| javadoc jar | dsh-java-app-0.2.0-javadoc.jar | **正常上传**至 central.sonatype.org | 安装至 ~/.m2（行为不变） |
| pom | dsh-java-app-0.2.0.pom | **正常上传**至 central.sonatype.org | 安装至 ~/.m2（行为不变） |
| 其余 8 个模块 | — | 全部正常上传（行为不变） | 全部正常安装（行为不变） |
| fat jar 本地生成 | target/dsh-java-app-0.2.0.jar | 仍在 target/ 生成（≈30MB，可执行） | 仍在 target/ 生成 |

---

# **1. 组件定位**

## **1.1 核心职责**
本组件负责在 dsh-java 多模块构建的 deploy 阶段**仅抑制 dsh-java-app 模块 fat jar（Spring Boot repackage 产物）向 Maven Central 的远程上传**，同时完整保留该模块 sources jar、javadoc jar、pom 的远程上传能力，并完整保留 install 阶段的本地安装能力。

## **1.2 核心输入**
1. 构建者/CI 发起的 `mvn clean deploy` 命令：触发 deploy 生命周期，目标为 central.sonatype.org。
2. 构建者/CI 发起的 `mvn clean install` 命令：触发 install 生命周期，目标为本地 ~/.m2 仓库。
3. dsh-java-app 模块构建产物集合，包含：
   - fat jar（`dsh-java-app-0.2.0.jar`，≈30MB，spring-boot-maven-plugin repackage 产物）；
   - sources jar（`dsh-java-app-0.2.0-sources.jar`，≈153KB，maven-source-plugin 产物）；
   - javadoc jar（`dsh-java-app-0.2.0-javadoc.jar`，≈115KB，maven-javadoc-plugin 产物）；
   - pom（`dsh-java-app-0.2.0.pom`）。

## **1.3 核心输出**
1. deploy 阶段对 central.sonatype.org 的产物清单：**不包含** dsh-java-app 的 fat jar；**包含** dsh-java-app 的 sources jar、javadoc jar、pom；**包含**其余 8 个模块的全部产物。
2. install 阶段对本地 ~/.m2 的产物清单：包含 dsh-java-app 的全部构件（fat jar、sources、javadoc、pom），与当前完全一致。
3. 本地 target/ 产物：dsh-java-app 的 fat jar 仍在 target/ 正常生成（≈30MB，可执行），不受 deploy 抑制配置影响。

## **1.4 职责边界**
本组件**不负责**以下事项：
1. **不负责**压缩、瘦身或拆分 dsh-java-app 的 fat jar 体积。
2. **不负责**改变 dsh-java-app 的编译、单元测试、repackage 行为。
3. **不负责**抑制 dsh-java-app 的 sources jar、javadoc jar、pom 的远程上传——这三类产物**必须继续正常上传**。
4. **不负责**改变其他 8 个模块的 deploy 或 install 行为。
5. **不负责**调整 central.sonatype.org 账号的空间限额策略。
6. **不负责**改变 `maven-source-plugin`、`maven-javadoc-plugin`、`maven-gpg-plugin` 的全局配置与生成行为。
7. **不负责**引入新的远程仓库或更换发布目标。

---

# **2. 领域术语**

**deploy 阶段**
: Maven 构建生命周期中负责将产物上传至远程仓库的阶段，对应 `mvn deploy`。

**install 阶段**
: Maven 构建生命周期中负责将产物安装至本地仓库（默认 `~/.m2/repository`）的阶段，对应 `mvn install`。
: 备注：install 早于 deploy，二者目标仓库不同。

**fat jar（可执行 jar）**
: 由 spring-boot-maven-plugin 的 repackage goal 生成的包含全部运行时依赖的可执行 jar。dsh-java-app 的该产物为 `dsh-java-app-0.2.0.jar`，实测 ≈30MB，是本规格唯一需要抑制远程上传的产物。

**sources jar（源码包）**
: 由 maven-source-plugin 生成的包含模块源码的 jar，dsh-java-app 的该产物为 `dsh-java-app-0.2.0-sources.jar`，≈153KB，用于 IDE 源码关联，**必须正常上传**。

**javadoc jar（文档包）**
: 由 maven-javadoc-plugin 生成的包含 API 文档的 jar，dsh-java-app 的该产物为 `dsh-java-app-0.2.0-javadoc.jar`，≈115KB，用于 API 文档查阅，**必须正常上传**。

**pom（模块描述文件）**
: Maven 项目的元数据描述文件 `dsh-java-app-0.2.0.pom`，包含依赖、坐标等信息，是 Maven Central 发布的必备元数据，**必须正常上传**。

**central.sonatype.org**
: Maven Central 官方发布门户，本项目通过 `central-publishing-maven-plugin` 发布至此处的快照仓库。

**central-publishing-maven-plugin**
: Sonatype 官方 Maven Central 发布插件，配置 `<extensions>true</extensions>` 时接管 deploy 生命周期，替代 maven-deploy-plugin 的 deploy goal。

**maven-deploy-plugin**
: Maven 内置负责 deploy 阶段的插件，提供 `<skip>` 配置项以跳过当前模块的远程上传（注意：skip 为模块级，会跳过该模块全部产物，不符合本需求"仅跳过 fat jar"的细粒度要求）。

**repackage**
: spring-boot-maven-plugin 的目标，将普通 jar 重新打包为可执行 fat jar；可通过 `<classifier>` 配置使 fat jar 附加指定 classifier 而保留原始瘦 jar 作为主 artifact。

**主 artifact（main artifact）**
: Maven 模块中与 packaging 类型直接对应的产物（packaging=jar 时即 `*.jar`）。deploy 默认上传主 artifact 及其全部附加 artifact（sources、javadoc、classifier jar）。

---

# **3. 角色与边界**

## **3.1 核心角色**
- **构建开发者**：在本地执行 `mvn clean install` / `mvn clean deploy`，验证构建与发布行为。
- **CI/CD 流水线**：在持续集成环境中自动执行 `mvn clean deploy`，将产物发布至 Maven Central。

## **3.2 外部系统**
- **Maven Central（central.sonatype.org）**：远程发布仓库，deploy 阶段的产物上传目标。
- **本地 Maven 仓库（~/.m2/repository）**：install 阶段的产物安装目标。
- **Spring Boot Maven Plugin**：为 dsh-java-app 生成 fat jar 的构建插件，本组件需保留其 repackage 行为。
- **maven-source-plugin / maven-javadoc-plugin**：为 dsh-java-app 生成 sources jar / javadoc jar 的构建插件，本组件需保留其生成与上传行为。

## **3.3 交互上下文**

```plantuml
@startuml
left to right direction
actor "构建开发者" as Dev
actor "CI/CD 流水线" as CI
rectangle "dsh-java 构建\n(fat jar 跳过上传配置)" as Build {
}
storage "本地仓库\n~/.m2" as Local
cloud "Maven Central\ncentral.sonatype.org" as Central

Dev --> Build : mvn clean install
Dev --> Build : mvn clean deploy
CI --> Build : mvn clean deploy
Build --> Local : install：全部模块全部产物\n(含 app fat jar) 安装
Build --> Central : deploy：其余 8 模块全部产物\n+ app 的 sources/javadoc/pom\n(仅 app fat jar 不上传)
@enduml
```

---

# **4. DFX约束**

## **4.1 性能**
1. `mvn clean deploy` 的总耗时应**不高于**当前总耗时（因跳过 ≈30MB 产物上传，预期下降）。
2. `mvn clean install` 的总耗时与当前相比，偏差应**不超过** ±5%。

## **4.2 可靠性**
1. `mvn clean install` 必须保持 BUILD SUCCESS，且 dsh-java-app 的全部构件（fat jar、sources、javadoc、pom）完整出现在本地 ~/.m2 中。
2. `mvn clean deploy` 必须保持 BUILD SUCCESS，且其余 8 个模块的产物成功抵达 central.sonatype.org。
3. `mvn clean deploy` 后，dsh-java-app 的 sources jar、javadoc jar、pom 必须成功抵达 central.sonatype.org。
4. 配置变更不得引入新的构建失败、插件冲突或生命周期断裂。

## **4.3 安全性**
1. 不改变现有 GPG 签名行为：dsh-java-app 的 sources jar、javadoc jar、pom 仍须经过 `maven-gpg-plugin` 正常签名后上传。
2. 不改变现有 sources、javadoc 生成行为，仅抑制 fat jar 在 deploy 阶段的远程上传。

## **4.4 可维护性**
1. 跳过配置应明确、可读、可追溯，附带注释说明"为何仅跳过 fat jar"（体积 ≈30MB、空间限额、fat jar 非库构件）。
2. 配置范围应最小化，仅作用于 dsh-java-app 模块的 fat jar，不污染根 pom 全局行为，不影响 sources/javadoc/pom 的上传。

## **4.5 兼容性**
1. 不改变现有 Maven 命令的使用方式（`mvn clean install` / `mvn clean deploy` 命令形式不变，无需额外传参）。
2. 不破坏其他模块对 dsh-java-app 的本地依赖关系（install 阶段产物不变）。
3. 兼容当前 Maven 3.9.x 与 Java 17 工具链。
4. 兼容 central-publishing-maven-plugin 0.10.0 对 deploy 生命周期的接管机制。

---

# **5. 核心能力**

## **5.1 deploy 阶段仅跳过 dsh-java-app fat jar 上传**

### **5.1.1 业务规则**
1. **fat jar 跳过上传规则**：当执行 `mvn clean deploy` 时，系统应当跳过 dsh-java-app 模块的 fat jar（`dsh-java-app-0.2.0.jar`，Spring Boot repackage 产物，≈30MB）向 central.sonatype.org 的上传。
   a. 验收条件：[在项目根目录执行全量 `mvn clean deploy`] → [central.sonatype.org 对应仓库中不存在 `net.linlan.dsh:dsh-java-app:0.2.0` 的主 jar 产物（fat jar），且构建 BUILD SUCCESS]
2. **sources jar 正常上传规则**：当执行 `mvn clean deploy` 时，系统应当正常上传 dsh-java-app 的 sources jar（`dsh-java-app-0.2.0-sources.jar`）至 central.sonatype.org。
   a. 验收条件：[执行全量 `mvn clean deploy`] → [central.sonatype.org 中存在 `net.linlan.dsh:dsh-java-app:0.2.0:jar:sources` 产物，且经 GPG 签名]
3. **javadoc jar 正常上传规则**：当执行 `mvn clean deploy` 时，系统应当正常上传 dsh-java-app 的 javadoc jar（`dsh-java-app-0.2.0-javadoc.jar`）至 central.sonatype.org。
   a. 验收条件：[执行全量 `mvn clean deploy`] → [central.sonatype.org 中存在 `net.linlan.dsh:dsh-java-app:0.2.0:jar:javadoc` 产物，且经 GPG 签名]
4. **pom 正常上传规则**：当执行 `mvn clean deploy` 时，系统应当正常上传 dsh-java-app 的 pom（`dsh-java-app-0.2.0.pom`）至 central.sonatype.org。
   a. 验收条件：[执行全量 `mvn clean deploy`] → [central.sonatype.org 中存在 `net.linlan.dsh:dsh-java-app:0.2.0` 的 pom 元数据]
5. **其余模块 deploy 不受影响规则**：当执行 `mvn clean deploy` 时，系统应当正常上传除 dsh-java-app 外的其余 8 个模块的全部产物至 central.sonatype.org。
   a. 验收条件：[执行全量 `mvn clean deploy`] → [dsh-java-trigger、dsh-java-api、dsh-java-case、dsh-java-types、dsh-java-domain、dsh-java-infrastructure、sample-tools-plugin、dsh-plugin-archetype 的产物均成功上传]
6. **禁止项**：禁止在 deploy 阶段上传 dsh-java-app 的 fat jar 至 central.sonatype.org。
   a. 验收条件：[deploy 完成后查询 central.sonatype.org 仓库] → [不存在 `net.linlan.dsh:dsh-java-app:0.2.0` 的 fat jar（主 jar）产物]
7. **禁止项**：禁止因 fat jar 跳过配置而连带跳过 dsh-java-app 的 sources jar、javadoc jar、pom 的远程上传。
   a. 验收条件：[执行全量 `mvn clean deploy`] → [dsh-java-app 的 sources jar、javadoc jar、pom 均出现在 central.sonatype.org]

### **5.1.2 交互流程**
```plantuml
@startuml
actor "构建者/CI" as User
participant "dsh-java 构建" as Build
participant "dsh-java-app 模块" as App
cloud "central.sonatype.org" as Central

User -> Build : mvn clean deploy
Build -> Build : 编译 / 测试 / package 全模块
Build -> App : repackage 生成 fat jar（本地 target/）
App --> Build : fat jar(≈30MB) + sources(≈153KB) + javadoc(≈115KB) + pom 就绪
Build -> Build : deploy 阶段
Build -> Central : 上传其余 8 个模块全部产物
Build -> Central : 上传 dsh-java-app 的 sources jar
Build -> Central : 上传 dsh-java-app 的 javadoc jar
Build -> Central : 上传 dsh-java-app 的 pom
note over App, Central : dsh-java-app 的 fat jar 跳过上传\n（仅 fat jar 被抑制，其余正常）
Build --> User : BUILD SUCCESS
@enduml
```

### **5.1.3 异常场景**
1. **误连带跳过 sources/javadoc/pom**
   a. 触发条件：采用模块级 `maven-deploy-plugin <skip>true</skip>` 等粗粒度配置，导致 dsh-java-app 全部产物（含 sources、javadoc、pom）被一并跳过。
   b. 系统行为：配置须采用细粒度机制，仅针对 fat jar 生效，不得作用于附加产物（sources、javadoc）与 pom。
   c. 用户感知：deploy 后 central.sonatype.org 中 dsh-java-app 的 sources、javadoc、pom 齐全；若缺失则视为缺陷。
2. **误跳过其他模块**
   a. 触发条件：fat jar 跳过配置范围意外扩大到非 dsh-java-app 模块。
   b. 系统行为：配置应通过模块级限定（仅 dsh-java-app）防止扩散。
   c. 用户感知：其余 8 个模块产物仍正常出现在 central.sonatype.org；若误扩散则视为缺陷。
3. **central-publishing-maven-plugin 与跳过机制协同冲突**
   a. 触发条件：根 pom 中 central-publishing-maven-plugin 以 `<extensions>true</extensions>` 接管 deploy，常规 maven-deploy-plugin skip 可能不生效，或该插件对"缺少主 jar 但存在 sources/javadoc"的发布包做完整性校验而拒绝发布。
   b. 系统行为：跳过机制需确保对实际接管 deploy 的插件生效；若 central-publishing-maven-plugin 强制要求主 artifact 存在，则需在 design.md 阶段评估替代策略（如 classifier 方案使主 artifact 为瘦 jar）。
   c. 用户感知：`mvn clean deploy` 仍 BUILD SUCCESS，且 dsh-java-app 的 fat jar 未上传、sources/javadoc/pom 已上传；若因校验失败导致 deploy 失败则视为缺陷，需在 design.md 中解决。
4. **Maven Central 元数据校验拒绝**
   a. 触发条件：Maven Central 发布门户要求每个发布坐标必须包含主 jar，而本需求抑制了主 jar 上传，导致发布被拒。
   b. 系统行为：该风险属实现层面，design.md 阶段须验证 central-publishing-maven-plugin 0.10.0 对"无主 jar 仅有 sources/javadoc/pom"坐标的接受度；若不接受，应回退至"主 jar 为瘦 jar、fat jar 附加 classifier 且不上传"的等效方案以满足本规格意图。
   c. 用户感知：deploy 成功且 fat jar 未出现在中央仓库；若发布被拒则需在 design.md 中调整实现策略，但不得违背"fat jar 不上传、sources/javadoc/pom 上传"的业务意图。

## **5.2 install 阶段保持 dsh-java-app 全部产物正常安装**

### **5.2.1 业务规则**
1. **install 不受影响规则**：当执行 `mvn clean install` 时，系统应当正常完成 dsh-java-app 的编译、测试、repackage，并将其全部构件（fat jar、sources jar、javadoc jar、pom）安装至本地 ~/.m2/repository。
   a. 验收条件：[执行全量 `mvn clean install`] → [`~/.m2/repository/net/linlan/dsh/dsh-java-app/0.2.0/` 下存在 dsh-java-app-0.2.0.jar（fat jar）、dsh-java-app-0.2.0-sources.jar、dsh-java-app-0.2.0-javadoc.jar、dsh-java-app-0.2.0.pom，且 BUILD SUCCESS]
2. **install 跳过配置隔离规则**：在 install 阶段，fat jar 跳过上传配置应当不产生任何抑制效果。
   a. 验收条件：[执行全量 `mvn clean install`] → [dsh-java-app 的本地安装行为与配置变更前完全一致]
3. **禁止项**：禁止 fat jar 跳过上传配置影响 install 阶段的任何行为。
   a. 验收条件：[对比配置变更前后 `mvn clean install` 的产物清单] → [完全一致]

### **5.2.2 交互流程**
```plantuml
@startuml
actor "构建者" as User
participant "dsh-java 构建" as Build
participant "dsh-java-app 模块" as App
storage "~/.m2 本地仓库" as Local

User -> Build : mvn clean install
Build -> Build : 编译 / 测试 / package 全模块
Build -> App : repackage 生成 fat jar
App --> Build : fat jar + sources + javadoc + pom 就绪
Build -> Local : 安装全部模块全部产物\n(含 dsh-java-app fat jar)
Build --> User : BUILD SUCCESS
@enduml
```

### **5.2.3 异常场景**
1. **install 阶段意外跳过 dsh-java-app 任一产物**
   a. 触发条件：fat jar 跳过上传配置错误地作用于 install 生命周期，或误抑制了 sources/javadoc 的生成与安装。
   b. 系统行为：配置应严格限定于 deploy 阶段且仅针对 fat jar 的远程上传动作，不触及 install goal 与附加产物生成。
   c. 用户感知：`mvn clean install` 后 dsh-java-app 全部构件（fat jar、sources、javadoc、pom）完整存在于本地仓库；若任一缺失则视为缺陷。

## **5.3 dsh-java-app 编译/测试/repackage 行为保持不变**

### **5.3.1 业务规则**
1. **编译保持规则**：无论执行 install 还是 deploy，系统应当正常编译 dsh-java-app 的源码与测试源码。
   a. 验收条件：[执行 `mvn clean deploy` 或 `mvn clean install`] → [dsh-java-app/target/classes 与 target/test-classes 正常生成]
2. **测试保持规则**：系统应当正常执行 dsh-java-app 的单元测试。
   a. 验收条件：[执行构建] → [dsh-java-app 的 surefire 测试正常运行，结果与配置变更前一致]
3. **repackage 保持规则**：系统应当正常执行 spring-boot-maven-plugin 的 repackage，在 target/ 下生成 fat jar。
   a. 验收条件：[执行构建] → [dsh-java-app/target/dsh-java-app-0.2.0.jar 为 fat jar，体积 ≈30MB，可执行（java -jar 可启动）]
4. **sources/javadoc 生成保持规则**：系统应当正常生成 dsh-java-app 的 sources jar 与 javadoc jar。
   a. 验收条件：[执行构建] → [target/ 下存在 dsh-java-app-0.2.0-sources.jar（≈153KB）与 dsh-java-app-0.2.0-javadoc.jar（≈115KB）]
5. **禁止项**：禁止因 fat jar 跳过上传配置而禁用 dsh-java-app 的编译、测试、repackage、sources 生成、javadoc 生成。
   a. 验收条件：[执行 `mvn clean deploy`] → [target/ 下仍存在完整 fat jar、sources jar、javadoc jar]

### **5.3.2 交互流程**
```plantuml
@startuml
actor "构建者" as User
participant "dsh-java-app 模块" as App
participant "spring-boot-maven-plugin" as SB
participant "maven-source-plugin" as Src
participant "maven-javadoc-plugin" as Jdoc

User -> App : mvn clean deploy / install
App -> App : compile + test-compile
App -> App : surefire 测试
App -> SB : repackage
SB --> App : fat jar (≈30MB) 至 target/
App -> Src : jar-no-fork
Src --> App : sources jar (≈153KB) 至 target/
App -> Jdoc : jar
Jdoc --> App : javadoc jar (≈115KB) 至 target/
App -> App : install/deploy 阶段\n(仅 fat jar 在 deploy 时跳过上传)
@enduml
```

### **5.3.3 异常场景**
1. **repackage 被意外禁用**
   a. 触发条件：fat jar 跳过配置误伤 spring-boot-maven-plugin 的 repackage execution。
   b. 系统行为：配置应与 repackage 解耦，仅作用于 deploy 上传环节。
   c. 用户感知：target/ 下 fat jar 仍正常生成；若缺失则视为缺陷。
2. **sources/javadoc 生成被意外禁用**
   a. 触发条件：fat jar 跳过配置误伤 maven-source-plugin / maven-javadoc-plugin 的 execution。
   b. 系统行为：配置不得作用于附加产物生成插件。
   c. 用户感知：target/ 下 sources jar、javadoc jar 仍正常生成并上传；若缺失则视为缺陷。

---

# **6. 数据约束**

## **6.1 fat jar 跳过上传配置项**
1. **作用模块**：必须仅作用于 dsh-java-app 模块，不得作用于根 pom 全局或其他模块。
2. **作用阶段**：必须仅作用于 deploy 生命周期阶段（远程上传动作），不得作用于 install/package/verify 等阶段。
3. **生效对象**：必须**仅覆盖 dsh-java-app 的 fat jar（主 jar，Spring Boot repackage 产物）**，不得覆盖 sources jar、javadoc jar、pom。
4. **配置可读性**：配置应附带注释说明跳过原因（fat jar ≈30MB，避免占用 central.sonatype.org 空间限额；sources/javadoc/pom 体积小且具下游消费价值，保留上传）。

## **6.2 dsh-java-app 各产物 deploy 行为约束**
| 产物 | deploy 远程上传行为 |
|------|---------------------|
| fat jar（dsh-java-app-0.2.0.jar，≈30MB） | **跳过**上传至 central.sonatype.org |
| sources jar（dsh-java-app-0.2.0-sources.jar，≈153KB） | **正常**上传至 central.sonatype.org |
| javadoc jar（dsh-java-app-0.2.0-javadoc.jar，≈115KB） | **正常**上传至 central.sonatype.org |
| pom（dsh-java-app-0.2.0.pom） | **正常**上传至 central.sonatype.org |

## **6.3 install 行为不变量**
1. **本地产物完整性**：`mvn clean install` 后 ~/.m2 中 dsh-java-app 的构件清单与配置变更前一致（fat jar、sources jar、javadoc jar、pom 齐全）。
2. **构建结果**：`mvn clean install` 必须 BUILD SUCCESS。

## **6.4 其余模块不变量**
1. **deploy 产物清单**：其余 8 个模块在 central.sonatype.org 的产物清单与配置变更前一致。
2. **构建结果**：全量 `mvn clean deploy` 必须 BUILD SUCCESS。

---

# **7. 非目标（明确排除）**

1. **不**对 dsh-java-app 的 fat jar 进行体积优化、依赖瘦身或模块拆分。
2. **不**改变 dsh-java-app 的 Spring Boot 版本、repackage 策略或启动入口。
3. **不**改变项目的发布目标仓库（仍为 central.sonatype.org）。
4. **不**调整 `maven-source-plugin`、`maven-javadoc-plugin`、`maven-gpg-plugin` 的全局配置与生成行为。
5. **不**抑制 dsh-java-app 的 sources jar、javadoc jar、pom 的远程上传——这是本规格的硬约束，任何导致这三者被跳过的方案均视为不符合需求。
6. **不**引入需要改变命令行习惯的方案（如强制要求 `-Pskip-app-fatjar` 或 `-pl !dsh-java-app`）作为默认行为。
7. **不**涉及其他模块（trigger/api/case/types/domain/infrastructure/plugins）的任何配置变更。
8. **不**改变 dsh-java-app 的 packaging 类型（仍为 jar）。

---

# **8. 候选方案提示**

> 本章列出可选的技术实现方向，供设计阶段（design.md）评审取舍，本规格不预先锁定实现方案。所有方案均须满足"仅 fat jar 不上传、sources/javadoc/pom 正常上传、install 不受影响"的硬约束。

## **8.1 方案 A：spring-boot-maven-plugin classifier 方案（主 jar 瘦身）**
- 在 dsh-java-app/pom.xml 的 spring-boot-maven-plugin repackage execution 配置 `<classifier>exec</classifier>`，使 repackage 产物附加 `exec` classifier（`dsh-java-app-0.2.0-exec.jar`，≈30MB），主 jar 保留为原始瘦 jar（仅含本模块类，体积小）。
- 效果：deploy 上传主 jar（瘦 jar，小）+ sources + javadoc + pom + exec.jar（fat，≈30MB）。
- 问题：exec.jar（fat）仍会作为附加 artifact 上传，未达成"fat jar 不上传"目标。需配合方案 B/C 进一步排除 exec classifier 的上传。
- 优点：主 jar 变为可被依赖的瘦 jar，对下游消费者更友好；install 行为天然不受影响。

## **8.2 方案 B：classifier + 抑制附加 artifact 上传**
- 在方案 A 基础上，通过 maven-deploy-plugin 或 central-publishing-maven-plugin 的细粒度配置，仅排除 `exec` classifier 的 fat jar 上传，保留主 jar（瘦）、sources、javadoc、pom 上传。
- 风险：maven-deploy-plugin 的 `<skip>` 为模块级，不支持按 classifier 排除；需验证 central-publishing-maven-plugin 0.10.0 是否提供按 artifact 排除的配置项（如 `<ignoredArtifacts>`），或借助 `build-helper-maven-plugin` 在 deploy 前 detach exec artifact。
- 优点：若可行，可精确达成"仅 fat jar 不上传"。

## **8.3 方案 C：deploy 前 detach fat jar artifact**
- 保持当前 repackage 无 classifier（fat jar 为主 artifact），在 deploy 阶段前通过 `build-helper-maven-plugin` 或自定义绑定，将 fat jar 从当前模块的 artifact 列表中 detach，使其不参与 deploy 上传，但保留 sources/javadoc/pom。
- 风险：detach 主 artifact（packaging=jar 对应产物）在 Maven 内部较敏感，可能触发 central-publishing-maven-plugin 的校验失败（无主 jar）；且需确保 install 阶段不 detach。
- 优点：不改变 repackage 行为与主 jar 语义。

## **8.4 方案 D：模块级 maven-deploy-plugin skip（已被排除）**
- 在 dsh-java-app/pom.xml 配置 `maven-deploy-plugin <skip>true</skip>`。
- 问题：skip 为模块级，会跳过 dsh-java-app 的**全部产物**（fat jar、sources、javadoc、pom）上传，**违背本需求"保留 sources/javadoc/pom 上传"的硬约束**。
- 结论：**不符合需求，不予采用**。（此为上一版方案的错误，本版明确排除。）

## **8.5 方案 E：central-publishing-maven-plugin 模块级 skip（需验证）**
- 在 dsh-java-app/pom.xml 对 central-publishing-maven-plugin 配置 `<skip>true</skip>`。
- 问题：同样为模块级跳过，会跳过该模块全部产物上传，违背硬约束。
- 结论：**不符合需求，不予采用**，除非该插件提供按 artifact 细粒度排除能力。

## **8.6 方案选型倾向**
- 优先评估方案 A + B 的组合（classifier 使 fat jar 成为可单独排除的附加 artifact，再细粒度排除其上传），该方向最契合"仅 fat jar 不上传、其余正常"的意图，且对 install 零影响。
- design.md 阶段须验证：① central-publishing-maven-plugin 0.10.0 是否支持按 classifier/artifact 排除上传；② Maven Central 是否接受"无主 jar 或主 jar 为瘦 jar"的坐标发布；③ GPG 签名对附加 classifier artifact 的覆盖情况。
- 若方案 A+B 不可行，回退评估方案 C，并在 design.md 中解决主 artifact detach 的校验风险。

---

# **9. 验收标准汇总**

| 编号 | 验收项 | 触发场景 | 预期行为 |
|------|--------|----------|----------|
| AC-1 | deploy 跳过 app fat jar | 全量 `mvn clean deploy` | dsh-java-app 的 fat jar（`dsh-java-app-0.2.0.jar`，≈30MB）不上传至 central.sonatype.org，BUILD SUCCESS |
| AC-2 | deploy 正常上传 app sources jar | 全量 `mvn clean deploy` | dsh-java-app 的 sources jar（`dsh-java-app-0.2.0-sources.jar`）成功上传至 central.sonatype.org 且经 GPG 签名 |
| AC-3 | deploy 正常上传 app javadoc jar | 全量 `mvn clean deploy` | dsh-java-app 的 javadoc jar（`dsh-java-app-0.2.0-javadoc.jar`）成功上传至 central.sonatype.org 且经 GPG 签名 |
| AC-4 | deploy 正常上传 app pom | 全量 `mvn clean deploy` | dsh-java-app 的 pom（`dsh-java-app-0.2.0.pom`）成功上传至 central.sonatype.org |
| AC-5 | 其余模块 deploy 正常 | 全量 `mvn clean deploy` | 其余 8 个模块全部产物正常上传至 central.sonatype.org |
| AC-6 | install 行为不变 | 全量 `mvn clean install` | dsh-java-app 全部构件（fat jar、sources、javadoc、pom）完整安装至 ~/.m2，BUILD SUCCESS，行为与变更前一致 |
| AC-7 | app 编译测试不变 | `mvn clean deploy` 或 `install` | dsh-java-app/target/classes、test-classes 正常生成，surefire 测试正常执行 |
| AC-8 | repackage 不变 | `mvn clean deploy` 或 `install` | target/ 下存在 fat jar（≈30MB），可执行（java -jar 可启动） |
| AC-9 | sources/javadoc 生成不变 | `mvn clean deploy` 或 `install` | target/ 下存在 sources jar（≈153KB）与 javadoc jar（≈115KB） |
| AC-10 | 命令形式不变 | 构建命令 | `mvn clean install` / `mvn clean deploy` 命令形式不变，无需额外传参 |
| AC-11 | 配置范围最小 | 配置审查 | fat jar 跳过配置仅作用于 dsh-java-app 模块的 deploy 阶段，不污染全局/其他模块，不影响 sources/javadoc/pom 上传 |
| AC-12 | 配置可追溯 | 配置审查 | 配置附带注释说明仅跳过 fat jar 的原因（体积、空间限额、保留 sources/javadoc/pom 的理由） |
