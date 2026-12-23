# dsh-java-app 模块 fat jar 跳过上传配置 技术设计文档

> 版本：0.2.0 | 对应需求规格：`.codeartsdoer/specs/deploy_skip_app/spec.md`（v0.2.0，420 行）
> 适用项目：dsh-java（多模块 Maven 项目，groupId=net.linlan.dsh，version=0.2.0）
> 发布目标：Maven Central（central.sonatype.org），通过 `central-publishing-maven-plugin` 0.10.0
> 设计阶段：增量设计（design.md），不包含详细代码实现

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

本需求为"抑制特定产物远程上传"的细粒度配置型需求，存量代码中与发布链路相关的已实现功能如下表。匹配度评估依据为"该存量功能能否直接满足对应需求验收条件（AC-1~AC-12）而无需改造"。

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
|---------|---------|---------|--------|
| 全模块编译/测试/repackage 正常执行（AC-7/AC-8/AC-9） | spring-boot-maven-plugin repackage execution（无 classifier，fat jar 替换主 jar）；maven-compiler-plugin、maven-surefire-plugin 全局生效 | `dsh-java-app/pom.xml:79-89`；`pom.xml:85-103`（pluginManagement） | 100% |
| sources jar 生成并 attach（AC-9 上半） | maven-source-plugin `attach-sources` execution，绑定 `package` 阶段，`jar-no-fork` goal，全模块生效 | `pom.xml:119-131` | 100% |
| javadoc jar 生成并 attach（AC-9 下半） | maven-javadoc-plugin `attach-javadocs` execution，`jar` goal，全模块生效，`failOnError=false` | `pom.xml:132-150` | 100% |
| GPG 签名覆盖全部产物（AC-2/AC-3 签名要求） | maven-gpg-plugin `sign-all-artifacts` execution，绑定 `verify` 阶段，`sign` goal，keyname=linlannet | `pom.xml:151-170` | 100% |
| deploy 生命周期由 central-publishing 接管（AC-1/AC-2~AC-5 发布通道） | central-publishing-maven-plugin 0.10.0，`<extensions>true</extensions>`，publishingServerId=central，autoPublish=true，centralSnapshotsUrl 指向快照仓库 | `pom.xml:171-182` | 100% |
| 其余 8 个模块 deploy 正常上传（AC-5） | 根 pom `<modules>` 声明 9 模块；central-publishing `inheritedByDefault=true` 对所有子模块生效 | `pom.xml:44-54`；插件 plugin.xml `<inheritedByDefault>true</inheritedByDefault>` | 100% |
| install 阶段全模块产物安装至 ~/.m2（AC-6 现状基线） | maven-install-plugin（Maven 内置，未显式配置），install goal 绑定 install 阶段，安装主 artifact + attached artifacts | Maven 内置生命周期绑定 | 100% |
| 构建命令形式不变（AC-10） | 现有 `mvn clean install` / `mvn clean deploy` 命令直接可用，无需传参 | 命令行约定 | 100% |

### 1.1.2 需要扩展的功能

本需求的核心扩展点集中在"dsh-java-app 模块 deploy 阶段仅抑制 fat jar 远程上传"，存量代码无任何细粒度产物排除配置，需新增。下表列出需在存量基础上改造的部分。

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
|---------|---------|---------|---------|
| deploy 跳过 dsh-java-app fat jar 上传（AC-1） | repackage 无 classifier，fat jar 直接替换主 jar（`dsh-java-app-0.2.0.jar`=30MB），deploy 时主 jar 作为主 artifact 上传 | 存量 repackage 产物即主 artifact，与 sources/javadoc 共享同一 artifactId（`dsh-java-app`），central-publishing 的 `excludeArtifacts` 按 artifactId 匹配（见 1.2.2），无法仅排除主 jar 而保留 sources/javadoc | 改造 `dsh-java-app/pom.xml` 的 repackage execution，引入 `<classifier>` 与 `<attach>` 配置，使 fat jar 脱离主 artifact 语义，不参与 deploy 上传 |
| deploy 保留 dsh-java-app sources/javadoc/pom 上传（AC-2/AC-3/AC-4） | sources/javadoc 由全局插件生成并 attach，pom 为模块元数据，三者随 deploy 正常上传 | 需确保 fat jar 抑制配置不连带抑制这三者；central-publishing `excludeArtifacts` 按 artifactId 匹配会连带排除（见 1.2.2），故不能采用该参数 | 扩展方向须使 fat jar 抑制机制与 sources/javadoc/pom 的上传通道解耦，推荐方案通过 `attach=false` 使 fat jar 不进入 attach 列表，sources/javadoc/pom 不受影响 |
| install 保持 dsh-java-app 产物完整安装（AC-6） | maven-install-plugin 安装主 artifact + attached artifacts | fat jar 抑制配置可能影响 install 阶段产物清单（见 2.1.3 实现设计文档对 AC-6 的权衡分析） | 扩展方向须评估 install 产物清单变化，明确 AC-6 的满足边界 |
| 配置可追溯（AC-12） | dsh-java-app/pom.xml repackage execution 无任何注释 | 需新增注释说明仅跳过 fat jar 的原因 | 在 repackage execution 增加 XML 注释，说明 fat jar 体积、空间限额、保留 sources/javadoc/pom 的理由 |

### 1.1.3 需要新增的功能或接口

本需求为纯构建配置变更，**不新增任何 Java 类、接口、模块或运行时组件**。新增内容仅限：

1. **dsh-java-app/pom.xml repackage execution 的 `<configuration>` 块**（新增 `<classifier>` 与 `<attach>` 两个配置项，附 XML 注释）。
2. **不新增**任何 Mojo、Service、Repository、DTO、Controller 等代码构件。
3. **不新增**任何 Maven profile、properties 变量、依赖项。
4. **不修改**根 pom.xml、其余 8 个模块 pom.xml、任何 Java 源码、任何测试代码。

依赖关系：新增配置仅作用于 dsh-java-app 模块的 spring-boot-maven-plugin repackage execution，与 central-publishing-maven-plugin（根 pom）、maven-source-plugin（根 pom）、maven-javadoc-plugin（根 pom）、maven-gpg-plugin（根 pom）无直接配置耦合，但通过 Maven 生命周期间接协同（见 1.2.3）。

## 1.2 存量功能详细分析

### 1.2.1 repackage execution 接口契约

**位置**：`dsh-java-app/pom.xml:79-89`

**当前配置**：
```xml
<plugin>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-maven-plugin</artifactId>
    <executions>
        <execution>
            <goals><goal>repackage</goal></goals>
        </execution>
    </executions>
</plugin>
```

