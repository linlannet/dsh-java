# Spring Boot 3.3.2 → 3.5.16 升级编码任务清单

> 本文档将 `design.md` 的技术方案转化为可执行、可验收的编码任务。任务按业务功能垂直切割，遵循"被依赖者在前"的有序性原则。
>
> **核心结论**：源码零适配、配置零适配，仅需修改根 `pom.xml` 3 处属性/版本值，通过线性验证链路 V1–V8 确认升级成功。
>
> **改动总览**：
> - C1：`pom.xml:59` spring-boot.version `3.3.2` → `3.5.16`
> - C2：`pom.xml:60` mybatis-spring-boot.version `3.0.4` → `3.0.5`
> - C3：`pom.xml:98` maven-surefire-plugin `2.22.2` → `3.2.5`
>
> **验证链路**：V1（基线记录）→ V2（清理）→ V3（全量 install）→ V4（冒烟测试）→ V5（预置插件测试）→ V6（app 全量回归）→ V7（插件模块 + BOM 核查）→ V8（行为不变性 + 可重复性）

---

## 1. 升级前基线确认与准备

**写作指导说明**：本组任务确保升级前留存可对照的基线数据，并在干净工作区上开始升级，避免本地仓库旧构件残留（design.md §2.6.1 R8 已识别此陷阱）。

### 1.1 记录升级前测试基线数量
- [ ] 在升级前（spring-boot.version 仍为 3.3.2）执行 `mvn clean install -Dsurefire.useFile=false`，记录全量 Tests run 总数、各模块 Tests run 数量，写入临时基线文件 `/tmp/upgrade_baseline.txt`（含 domain 37 文件、infrastructure 12 文件、app 模块 2 文件对应的全部方法数）
- [ ] 单独记录 app 模块基线：执行 `mvn test -pl dsh-java-app -Dsurefire.useFile=false`，记录 Tests run 数量（预期含 ApplicationIntegrationSmokeTest 1 个 + PresetPluginLoaderTest 4 个方法），作为 V6 回归对比基准

### 1.2 确认工作区干净与本地仓库清理
- [ ] 执行 `git status` 确认工作区无未提交变更；若有无关变更先 stash 或提交，确保升级 diff 仅含 pom.xml 改动
- [ ] 执行 `git checkout -b upgrade/springboot-3.5.16` 创建升级专用分支，便于失败时回滚
- [ ] 清理本地仓库旧 0.2.0 构件残留：`rm -rf ~/.m2/repository/net/linlan/dsh/dsh-java-*/0.2.0 ~/.m2/repository/net/linlan/dsh/sample-tools-plugin/0.2.0`（规避 design.md §2.6.1 R8 多模块 jar 引用陷阱）

---

## 2. 执行 pom.xml 版本属性变更

**写作指导说明**：本组任务是本次升级唯一产生代码 diff 的环节，对应 design.md §2.4.1 必改项 C1/C2/C3，全部集中在根 `pom.xml`。三处改动相互独立但建议一次性完成后再验证。

### 2.1 修改 spring-boot.version 属性（C1）
- [ ] 编辑 `/Users/mac/liubai/linlannet/dsh-java/pom.xml` 第 59 行，将 `<spring-boot.version>3.3.2</spring-boot.version>` 改为 `<spring-boot.version>3.5.16</spring-boot.version>`
- [ ] 验证改动：执行 `grep -n "spring-boot.version" pom.xml` 确认第 59 行值为 `3.5.16`，且全工程仅此一处定义该属性（对应 spec §5.1.1 规则 1、规则 4）

### 2.2 修改 mybatis-spring-boot.version 属性（C2）
- [ ] 编辑 `/Users/mac/liubai/linlannet/dsh-java/pom.xml` 第 60 行，将 `<mybatis-spring-boot.version>3.0.4</mybatis-spring-boot.version>` 改为 `<mybatis-spring-boot.version>3.0.5</mybatis-spring-boot.version>`
- [ ] 验证改动：执行 `grep -n "mybatis-spring-boot.version" pom.xml` 确认第 60 行值为 `3.0.5`（对应 spec §5.2.1 规则 1，design.md §1.2.2 判定 3.0.5 为最小兼容升级）

