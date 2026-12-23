# dsh-java-app 模块 fat jar 跳过上传配置 编码任务清单

> 版本：0.2.0 | 对应需求规格：`spec.md`（v0.2.0，420 行） | 对应技术设计：`design.md`（v0.2.0，767 行）
> 归档目录：`.codeartsdoer/specs/deploy_skip_app/`
> 推荐方案：方案 A + attach=false（repackage `<classifier>exec</classifier>` + `<attach>false</attach>`）
> 验收标准：AC-1~AC-12（详见 spec.md 第 9 章）

---

## 1. 风险排查与基线准备

> 本组任务在正式改动前执行，确认变更影响范围并建立变更前基线，为后续验证提供对比依据。
> 依赖：无（首个任务组）

### 1.1 排查 CI 脚本/Dockerfile/启动脚本对 fat jar 路径的引用
- [ ] 在项目根目录执行全量搜索，找出所有引用 `dsh-java-app/target` 下 jar 路径的文件（排除 target/、.git/、.codeartsdoer/ 目录），覆盖 `*.sh`、`Dockerfile*`、`*.yml`、`*.yaml`、`*.md` 等文件类型
- [ ] 重点核查以下已识别的高风险文件，确认其引用方式与变更后行为的差异：
  - `scripts/package-jar.sh`（第 11、15 行）：通过 `find ... -name 'dsh-java-app-*.jar' ! -name '*sources.jar' ! -name '*javadoc.jar' | sort | tail -1` 查找 jar。变更后 `sort | tail -1` 会取到瘦 jar（`dsh-java-app-0.2.0.jar`，不可执行）而非 fat jar（`dsh-java-app-0.2.0-exec.jar`），导致打包产物无法 `java -jar` 启动
  - `scripts/package-local.sh`（第 46 行）：同上问题
  - `scripts/package-mysql.sh`（第 46 行）：同上问题
  - `Dockerfile`（第 22 行）：`COPY --from=build /src/dsh-java-app/target/*.jar app.jar` 通配符变更后多匹配 exec.jar，COPY 多文件到非目录目标行为不确定
- [ ] 记录排查结果至本任务清单的"排查结论"备注中，作为任务组 3（配套脚本适配）的输入
- [ ] 排查结论：已确认 4 个文件需同步适配（3 个打包脚本 + 1 个 Dockerfile），docs 下 HTML 文档引用的是旧版本号（1.0.0-SNAPSHOT）且为历史文档，不影响构建，列为可选更新

### 1.2 建立变更前基线产物清单
- [ ] 在项目根目录执行 `mvn clean install`，确认 BUILD SUCCESS，作为变更前基线
- [ ] 记录变更前 `dsh-java-app/target/` 产物清单及体积：`ls -la dsh-java-app/target/*.jar dsh-java-app/target/*.pom`，预期存在 `dsh-java-app-0.2.0.jar`（fat，≈30MB）、`dsh-java-app-0.2.0-sources.jar`（≈153KB）、`dsh-java-app-0.2.0-javadoc.jar`（≈115KB）、`dsh-java-app-0.2.0.pom`
- [ ] 记录变更前 `~/.m2/repository/net/linlan/dsh/dsh-java-app/0.2.0/` 产物清单：`ls -la ~/.m2/repository/net/linlan/dsh/dsh-java-app/0.2.0/`
- [ ] 将基线清单保存至临时文件（如 `/tmp/dsh-java-baseline-before.txt`），供任务组 4 回归对比使用

---

## 2. 核心配置变更：repackage classifier + attach=false

> 本组任务实施 design.md 推荐方案的核心改动：在 dsh-java-app/pom.xml 的 spring-boot-maven-plugin repackage execution 新增 `<configuration>` 块。
> 依赖：任务组 1（风险排查完成，确认改动范围）
> 对应 AC：AC-1、AC-2、AC-3、AC-4、AC-8、AC-11、AC-12

