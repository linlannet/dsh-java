# 编码任务规划：dsh-java 0.2.2 下游工程版本联动升级

> 文档类型：编码任务规划（Tasks）
> 关联需求：`.codeartsdoer/specs/version_linkage/spec.md`
> 关联设计：`.codeartsdoer/specs/version_linkage/design.md`
> 升级基线：0.2.2（0.2.1 → 0.2.2，补丁位）
> 说明：本清单为「做哪些改动、改到什么程度、如何验收」的执行拆解，不含具体业务代码。

---

## 0. 任务规划概览

**里程碑（M）与关键路径**

- **M1 契约包就绪**（任务 1、2）：冻结基线、核验契约包二进制兼容、契约包 0.2.2 在 Maven Central 可解析、生成主工程 0.2.2 exec JAR。
- **M2 下游对齐**（任务 3~7）：plugins / ontology / desktop / mobile / release 各自完成版本声明调整、内容改动与单工程构建。
- **M3 发布验证**（任务 8~10）：一致性红线校验 → 按序发布 → 产物可解析校验 → 哈希/契约回归 → 归档结项。

**关键路径（串行依赖）**：
`1.2（探测契约包）→ 2.2/2.3（契约包就绪门禁）→ 3.4/4.4/7.2（下游构建依赖 0.2.2 契约包）→ 5.3（desktop 内嵌 JAR 一致）→ 8.1（一致性校验）→ 8.2（按序发布）→ 9.3（产物哈希校验）`

**并行关系**：
- plugins（任务 3）与 ontology（任务 4）在 M1 完成后可并行。
- mobile（任务 6）契约回归与 release（任务 7）打包在 M1 完成后可并行。
- desktop（任务 5）声明改动可与 plugins/ontology 并行，但其发布依赖 5.3 内嵌 JAR 校验通过。

**必须项 / 建议项 / 可选项分布**

| 级别 | 任务 | 说明 |
|------|------|------|
| **必须** | 1.2、2.1、2.2、2.3、2.4、5.1~5.5、8.1、8.2、9.3 | 契约包发布门禁、desktop 声明-构件统一、发布红线与哈希校验 |
| **建议** | 3.1~3.4、4.1~4.4、6.1、6.3、7.1、7.2、7.3、9.1、9.2、9.4 | plugins/ontology 版本对齐、mobile 契约回归、release 重建 |
| **可选** | 6.2、7.4、9.5 | 夹具镜像新增、db SQL 副本同步、端到端冒烟 |

> 需求覆盖：spec §5.1 依赖识别（任务 1.3）、§5.2 影响判定（任务 1.3、2.1）、§5.3 范围与内容（任务 3~7）、§5.4 执行与发布（任务 8~9）、§6 数据约束（任务 8.1、9.2）、§4 兼容性/可靠性（任务 8.1、9.1~9.4）均已映射。

---

## 1. 发布前准备与基线冻结

### 1.1 [必须] 冻结升级基线并建立升级分支
- **涉及文件/路径**：各衍生工程 Git 仓库（`dsh-java-plugins`、`dsh-java-ontology`、`dsh-desktop`、`dsh-mobile`、`dsh-java-release`）
- **具体改动**：在 5 个衍生工程各建立 `release/0.2.2` 分支（或等效升级专用分支），记录升级前版本声明快照，作为回滚基线。
- **依赖**：无（首发任务）
- **验收标准**：5 个工程均可检出升级分支；每工程保存一份"升级前版本声明快照"（含 pom/json/toml 版本号），回滚可定位。
- **级别**：【必须】

### 1.2 [必须] 探测契约包 `net.linlan.dsh:dsh-java-types:0.2.2` 中央仓库可用性（发布门禁）
- **涉及文件/路径**：`dsh-java/dsh-java-types/pom.xml`（契约包，version=0.2.2）；远端 Maven Central
- **具体改动**：执行 `mvn dependency:get -Dartifact=net.linlan.dsh:dsh-java-types:0.2.2`（或等效解析命令）探测该坐标在中央仓库是否可解析。
- **依赖**：1.1
- **验收标准**：命令输出为"可解析"→ 放行下游升级；若"不可解析"→ 触发任务 2.2 先行发布契约包，并阻断 M3 之前的所有下游发布动作（spec §5.4.3.1）。
- **级别**：【必须】