### 2.3 修改 maven-surefire-plugin 版本（C3）
- [ ] 编辑 `/Users/mac/liubai/linlannet/dsh-java/pom.xml` 第 98 行，将 `<version>2.22.2</version>` 改为 `<version>3.2.5</version>`（该行位于 pluginManagement → maven-surefire-plugin 节点内）
- [ ] 验证改动：执行 `sed -n '95,99p' pom.xml` 确认 maven-surefire-plugin 的 version 为 `3.2.5`（对应 spec §5.2.1 规则 2，design.md §1.2.3 判定升级以规避冒烟测试偶发失败）

### 2.4 确认改动范围最小化
- [ ] 执行 `git diff pom.xml` 确认 diff 仅含上述 3 行变更，无多余改动
- [ ] 执行 `git diff --stat` 确认全工程仅 `pom.xml` 一个文件被修改，子模块 pom.xml、Java 源码、配置文件、测试文件均无改动（对应 spec §5.3.1 规则 5 最小适配原则）

---

## 3. 全量构建验证（V2 + V3）

**写作指导说明**：本组任务对应 design.md §2.5 验证链路 V1（编译）+ V2（全量 install）。必须在 1.2 本地仓库清理之后、4 回归验证之前执行，因 app 模块测试依赖本地仓库中 install 后的升级版子模块构件（spec §5.4.1 规则 2）。

### 3.1 执行全量 clean install
- [ ] 在项目根目录执行 `mvn clean install -Dsurefire.useFile=false`，确认 BUILD SUCCESS
- [ ] 确认全部模块构建通过：dsh-java-types、dsh-java-domain、dsh-java-api、dsh-java-case、dsh-java-infrastructure、dsh-java-trigger、dsh-java-app、plugins/sample-tools-plugin、plugins/dsh-plugin-archetype 共 9 个模块均 BUILD SUCCESS
- [ ] 确认本地仓库已写入升级后构件：`ls ~/.m2/repository/net/linlan/dsh/dsh-java-app/0.2.0/` 存在最新 jar（对应 spec §5.4.1 规则 1）

### 3.2 确认全量测试通过且数量不退化
- [ ] 从 `mvn clean install` 输出中汇总 Tests run 总数，与 1.1 记录的基线对比，确认数量一致（Failures: 0, Errors: 0, Skipped: 0）
- [ ] 确认 domain 层 37 个测试文件、infrastructure 层 12 个测试文件（含 archunit 架构测试）全部通过（对应 spec §5.5.1 规则 4、§5.5.3 异常场景 4）

---

## 4. 回归测试验证（V4 + V5 + V6）

**写作指导说明**：本组任务对应 design.md §2.5 V3（冒烟）+ V4（预置插件）+ V5（app 全量回归）。必须在 3.1 全量 install 成功之后执行，否则 app 模块会拉取本地仓库旧版本子模块 jar。

### 4.1 执行冒烟测试（V4）
- [ ] 执行 `mvn test -pl dsh-java-app -Dtest=ApplicationIntegrationSmokeTest -Dsurefire.useFile=false`，确认 Tests run: 1, Failures: 0, Errors: 0
- [ ] 确认 5 个核心端点全部返回 HTTP 200 且响应体包含预期片段：`/`（含 "DeepSeek Harness"）、`/api/harness/config/effective`（含 "\"00000\""）、`/api/harness/plugins`、`/api/harness/settings/models`、`/api/agent/workspaces`（对应 spec §5.5.1 规则 1）
- [ ] 检查测试输出日志无 "Unknown property"、"Failed to bind properties"、"BeanDefinitionStoreException" 等配置/Bean 异常（对应 spec §5.3.3 异常场景 2、3）