**接口契约**（基于 spring-boot-maven-plugin 3.5.16 反编译 plugin.xml 元数据）：
- **入参（关键参数）**：
  - `classifier`（String，默认 null，since 1.0.0）：repackage 产物附加的 classifier。null 时主 artifact 被 fat jar 替换；非 null 时主 jar 保留为瘦 jar，fat jar 以该 classifier 附加。
  - `attach`（boolean，默认 true，since 1.4.0）：是否将 repackage 产物 attach 到 project。true 时进入 install/deploy 流程；**false 时"the repackaged archive will not be installed or deployed"**（仅 target/ 生成）。
  - `skip`（boolean，默认 false）：跳过 repackage 整个 goal（target 无 fat jar，违反 AC-8，不采用）。
- **出参（副作用）**：
  - 无 classifier 时：`target/dsh-java-app-0.2.0.jar` 被替换为 fat jar（30MB），原始瘦 jar 备份至 `target/dsh-java-app-0.2.0.jar.original`（159KB）。
  - 有 classifier 时：`target/dsh-java-app-0.2.0.jar` 保留为瘦 jar，`target/dsh-java-app-0.2.0-<classifier>.jar` 为 fat jar。
- **业务规则**：repackage 在 `package` 阶段执行，将普通 jar 重新打包为可执行 fat jar（含全部运行时依赖、Spring Boot 引导类）。
- **约束**：repackage 依赖 `maven-jar-plugin` 先生成普通 jar；与 maven-source-plugin/maven-javadoc-plugin 无执行顺序冲突（后者也绑定 package 阶段，但操作不同 artifact）。

### 1.2.2 central-publishing-maven-plugin 0.10.0 excludeArtifacts 能力分析

**位置**：`pom.xml:171-182`（根 pom 全局配置）

**反编译验证结论**（基于 `~/.m2/repository/org/sonatype/central/central-publishing-maven-plugin/0.10.0/central-publishing-maven-plugin-0.10.0.jar` 的 plugin.xml 与 PublishMojo 字节码）：

1. **publish mojo 提供 `excludeArtifacts` 参数**：
   - 类型：`java.util.List<java.lang.String>`
   - 描述："Assign artifacts that must not be added to the bundle that represents the deployment that will be published."
   - 配置形式：`<excludeArtifacts><exclude>...</exclude></excludeArtifacts>`

2. **匹配粒度（决定性约束）**：通过反编译 `PublishMojo.lambda$processSnapshot$0` 与 `lambda$processRelease$1` 字节码，还原其过滤逻辑等价 Java 代码为：
   ```java
   // lambda$processSnapshot$0 / lambda$processRelease$1
   private boolean shouldInclude(ArtifactWithFile awf) {
       if (excludeArtifacts.contains(awf.getArtifact().getArtifactId())) {
           return false;  // 排除该 artifact
       }
       // ... skipPublishing / ignorePublishedComponents 逻辑
       return true;
   }
   ```
   即 **`excludeArtifacts` 按 `artifact.getArtifactId()` 精确字符串匹配**，不区分 type、classifier、version。

3. **对本需求的影响**：dsh-java-app 模块的主 jar（fat）、sources jar、javadoc jar 的 artifactId 均为 `dsh-java-app`（Maven 中 attached artifact 继承主 artifactId）。若配置 `<exclude>dsh-java-app</exclude>`，将**连带排除 sources jar、javadoc jar**，违背 AC-2/AC-3 硬约束。因此 **central-publishing 的 `excludeArtifacts` 不适用于本需求**（粒度过粗）。

4. **其他相关参数**：
   - `skipPublishing`（boolean，默认 false）：全局跳过 central-publishing 发布，模块级跳过会跳过全部产物，不适用。
   - `ignorePublishedComponents`（boolean，默认 false）：忽略已发布组件，与本需求无关。
   - 无 `ignoredArtifacts`、无按 classifier 排除的参数。

**结论**：central-publishing-maven-plugin 0.10.0 不提供"按 classifier 或按 type 细粒度排除单个产物"的能力，`excludeArtifacts` 仅按 artifactId 排除（模块级粒度）。

### 1.2.3 发布链路生命周期协同分析

**当前 deploy 生命周期（`mvn clean deploy`）关键阶段绑定**：

| 生命周期阶段 | 绑定插件/goal | 作用 | 对 dsh-java-app 生效 |
|-------------|--------------|------|---------------------|
| package | maven-jar-plugin:jar（内置） | 生成瘦 jar（主 artifact） | ✓ |
| package | spring-boot-maven-plugin:repackage | 替换主 jar 为 fat jar（当前无 classifier） | ✓ |
| package | maven-source-plugin:jar-no-fork | 生成 sources jar 并 attach | ✓ |
| package（默认） | maven-javadoc-plugin:jar | 生成 javadoc jar 并 attach | ✓ |
| verify | maven-gpg-plugin:sign | 对主 artifact + attached artifacts 签名 | ✓ |
| install | maven-install-plugin:install（内置） | 安装主 artifact + attached artifacts 至 ~/.m2 | ✓ |
| deploy | central-publishing-maven-plugin:publish | 上传主 artifact + attached artifacts 至 central.sonatype.org | ✓ |

**关键约束**：
1. **install 阶段先于 deploy 阶段**执行（生命周期顺序：package → verify → install → deploy）。`mvn clean deploy` 会依次执行 install 与 deploy。
2. **主 artifact 与 attached artifacts 的 install/deploy 绑定不可分离**：maven-install-plugin 与 central-publishing 均遍历"主 artifact + project.getAttachedArtifacts()"，无"仅 install 不 deploy"或"仅 deploy 不 install"的单 artifact 开关。
3. **spring-boot repackage 的 `attach=false` 是唯一能在 attach 层面解耦的标准配置**：使 fat jar 不进入 project.getAttachedArtifacts()，从而同时不 install、不 deploy，但仍在 target/ 生成（满足 AC-8）。

**存量功能约束总结**：
- 约束 C1：central-publishing excludeArtifacts 按 artifactId 匹配，无法细粒度排除 fat jar（1.2.2）。
- 约束 C2：maven-deploy-plugin skip 为模块级，会跳过全部产物（spec 8.4 已排除）。
- 约束 C3：install 与 deploy 对 attached artifact 绑定，标准配置无法"仅 install 不 deploy"某 artifact。
- 约束 C4：repackage `attach=false` 可使 fat jar 不 attach（不 install、不 deploy），但需配合 `classifier` 否则主 jar 被替换无瘦 jar 可上传。

---

# 二、增量设计方案

## 2.0 候选方案对比与选型决策

本节对 spec.md 第 8 章列出的候选方案及设计阶段新发现的方向进行统一评审，给出可行性结论与推荐方案。所有方案均以"满足 AC-1（deploy 跳过 fat jar）且满足 AC-2~AC-5（deploy 上传 sources/javadoc/pom 及其余模块）"为硬门槛，以 AC-6（install 行为不变）为重要约束。

### 2.0.1 候选方案可行性矩阵