### 1.3 [必须] 落档实测依赖边清单与影响判定
- **涉及文件/路径**：`.codeartsdoer/specs/version_linkage/spec.md` §7、`design.md` §1.2
- **具体改动**：确认并登记 5 个衍生工程的依赖边判定：plugins（坐标依赖→建议升级）、ontology（坐标依赖→建议升级）、desktop（构件内嵌→必须升级）、mobile（契约引用→建议升级/回归）、release（构件内嵌→建议升级/重打包）；`dsh-ontology` 判定为无关、不纳入清单。
- **依赖**：1.1
- **验收标准**：清单含工程名、依赖类型、当前引用版本、影响结论、升级建议 5 要素齐全；`dsh-ontology` 明确标注"无关，不纳入"。
- **级别**：【必须】

### 1.4 [必须] 登记坐标系口径（以仓库实际为准）
- **涉及文件/路径**：`dsh-java/pom.xml:6`（groupId=`net.linlan.dsh`）、各模块 pom
- **具体改动**：确认本次及后续联动升级一律以 groupId=`net.linlan.dsh`、base package=`net.linlan.dsh` 为准；不采用历史上下文中的 `com.howai` / `com.howai.dsh`。
- **依赖**：无
- **验收标准**：所有改动文件中的坐标/包路径均为 `net.linlan.dsh`；清单中无 `com.howai*` 残留。
- **级别**：【必须】

---

## 2. 契约包发布与就绪（M1）

### 2.1 [必须] 核验契约包 0.2.1→0.2.2 源码差异为空（二进制兼容）
- **涉及文件/路径**：`dsh-java/dsh-java-types/`（SPI 接口、抽象基类、工具/值对象）、`dsh-java/CHANGELOG.md`（0.2.2 段标注"dsh-java-types：本版本无变更"）
- **具体改动**：以契约包两版本源码/公开接口差异为唯一判定依据（不依赖 CHANGELOG 结论），确认无接口签名变更、无删除/重命名。
- **依赖**：1.1
- **验收标准**：差异核验结论为 `changed=false`；判定依据标注"契约包源码差异核验"；输出"下游二进制兼容、非破坏性变更"结论。
- **级别**：【必须】

### 2.2 [必须] 发布契约包 0.2.2 至 Maven Central（条件触发）
- **涉及文件/路径**：`dsh-java/pom.xml:187`（central-publishing-maven-plugin）、`dsh-java/dsh-java-types/pom.xml`
- **具体改动**：当 1.2 探测为"不可解析"时，执行 `mvn -pl dsh-java-types deploy`（沿用既有 GPG 签名策略，发布者标识 `linlannet`，不新增明文凭据）。
- **依赖**：2.1；触发条件由 1.2 决定
- **验收标准**：`net.linlan.dsh:dsh-java-types:0.2.2` 成功发布，中央仓库可见；发布凭据未新增明文。
- **级别**：【必须】

### 2.3 [必须] 契约包就绪门禁校验
- **涉及文件/路径**：远端 Maven Central
- **具体改动**：发布/探测完成后，再次解析 `net.linlan.dsh:dsh-java-types:0.2.2`，作为下游升级的统一放行门禁。
- **依赖**：1.2、2.2
- **验收标准**：坐标可解析；门禁通过后方可启动任务 3~7 的发布动作（构建可先于门禁，发布不可）。
- **级别**：【必须】

### 2.4 [必须] 生成并固定主工程 0.2.2 exec JAR（desktop 内嵌唯一合法来源）
- **涉及文件/路径**：`dsh-java/dsh-java-app/target/dsh-java-app-0.2.2-exec.jar`
- **具体改动**：在 `dsh-java` 执行 `mvn -DskipTests package` 生成 0.2.2 exec fat JAR，并记录其 SHA-256 作为桌面内嵌比对基准。
- **依赖**：无
- **验收标准**：`dsh-java-app-0.2.2-exec.jar` 存在；记录 SHA-256（实测基准 `991e43b92a3ef22240eb562f942def9fad248ec6a54dc001705c44e940c3f951`，82809167 字节）。
- **级别**：【必须】

---

## 3. dsh-java-plugins 升级对齐（建议项 · 版本对齐）