### 2.1 在 dsh-java-app/pom.xml repackage execution 新增 configuration 块
- [ ] 编辑文件 `/Users/mac/liubai/linlannet/dsh-java/dsh-java-app/pom.xml`，定位第 83-87 行的 `<execution>` 块（包含 `<goals><goal>repackage</goal></goals>`）
- [ ] 在 `<goals>...</goals>` 之后、`</execution>` 之前，新增 XML 注释块与 `<configuration>` 块，内容如下：
  ```xml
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
  ```
- [ ] 确保不修改 `<groupId>`、`<artifactId>`、`<executions>`、`<execution>`、`<goals>`、`<goal>repackage</goal>` 等现有元素，仅在 execution 内新增注释与 configuration 块
- [ ] 确保不修改 dsh-java-app/pom.xml 的其他任何内容（dependencies、maven-dependency-plugin copy-plugin-jars execution 等保持不变）

### 2.2 验证 pom.xml XML 格式与插件配置正确性
- [ ] 执行 `mvn -pl dsh-java-app help:effective-pom -q` 验证 XML 格式正确、插件配置可被 Maven 解析
- [ ] 执行 `mvn -pl dsh-java-app -o help:describe -Dplugin=org.springframework.boot:spring-boot-maven-plugin -Dmojo=repackage -Ddetail=true 2>/dev/null | grep -E "classifier|attach"` 确认 repackage mojo 支持 `classifier` 与 `attach` 参数（spring-boot 3.5.16 支持，since 1.0.0/1.4.0）
- [ ] 确认根 pom.xml（`/Users/mac/liubai/linlannet/dsh-java/pom.xml`）未做任何改动（AC-11 配置范围最小）

---

## 3. 配套脚本适配

> 本组任务基于任务组 1.1 的排查结论，修复 4 个对 fat jar 路径有引用的文件，使其在 exec classifier 命名方案下仍能正确找到可执行 fat jar。
> 依赖：任务组 1.1（排查结论）、任务组 2（核心配置已变更，target/ 产物命名已确定）
> 对应风险：design.md 2.6.1 R5（CI/CD 引用 fat jar 路径失效）

### 3.1 修复 scripts/package-jar.sh 的 jar 查找逻辑
- [ ] 编辑文件 `/Users/mac/liubai/linlannet/dsh-java/scripts/package-jar.sh`，定位第 11 行与第 15 行的 `APP_JAR="$(find ... -name 'dsh-java-app-*.jar' ! -name '*sources.jar' ! -name '*javadoc.jar' | sort | tail -1)"`
- [ ] 将 jar 查找逻辑改为优先匹配 exec classifier fat jar（`dsh-java-app-*-exec.jar`），并保留对无 classifier 方案的回退兼容（回退时查找主 jar），确保脚本在变更后与回滚后均能正确找到可执行 fat jar
- [ ] 第 11 行（首次查找已有产物）与第 15 行（mvn package 后查找）需同步修改，保持两处逻辑一致

### 3.2 修复 scripts/package-local.sh 的 jar 查找逻辑
- [ ] 编辑文件 `/Users/mac/liubai/linlannet/dsh-java/scripts/package-local.sh`，定位第 46 行的 `APP_JAR="$(find ... -name 'dsh-java-app-*.jar' ! -name '*sources.jar' ! -name '*javadoc.jar' | sort | tail -1)"`
- [ ] 按 3.1 相同策略修改为优先匹配 exec classifier fat jar，保留回退兼容

### 3.3 修复 scripts/package-mysql.sh 的 jar 查找逻辑
- [ ] 编辑文件 `/Users/mac/liubai/linlannet/dsh-java/scripts/package-mysql.sh`，定位第 46 行的 `APP_JAR="$(find ... -name 'dsh-java-app-*.jar' ! -name '*sources.jar' ! -name '*javadoc.jar' | sort | tail -1)"`
- [ ] 按 3.1 相同策略修改为优先匹配 exec classifier fat jar，保留回退兼容