| 方案编号 | 方案描述 | AC-1 (deploy 跳 fat jar) | AC-2~4 (deploy 上传 sources/javadoc/pom) | AC-6 (install 行为不变) | 与 central-publishing 0.10.0 兼容性 | 可行性结论 |
|---------|---------|:---:|:---:|:---:|---------|---------|
| **D** | dsh-java-app 配置 `maven-deploy-plugin <skip>true</skip>` | ✓ | ✗（连带跳过 sources/javadoc/pom） | ✓ | 不兼容（central-publishing extensions=true 接管 deploy，maven-deploy-plugin skip 不生效；即使生效也是模块级跳过） | **不可行**，违背硬约束（spec 8.4 已排除） |
| **E** | dsh-java-app 配置 `central-publishing-maven-plugin <skipPublishing>true</skipPublishing>` | ✓ | ✗（模块级跳过全部产物） | ✓ | 兼容但粒度过粗 | **不可行**，违背硬约束（spec 8.5 已排除） |
| **E'** | 根 pom 配置 `central-publishing <excludeArtifacts><exclude>dsh-java-app</exclude></excludeArtifacts>` | ✓ | ✗（excludeArtifacts 按 artifactId 匹配，连带排除 sources/javadoc，见 1.2.2） | ✓ | 兼容但粒度为 artifactId | **不可行**，违背 AC-2/AC-3 硬约束 |
| **A** | repackage `<classifier>exec</classifier>`（attach 默认 true） | ✗（exec.jar 作为 attached artifact 仍上传 30MB） | ✓ | △（主 jar 变瘦 jar，exec.jar 以 classifier 安装） | 兼容 | **不可行**，违背 AC-1（fat jar 仍上传） |
| **A+attach=false**（推荐） | repackage `<classifier>exec</classifier>` + `<attach>false</attach>` | ✓ | ✓ | △（见 2.0.3 权衡） | 完全兼容（不依赖 excludeArtifacts） | **可行，推荐** |
| **C** | repackage 无 classifier（保持现状）+ deploy 前用 build-helper/自定义 mojo detach 主 artifact | ✓ | ✓ | ✓ | 需验证 central-publishing 对"主 artifact file 被替换为瘦 jar"的接受度 | **理论可行但无标准插件支持**，复杂度高，不推荐 |
| **N** | repackage 无 classifier + 自定义 mojo 在 install 后 deploy 前将 project.artifact.file 替换为 `.original`（瘦 jar） | ✓（deploy 上传瘦 jar） | ✓ | ✓（install 已完成，~/.m2 有 fat jar） | 需自定义代码操作 MavenProject | **理论可行但需自定义 mojo**，可维护性差，作为备选 |

### 2.0.2 central-publishing-maven-plugin 0.10.0 兼容性专项验证

| 验证项 | 验证方式 | 结论 |
|--------|---------|------|
| 是否提供按 classifier/type 排除产物的配置 | 反编译 plugin.xml 全部参数（见 1.2.2） | **否**。仅 `excludeArtifacts`（按 artifactId）与 `skipPublishing`（全局） |
| `excludeArtifacts` 匹配粒度 | 反编译 `PublishMojo.lambda$processSnapshot$0` 字节码 | **按 `artifact.getArtifactId()` 精确匹配**，不区分 classifier/type |
| 是否强制要求主 artifact 存在 | 反编译 `ProjectUtilsImpl.getArtifactsFromNonPomProject` | 主 artifact 通过 `project.getArtifact()` 获取，若 packaging=jar 且主 artifact file 存在则加入上传列表；无"主 jar 必须存在否则失败"的显式校验（但 Maven Central 服务端可能校验，见风险 R3） |
| publish goal 绑定阶段 | plugin.xml `<phase>deploy</phase>` | 绑定 deploy 阶段，`<extensions>true</extensions>` 接管 deploy 生命周期 |
| 对 attached artifacts 的处理 | `ProjectUtilsImpl.getAttachedArtifacts` 遍历 `project.getAttachedArtifacts()` | sources/javadoc/classifier jar 均通过 attached artifacts 上传；`attach=false` 的 repackage 产物不进入此列表 |

### 2.0.3 推荐方案：方案 A + attach=false

**推荐方案**：在 `dsh-java-app/pom.xml` 的 spring-boot-maven-plugin repackage execution 增加 `<configuration>` 块，配置 `<classifier>exec</classifier>` 与 `<attach>false</attach>`。

**选型理由**：

1. **满足全部硬约束**：AC-1（fat jar 不上传）、AC-2~AC-5（sources/javadoc/pom 及其余模块正常上传）均满足。fat jar 因 `attach=false` 不进入 project.getAttachedArtifacts()，central-publishing 上传列表中不含 fat jar；sources/javadoc 由全局插件 attach，不受 repackage 配置影响；pom 始终上传。

2. **与 central-publishing 0.10.0 完全兼容**：不依赖 `excludeArtifacts`（已验证其粒度不可用），不改变 central-publishing 任何配置，不触发其校验风险。主 artifact（瘦 jar，≈159KB）正常上传，Maven Central 服务端接受"主 jar 为瘦 jar"的坐标发布（瘦 jar 是合法 jar，非空）。

3. **配置范围最小**：仅改 `dsh-java-app/pom.xml` 一个文件、一个 execution、新增两个配置项 + 注释。不污染根 pom 全局，不影响其余 8 个模块（满足 AC-11）。

4. **简洁可靠、可维护性高**：使用 spring-boot-maven-plugin 官方参数（classifier since 1.0.0、attach since 1.4.0，均为稳定 API），无自定义代码、无额外插件依赖。

5. **对下游消费者更友好**：主 jar 由 fat jar（30MB，含全部依赖）变为瘦 jar（159KB，仅本模块类），其他工程依赖 dsh-java-app 时不再引入重复的运行时依赖（fat jar 作为依赖会导致依赖冲突与体积膨胀）。fat jar 仍在 target/ 以 `dsh-java-app-0.2.0-exec.jar` 生成，可 `java -jar` 启动（满足 AC-8）。

6. **与 spec 5.1.3 异常场景 4 的回退预案一致**：spec 已预见"主 jar 缺失被 Maven Central 拒绝"风险，并明确允许"回退至主 jar 为瘦 jar、fat jar 附加 classifier 且不上传的等效方案"。本方案正是该回退方案的直接实现，且因主 jar 为瘦 jar（非空、合法），规避了"主 jar 缺失"的服务端校验风险。

**AC-6 权衡（需 spec 确认）**：

方案 A+attach=false 下，`mvn clean install` 的 dsh-java-app 产物清单发生以下变化：
- `~/.m2/.../dsh-java-app-0.2.0.jar`：由 fat jar（30MB）**变为瘦 jar**（159KB）。
- `~/.m2/.../dsh-java-app-0.2.0-exec.jar`：**不存在**（attach=false，不安装）。
- sources/javadoc/pom：不变。

即 **AC-6 的严格验收条件"~/.m2 中存在 dsh-java-app-0.2.0.jar（fat jar）"不满足**——该文件存在但为瘦 jar，且 fat jar 不在 ~/.m2。