### 3.1 [建议] 统一 plugins 工程及子模块版本声明至 0.2.2
- **涉及文件/路径**：13 个 pom（`dsh-java-plugins/pom.xml` 顶层、4 个聚合模块 pom、4 个 `*-plugin/pom.xml`、4 个 `*-app/pom.xml`），共 17 处 `0.2.1`→`0.2.2`
- **具体改动**：建议用 `mvn -f dsh-java-plugins/pom.xml versions:set -DnewVersion=0.2.2 -DprocessAllModules` 统一顶层及子模块版本；重点核验 `dsh-java-plugins/pom.xml:8`、`dsh-java-mall/pom.xml`、`dsh-java-mysql/pom.xml`、`dsh-java-oceanbase/pom.xml`、`dsh-java-dameng/pom.xml` 及其子模块 parent/自身版本。
- **依赖**：1.1
- **验收标准**：`grep -rn ">0.2.1<" dsh-java-plugins --include=pom.xml` 输出为空；17 处声明全部为 `0.2.2`。
- **级别**：【建议】

### 3.2 [建议] 升级 4 个 plugin 子模块的 `dsh-java-types` 坐标依赖至 0.2.2
- **涉及文件/路径**：`dsh-java-mysql/dsh-java-mysql-plugin/pom.xml:47`、`dsh-java-oceanbase/dsh-java-oceanbase-plugin/pom.xml:47`、`dsh-java-mall/dsh-java-mall-plugin/pom.xml:48`、`dsh-java-dameng/dsh-java-dameng-plugin/pom.xml:47`
- **具体改动**：将 `net.linlan.dsh:dsh-java-types` 依赖 `<version>0.2.1</version>` 改为 `0.2.2`，**保持 `<scope>provided</scope>`**；禁止使用 `LATEST`/`RELEASE`/版本区间。
- **依赖**：1.2、2.3（契约包 0.2.2 可解析）
- **验收标准**：4 处依赖版本均为显式 `0.2.2`，scope 仍为 `provided`；无浮动版本。
- **级别**：【建议】

### 3.3 [建议] 更新 plugins CHANGELOG
- **涉及文件/路径**：`dsh-java-plugins/CHANGELOG.md`
- **具体改动**：新增"0.2.2 与 dsh-java 对齐"条目，记录版本对齐与依赖坐标升级内容（沿用现有 `## 版本号：X` 格式）。
- **依赖**：3.1、3.2
- **验收标准**：CHANGELOG 存在 0.2.2 条目且内容与实际改动一致。
- **级别**：【建议】

### 3.4 [建议] plugins 构建验证与依赖树校验
- **涉及文件/路径**：`dsh-java-plugins/`
- **具体改动**：执行 `mvn -f dsh-java-plugins/pom.xml clean package -DskipTests`，并执行 `mvn dependency:tree -Dincludes=net.linlan.dsh:dsh-java-types`。
- **依赖**：3.1、3.2、2.3
- **验收标准**：构建成功、编译错误数 0；依赖树输出 `dsh-java-types:0.2.2:provided`，无 `0.2.1` 残留。
- **级别**：【建议】

---

## 4. dsh-java-ontology 升级对齐（建议项 · 版本对齐）

### 4.1 [建议] 统一 ontology 工程及子模块版本声明至 0.2.2
- **涉及文件/路径**：11 个 pom（`dsh-java-ontology/pom.xml:8`、`dsh-ontolab-siis/pom.xml:8` + 9 个子模块 pom），共 **14 处**（实测修正，spec §7 "25 处"为高估）
- **具体改动**：统一顶层及子模块 parent/自身版本 `0.2.1`→`0.2.2`；子模块清单：`dsh-onto-base`、`dsh-onto-plugin`、`dsh-onto-app`、`dsh-onto-flow`、`dsh-onto-metric`、`dsh-onto-qa`、`dsh-onto-viz`、`dsh-ontolab-siis-app`、`dsh-ontolab-siis-plugin`。
- **依赖**：1.1
- **验收标准**：`grep -rn ">0.2.1<" dsh-java-ontology --include=pom.xml` 输出为空；14 处声明全部为 `0.2.2`。
- **级别**：【建议】

### 4.2 [建议] 升级 ontology 3 处 `dsh-java-types` 坐标依赖至 0.2.2
- **涉及文件/路径**：`dsh-onto-base/pom.xml:45`、`dsh-onto-plugin/pom.xml:38`、`dsh-ontolab-siis/dsh-ontolab-siis-plugin/pom.xml:38`
- **具体改动**：`dsh-java-types` 依赖版本 `0.2.1`→`0.2.2`，保持 `scope=provided`；禁止浮动版本。
- **依赖**：1.2、2.3
- **验收标准**：3 处依赖版本均为显式 `0.2.2`，scope 保持 `provided`。
- **级别**：【建议】