### 4.2 执行预置插件加载器测试（V5）
- [ ] 执行 `mvn test -pl dsh-java-app -Dtest=PresetPluginLoaderTest -Dsurefire.useFile=false`，确认 Tests run: 4, Failures: 0, Errors: 0
- [ ] 确认 4 个测试方法全部通过：restoresPersistedActivePluginAfterHostRestart、doesNotRestoreActivePresetTwice、reconcilesFailedRegistryStatusFromRunningPlugin、retriesPersistedFailedPluginAfterHostRestart（对应 spec §5.5.1 规则 2）

### 4.3 执行 app 模块全量回归（V6）
- [ ] 执行 `mvn test -pl dsh-java-app -Dsurefire.useFile=false`，确认 BUILD SUCCESS
- [ ] 对比 Tests run 数量与 1.1 记录的 app 模块基线，确认数量一致、Failures: 0, Errors: 0, Skipped: 0（对应 spec §5.5.1 规则 3、§5.5.3 异常场景 3）
- [ ] 确认无测试被 `@Disabled`/`@Ignore`/excludes 跳过（对应 spec §5.5.1 规则 6 禁止禁用测试）

---

## 5. 插件模块与 BOM 生效验证（V7）

**写作指导说明**：本组任务对应 design.md §2.5 V6（插件模块）+ V7（BOM 生效核查），确认 BOM 升级已正确传导至全部依赖，且插件模块兼容。

### 5.1 验证 sample-tools-plugin 插件模块构建
- [ ] 执行 `mvn package -pl plugins/sample-tools-plugin`，确认 BUILD SUCCESS 并产出 `plugins/sample-tools-plugin/target/sample-tools-plugin-0.2.0.jar`（对应 spec §5.4.1 规则 3）

### 5.2 验证 dsh-plugin-archetype 不受影响
- [ ] 执行 `git diff --stat plugins/dsh-plugin-archetype/` 确认该目录无任何文件改动（对应 spec §5.4.1 规则 4，archetype 独立 pom 无 parent）

### 5.3 执行 BOM 生效核查
- [ ] 执行 `mvn dependency:tree -Dincludes=org.springframework.boot:*,org.mybatis.spring.boot:mybatis-spring-boot-starter -pl dsh-java-app`，确认输出中 spring-boot-starter-web/jdbc/test 等构件版本为 3.5.16 对应版本
- [ ] 确认输出中 `org.mybatis.spring.boot:mybatis-spring-boot-starter:jar:3.0.5`（对应 spec §5.1.1 规则 2、§5.2.1 规则 1）
- [ ] 确认子模块 pom.xml 中无显式 spring-boot 版本硬编码：`grep -rn "3.5.16" --include=pom.xml .` 仅命中根 pom.xml 第 59 行（对应 spec §5.1.1 规则 3）

---

## 6. 行为不变性与可重复性验证（V8）

**写作指导说明**：本组任务对应 design.md §2.5 V8（行为不变性）+ spec §4.2 规则 3（冒烟可重复性），是升级成功的最终确认。

### 6.1 核查测试文件 diff 为空
- [ ] 执行 `git diff --stat -- '**/src/test/**'` 确认全部测试文件无改动（对应 spec §5.3.1 规则 6 禁止改测试断言、§5.5.1 规则 5 行为不变性）
- [ ] 执行 `git diff --stat -- '*.yml' '*.yaml'` 确认配置文件无改动（对应 spec §5.3.1 规则 2 配置零适配）

### 6.2 冒烟测试连续 3 次可重复性验证
- [ ] 连续执行 3 次冒烟测试：`for i in 1 2 3; do mvn test -pl dsh-java-app -Dtest=ApplicationIntegrationSmokeTest -Dsurefire.useFile=false; done`，确认 3 次均 Tests run: 1, Failures: 0, Errors: 0，无偶发性失败（对应 spec §4.2 规则 3 冒烟测试可重复性）