本设计对此权衡的立场：
- AC-6 的核心意图是"install 阶段 dsh-java-app 仍可正常编译/测试/repackage，产物可用于本地开发"。方案下 install 仍 BUILD SUCCESS，target/ 有 fat jar 可执行，本地开发不受影响。
- fat jar 不安装到 ~/.m2 的实际影响：其他模块若依赖 dsh-java-app 的 fat jar（而非瘦 jar），需改用 target/exec.jar。但当前项目内无模块依赖 dsh-java-app（dsh-java-app 是应用装配层，处于依赖链顶端），故无实际影响。
- **建议 spec 将 AC-6 验收条件放宽为**："`mvn clean install` BUILD SUCCESS，target/ 下存在 fat jar（可执行）+ sources + javadoc + pom，~/.m2 中存在 dsh-java-app 的瘦 jar（主）+ sources + javadoc + pom"。若 spec 不放宽，则需采用备选方案 N（自定义 mojo，见 2.0.4）。

### 2.0.4 备选方案：方案 N（严格满足 AC-6）

若 spec 不放宽 AC-6，需采用方案 N：

**思路**：保持 repackage 无 classifier（主 jar=fat jar，install 安装 fat jar 到 ~/.m2 ✓ AC-6），在 install 阶段后、deploy 阶段前插入自定义 mojo，将 `project.getArtifact().setFile()` 指向 `target/dsh-java-app-0.2.0.jar.original`（瘦 jar），使 central-publishing deploy 时上传瘦 jar 而非 fat jar。

**实现方式**：需编写自定义 Maven 插件（或用 `gmaven-plus-plugin`/`maven-antrun-plugin` 内嵌脚本）操作 MavenProject API，绑定到 `install` 阶段末或 `deploy` 阶段初（需用 `<phase>install</phase>` + 在 install:install 之后执行，Maven 阶段内执行顺序由插件声明顺序决定，需谨慎）。

**不推荐理由**：
1. 需自定义代码或内嵌脚本，可维护性差，违反 spec 4.4 可维护性"配置应明确、可读"。
2. 操作 MavenProject.artifact.file 属内部 API hack，Maven 版本升级可能失效。
3. install 与 deploy 阶段间插入 mojo 的执行顺序脆弱，易误伤。
4. 方案 A+attach=false 已能满足核心意图，方案 N 的额外收益（fat jar 在 ~/.m2）实际价值低（无模块依赖 dsh-java-app fat jar）。

## 2.1 实现模型

### 2.1.1 上下文视图

```plantuml
@startuml
left to right direction
actor "构建开发者" as Dev
actor "CI/CD 流水线" as CI

rectangle "dsh-java 多模块构建" as Build {
  rectangle "dsh-java-app 模块" as App {
    rectangle "spring-boot-maven-plugin\nrepackage(goal)\n<<classifier=exec>>\n<<attach=false>>" as Repkg
    rectangle "maven-source-plugin\nattach-sources" as Src
    rectangle "maven-javadoc-plugin\nattach-javadocs" as Jdoc
    rectangle "maven-gpg-plugin\nsign-all-artifacts" as Gpg
  }
  rectangle "其余 8 模块" as Others
  rectangle "central-publishing-maven-plugin\npublish(goal)\n<<extensions=true>>" as CentralPub
}

storage "本地仓库 ~/.m2" as Local
cloud "Maven Central\ncentral.sonatype.org" as Central

Dev --> Build : mvn clean install
Dev --> Build : mvn clean deploy
CI --> Build : mvn clean deploy

Repkg --> App : target/dsh-java-app-0.2.0.jar(瘦≈159KB,主)\ntarget/dsh-java-app-0.2.0-exec.jar(fat≈30MB,不attach)
Src --> App : sources jar(attach)
Jdoc --> App : javadoc jar(attach)
Gpg --> App : 签名主jar+sources+javadoc

App --> Local : install: 瘦jar(主)+sources+javadoc+pom\n(fat jar 仅target/不安装)
Others --> Local : install: 全部产物
App --> CentralPub : deploy: 瘦jar(主)+sources+javadoc+pom\n(fat jar 不上传)
Others --> CentralPub : deploy: 全部产物
CentralPub --> Central : 上传bundle

note right of Repkg
  关键变更点：
  classifier=exec → fat jar 附加 exec classifier
  attach=false → fat jar 不 install/deploy
  主 jar 保留为瘦 jar(可被依赖)
end note
@enduml
```

**通信协议与调用频率**：
- Dev/CI → Build：命令行触发，低频（按需构建/CI 定时）。
- Build → Local：本地文件系统写入，每次 install。
- Build → Central：HTTPS 上传（central.sonatype.com），每次 deploy；上传 bundle 为 zip，含全部待发布产物。

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
title dsh-java-app 模块构建配置变更前后对比

package "变更前（现状）" as Before {
  component "repackage\n[classifier=null]\n[attach=true(默认)]" as RepkgBefore
  component "主 artifact\n=dsh-java-app-0.2.0.jar\n=fat jar(30MB)" as MainBefore
  component "attached\nsources(153KB)\njavadoc(115KB)" as AttachedBefore
  RepkgBefore --> MainBefore : 替换主jar为fat
  RepkgBefore ..> AttachedBefore : 不影响
}

package "变更后（推荐方案）" as After {
  component "repackage\n[classifier=exec]\n[attach=false]" as RepkgAfter
  component "主 artifact\n=dsh-java-app-0.2.0.jar\n=瘦 jar(159KB)" as MainAfter
  component "attached\nsources(153KB)\njavadoc(115KB)" as AttachedAfter
  component "不 attach\ndsh-java-app-0.2.0-exec.jar\n=fat jar(30MB)\n仅 target/" as ExecJar
  RepkgAfter --> MainAfter : 保留瘦jar为主
  RepkgAfter --> ExecJar : 生成exec classifier fat jar\n(attach=false 不进入install/deploy)
  RepkgAfter ..> AttachedAfter : 不影响
}

note bottom of After
  deploy 上传：瘦jar(主) + sources + javadoc + pom  （fat jar 不上传 ✓）
  install 安装：瘦jar(主) + sources + javadoc + pom  （fat jar 仅 target/）
end note
@enduml
```

**模块划分与职责**：
- **dsh-java-app 模块**（唯一变更点）：repackage execution 新增 classifier 与 attach 配置，职责为"生成可执行 fat jar 但不将其纳入 Maven 仓库流转"。
- **根 pom 全局插件**（不变）：maven-source-plugin、maven-javadoc-plugin、maven-gpg-plugin、central-publishing-maven-plugin 维持原配置，职责不变。
- **其余 8 模块**（不变）：构建与发布行为完全不变。

**配置项及取值策略**：

| 配置项 | 取值 | 取值理由 |
|--------|------|---------|
| `classifier` | `exec` | Spring Boot 社区惯例命名可执行 jar classifier 为 `exec`；明确表达"executable"语义；与主 jar 区分 |
| `attach` | `false` | 使 fat jar 不进入 project.getAttachedArtifacts()，从而不 install、不 deploy，仅在 target/ 生成 |

### 2.1.3 实现设计文档

#### 产物状态流转图

```plantuml
@startuml
title dsh-java-app 产物在 install/deploy 生命周期中的流转（变更后）