### 4.3 [建议] 更新 ontology CHANGELOG 并修正版本位偏差
- **涉及文件/路径**：`dsh-java-ontology/CHANGELOG.md`（当前版本位为 `0.2.1-2`，与 pom `0.2.1` 不一致）
- **具体改动**：新增 0.2.2 条目；同时修正历史版本位偏差，使 CHANGELOG 版本位与 pom 声明对齐。
- **依赖**：4.1、4.2
- **验收标准**：CHANGELOG 版本位与 pom `0.2.1`/`0.2.2` 口径一致（消除 `0.2.1-2` 偏差）；0.2.2 条目存在。
- **级别**：【建议】

### 4.4 [建议] ontology 构建验证与依赖树校验
- **涉及文件/路径**：`dsh-java-ontology/`
- **具体改动**：执行 `mvn -f dsh-java-ontology/pom.xml clean package -DskipTests` 与 `mvn dependency:tree -Dincludes=net.linlan.dsh:dsh-java-types`。
- **依赖**：4.1、4.2、2.3
- **验收标准**：构建成功、错误数 0；依赖树输出 `dsh-java-types:0.2.2:provided`，无 `0.2.1` 残留。
- **级别**：【建议】

---

## 5. dsh-desktop 声明-构件统一（必须项）

### 5.1 [必须] 统一 desktop 三处配置版本声明至 0.2.2
- **涉及文件/路径**：`../../../dsh-desktop`（`"version": "0.2.1"`）、`../../../dsh-desktop`（`version = "0.2.1"`）、`../../../dsh-desktop`（`"version": "0.2.1"`）
- **具体改动**：三处 `0.2.1`→`0.2.2`，与已内嵌的 0.2.2 构件对齐。
- **依赖**：1.1
- **验收标准**：三处声明均为 `0.2.2`；无 0.2.1 与 0.2.2 混用。
- **级别**：【必须】

### 5.2 [必须] 统一 desktop 前端构建标识与默认版本常量
- **涉及文件/路径**：`../../../dsh-desktop`（`UI_BUILD_ID = "20261015-0.2.1-alpha.3"`）、`../../../dsh-desktop`（`useState("0.2.1")`）
- **具体改动**：将 `UI_BUILD_ID` 更新为 0.2.2 构建标识；`UpdateStatusBadge` 默认版本常量改为 `"0.2.2"`。
- **依赖**：5.1
- **验收标准**：两处均体现 0.2.2；界面显示版本与实际发布版本一致。
- **级别**：【必须】

### 5.3 [必须] 校验 desktop 内嵌 JAR 与主工程 0.2.2 构件一致
- **涉及文件/路径**：`../../../dsh-desktop`、`../../../dsh-desktop`（`agent:copy` 已引用 `dsh-java-app-0.2.2-exec.jar`）、`package.json` 的 `agent:verify` 钩子
- **具体改动**：重新执行 `npm run agent:copy` 拉取 0.2.2 exec JAR；用 `shasum -a 256` 比对内嵌 JAR 与任务 2.4 基准哈希；将 `agent:verify` 由"存在性校验"扩展为"哈希一致性校验"。
- **依赖**：2.4、5.1
- **验收标准**：内嵌 JAR SHA-256 == 主工程 0.2.2 exec JAR SHA-256（基准 `991e43b9…c3f951`）；版本滞后即阻断桌面端发布（spec §5.4.1.5）。
- **级别**：【必须】

### 5.4 [必须] 更新 desktop CHANGELOG 并重新打包
- **涉及文件/路径**：`../../../dsh-desktop`（当前最新为 `[0.2.1]`）、Tauri 打包产物
- **具体改动**：新增 0.2.2 条目（记录声明对齐与内嵌 JAR 升级）；执行 `npm run tauri:build` 重新打包桌面安装包。
- **依赖**：5.1、5.2、5.3
- **验收标准**：CHANGELOG 存在 0.2.2 条目；桌面安装包（dmg/msi 等）内嵌 JAR 为 0.2.2 且哈希一致。
- **级别**：【必须】