### 3.4 修复 Dockerfile 的 COPY 通配符
- [ ] 编辑文件 `/Users/mac/liubai/linlannet/dsh-java/Dockerfile`，定位第 22 行 `COPY --from=build /src/dsh-java-app/target/*.jar app.jar`
- [ ] 将通配符 `*.jar` 改为显式匹配 exec classifier fat jar（如 `dsh-java-app-*-exec.jar`），确保 COPY 仅复制可执行 fat jar 作为 `app.jar`，不误复制瘦 jar、sources jar、javadoc jar
- [ ] 确认修改后 Dockerfile 第 22 行的 COPY 源路径在 build 阶段（`mvn package -DskipTests`）后能匹配到唯一的 exec.jar

---

## 4. 本地验证（无需 central 凭据）

> 本组任务在本地验证配置变更后的构建行为与产物清单，对应 design.md 2.7.2 阶段一。
> 依赖：任务组 2（核心配置变更）、任务组 3（配套脚本适配）
> 对应 AC：AC-6、AC-7、AC-8、AC-9

### 4.1 验证 mvn clean install 构建成功
- [ ] 在项目根目录执行 `mvn clean install`，确认 BUILD SUCCESS
- [ ] 确认 dsh-java-app 模块编译、测试正常执行（target/classes、target/test-classes 生成，surefire 测试通过），对应 AC-7
- [ ] 对应验证命令：`mvn clean install 2>&1 | tail -20`

### 4.2 验证 target/ 产物完整且体积符合预期
- [ ] 执行 `ls -la dsh-java-app/target/*.jar` 确认存在以下 4 个 jar：
  - `dsh-java-app-0.2.0.jar`（瘦 jar，主 artifact，体积 ≈159KB，非 30MB）
  - `dsh-java-app-0.2.0-exec.jar`（fat jar，exec classifier，体积 ≈30MB）
  - `dsh-java-app-0.2.0-sources.jar`（≈153KB）
  - `dsh-java-app-0.2.0-javadoc.jar`（≈115KB）
- [ ] 执行 `ls -la dsh-java-app/target/dsh-java-app-0.2.0.jar | awk '{print $5}'` 确认主 jar 体积远小于 30MB（预期 ≈159KB），证明主 jar 已变为瘦 jar，对应 AC-1 前置条件
- [ ] 执行 `ls -la dsh-java-app/target/dsh-java-app-0.2.0-exec.jar | awk '{print $5}'` 确认 exec.jar 体积 ≈30MB，证明 fat jar 仍在 target/ 生成，对应 AC-8

### 4.3 验证 exec.jar（fat jar）可执行
- [ ] 执行 `java -jar dsh-java-app/target/dsh-java-app-0.2.0-exec.jar --server.port=0 --spring.profiles.active=standalone` 启动应用，确认进程正常启动（Spring Boot banner 出现、无异常退出）
- [ ] 启动后通过 `curl -s http://127.0.0.1:<port>/actuator/health` 或类似端点确认应用响应正常（若未启用 actuator 则检查启动日志无 ERROR）
- [ ] 终止测试进程，对应 AC-8（repackage 不变，fat jar 可执行）

### 4.4 验证 ~/.m2 安装清单符合预期
- [ ] 执行 `ls -la ~/.m2/repository/net/linlan/dsh/dsh-java-app/0.2.0/` 确认存在以下构件：
  - `dsh-java-app-0.2.0.jar`（瘦 jar，主）
  - `dsh-java-app-0.2.0-sources.jar`
  - `dsh-java-app-0.2.0-javadoc.jar`
  - `dsh-java-app-0.2.0.pom`