state "maven-jar-plugin:jar" as Jar
state "repackage\n(classifier=exec,attach=false)" as Repkg
state "source:jar-no-fork" as Src
state "javadoc:jar" as Jdoc
state "gpg:sign" as Gpg
state "install:install" as Inst
state "central-publishing:publish" as Dep

[*] --> Jar : package 阶段
Jar --> Repkg : 瘦 jar(159KB) 就绪
Repkg --> Src : target/ 生成 exec.jar(fat 30MB,不attach)\n主 jar 保留瘦 jar
Src --> Jdoc : sources jar attach
Jdoc --> Gpg : javadoc jar attach
Gpg --> Inst : 签名主jar(瘦)+sources+javadoc
Inst --> Dep : ~/.m2 安装:\n瘦jar(主)+sources+javadoc+pom\n(fat jar 不安装,仅target/)
Dep --> [*] : central 上传:\n瘦jar(主)+sources+javadoc+pom\n(fat jar 不上传 ✓)

note right of Repkg
  关键决策点：
  attach=false 使 exec.jar
  不进入 attachedArtifacts
  → install 不安装
  → deploy 不上传
  → 仅 target/ 保留
end note
@enduml
```

#### 分支设计：install vs deploy 行为差异

| 生命周期 | 主 jar（瘦） | fat jar（exec classifier） | sources jar | javadoc jar | pom |
|---------|------------|---------------------------|------------|------------|-----|
| target/ 生成（package） | ✓ 生成 | ✓ 生成 | ✓ 生成 | ✓ 生成 | ✓ 生成 |
| ~/.m2 安装（install） | ✓ 安装 | ✗ 不安装（attach=false） | ✓ 安装 | ✓ 安装 | ✓ 安装 |
| central 上传（deploy） | ✓ 上传 | ✗ 不上传（attach=false） | ✓ 上传 | ✓ 上传 | ✓ 上传 |

**触发条件与处理策略**：
- `attach=false` 在 repackage 执行时（package 阶段）即决定 fat jar 不 attach，后续 install/deploy 遍历 attachedArtifacts 时天然不包含 fat jar，无需在 install/deploy 阶段额外判断。
- sources/javadoc 由各自插件独立 attach，与 repackage 的 attach 配置无关，始终参与 install/deploy。

#### AC-6 权衡决策树

```plantuml
@startuml
title AC-6 满足策略决策

start
:执行 mvn clean install;
if (采用方案 A+attach=false?) then (是)
  :~/.m2 中 dsh-java-app-0.2.0.jar = 瘦jar;
  :~/.m2 中无 exec.jar(fat);
  if (AC-6 严格验收：\n~/.m2 中 dsh-java-app-0.2.0.jar 必须是 fat jar?) then (是)
    :不满足严格 AC-6;
    :需 spec 放宽 AC-6\n或采用备选方案 N;
  else (否，放宽至\ntarget/ 有 fat jar 可执行)
    :满足放宽后 AC-6;
    :推荐采用;
  endif
else (否，采用方案 N)
  :~/.m2 中 dsh-java-app-0.2.0.jar = fat jar;
  :满足严格 AC-6;
  :但需自定义 mojo\n可维护性差;
endif
stop
@enduml
```

## 2.2 接口设计

### 2.2.1 总体设计

本需求为构建配置变更，**不涉及 Java 接口、Service 接口、REST API 等运行时接口**。此处"接口"指 Maven 构建配置接口——即 repackage execution 的参数契约。

| 配置接口 | 所属插件/goal | 参数 | 变更类型 | 稳定性 |
|---------|-------------|------|---------|--------|
| repackage execution configuration | spring-boot-maven-plugin:repackage | `classifier`、`attach` | 新增配置值 | 稳定（since 1.0.0/1.4.0，Spring Boot 官方 API） |

**接口变更策略**：仅新增 repackage execution 的 `<configuration>` 块，不删除/修改现有 `<goals>` 声明，向后兼容。若回滚，删除 `<configuration>` 块即恢复原状。

### 2.2.2 接口清单

#### repackage execution configuration

**接口签名**（XML 配置形式）：
```xml
<execution>
    <goals>
        <goal>repackage</goal>
    </goals>
    <configuration>
        <classifier>exec</classifier>
        <attach>false</attach>
    </configuration>
</execution>
```

**参数说明**：

| 参数 | 类型 | 默认值 | 配置值 | 业务说明 |
|------|------|--------|--------|---------|
| `classifier` | String | null | `exec` | repackage 产物附加的 classifier。设为 `exec` 后，主 jar 保留为瘦 jar（仅本模块类，≈159KB），fat jar 以 `dsh-java-app-0.2.0-exec.jar` 命名生成 |
| `attach` | boolean | true | `false` | 是否将 fat jar attach 到 project。设为 false 后，fat jar 不进入 install/deploy 流程，仅在 target/ 目录生成 |

**前置条件**：
- spring-boot-maven-plugin 已在根 pom pluginManagement 声明版本（`pom.xml:93-97`，版本 ${spring-boot.version}=3.5.16）。
- dsh-java-app/pom.xml 已声明该插件与 repackage execution（`dsh-java-app/pom.xml:79-89`）。
- maven-jar-plugin 先于 repackage 执行生成普通 jar（Maven 内置绑定，满足）。

**后置条件**：
- `target/dsh-java-app-0.2.0.jar` = 瘦 jar（≈159KB，主 artifact）。
- `target/dsh-java-app-0.2.0-exec.jar` = fat jar（≈30MB，可执行，不 attach）。
- `target/dsh-java-app-0.2.0-sources.jar`、`target/dsh-java-app-0.2.0-javadoc.jar` 正常生成并 attach。
- `mvn clean install`：~/.m2 安装瘦 jar + sources + javadoc + pom（不安装 exec.jar）。
- `mvn clean deploy`：central 上传瘦 jar + sources + javadoc + pom（不上传 exec.jar）。

**异常映射**：

| 异常场景 | 触发条件 | 处理策略 |
|---------|---------|---------|
| repackage 执行失败 | 主类未找到、依赖解析失败 | 与配置变更无关，保持现有失败行为 |
| central-publishing 上传被拒 | Maven Central 服务端校验失败（如瘦 jar 内容不合规） | 瘦 jar 为合法 jar（含本模块编译类），预期不触发；若触发则按服务端错误信息处理 |
| exec.jar 未生成 | repackage 被 skip 或 spring-boot-maven-plugin 版本不支持 classifier/attach | 当前版本 3.5.16 支持两参数（已验证），不预期触发 |

**调用示例**（配置变更后的典型构建命令，命令形式不变）：
```bash
# 本地安装（AC-6）
mvn clean install
# 发布至 Maven Central（AC-1~AC-5）
mvn clean deploy
```

## 2.3 数据模型

### 2.3.1 设计目标

本需求无运行时数据模型（无数据库、无领域对象、无 DTO）。数据模型此处指**构建产物（artifact）的元数据模型**，需解决以下问题：

1. **产物分类与流转目标**：明确 dsh-java-app 各产物在 install/deploy 中的去向。
2. **与现有产物清单的兼容**：变更后产物清单与 spec 0.3/0.4 现状/目标状态对齐。
3. **体积与空间目标**：deploy 上传体积从 ≈30MB（fat）降至 ≈159KB（瘦）+ 153KB（sources）+ 115KB（javadoc）≈ 427KB，降幅 ≈98.6%。

### 2.3.2 模型实现

#### dsh-java-app 产物领域模型

```plantuml
@startuml
title dsh-java-app 构建产物领域模型（变更后）