### 5.5 [必须] desktop 声明-构件一致性检查
- **涉及文件/路径**：`../../../dsh-desktop`（声明载体 + 内嵌构件）
- **具体改动**：扫描 4 个声明载体（package.json / Cargo.toml / tauri.conf.json / App.tsx + UpdateStatusBadge）与内嵌 JAR，确认声明版本与构件版本一致。
- **依赖**：5.1、5.2、5.3
- **验收标准**：声明版本全为 0.2.2，内嵌构件派生版本亦为 0.2.2；无"版本滞后"告警。
- **级别**：【必须】

---

## 6. dsh-mobile 契约回归（建议项 · 回归优先）

### 6.1 [建议] 修正 mobile 契约夹具引用路径为版本化目录
- **涉及文件/路径**：`dsh-mobile/shared/src/commonTest/kotlin/net/linlan/dsh/dsh/DshContractTest.kt:16`（注释仍指旧路径 `docs/spec/contract/fixtures`）
- **具体改动**：将引用说明修正为版本化目录 `dsh-java/docs/spec/0.2.2/contract/fixtures`（与 desktop `tests/unit/contract.test.ts:18` 口径一致）。
- **依赖**：1.1
- **验收标准**：测试代码中引用的夹具目录为 `docs/spec/0.2.2/contract/fixtures`；无旧路径残留。
- **级别**：【建议】

### 6.2 [可选] 评估并同步新增 `feishu-bots.json` 夹具镜像
- **涉及文件/路径**：`dsh-mobile/shared/src/commonTest/.../DshContractTest.kt`（内嵌镜像）、`dsh-java/docs/spec/0.2.2/contract/fixtures/feishu-bots.json`
- **具体改动**：因 KMP commonTest 无通用文件 IO 采用内嵌镜像；当 `contractVersion` 未变更时可不新增镜像，如后续契约升级需固化到 0.2.2 目录。
- **依赖**：6.1
- **验收标准**：`contractVersion=1` 不变时可不新增；如新增则镜像内容与 canonical fixtures 一致。
- **级别**：【可选】

### 6.3 [建议] 执行 mobile 契约回归测试
- **涉及文件/路径**：`DshContractTest.kt`（REST + SSE 契约测试）
- **具体改动**：运行 KMP `commonTest` 的 `DshContractTest`，验证 `contractVersion=1` 未被破坏。
- **依赖**：6.1、2.3
- **验收标准**：`DshContractTest` 全部通过；`contractVersion` 校验通过（spec §4.5.4 向后兼容）。
- **级别**：【建议】

---

## 7. dsh-java-release 重新打包（建议项 · 重新打包）

### 7.1 [建议] 更新 release CHANGELOG
- **涉及文件/路径**：`dsh-java-release/CHANGELOG.md`（当前最新为 `0.2.1`）
- **具体改动**：新增 0.2.2 重新打包条目，记录构件收集来源与变更。
- **依赖**：1.1
- **验收标准**：CHANGELOG 存在 0.2.2 条目。
- **级别**：【建议】

### 7.2 [建议] 重建 dist 运行目录（收集 0.2.2 构件）
- **涉及文件/路径**：`dsh-java-release/package.sh`（`find_jar` 按"版本号最大"规则 `sort | tail -1` 收集）、`dsh-java-release/dist/`（`dsh-java-app.jar` + `apps/` + `plugins/` + `start.sh` + `workspaces/`）
- **具体改动**：执行 `./package.sh --build`，从 `../dsh-java`、`../dsh-java-plugins` 的 `target` 目录收集 0.2.2 exec 构件重建 dist。
- **依赖**：2.4、3.4（plugins 构件就绪）
- **验收标准**：`dist/dsh-java-app.jar` 哈希 == 主工程 0.2.2 exec JAR 哈希；dist 内插件构件为 0.2.2。
- **级别**：【建议】

### 7.3 [建议] 刷新 release 根目录缓存 JAR
- **涉及文件/路径**：`dsh-java-release/dsh-java-app.jar`（当前为 53523970 字节的旧构件）
- **具体改动**：随重新打包同步刷新根目录缓存 JAR 至 0.2.2 构件。
- **依赖**：7.2
- **验收标准**：根目录 `dsh-java-app.jar` 与 `dist/dsh-java-app.jar` 及主工程 0.2.2 exec JAR 哈希一致。
- **级别**：【建议】