- [ ] 确认 `~/.m2/.../dsh-java-app/0.2.0/` 下**不存在** `dsh-java-app-0.2.0-exec.jar`（attach=false 不安装），对应 AC-6（放宽后：target/ 有 fat jar 可执行 + ~/.m2 有瘦 jar + sources + javadoc + pom）
- [ ] 与任务 1.2 的基线清单对比，确认差异仅限于：主 jar 由 fat（≈30MB）变为瘦（≈159KB）、无 exec.jar，其余构件不变

### 4.5 验证打包脚本产出可执行包
- [ ] 执行 `scripts/package-jar.sh`，确认脚本成功找到 exec.jar 并打包为 `dist/dsh-java-jar/dsh-java.jar`
- [ ] 执行 `java -jar dist/dsh-java-jar/dsh-java.jar --server.port=0 --spring.profiles.active=standalone` 确认打包产物可执行（对应风险 R5 修复验证）
- [ ] 终止测试进程后清理 dist/ 目录

---

## 5. 远程发布验证（需 central 凭据）

> 本组任务验证 deploy 阶段行为，对应 design.md 2.7.2 阶段二。建议先在 snapshot 版本验证。
> 依赖：任务组 4（本地验证通过）
> 对应 AC：AC-1、AC-2、AC-3、AC-4、AC-5、AC-10

### 5.1 验证 mvn clean deploy 构建成功
- [ ] 确认 central-publishing-maven-plugin 凭据已配置（~/.m2/settings.xml 中 server id=central 的 username/password/token）
- [ ] 在项目根目录执行 `mvn clean deploy`，确认 BUILD SUCCESS，对应 AC-1/AC-5
- [ ] 检查 deploy 日志中 dsh-java-app 模块的上传清单，确认上传的构件为：瘦 jar（主）+ sources jar + javadoc jar + pom，**不含** exec.jar（fat jar），对应 AC-1
- [ ] 对应验证命令：`mvn clean deploy 2>&1 | tee /tmp/deploy.log | tail -30`，并检查 `/tmp/deploy.log` 中 dsh-java-app 的上传条目

### 5.2 验证 central 仓库产物清单
- [ ] 登录 central.sonatype.org（或查询快照仓库 `https://central.sonatype.com/repository/maven-snapshots/`），查询坐标 `net.linlan.dsh:dsh-java-app:0.2.0` 的产物列表
- [ ] 确认存在：主 jar（瘦，≈159KB）、sources jar、javadoc jar、pom，对应 AC-2/AC-3/AC-4
- [ ] 确认**不存在** fat jar（无 `dsh-java-app-0.2.0-exec.jar` 或体积 ≈30MB 的主 jar），对应 AC-1
- [ ] 确认 sources jar 与 javadoc jar 均有 `.asc` GPG 签名文件，对应 AC-2/AC-3 签名要求

### 5.3 验证其余 8 个模块 deploy 正常
- [ ] 检查 deploy 日志，确认 dsh-java-trigger、dsh-java-api、dsh-java-case、dsh-java-types、dsh-java-domain、dsh-java-infrastructure、sample-tools-plugin、dsh-plugin-archetype 共 8 个模块的全部产物上传成功，对应 AC-5
- [ ] 确认这 8 个模块的产物清单与变更前一致（可通过 central 仓库查询或 deploy 日志对比）

### 5.4 验证命令形式不变
- [ ] 确认 `mvn clean install` 与 `mvn clean deploy` 命令无需额外 `-P`/`-D` 参数即可完成预期行为，对应 AC-10
- [ ] 确认配置已固化在 dsh-java-app/pom.xml 中，非 profile 或命令行参数驱动

---

## 6. 回归验证与文档更新

> 本组任务确保变更未引入非预期影响，并更新相关文档。
> 依赖：任务组 4（本地验证）、任务组 5（远程验证）
> 对应 AC：AC-5、AC-6、AC-7、AC-9、AC-11