class ProductArtifactSet {
  + moduleId : String = "dsh-java-app"
  + groupId : String = "net.linlan.dsh"
  + version : String = "0.2.0"
  + packaging : String = "jar"
}

class MainJar {
  + fileName : String = "dsh-java-app-0.2.0.jar"
  + size : long = 159KB
  + classifier : String = null
  + type : String = "jar"
  + isFatJar : boolean = false
  + attach : boolean = true
  + deployTarget : DeployTarget = Central
  + installTarget : InstallTarget = LocalM2
}

class ExecFatJar {
  + fileName : String = "dsh-java-app-0.2.0-exec.jar"
  + size : long = 30MB
  + classifier : String = "exec"
  + type : String = "jar"
  + isFatJar : boolean = true
  + attach : boolean = false
  + deployTarget : DeployTarget = None
  + installTarget : InstallTarget = None
  + localTarget : boolean = true
}

class SourcesJar {
  + fileName : String = "dsh-java-app-0.2.0-sources.jar"
  + size : long = 153KB
  + classifier : String = "sources"
  + type : String = "jar"
  + attach : boolean = true
  + deployTarget : DeployTarget = Central
  + installTarget : InstallTarget = LocalM2
}

class JavadocJar {
  + fileName : String = "dsh-java-app-0.2.0-javadoc.jar"
  + size : long = 115KB
  + classifier : String = "javadoc"
  + type : String = "jar"
  + attach : boolean = true
  + deployTarget : DeployTarget = Central
  + installTarget : InstallTarget = LocalM2
}

class Pom {
  + fileName : String = "dsh-java-app-0.2.0.pom"
  + type : String = "pom"
  + deployTarget : DeployTarget = Central
  + installTarget : InstallTarget = LocalM2
}

enum DeployTarget {
  Central
  None
}
enum InstallTarget {
  LocalM2
  None
}

ProductArtifactSet "1" *-- "1" MainJar : 主 artifact
ProductArtifactSet "1" *-- "0..1" ExecFatJar : classifier=exec\n(attach=false)
ProductArtifactSet "1" *-- "1" SourcesJar : attached
ProductArtifactSet "1" *-- "1" JavadocJar : attached
ProductArtifactSet "1" *-- "1" Pom : 元数据

note right of ExecFatJar
  **本需求核心抑制对象**
  attach=false →
  不进入 project.getAttachedArtifacts()
  → install 不安装
  → deploy 不上传
  → 仅 target/ 生成(AC-8)
end note
@enduml
```

**对象关系**：
- ProductArtifactSet 聚合 5 个产物（MainJar、ExecFatJar、SourcesJar、JavadocJar、Pom）。
- ExecFatJar 的 `attach=false` 是本需求唯一配置驱动的差异点，其余产物属性与现状一致。

**对象创建与销毁策略**：
- MainJar 由 maven-jar-plugin 创建，repackage（classifier=exec）不替换它。
- ExecFatJar 由 repackage 创建，attach=false 使其不注册到 MavenProject。
- SourcesJar/JavadocJar 由各自插件创建并 attach。
- 销毁：构建结束后 target/ 产物由 `mvn clean` 清理。

**持久化策略**：
- ~/.m2/repository：install 阶段持久化 MainJar + SourcesJar + JavadocJar + Pom（不含 ExecFatJar）。
- central.sonatype.org：deploy 阶段持久化 MainJar + SourcesJar + JavadocJar + Pom（不含 ExecFatJar）。
- target/：构建期间临时持久化全部 5 个产物（含 ExecFatJar）。

---

## 2.4 详细改动清单

### 2.4.1 文件级改动概览

| 文件 | 改动类型 | 改动范围 | 影响模块 |
|------|---------|---------|---------|
| `dsh-java-app/pom.xml` | 修改 | 第 82-88 行 repackage execution，新增 `<configuration>` 块（含注释） | 仅 dsh-java-app |
| `pom.xml`（根） | 不变 | — | — |
| 其余 8 模块 pom.xml | 不变 | — | — |
| 任何 Java 源码 | 不变 | — | — |
| 任何测试代码 | 不变 | — | — |

### 2.4.2 行级改动详情

**文件**：`dsh-java-app/pom.xml`

**变更前（第 79-89 行）**：
```xml
<plugin>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-maven-plugin</artifactId>
    <executions>
        <execution>
            <goals>
                <goal>repackage</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

**变更后**：
```xml
<plugin>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-maven-plugin</artifactId>
    <executions>
        <execution>
            <goals>
                <goal>repackage</goal>
            </goals>
            <!--
              仅跳过 fat jar 的远程上传（AC-1），保留 sources/javadoc/pom 正常上传（AC-2~AC-4）：
              - classifier=exec：fat jar 附加 exec classifier，主 jar 保留为瘦 jar（≈159KB，可被依赖）。
              - attach=false：fat jar 不 attach，不 install/deploy，仅在 target/ 生成（AC-8 可执行）。
              动机：fat jar ≈30MB 占用 central.sonatype.org 空间限额且非库构件；
              sources(≈153KB)/javadoc(≈115KB)/pom 体积小且具下游消费价值，保留上传。
              install 影响：~/.m2 中主 jar 为瘦 jar，fat jar 仅 target/（见 design.md 2.0.3 AC-6 权衡）。
            -->
            <configuration>
                <classifier>exec</classifier>
                <attach>false</attach>
            </configuration>
        </execution>
    </executions>
</plugin>
```

**改动点逐行说明**：

| 行动作 | 内容 | 说明 |
|--------|------|------|
| 新增 | XML 注释块（10 行） | 满足 AC-12 配置可追溯，说明跳过原因、参数语义、install 影响 |
| 新增 | `<configuration>` | repackage execution 配置块 |
| 新增 | `<classifier>exec</classifier>` | fat jar 附加 exec classifier，主 jar 保留瘦 jar |
| 新增 | `<attach>false</attach>` | fat jar 不 attach，不 install/deploy |