### 7.4 [可选] 同步 release 数据库初始化 SQL 副本
- **涉及文件/路径**：`dsh-java-release/db/dsh_java.sql`（当前 24 张表，缺 0.2.2 新增 `feishu_bot`；主工程 schema 31 张表）
- **具体改动**：仅在 release 以 standalone/H2 交付时执行；将 `feishu_bot` 等增量表同步至副本，使副本与主工程 schema 对齐。默认 `db.sync.enabled=false`。
- **依赖**：7.2
- **验收标准**：若启用 → 副本表数与主工程 31 张一致；若关闭 → 记录"维持现状，standalone 模式自动建表兜底"的风险说明。
- **级别**：【可选】

---

## 8. 发布编排与产物校验（M3）

### 8.1 [必须] 发布前一致性红线校验
- **涉及文件/路径**：各工程声明载体（pom / package.json / Cargo.toml / tauri.conf.json）、内嵌 JAR
- **具体改动**：执行版本一致性校验：①被判定"需升级"工程的全部声明载体必须等于基线 `0.2.2`；②禁止浮动版本（`LATEST`/`RELEASE`/区间）；③内嵌 JAR 哈希与主工程一致。
- **依赖**：3.1、4.1、5.1、5.3、7.2
- **验收标准**：三项红线全部通过；任一违规输出文件+行号明细并阻断发布。
- **级别**：【必须】

### 8.2 [必须] 按序发布（契约包 → 插件瘦 JAR → ontology → 桌面/移动 → release）
- **涉及文件/路径**：Maven Central、GitHub Releases / 内部归档
- **具体改动**：按 `契约包 → plugins 瘦 JAR → ontology → desktop/mobile → release` 顺序编排发布；desktop/mobile 安装包与 release dist 走 GitHub Releases/内部归档（双渠道）。
- **依赖**：2.3、8.1
- **验收标准**：发布顺序满足"契约包先发布且可用"；各渠道产物发布成功；工单状态由"构建通过"置为"发布完成"（spec §5.4.1.2）。
- **级别**：【必须】

### 8.3 [必须] 发布产物可解析性校验
- **涉及文件/路径**：Maven Central / GitHub Releases
- **具体改动**：检查 `net.linlan.dsh:*:0.2.2` 各坐标在目标仓库可解析，桌面/移动安装包可下载。
- **依赖**：8.2
- **验收标准**：所有发布坐标可解析、安装包可获取；无 0.2.1 混用。
- **级别**：【必须】

---

## 9. 回归验证与验收

### 9.1 [建议] 各工程独立构建验证
- **涉及文件/路径**：`dsh-java`、`dsh-java-plugins`、`dsh-java-ontology`
- **具体改动**：分别执行 `mvn -f <工程>/pom.xml clean package -DskipTests`。
- **依赖**：3.1、4.1、8.1
- **验收标准**：全部工程构建成功，编译错误数为 0（spec §5.4.1.1）。
- **级别**：【建议】

### 9.2 [建议] 依赖树与版本一致性校验（无 0.2.1 残留）
- **涉及文件/路径**：`dsh-java-plugins`、`dsh-java-ontology`
- **具体改动**：执行 `mvn dependency:tree -Dincludes=net.linlan.dsh:dsh-java-types`；扫描各声明载体版本号。
- **依赖**：9.1
- **验收标准**：依赖树输出 `dsh-java-types:0.2.2:provided`；所有声明载体版本等于 `0.2.2`，无 0.2.1 残留。
- **级别**：【建议】

### 9.3 [必须] 内嵌产物哈希校验
- **涉及文件/路径**：`../../../dsh-desktop`、`dsh-java-release/dist/dsh-java-app.jar`、`dsh-java-release/dsh-java-app.jar`
- **具体改动**：`shasum -a 256` 比对上述内嵌 JAR 与主工程 `dsh-java-app-0.2.2-exec.jar` 哈希。
- **依赖**：5.3、7.2、7.3
- **验收标准**：全部哈希完全一致；任何不一致即阻断对应产物发布。
- **级别**：【必须】

### 9.4 [建议] 契约回归（desktop + mobile）
- **涉及文件/路径**：`../../../dsh-desktop`、`dsh-mobile/.../DshContractTest.kt`
- **具体改动**：运行 desktop `vitest` 契约测试与 mobile `DshContractTest`。
- **依赖**：6.3、5.4
- **验收标准**：全部通过；`contractVersion` 未破坏。
- **级别**：【建议】