### 6.1 回归验证其余 8 模块 install 产物不变
- [ ] 对比任务 1.2 基线清单与变更后 `~/.m2/repository/net/linlan/dsh/` 下其余 8 个模块的产物清单，确认完全一致（仅 dsh-java-app 模块产物变化），对应 AC-5/AC-11
- [ ] 执行 `mvn clean install -pl dsh-java-trigger,dsh-java-api,dsh-java-case,dsh-java-types,dsh-java-domain,dsh-java-infrastructure,plugins/sample-tools-plugin,plugins/dsh-plugin-archetype -am` 确认其余模块独立构建正常

### 6.2 回归验证 sources/javadoc 生成行为不变
- [ ] 确认 dsh-java-app/target/ 下 sources jar 与 javadoc jar 体积与变更前一致（≈153KB / ≈115KB），对应 AC-9
- [ ] 确认根 pom.xml 的 maven-source-plugin（第 122 行）、maven-javadoc-plugin（第 135 行）配置未改动

### 6.3 更新文档中的 jar 路径引用（可选）
- [ ] 排查 `docs/dsh-java.linlan.net/document/ch01-quickstart.html`、`docs/dsh-java.linlan.net/docs.html`、`docs/md/release-v0.1.3-development-notes.md` 等文档中对 `dsh-java-app/target/dsh-java-app-*.jar` 的引用
- [ ] 将文档中 `java -jar dsh-java-app/target/dsh-java-app-<version>.jar` 的示例更新为 `java -jar dsh-java-app/target/dsh-java-app-<version>-exec.jar`，反映变更后可执行 jar 的实际命名
- [ ] 注意：docs 下文档引用的版本号（1.0.0-SNAPSHOT）与当前版本（0.2.0）不符，属历史文档遗留，可视情况一并更新版本号或仅更新 jar 命名规则说明

### 6.4 验证回滚预案有效性
- [ ] 模拟回滚：临时删除 dsh-java-app/pom.xml repackage execution 的 `<configuration>` 块及注释，执行 `mvn clean install -pl dsh-java-app -am` 确认恢复为变更前行为（target/ 主 jar 恢复为 fat jar ≈30MB，无 exec.jar）
- [ ] 确认回滚后打包脚本（任务组 3 修改后的版本）仍能通过回退逻辑正确找到主 jar（fat jar），验证脚本的回退兼容性
- [ ] 恢复 `<configuration>` 块（重新应用变更），确认恢复变更后状态
- [ ] 对应 design.md 2.6.2 回滚策略

---

## 7. 审查与验收确认

> 本组任务对全部变更进行最终审查，确认 AC-1~AC-12 验收标准满足情况。
> 依赖：任务组 1~6 全部完成
> 对应 AC：AC-1~AC-12 全量对照

### 7.1 代码审查
- [ ] 审查 dsh-java-app/pom.xml 变更：确认仅新增 `<configuration>` 块（classifier=exec + attach=false）与注释，无其他改动，对应 AC-11
- [ ] 审查配置注释内容：确认注释说明跳过原因（fat jar ≈30MB、空间限额、非库构件）、参数语义（classifier/attach）、install 影响，对应 AC-12
- [ ] 审查 scripts/package-jar.sh、package-local.sh、package-mysql.sh 变更：确认 jar 查找逻辑优先匹配 exec.jar 且保留回退兼容
- [ ] 审查 Dockerfile 变更：确认 COPY 源路径显式匹配 exec.jar
- [ ] 确认根 pom.xml、其余 8 模块 pom.xml、任何 Java 源码、任何测试代码均未改动，对应 AC-11