**不变项确认**：
- `<groupId>`、`<artifactId>`、`<executions>`、`<execution>`、`<goals>`、`<goal>repackage</goal>` 全部保留不变。
- 插件版本继承根 pom pluginManagement（${spring-boot.version}=3.5.16），不变。
- dsh-java-app/pom.xml 其余配置（dependencies、maven-dependency-plugin copy-plugin-jars execution）不变。

### 2.4.3 改动后产物清单预测

| 产物 | target/ | ~/.m2（install） | central（deploy） | 体积 |
|------|:-------:|:----------------:|:-----------------:|------|
| dsh-java-app-0.2.0.jar（瘦，主） | ✓ | ✓ | ✓ | ≈159KB |
| dsh-java-app-0.2.0-exec.jar（fat） | ✓ | ✗ | ✗ | ≈30MB |
| dsh-java-app-0.2.0-sources.jar | ✓ | ✓ | ✓ | ≈153KB |
| dsh-java-app-0.2.0-javadoc.jar | ✓ | ✓ | ✓ | ≈115KB |
| dsh-java-app-0.2.0.pom | ✓ | ✓ | ✓ | ≈4.5KB |
| 其余 8 模块全部产物 | ✓ | ✓ | ✓ | 不变 |

---

## 2.5 方案与需求规格追溯矩阵

下表将推荐方案（A+attach=false）的设计决策映射至 spec.md 的验收标准 AC-1~AC-12，标注满足状态。

| AC 编号 | 验收项 | 设计决策/实现机制 | 满足状态 | 说明 |
|---------|--------|------------------|:--------:|------|
| AC-1 | deploy 跳过 app fat jar | repackage `attach=false` → fat jar 不进入 project.getAttachedArtifacts() → central-publishing publish 不上传 | ✓ 满足 | fat jar（exec classifier）不 attach，central-publishing 遍历 attachedArtifacts 时不含它 |
| AC-2 | deploy 正常上传 app sources jar | sources 由 maven-source-plugin 独立 attach（`pom.xml:119-131`），不受 repackage attach=false 影响 | ✓ 满足 | repackage 配置仅作用于 fat jar，sources attach 通道解耦 |
| AC-3 | deploy 正常上传 app javadoc jar | javadoc 由 maven-javadoc-plugin 独立 attach（`pom.xml:132-150`），不受 repackage attach=false 影响 | ✓ 满足 | 同 AC-2 |
| AC-4 | deploy 正常上传 app pom | pom 为模块元数据，始终随 deploy 上传，与 repackage 配置无关 | ✓ 满足 | central-publishing getArtifactsFromNonPomProject 包含 pom |
| AC-5 | 其余模块 deploy 正常 | 仅改 dsh-java-app/pom.xml，根 pom 与其余 8 模块 pom 不变 | ✓ 满足 | 配置范围最小（AC-11） |
| AC-6 | install 行为不变 | install 安装瘦 jar（主）+ sources + javadoc + pom；fat jar 仅 target/ 不安装 | △ 部分满足 | **需 spec 确认放宽**：~/.m2 中 dsh-java-app-0.2.0.jar 由 fat 变瘦，fat jar 不在 ~/.m2。核心意图（install 可用、target 有 fat jar 可执行）满足。见 2.0.3 权衡 |
| AC-7 | app 编译测试不变 | repackage 配置不影响 compile/test-compile/surefire 绑定 | ✓ 满足 | classifier/attach 仅影响 repackage 产物命名与 attach，不触及编译测试 |
| AC-8 | repackage 不变（target 有 fat jar 可执行） | repackage 仍执行，`target/dsh-java-app-0.2.0-exec.jar` 为 fat jar（≈30MB，可 java -jar 启动） | ✓ 满足 | attach=false 仅不 attach，仍在 target/ 生成 |
| AC-9 | sources/javadoc 生成不变 | maven-source-plugin/maven-javadoc-plugin 配置不变，仍绑定 package 阶段生成 | ✓ 满足 | 全局插件配置未改动 |
| AC-10 | 命令形式不变 | 无需额外传参，`mvn clean install`/`mvn clean deploy` 命令形式不变 | ✓ 满足 | 配置固化在 pom.xml，非 profile 或命令行参数 |
| AC-11 | 配置范围最小 | 仅 dsh-java-app/pom.xml repackage execution 新增 configuration 块，不污染根 pom/其他模块 | ✓ 满足 | 改动清单见 2.4 |
| AC-12 | 配置可追溯 | repackage execution 新增 10 行 XML 注释，说明跳过原因、参数语义、install 影响 | ✓ 满足 | 注释内容见 2.4.2 变更后代码 |

**满足状态汇总**：
- ✓ 满足：AC-1、AC-2、AC-3、AC-4、AC-5、AC-7、AC-8、AC-9、AC-10、AC-11、AC-12（共 11 项）
- △ 部分满足：AC-6（共 1 项，需 spec 确认放宽，或改用备选方案 N）

---

## 2.6 风险分析与回滚策略

### 2.6.1 风险分析

| 风险编号 | 风险描述 | 触发条件 | 影响程度 | 发生概率 | 缓解措施 |
|---------|---------|---------|:--------:|:--------:|---------|
| R1 | AC-6 不满足严格验收 | spec 评审者要求 ~/.m2 中 dsh-java-app-0.2.0.jar 必须为 fat jar | 中 | 高（已知权衡） | design.md 2.0.3 已明确权衡，建议 spec 放宽 AC-6；若不放宽则改用备选方案 N（自定义 mojo） |
| R2 | Maven Central 服务端拒绝瘦 jar 作为主 artifact | central.sonatype.org 校验要求主 jar 含特定内容（如 MANIFEST、Spring Boot 引导类） | 低 | 低 | 瘦 jar 为合法 jar（含本模块编译类 + 标准 MANIFEST），Maven Central 对主 jar 无"必须为 fat jar"要求；spec 5.1.3 场景 4 已预见，本方案主 jar 非空规避了"主 jar 缺失"风险 |
| R3 | GPG 签名未覆盖瘦 jar | maven-gpg-plugin sign-all-artifacts 未对变更后的主 jar（瘦）签名 | 高 | 低 | maven-gpg-plugin 绑定 verify 阶段，对当前 project 的主 artifact + attached artifacts 签名，主 jar（瘦）属主 artifact，必然被签名；attach=false 的 exec.jar 不签名（不上传，无需签名） |
| R4 | 项目内其他模块依赖 dsh-java-app fat jar 导致依赖断裂 | 某模块以 dsh-java-app 为依赖并期望获得 fat jar 的全部传递依赖 | 高 | 低 | 已核查：dsh-java-app 处于依赖链顶端（应用装配层），无其他模块依赖它（dsh-java-app/pom.xml 依赖 trigger/infrastructure/sample-tools-plugin，反向无依赖）；若未来新增依赖，瘦 jar 更符合库依赖语义 |
| R5 | CI/CD 流水线引用 target/dsh-java-app-0.2.0.jar（期望 fat jar）导致启动失败 | CI 脚本或 Dockerfile 直接引用 target/dsh-java-app-0.2.0.jar 作为可执行 jar | 高 | 中 | 变更后该文件为瘦 jar（不可执行）；需同步更新引用路径为 target/dsh-java-app-0.2.0-exec.jar；**实施前需排查 CI 脚本/Dockerfile/启动脚本** |
| R6 | spring-boot-maven-plugin 版本降级导致 classifier/attach 参数不支持 | 未来将 spring-boot.version 降至 <1.4.0 | 低 | 极低 | 当前版本 3.5.16，attach since 1.4.0、classifier since 1.0.0，远低于当前版本；版本降级可能性极低 |
| R7 | IDE（IntelliJ/Eclipse）运行配置引用主 jar 路径失效 | IDE Spring Boot 运行配置依赖 target/dsh-java-app-0.2.0.jar 为 fat jar | 中 | 中 | IDE 通常通过 main class 启动而非直接 java -jar 主 jar；若 IDE 配置引用主 jar 路径，需更新为 exec.jar |