### 9.5 [可选] 四宿主插件 app 端到端冒烟
- **涉及文件/路径**：mysql / mall / oceanbase / dameng 四个 `*-app` 运行环境（由 release dist 组装）
- **具体改动**：使用 0.2.2 dist 启动四个插件 app 宿主，验证运行期契约包与主程序联动正常。
- **依赖**：7.2、8.3
- **验收标准**：四个宿主均可启动并完成基本调用；无契约解析错误。
- **级别**：【可选】

---

## 10. 文档归档与结项

### 10.1 [建议] 汇总核对各工程 CHANGELOG 更新
- **涉及文件/路径**：`dsh-java-plugins/CHANGELOG.md`、`dsh-java-ontology/CHANGELOG.md`、`../../../dsh-desktop`、`dsh-java-release/CHANGELOG.md`
- **具体改动**：核对 4 个工程 CHANGELOG 均含 0.2.2 对齐条目（mobile 无 CHANGELOG，如需补充则新建 `dsh-mobile/CHANGELOG.md`）。
- **依赖**：3.3、4.3、5.4、7.1
- **验收标准**：需升级工程的 CHANGELOG 均存在本次版本对齐条目（spec §4.4.1）。
- **级别**：【建议】

### 10.2 [建议] 登记"待统一"项与残留风险
- **涉及文件/路径**：`.codeartsdoer/specs/version_linkage/tasks.md`（本文件）/ 结项记录
- **具体改动**：登记版本位口径（本期维持补丁位，建议自 0.3.0 起改用次版本位）、mobile 内嵌镜像遗漏风险、release db 副本漂移风险等。
- **依赖**：8.3
- **验收标准**：残留风险有明确归属人与后续措施；"待统一"项登记完毕。
- **级别**：【建议】

### 10.3 [建议] 归档联动升级结论
- **涉及文件/路径**：`.codeartsdoer/specs/version_linkage/`（spec.md / design.md / tasks.md）
- **具体改动**：将本次升级的依赖边清单、影响判定、工单执行状态与验收结果落档，供后续版本复现判定（spec §4.4.2）。
- **依赖**：10.1、10.2
- **验收标准**：结论文档齐全，含实测事实与验收基线；可复现。
- **级别**：【建议】

### 10.4 [必须] 确认 dsh-ontology 不纳入升级范围
- **涉及文件/路径**：`dsh-ontology/`（仅 LICENSE / README 占位，无版本声明、无依赖边）
- **具体改动**：确认其无坐标依赖、无内嵌构件、无契约引用，判定为"无关"，不纳入升级清单（spec §5.1.1.5）。
- **依赖**：1.3
- **验收标准**：清单中明确标注 `dsh-ontology` 为"无关、无需升级"。
- **级别**：【必须】

---

## 附：任务依赖关系速览

| 任务 | 前置依赖 | 可并行 |
|------|---------|--------|
| 1.1 | — | — |
| 1.2 | 1.1 | 1.3、1.4 |
| 2.1 | 1.1 | 2.4 |
| 2.2 | 2.1（且 1.2 触发） | — |
| 2.3 | 1.2、2.2 | — |
| 3.x | 1.1 / 2.3 | 与 4.x、6.x、7.x 并行 |
| 4.x | 1.1 / 2.3 | 与 3.x、6.x、7.x 并行 |
| 5.x | 2.4、5.1 | 声明改动可与 3.x/4.x 并行 |
| 6.x | 2.3 | 与 3.x/4.x/7.x 并行 |
| 7.x | 2.4、3.4 | 与 6.x 并行 |
| 8.1 | 3.1、4.1、5.1、5.3、7.2 | — |
| 8.2 | 2.3、8.1 | — |
| 9.x | 8.1 / 5.3 / 7.2 | 9.1 与 9.3 可并行 |
| 10.x | 8.3 / 9.x | — |

**关键路径**：1.2 → 2.2 → 2.3 → 5.3 → 8.1 → 8.2 → 9.3 → 10.3

---

## 附：执行状态记录（2026-11-03）

### 已完成并本地验证