### 6.3 确认 Java 版本与 Maven 版本基线不变
- [ ] 执行 `grep -n "java.version" pom.xml` 确认第 55 行仍为 `<java.version>17</java.version>`（对应 spec §4.5 规则 1、§6.1 规则 3）
- [ ] 执行 `mvn -version` 确认 Maven 版本仍为 3.9.x（对应 spec §4.5 规则 2）

---

## 7. 条件分支任务（仅验证失败时触发）

**写作指导说明**：本组任务对应 design.md §2.4.3 条件改项 O1–O4，是"修复中"状态的白名单动作。**仅当 3–6 验证阶段出现对应失败时才执行**，首选方案为最小变更（保持 5.8.2 / 3.0.5 / 3.2.5 不变）。触发时需记录失败现象与触发依据。

### 7.1 O1：移除 dsh-java-domain 显式 junit-bom 5.8.2（仅当 domain 测试报 junit 版本冲突时触发）
- [ ] 触发条件：3.1 全量 install 或 3.2 domain 测试阶段报 `NoClassDefFoundError` / `NoSuchMethodError` 且栈指向 junit-platform 版本不匹配
- [ ] 触发后操作：编辑 `dsh-java-domain/pom.xml`，移除 `<dependencyManagement>` 中 junit-bom 5.8.2 的 import 声明，移除 junit-jupiter 依赖的显式 `<version>5.8.2</version>`，由根 BOM 统一管理（5.12.x）
- [ ] 触发后重新执行 `mvn clean install -pl dsh-java-domain -Dsurefire.useFile=false` 确认 domain 测试通过，再回到任务 3 重新全量验证（对应 spec §5.2.1 规则 3、§6.2 规则 2）

### 7.2 O2：移除 dsh-java-api 显式 junit-jupiter 5.8.2（仅当 api 测试报 junit 版本冲突时触发）
- [ ] 触发条件：3.1 全量 install 或 api 模块测试阶段报 junit 版本冲突（与 O1 同源）
- [ ] 触发后操作：编辑 `dsh-java-api/pom.xml` 第 31 行附近，移除 junit-jupiter 依赖的显式 `<version>5.8.2</version>`，由根 BOM 管理
- [ ] 触发后重新执行 `mvn clean install -pl dsh-java-api -Dsurefire.useFile=false` 确认 api 测试通过，再回到任务 3 重新全量验证

### 7.3 O3：mybatis-spring-boot-starter 回退至 3.1.0（仅当 3.0.5 自动配置失效时触发）
- [ ] 触发条件：4.1 冒烟测试启动阶段报 `NoSuchBeanDefinitionException` for Mapper，或 MyBatis 自动配置失效（design.md §2.6.1 R1）
- [ ] 触发后操作：编辑 `pom.xml` 第 60 行，将 `<mybatis-spring-boot.version>3.0.5</mybatis-spring-boot.version>` 改为 `<mybatis-spring-boot.version>3.1.0</mybatis-spring-boot.version>`
- [ ] 触发后重新执行 `mvn clean install` 再回到任务 4 重新回归验证；若 3.1.0 仍失败则进入任务 8 回滚

### 7.4 O4：maven-surefire-plugin 回退至 3.5.2（仅当 3.2.5 出现 surefire 内部异常时触发）
- [ ] 触发条件：3.1 或 4.x 阶段报 surefire 内部异常，或测试未被执行（Tests run: 0）（design.md §2.6.1 R3）
- [ ] 触发后操作：编辑 `pom.xml` 第 98 行，将 `<version>3.2.5</version>` 改为 `<version>3.5.2</version>`
- [ ] 触发后重新执行 `mvn clean install` 再回到任务 4 重新回归验证；若 3.5.2 仍失败则进入任务 8 回滚

---

## 8. 回滚预案（仅当无法修复时触发）