### 2.6.2 回滚策略

**回滚条件**：方案上线后出现以下任一情况——deploy 失败、CI 启动失败、依赖断裂、spec 不放宽 AC-6 且要求严格满足。

**回滚步骤**：
1. 编辑 `dsh-java-app/pom.xml`，删除 repackage execution 的 `<configuration>` 块及其上方注释（即恢复至 2.4.2 变更前状态）。
2. 执行 `mvn clean install` 验证回滚后构建正常（fat jar 恢复为主 jar）。
3. 提交回滚 commit。

**回滚成本**：极低（删除一个 `<configuration>` 块 + 注释，约 15 行），无数据迁移、无依赖调整、无其他文件改动。

**回滚验证**：
- `target/dsh-java-app-0.2.0.jar` 恢复为 fat jar（≈30MB）。
- `target/dsh-java-app-0.2.0.jar.original` 恢复生成（瘦 jar 备份）。
- `target/dsh-java-app-0.2.0-exec.jar` 不再生成。
- deploy 恢复上传 fat jar（回到现状）。

---

## 2.7 验证方案

### 2.7.1 验证矩阵

| 验证项 | 验证命令 | 预期结果 | 对应 AC |
|--------|---------|---------|---------|
| V1: 构建成功 | `mvn clean install` | BUILD SUCCESS | AC-6/AC-7 |
| V2: target 产物完整 | `ls dsh-java-app/target/*.jar` | 存在 dsh-java-app-0.2.0.jar（瘦）+ -exec.jar（fat）+ -sources.jar + -javadoc.jar | AC-8/AC-9 |
| V3: 主 jar 为瘦 jar | `ls -la dsh-java-app/target/dsh-java-app-0.2.0.jar` | 体积 ≈159KB（非 30MB） | AC-1 前置 |
| V4: exec.jar 为 fat jar 且可执行 | `java -jar dsh-java-app/target/dsh-java-app-0.2.0-exec.jar --server.port=0` 或类似 | 进程启动成功（fat jar 可执行） | AC-8 |
| V5: ~/.m2 安装清单 | `ls ~/.m2/repository/net/linlan/dsh/dsh-java-app/0.2.0/` | 存在 dsh-java-app-0.2.0.jar（瘦）+ -sources.jar + -javadoc.jar + .pom；**不存在** -exec.jar | AC-6（放宽） |
| V6: deploy 成功 | `mvn clean deploy`（需 central 凭据） | BUILD SUCCESS | AC-1~AC-5 |
| V7: central 产物清单（deploy 后） | 查询 central.sonatype.org 仓库或部署日志 | 存在 dsh-java-app 的瘦 jar + sources + javadoc + pom；**不存在** fat jar（-exec.jar） | AC-1/AC-2/AC-3/AC-4 |
| V8: 其余模块 deploy 正常 | deploy 日志 | 其余 8 模块全部产物上传成功 | AC-5 |
| V9: GPG 签名完整 | deploy 日志或 central 仓库 | 瘦 jar + sources + javadoc + pom 均有 .asc 签名 | AC-2/AC-3 |
| V10: 命令形式不变 | `mvn clean install` / `mvn clean deploy` 直接执行 | 无需额外 -P/-D 参数 | AC-10 |

### 2.7.2 验证执行步骤

**阶段一：本地验证（无需 central 凭据）**
1. 应用 2.4.2 改动至 dsh-java-app/pom.xml。
2. 执行 `mvn clean install`，确认 V1 BUILD SUCCESS。
3. 执行 V2/V3/V4/V5 检查 target/ 与 ~/.m2 产物。
4. 排查 CI 脚本/Dockerfile/启动脚本是否引用 target/dsh-java-app-0.2.0.jar（风险 R5），若引用则更新为 -exec.jar。

**阶段二：远程验证（需 central 凭据，建议先在 snapshot 版本验证）**
5. 执行 `mvn clean deploy`，确认 V6 BUILD SUCCESS。
6. 执行 V7/V8/V9 检查 central 仓库产物清单与签名。
7. 执行 V10 确认命令形式。

**阶段三：回归验证**
8. 对比变更前后 `mvn clean install` 的 ~/.m2 产物清单，确认仅 dsh-java-app 主 jar 由 fat 变瘦、exec.jar 不安装，其余不变。
9. 确认其余 8 模块 install/deploy 产物清单完全不变。

### 2.7.3 验证通过的判定标准

- V1~V5 全部通过：本地构建与产物符合预期。
- V6~V10 全部通过：远程发布与命令形式符合预期。
- AC-1~AC-5、AC-7~AC-12 共 11 项 ✓ 满足。
- AC-6 经 spec 确认放宽后满足；或改用备选方案 N 满足严格 AC-6。

---

## 2.8 设计决策总结

| 决策项 | 决策结果 | 决策依据 |
|--------|---------|---------|
| 推荐方案 | 方案 A+attach=false（repackage classifier=exec + attach=false） | 2.0.1 可行性矩阵 + 2.0.3 选型理由 |
| 排除方案 | D/E/E'/A/C | D/E 模块级跳过违背硬约束；E' excludeArtifacts 按 artifactId 连带排除（1.2.2）；A fat jar 仍上传；C 无标准插件支持 |
| 备选方案 | 方案 N（自定义 mojo deploy 前替换主 artifact file） | 仅在 spec 不放宽 AC-6 时采用，可维护性差 |
| 改动范围 | 仅 dsh-java-app/pom.xml repackage execution | AC-11 配置范围最小 |
| AC-6 处理 | 建议 spec 放宽至"target/ 有 fat jar 可执行 + ~/.m2 有瘦 jar + sources + javadoc + pom" | 2.0.3 权衡分析，与 spec 5.1.3 场景 4 回退预案一致 |
| 回滚成本 | 删除一个 configuration 块（≈15 行） | 2.6.2 回滚策略 |

> **下一步**：本 design.md 经用户确认后，由 spec-task-agent 进行任务分解（tasks.md），本设计阶段不涉及代码实现。