### 7.2 验收标准对照确认
- [ ] AC-1（deploy 跳过 app fat jar）：任务 5.1/5.2 验证 central 仓库无 fat jar ✓
- [ ] AC-2（deploy 正常上传 sources jar）：任务 5.2 验证 sources jar 存在且有 GPG 签名 ✓
- [ ] AC-3（deploy 正常上传 javadoc jar）：任务 5.2 验证 javadoc jar 存在且有 GPG 签名 ✓
- [ ] AC-4（deploy 正常上传 pom）：任务 5.2 验证 pom 存在 ✓
- [ ] AC-5（其余模块 deploy 正常）：任务 5.3 验证 8 模块产物上传成功 ✓
- [ ] AC-6（install 行为不变）：任务 4.1/4.4 验证 install BUILD SUCCESS + ~/.m2 产物清单（放宽后：target 有 fat jar 可执行 + ~/.m2 有瘦 jar + sources + javadoc + pom）△ 需 spec 确认放宽
- [ ] AC-7（app 编译测试不变）：任务 4.1 验证编译测试正常 ✓
- [ ] AC-8（repackage 不变，target 有 fat jar 可执行）：任务 4.2/4.3 验证 exec.jar ≈30MB 且可 java -jar 启动 ✓
- [ ] AC-9（sources/javadoc 生成不变）：任务 4.2/6.2 验证 sources ≈153KB、javadoc ≈115KB ✓
- [ ] AC-10（命令形式不变）：任务 5.4 验证无需额外传参 ✓
- [ ] AC-11（配置范围最小）：任务 7.1 审查确认仅改 dsh-java-app/pom.xml + 4 个配套脚本/Dockerfile ✓
- [ ] AC-12（配置可追溯）：任务 7.1 审查注释内容完整 ✓

### 7.3 变更范围与风险确认
- [ ] 确认变更文件清单：`dsh-java-app/pom.xml`（核心）、`scripts/package-jar.sh`、`scripts/package-local.sh`、`scripts/package-mysql.sh`、`Dockerfile`（配套适配）
- [ ] 确认 design.md 2.6.1 风险 R1~R7 状态：R1（AC-6 权衡）已由 spec 放宽确认；R2（Central 拒绝瘦 jar）任务 5.1 验证未触发；R3（GPG 签名）任务 5.2 验证覆盖；R4（模块依赖断裂）已确认无模块依赖 dsh-java-app；R5（CI 脚本引用）任务组 3 已修复；R6（版本降级）当前 3.5.16 远高于 1.4.0；R7（IDE 配置）记录为运维注意事项
- [ ] 确认回滚成本：删除 dsh-java-app/pom.xml 的 `<configuration>` 块（≈15 行）+ 回退 4 个配套文件改动，无数据迁移

---

## 任务依赖关系与执行顺序

```
1.1 排查引用 ──┐
1.2 建立基线 ──┤
               ├──> 2.1 新增 configuration ──> 2.2 验证 XML ──┐
               │                                              ├──> 3.1 修复 package-jar.sh ──┐
               │                                              │    3.2 修复 package-local.sh ──┤
               │                                              │    3.3 修复 package-mysql.sh ──┤
               │                                              │    3.4 修复 Dockerfile ─────────┤
               │                                              │                                 ├──> 4.1 install 验证 ──> 4.2 target 产物 ──> 4.3 exec.jar 可执行 ──> 4.4 ~/.m2 清单 ──> 4.5 打包脚本验证 ──┐
               │                                              │                                 │                                                                                              ├──> 5.1 deploy 验证 ──> 5.2 central 清单 ──> 5.3 其余模块 ──> 5.4 命令形式 ──┐
               │                                              │                                 │                                                                                              │                                                                              ├──> 6.1 回归 install ──> 6.2 回归 sources/javadoc ──> 6.3 更新文档 ──> 6.4 回滚预案 ──┐
               │                                              │                                 │                                                                                              │                                                                              │                                                                              ├──> 7.1 代码审查 ──> 7.2 AC 对照 ──> 7.3 风险确认
               └──────────────────────────────────────────────┴──────────────────────────────┴──────────────────────────────────────────────────────────────────────────────────────┴──────────────────────────────────────────────────────────────────────────────┴──────────────────────────────────────────────────────────────────────────────┘
```