| 任务 | 状态 | 证据 |
|------|------|------|
| 1.3 依赖边清单落档 | 完成 | 见 spec.md §7 / design.md §1.2 |
| 1.4 坐标系口径 | 完成 | 全部改动文件坐标为 `net.linlan.dsh` |
| 2.1 契约包二进制兼容核验 | 完成 | 0.2.1→0.2.2 `dsh-java-types` 本版本无接口变更，下游二进制兼容 |
| 2.4 主工程 0.2.2 exec JAR | 完成 | `dsh-java-app-0.2.2-exec.jar`，SHA-256 `991e43b9…c3f951`（82809167 字节） |
| 3.1/3.2 plugins 版本对齐 | 完成 | 13 pom / 17 处全部 `0.2.2`，无 `0.2.1` 残留 |
| 3.3 plugins CHANGELOG | 完成 | 新增 0.2.2 条目 |
| 3.4 plugins 构建+依赖树 | 完成 | `mvn package` 成功；依赖树 `dsh-java-types:0.2.2:provided` ×4 |
| 4.1/4.2 ontology 版本对齐 | 完成 | 11 pom / 14 处全部 `0.2.2`，无 `0.2.1` 残留 |
| 4.3 ontology CHANGELOG | 完成 | 新增 0.2.2 条目并统一版本位口径（`0.2.1-1/2` → `0.2.1` 迭代） |
| 4.4 ontology 构建+依赖树 | 完成 | `mvn package` 成功；依赖树 `dsh-java-types:0.2.2:provided` ×3 |
| 5.1/5.2 desktop 声明统一 | 完成 | package.json / Cargo.toml / tauri.conf.json / App.tsx / UpdateStatusBadge 全部 `0.2.2` |
| 5.3 desktop 内嵌 JAR 一致 | 完成 | 内嵌 JAR SHA-256 == 主工程 exec JAR（`991e43b9…c3f951`） |
| 5.4 desktop CHANGELOG | 完成 | 新增 [0.2.2] 条目（`tauri:build` 重打包待 CI） |
| 5.5 desktop 声明-构件一致性 | 完成 | 5 处声明 + 内嵌构件均为 0.2.2 |
| 6.1 mobile 夹具路径版本化 | 完成 | `DshContractTest.kt` 注释改为 `docs/spec/0.2.2/contract/fixtures` |
| 7.1 release CHANGELOG | 完成 | 新增 0.2.2 条目 |
| 7.2/7.3 release 重新打包 | 完成 | `dist/dsh-java-app.jar` 与根目录缓存哈希 == 主工程 exec JAR（`991e43b9…c3f951`） |
| 8.1 一致性红线校验 | 完成 | 无 `0.2.1` 残留、无浮动版本、内嵌 JAR 一致 |
| 9.1/9.2 构建+依赖树 | 完成 | 同上 |
| 9.3 内嵌产物哈希校验 | 完成 | desktop 内嵌、release dist、release 根目录三处哈希一致 |
| 9.4 desktop 契约测试 | 完成 | vitest 30 tests passed |
| 10.4 dsh-ontology 排除 | 完成 | `dsh-ontology/` 无版本声明/依赖边，判定无关 |

### 升级过程暴露并修复的既有缺陷（超出原任务范围）

- `dsh-ontolab-siis-app/pom.xml` 与 `dsh-ontolab-siis-plugin/pom.xml` 的 `<parent>` 缺少 `<relativePath>`，默认 `../pom.xml` 指向不清，导致离线构建无法解析 `dsh-java-ontology:0.2.2` 父 POM。已补 `<relativePath>../../pom.xml</relativePath>`，ontology 构建恢复通过。

### 待人工/CI 执行（依赖外部环境、凭据或网络）

| 任务 | 阻塞原因 |
|------|---------|
| 1.1 建立 `release/0.2.2` 升级分支 | 涉及 git 分支操作，需用户确认 |
| 1.2/2.2/2.3 契约包 0.2.2 远端发布与门禁 | 需 Maven Central 凭据与外网（本期已在本地 m2 安装 0.2.2 以供构建验证） |
| 6.3/9.4(mobile) mobile 契约回归 | Gradle 分发包下载超时（无外网），需 CI |
| 8.2/8.3 正式发布（Maven Central + GitHub Releases） | 需发布凭据与外网 |
| 9.5 四宿主端到端冒烟 | 需完整运行环境 |
| 10.1~10.3 CHANGELOG 汇总与结项归档 | 依赖上述发布结果 |