**写作指导说明**：本组任务对应 design.md §2.6.2 回滚策略，触发条件为 V2/V3/V5 失败且无法通过 O1–O4 修复，或升级 diff 超出必改+条件改范围（触及业务逻辑/测试断言）。

### 8.1 执行回滚
- [ ] 触发条件（满足任一）：3.1 全量 install 失败且 O1–O4 无法修复；6.2 冒烟测试连续 3 次出现偶发失败；4.3 测试数量减少且无法定位；升级 diff 触及业务逻辑/测试断言
- [ ] 回退 pom.xml 变更：`git checkout pom.xml`
- [ ] 若触发了 O1/O2，一并回退：`git checkout dsh-java-domain/pom.xml dsh-java-api/pom.xml`
- [ ] 清理本地仓库升级后构件：`rm -rf ~/.m2/repository/net/linlan/dsh/dsh-java-*/0.2.0 ~/.m2/repository/net/linlan/dsh/sample-tools-plugin/0.2.0`

### 8.2 确认回滚成功
- [ ] 执行 `mvn clean install` 确认 BUILD SUCCESS，项目回到升级前基线（spring-boot.version=3.3.2、mybatis=3.0.4、surefire=2.22.2）
- [ ] 记录回滚原因，更新 spec.md 或重新评估升级方案（对应 design.md §2.6.2 回滚后状态）

---

## 9. 验收确认与归档

**写作指导说明**：本组任务是升级交付的最终确认，对照 spec.md 全部验收标准与 design.md §2.7 追溯矩阵，确保无遗漏。

### 9.1 验收标准对照确认
- [ ] 确认 spec §5.1.1 规则 1 满足：`grep -n "spring-boot.version" pom.xml` 显示 3.5.16
- [ ] 确认 spec §5.2.1 规则 1 满足：mybatis-spring-boot-starter 为 3.0.5（或条件改项后的 3.1.0）
- [ ] 确认 spec §5.2.1 规则 2 满足：maven-surefire-plugin 为 3.2.5（或条件改项后的 3.5.2）
- [ ] 确认 spec §5.4.1 规则 1 满足：`mvn clean install` BUILD SUCCESS
- [ ] 确认 spec §5.5.1 规则 1 满足：ApplicationIntegrationSmokeTest 5 端点全部通过
- [ ] 确认 spec §5.5.1 规则 2 满足：PresetPluginLoaderTest 4 方法全部通过
- [ ] 确认 spec §5.5.1 规则 3 满足：app 模块 Tests run = 升级前基线
- [ ] 确认 spec §5.5.1 规则 5 满足：测试文件 diff 为空，行为不变性成立
- [ ] 确认 spec §4.2 规则 3 满足：冒烟测试连续 3 次通过

### 9.2 变更范围最终确认
- [ ] 执行 `git diff --stat` 确认最终改动文件清单：预期仅 `pom.xml` 一个文件（若触发 O1/O2 则增加 dsh-java-domain/pom.xml、dsh-java-api/pom.xml）
- [ ] 执行 `git diff pom.xml` 确认改动行数：预期 3 行（C1/C2/C3），无业务逻辑、无测试断言、无配置文件改动（对应 spec §5.3.1 规则 5、§5.5.1 规则 6）

### 9.3 提交升级变更
- [ ] 执行 `git add pom.xml && git commit -m "upgrade: Spring Boot 3.3.2 → 3.5.16, mybatis 3.0.4 → 3.0.5, surefire 2.22.2 → 3.2.5"` 提交变更
- [ ] 归档验证记录：将 V1–V8 各阶段输出摘要、Tests run 对比、BOM 依赖树关键行写入归档文件 `/Users/mac/liubai/linlannet/dsh-java/.codeartsdoer/specs/springboot_upgrade_3_5_16/verification_record.md`
- [ ] 确认升级分支 `upgrade/springboot-3.5.16` 可合并至主分支，升级完成