**执行顺序**：1.1 → 1.2 → 2.1 → 2.2 → 3.1/3.2/3.3/3.4（可并行）→ 4.1 → 4.2 → 4.3 → 4.4 → 4.5 → 5.1 → 5.2 → 5.3 → 5.4 → 6.1 → 6.2 → 6.3 → 6.4 → 7.1 → 7.2 → 7.3

---

## 验收标准对照总表

| AC 编号 | 验收项 | 对应任务 | 满足状态 |
|---------|--------|---------|:--------:|
| AC-1 | deploy 跳过 app fat jar | 5.1、5.2 | ✓ |
| AC-2 | deploy 正常上传 sources jar | 5.2 | ✓ |
| AC-3 | deploy 正常上传 javadoc jar | 5.2 | ✓ |
| AC-4 | deploy 正常上传 pom | 5.2 | ✓ |
| AC-5 | 其余模块 deploy 正常 | 5.3、6.1 | ✓ |
| AC-6 | install 行为不变 | 4.1、4.4 | △ 需 spec 确认放宽 |
| AC-7 | app 编译测试不变 | 4.1 | ✓ |
| AC-8 | repackage 不变（target 有 fat jar 可执行） | 4.2、4.3 | ✓ |
| AC-9 | sources/javadoc 生成不变 | 4.2、6.2 | ✓ |
| AC-10 | 命令形式不变 | 5.4 | ✓ |
| AC-11 | 配置范围最小 | 7.1 | ✓ |
| AC-12 | 配置可追溯 | 7.1 | ✓ |

---

## 变更文件清单

| 文件 | 改动类型 | 改动说明 | 对应任务 |
|------|---------|---------|---------|
| `dsh-java-app/pom.xml` | 修改（核心） | repackage execution 新增 `<configuration>` 块（classifier=exec + attach=false）+ 注释 | 2.1 |
| `scripts/package-jar.sh` | 修改（配套） | jar 查找逻辑改为优先匹配 exec.jar，保留回退兼容 | 3.1 |
| `scripts/package-local.sh` | 修改（配套） | 同上 | 3.2 |
| `scripts/package-mysql.sh` | 修改（配套） | 同上 | 3.3 |
| `Dockerfile` | 修改（配套） | COPY 通配符改为显式匹配 exec.jar | 3.4 |
| `pom.xml`（根） | 不变 | — | — |
| 其余 8 模块 pom.xml | 不变 | — | — |
| Java 源码 / 测试代码 | 不变 | — | — |
| docs 下 HTML/MD 文档 | 可选更新 | jar 路径引用更新为 exec 命名 | 6.3 |

---

## 验证命令速查

| 验证项 | 命令 | 预期结果 | 对应任务 |
|--------|------|---------|---------|
| 本地构建 | `mvn clean install` | BUILD SUCCESS | 4.1 |
| target 产物 | `ls -la dsh-java-app/target/*.jar` | 4 个 jar（瘦+exec+sources+javadoc） | 4.2 |
| 主 jar 体积 | `ls -la dsh-java-app/target/dsh-java-app-0.2.0.jar` | ≈159KB（瘦） | 4.2 |
| exec.jar 体积 | `ls -la dsh-java-app/target/dsh-java-app-0.2.0-exec.jar` | ≈30MB（fat） | 4.2 |
| exec.jar 可执行 | `java -jar dsh-java-app/target/dsh-java-app-0.2.0-exec.jar --server.port=0` | 进程启动成功 | 4.3 |
| ~/.m2 清单 | `ls ~/.m2/repository/net/linlan/dsh/dsh-java-app/0.2.0/` | 瘦 jar + sources + javadoc + pom（无 exec.jar） | 4.4 |
| 远程发布 | `mvn clean deploy` | BUILD SUCCESS | 5.1 |
| XML 格式 | `mvn -pl dsh-java-app help:effective-pom -q` | 无错误 | 2.2 |
| 打包脚本 | `scripts/package-jar.sh` | 成功打包可执行 jar | 4.5 |
