# Spring Boot 3.3.2 → 3.5.16 版本升级需求规格

> 本文档描述 dsh-java 项目将 Spring Boot 框架版本从 3.3.2 升级至 3.5.16 的需求，采用 EARS（Easy Approach to Requirements Syntax）格式陈述。文档仅描述"做什么"（升级后的可验证行为约束），不描述"怎么做"（具体改动步骤、文件 diff）。

---

# 1. 组件定位

## 1.1 核心职责

本组件负责将 dsh-java 多模块 Maven 项目的 Spring Boot 框架基线版本从 3.3.2 升级至 3.5.16，实现项目在更高框架版本下的可编译、可启动、可测试通过，且不改变任何既有业务功能行为。

## 1.2 核心输入

1. **当前源码与构建产物**：根 pom.xml 及 7 个子模块 pom.xml、全部 Java 源码、application.yml / application-standalone.yml 配置、59 个测试类。
2. **目标版本基线**：Spring Boot 3.5.16（最低 Java 17）。
3. **第三方依赖现状**：mybatis-spring-boot-starter 3.0.4、archunit-junit5 1.3.0、maven-surefire-plugin 2.22.2、maven-compiler-plugin 3.13.0、versions-maven-plugin 2.16.2。
4. **既有测试基线**：ApplicationIntegrationSmokeTest（5 个 HTTP 端点断言）、PresetPluginLoaderTest（4 个单元测试）、domain 层 50+ 单元测试。

## 1.3 核心输出

1. **升级后的构建配置**：spring-boot.version 属性值变更为 3.5.16，必要时同步调整不兼容第三方依赖版本。
2. **适配后的源码与配置**：对因版本升级导致的已废弃 API 移除、配置属性变更所做的最小适配修改。
3. **验证结果**：全量 `mvn test -pl dsh-java-app` 通过、全量 `mvn install` 通过的构建产物。
4. **行为不变性证明**：所有既有测试用例在升级后保持原断言通过，无业务行为变更。

## 1.4 职责边界

本组件**不负责**以下事项：

1. **不负责业务功能新增或变更**：不新增任何业务能力，不修改任何业务规则、领域模型、接口契约。
2. **不负责 Java 版本升级**：Java 基线保持 17，不升级至 21 或更高。
3. **不负责 Maven 版本升级**：构建工具 Maven 版本不变。
4. **不负责非 Spring Boot 管理的依赖主动升级**：除因 Spring Boot 3.5.16 不兼容而必须升级的依赖外，不主动升级 archunit、versions-maven-plugin 等无关依赖。
5. **不负责 example-java-plugin 模块**：该模块不在根 pom modules 中、不参与主构建，不在本次升级范围。
6. **不负责性能优化或重构**：不借升级之名做代码重构、架构调整或性能优化。

---

# 2. 领域术语

**Spring Boot BOM（spring-boot-dependencies）**
: 由 Spring Boot 官方提供的依赖版本清单 POM，通过 dependencyManagement 以 import 方式引入，统一管理 Spring 生态及相关第三方依赖的版本。
: 备注：本项目在根 pom.xml 中通过 `${spring-boot.version}` 属性引用。

**spring-boot.version 属性**
: 根 pom.xml `<properties>` 中定义的版本变量，同时被 spring-boot-dependencies（dependencyManagement）与 spring-boot-maven-plugin（pluginManagement）引用，是本项目 Spring Boot 版本的唯一真相源。
: 备注：升级该属性即同步升级 BOM 管理的全部依赖与插件版本。

**spring-boot-maven-plugin repackage**
: 将 Spring Boot 应用重新打包为可执行 JAR（fat jar）的 Maven 插件目标，在 dsh-java-app 模块中配置。
: 备注：该插件版本由 `${spring-boot.version}` 管理，随 BOM 一并升级。

**mybatis-spring-boot-starter**
: MyBatis 官方提供的 Spring Boot Starter，在 dsh-java-infrastructure 模块中以显式版本号 `${mybatis-spring-boot.version}` 引入，不受 Spring Boot BOM 管理。
: 备注：当前版本 3.0.4，需评估与 Spring Boot 3.5.16 的兼容性。

**maven-surefire-plugin**
: Maven 测试执行插件，在根 pom pluginManagement 中以显式版本 2.22.2 锁定，负责执行全部单元测试与集成测试。
: 备注：Spring Boot 3.5.x 推荐使用 3.x 版本 surefire，2.22.2 可能存在兼容性风险。

**ApplicationIntegrationSmokeTest**
: dsh-java-app 模块下的集成冒烟测试，通过 SpringApplicationBuilder 启动完整 Spring 上下文（standalone profile + H2 内存库），对 5 个核心 HTTP 端点发起请求并断言状态码 200 与响应内容。
: 备注：是本次升级最关键的回归验证基线。

**PresetPluginLoaderTest**
: dsh-java-app 模块下的预置插件加载器单元测试，包含 4 个测试方法，覆盖插件恢复、去重、状态对齐、失败重试场景。
: 备注：纯单元测试，不启动 Spring 上下文。

**行为不变性**
: 升级前后，所有既有测试用例的断言条件保持一致的通过状态，且不新增、不删除、不修改任何测试断言。
: 备注：是本次升级的核心验收原则。

---

# 3. 角色与边界

## 3.1 核心角色

- **维护工程师**：执行版本属性修改、依赖兼容性评估、编译错误修复、测试验证，是本次升级的直接操作者。
- **CI/CD 流水线**：在升级提交后执行 `mvn install` 与 `mvn test -pl dsh-java-app`，是升级结果的自动验证者。

## 3.2 外部系统

- **Maven Central 仓库**：提供 Spring Boot 3.5.16 及其传递依赖、mybatis-spring-boot-starter 等构件的下载源。
- **Spring Boot 3.5 官方生态**：提供升级指南、已废弃 API 清单、配置属性变更日志，是兼容性评估的依据来源。

## 3.3 交互上下文

```plantuml
@startuml
skinparam componentStyle rectangle
actor "维护工程师" as engineer
rectangle "dsh-java 升级变更\n(Spring Boot 3.3.2→3.5.16)" as upgrade {
}
rectangle "Maven Central 仓库" as central
rectangle "Spring Boot 3.5 官方生态\n(升级指南/变更日志)" as ecosystem
rectangle "CI/CD 流水线" as cicd

engineer --> upgrade : 修改 pom/适配代码/执行构建
upgrade --> central : 拉取 3.5.16 及传递依赖
engineer --> ecosystem : 查询兼容性/废弃项
upgrade --> cicd : 提交升级变更
cicd --> upgrade : 反馈 mvn install/test 结果
@enduml
```

---

# 4. DFX 约束

## 4.1 性能

1. **构建时间不退化**：升级后 `mvn install`（全量构建）耗时不得超过升级前基线耗时的 1.3 倍。
2. **应用启动时间不退化**：升级后 ApplicationIntegrationSmokeTest 中 Spring 上下文启动耗时不得超过升级前基线耗时的 1.3 倍。

## 4.2 可靠性

1. **全量构建成功率**：升级后 `mvn install`（从 clean 状态）必须 100% 成功，零编译错误。
2. **全量测试通过率**：升级后 `mvn test -pl dsh-java-app` 必须全部通过，零失败、零错误、零跳过（与升级前基线一致）。
3. **冒烟测试可重复性**：ApplicationIntegrationSmokeTest 连续执行 3 次均必须通过，无偶发性失败。

## 4.3 安全性

1. **无新增已知高危漏洞**：升级后 Spring Boot 3.5.16 及其 BOM 管理的依赖不得引入 CVSS 评分 ≥ 7.0 的新已知漏洞（相对于 3.3.2 基线）。
2. **GPG 签名链不变**：升级不修改 maven-gpg-plugin 配置，发布签名机制保持不变。

## 4.4 可维护性

1. **版本单一真相源不变**：spring-boot.version 必须仍作为根 pom.xml 的单一属性存在，由 spring-boot-dependencies 与 spring-boot-maven-plugin 共同引用，禁止在子模块中硬编码 Spring Boot 版本号。
2. **构建可复现性**：升级后任意时间点执行 `mvn install` 必须可复现相同结果（依赖版本由 BOM 锁定，无浮动）。

## 4.5 兼容性

1. **Java 17 基线保持**：升级后项目必须仍可在 JDK 17 下编译与运行，不要求 JDK 21+。
2. **Maven 3.9.x 兼容**：升级后项目必须仍可在 Maven 3.9.12 下构建。
3. **配置属性向后兼容**：application.yml 与 application-standalone.yml 中既有配置键在升级后必须仍被识别，不出现"未知属性"启动警告导致的功能失效。

---

# 5. 核心能力

## 5.1 框架版本基线升级

### 5.1.1 业务规则

1. **spring-boot.version 属性值变更规则**：根 pom.xml 中的 `spring-boot.version` 属性必须从 `3.3.2` 变更为 `3.5.16`。
   a. 验收条件：[升级后读取根 pom.xml] → [`<spring-boot.version>` 节点文本为 `3.5.16`]

2. **BOM 同步生效规则**：spring-boot-dependencies（dependencyManagement import）与 spring-boot-maven-plugin（pluginManagement）必须同时引用 `${spring-boot.version}`，升级后两者版本必须一致为 3.5.16。
   a. 验收条件：[执行 `mvn dependency:tree` 查看 spring-boot 相关构件版本] → [所有由 BOM 管理的 spring-boot-* 构件版本均为 3.5.16 对应版本]

3. **禁止子模块硬编码版本规则**：禁止在任何子模块 pom.xml 中以字面量形式硬编码 Spring Boot 版本号，必须统一通过根 pom 属性继承。
   a. 验收条件：[grep 子模块 pom.xml 中的 `3.5.16` 字面量] → [仅出现在根 pom.xml 的 `<spring-boot.version>` 节点，子模块中无硬编码]

4. **禁止项：禁止降级或偏离目标版本**：禁止将 spring-boot.version 设置为 3.5.16 以外的任何值（包括 3.4.x、3.6.x）。
   a. 验收条件：[升级完成后检查 spring-boot.version] → [值必须精确为 `3.5.16`]

### 5.1.2 交互流程

```plantuml
@startuml
actor "维护工程师" as eng
participant "根 pom.xml" as pom
participant "Maven Central" as central
participant "CI/CD" as ci

eng -> pom : 将 spring-boot.version 改为 3.5.16
pom -> central : 解析 spring-boot-dependencies:3.5.16 BOM
central --> pom : 返回 BOM 管理的全部依赖版本
eng -> ci : 提交变更，触发 mvn install
ci -> central : 拉取 3.5.16 及传递依赖
central --> ci : 返回构件
ci --> eng : 反馈构建结果（成功/失败）
@enduml
```

### 5.1.3 异常场景

1. **BOM 构件拉取失败**
   a. 触发条件：Maven Central 中 spring-boot-dependencies:3.5.16 的 POM 或其传递依赖不存在或网络不可达。
   b. 系统行为：Maven 构建在 dependencyManagement 解析阶段报 "Could not resolve dependencies" 错误。
   c. 用户感知：构建失败，错误信息指明缺失构件坐标与版本。

2. **spring-boot-maven-plugin 版本与 BOM 不一致**
   a. 触发条件：pluginManagement 中 spring-boot-maven-plugin 版本未跟随 `${spring-boot.version}` 升级。
   b. 系统行为：repackage 阶段可能因插件版本与运行时版本不匹配而失败或产出异常 JAR。
   c. 用户感知：dsh-java-app 模块 package 阶段失败或可执行 JAR 启动异常。

## 5.2 第三方依赖兼容性评估与升级

### 5.2.1 业务规则

1. **mybatis-spring-boot-starter 兼容性规则**：当 mybatis-spring-boot-starter 3.0.4 与 Spring Boot 3.5.16 不兼容时，必须将其升级至与 Spring Boot 3.5.16 兼容的最低稳定版本；当兼容时，保持 3.0.4 不变。
   a. 验收条件：[升级后执行 dsh-java-infrastructure 模块编译与 MyBatis 相关测试] → [编译通过、@MapperScan 注入正常、无 NoSuchMethodError / NoClassDefFoundError]

2. **maven-surefire-plugin 兼容性规则**：当 maven-surefire-plugin 2.22.2 在 Spring Boot 3.5.16 环境下无法正常执行测试或与 JUnit Platform 5 不兼容时，必须升级至 3.x 稳定版本；当可正常执行时，保持 2.22.2 不变。
   a. 验收条件：[升级后执行 `mvn test -pl dsh-java-app`] → [surefire 正常发现并执行全部测试，无 "No tests found" 或 Surefire 内部异常]

3. **BOM 管理依赖自动升级规则**：spring-boot-starter-web、spring-boot-starter-jdbc、spring-boot-starter-test、mysql-connector-j、h2、jackson-databind、junit-jupiter 等由 BOM 管理的依赖，必须随 BOM 升级自动获得 3.5.16 对应版本，禁止在子模块中显式锁定其版本号。
   a. 验收条件：[执行 `mvn dependency:tree` 查看 BOM 管理依赖] → [版本由 3.5.16 BOM 决定，子模块 pom.xml 中无显式 version 标签]

4. **最小变更原则规则**：除因不兼容必须升级的依赖外，禁止主动升级 archunit-junit5、versions-maven-plugin、maven-source-plugin、maven-javadoc-plugin、maven-gpg-plugin、central-publishing-maven-plugin 等与 Spring Boot 无关的依赖。
   a. 验收条件：[对比升级前后无关依赖版本] → [版本号无变化]

5. **禁止项：禁止引入新依赖**：禁止为完成升级而新增任何非 Spring Boot BOM 管理的第三方依赖。
   a. 验收条件：[对比升级前后 pom.xml dependencies 节点] → [无新增 dependency 声明]

### 5.2.2 交互流程

```plantuml
@startuml
actor "维护工程师" as eng
participant "mybatis-spring-boot-starter" as mybatis
participant "maven-surefire-plugin" as surefire
participant "Spring Boot 3.5 变更日志" as changelog

eng -> changelog : 查询 3.3→3.5 废弃项与兼容矩阵
changelog --> eng : 返回不兼容依赖清单
eng -> mybatis : 评估 3.0.4 兼容性
alt 不兼容
    eng -> mybatis : 升级至兼容最低版本
else 兼容
    eng -> mybatis : 保持 3.0.4
end
eng -> surefire : 评估 2.22.2 兼容性
alt 不兼容
    eng -> surefire : 升级至 3.x 稳定版本
else 兼容
    eng -> surefire : 保持 2.22.2
end
@enduml
```

### 5.2.3 异常场景

1. **mybatis-spring-boot-starter 升级后 @MapperScan 失效**
   a. 触发条件：升级后的 mybatis-spring-boot-starter 版本改变了自动配置机制，导致 Mapper 接口未被扫描注入。
   b. 系统行为：Spring 上下文启动时 MyBatis Mapper 代理未生成，调用 Mapper 方法抛出 NullPointerException 或 NoSuchBeanDefinitionException。
   c. 用户感知：ApplicationIntegrationSmokeTest 启动失败或数据访问端点返回 500。

2. **surefire 升级后测试未执行**
   a. 触发条件：升级后的 surefire 版本与项目 JUnit 5 版本或测试引擎不匹配。
   b. 系统行为：`mvn test` 输出 "No tests were executed" 或测试类未被发现。
   c. 用户感知：CI/CD 显示测试通过但 Tests run: 0，实际回归未执行。

## 5.3 源码与配置适配修复

### 5.3.1 业务规则

1. **已废弃 API 移除适配规则**：当 Spring Boot 3.5.16 移除了 3.3.2 中项目正在使用的已废弃 API 时，必须将调用点替换为 3.5.16 推荐的等价 API，且替换不得改变原有运行时行为。
   a. 验收条件：[升级后执行全量编译] → [零编译错误；对应测试用例断言不变且通过]

2. **配置属性变更适配规则**：当 application.yml / application-standalone.yml 中使用的配置键在 Spring Boot 3.5.16 中被重命名或移除时，必须更新为新键名；当配置键保留但默认值变更且影响行为时，必须显式声明以保持原行为。
   a. 验收条件：[升级后启动 ApplicationIntegrationSmokeTest] → [无 "Unknown property" 或 "Property relaxed binding" 警告导致的功能失效；5 个端点断言全部通过]

3. **WebMvcConfigurer 兼容性保持规则**：dsh-java-trigger 中 WebMvcConfig 实现的 WebMvcConfigurer 接口（addInterceptors、addCorsMappings）在升级后必须保持原有拦截器注册与 CORS 配置行为。
   a. 验收条件：[升级后执行 ApplicationIntegrationSmokeTest 中 /api/harness/* 端点] → [ApiKeyAuthInterceptor 拦截行为不变、CORS 响应头不变]

4. **ApplicationRunner 兼容性保持规则**：dsh-java-app 中 ModelSyncRunner 实现的 ApplicationRunner 在升级后必须保持原有启动时模型种子同步行为。
   a. 验收条件：[升级后首次启动（default 渠道无数据）] → [种子模型被写入；再次启动（已有数据）] → [不覆盖]

5. **最小适配原则规则**：所有源码与配置修改必须为版本升级的直接必要适配，禁止借机重构、优化或调整业务逻辑。
   a. 验收条件：[review 升级 diff] → [每处改动均可对应到 Spring Boot 3.3→3.5 的变更项，无业务逻辑改动]

6. **禁止项：禁止修改测试断言**：禁止为使测试通过而修改任何既有测试用例的断言条件、测试数据或测试逻辑。
   a. 验收条件：[对比升级前后测试文件 diff] → [测试文件无改动；若必须改动（如 API 签名变更），改动仅限 import 或类型签名，断言值不变]

### 5.3.2 交互流程

```plantuml
@startuml
actor "维护工程师" as eng
participant "编译器" as compiler
participant "Spring 上下文" as ctx
participant "既有测试套件" as tests

eng -> compiler : mvn compile（全模块）
alt 编译失败
    compiler --> eng : 报告废弃 API / 类型变更错误
    eng -> eng : 替换为 3.5.16 等价 API
    eng -> compiler : 重新编译
end
compiler --> eng : 编译通过
eng -> ctx : 启动 ApplicationIntegrationSmokeTest
alt 启动失败/配置警告
    ctx --> eng : 报告配置属性问题
    eng -> eng : 更新 application.yml 键名/值
    eng -> ctx : 重新启动
end
ctx --> eng : 上下文启动成功
eng -> tests : mvn test -pl dsh-java-app
tests --> eng : 全部通过
@enduml
```

### 5.3.3 异常场景

1. **已废弃 API 编译错误**
   a. 触发条件：项目代码调用了在 Spring Boot 3.5.16 中被移除的 API（如某 import 的类或方法在 3.5 中不存在）。
   b. 系统行为：`mvn compile` 报告 "cannot find symbol" 或 "package does not exist"。
   c. 用户感知：构建失败，错误信息指明缺失的类/方法与调用位置。

2. **配置属性启动失败**
   a. 触发条件：application.yml 中某配置键在 3.5.16 中被移除且无向后兼容绑定。
   b. 系统行为：Spring 上下文启动时报 "Failed to bind properties" 或对应 Bean 因缺少配置而初始化失败。
   c. 用户感知：ApplicationIntegrationSmokeTest 启动阶段失败，错误信息指明问题配置键。

3. **自动配置类变更导致 Bean 冲突**
   a. 触发条件：Spring Boot 3.5.16 调整了某自动配置类的条件注解，导致项目自定义 Bean 与自动配置 Bean 产生冲突或缺失。
   b. 系统行为：启动时报 BeanDefinitionStoreException 或 NoSuchBeanDefinitionException。
   c. 用户感知：ApplicationIntegrationSmokeTest 启动失败，错误信息指明冲突或缺失的 Bean。

## 5.4 多模块构建与插件模块验证

### 5.4.1 业务规则

1. **全量 install 成功规则**：升级后从 clean 状态执行 `mvn install`（根目录）必须成功，全部 7 个主模块 + sample-tools-plugin + dsh-plugin-archetype 构建通过。
   a. 验收条件：[执行 `mvn clean install`] → [BUILD SUCCESS，全部模块构建通过，本地仓库写入最新构件]

2. **多模块依赖一致性规则**：升级后各子模块间以 jar 形式引用的依赖（如 dsh-java-app 引用 dsh-java-infrastructure）必须使用本地仓库中 install 后的最新构件，禁止使用旧版本缓存。
   a. 验收条件：[执行 `mvn install` 后立即执行 `mvn test -pl dsh-java-app`] → [dsh-java-app 测试使用升级后的子模块构件，无旧版本依赖残留]

3. **sample-tools-plugin 构建兼容规则**：sample-tools-plugin 模块继承根 pom，受 BOM 升级影响，升级后必须仍可正常编译与打包。
   a. 验收条件：[执行 `mvn package -pl plugins/sample-tools-plugin`] → [BUILD SUCCESS，产出插件 JAR]

4. **dsh-plugin-archetype 不受影响规则**：dsh-plugin-archetype 模块独立于根 pom（不继承 parent），本次升级不得修改该模块任何文件。
   a. 验收条件：[对比升级前后 plugins/dsh-plugin-archetype/ 目录 diff] → [无文件改动]

5. **spring-boot-maven-plugin repackage 规则**：dsh-java-app 模块的 spring-boot-maven-plugin repackage 执行在升级后必须成功，产出可执行 JAR。
   a. 验收条件：[执行 `mvn package -pl dsh-java-app`] → [产出可执行 fat jar，`java -jar` 可正常启动（或由 ApplicationIntegrationSmokeTest 间接验证）]

### 5.4.2 交互流程

```plantuml
@startuml
actor "维护工程师" as eng
participant "Maven Reactor" as reactor
participant "本地仓库" as local
participant "dsh-java-app 测试" as test

eng -> reactor : mvn clean install（根目录）
reactor -> reactor : 按依赖顺序构建 7 主模块 + 2 插件模块
reactor -> local : install 全部构件至本地仓库
local --> reactor : 构件就绪
reactor --> eng : BUILD SUCCESS
eng -> test : mvn test -pl dsh-java-app
test -> local : 拉取升级后子模块 jar
local --> test : 返回最新构件
test --> eng : 全部测试通过
@enduml
```

### 5.4.3 异常场景

1. **本地仓库旧构件残留**
   a. 触发条件：升级前未执行 `mvn install`，本地仓库中仍为旧版本子模块 jar，dsh-java-app 测试拉取到旧版本依赖。
   b. 系统行为：测试可能因旧版本子模块与新版 BOM 依赖不匹配而出现 NoSuchMethodError 或编译时与运行时不一致。
   c. 用户感知：测试出现莫名其妙的运行时错误，错误栈指向旧版本子模块类。

2. **sample-tools-plugin 编译失败**
   a. 触发条件：sample-tools-plugin 继承的根 pom BOM 升级后，其传递依赖（虽为 provided scope 的 dsh-java-types）与新版 BOM 不兼容。
   b. 系统行为：`mvn package -pl plugins/sample-tools-plugin` 编译失败。
   c. 用户感知：插件模块构建失败，dsh-java-app 的 copy-plugin-jars 阶段无法获取插件 JAR。

## 5.5 回归测试验证

### 5.5.1 业务规则

1. **冒烟测试通过规则（Event-driven）**：当升级完成后执行 ApplicationIntegrationSmokeTest 时，系统必须启动完整 Spring 上下文（standalone profile + H2 内存库），且 5 个核心端点（`/`、`/api/harness/config/effective`、`/api/harness/plugins`、`/api/harness/settings/models`、`/api/agent/workspaces`）必须全部返回 HTTP 200 且响应体包含既有预期内容。
   a. 验收条件：[执行 ApplicationIntegrationSmokeTest] → [5 个端点全部断言通过，测试绿色]

2. **预置插件加载器测试通过规则（Event-driven）**：当升级完成后执行 PresetPluginLoaderTest 时，系统必须 4 个测试方法（restoresPersistedActivePluginAfterHostRestart、doesNotRestoreActivePresetTwice、reconcilesFailedRegistryStatusFromRunningPlugin、retriesPersistedFailedPluginAfterHostRestart）全部通过。
   a. 验收条件：[执行 PresetPluginLoaderTest] → [Tests run: 4, Failures: 0, Errors: 0]

3. **全量 dsh-java-app 测试通过规则（Event-driven）**：当升级完成后执行 `mvn test -pl dsh-java-app` 时，系统必须全部测试通过，且测试数量与升级前基线一致（无测试被跳过或丢失）。
   a. 验收条件：[执行 `mvn test -pl dsh-java-app`] → [BUILD SUCCESS；Tests run 数量 = 升级前基线数量；Failures: 0, Errors: 0, Skipped: 0]

4. **全量 install 测试通过规则（Event-driven）**：当升级完成后执行 `mvn clean install` 时，系统必须全部模块（含 domain 层 50+ 单元测试、infrastructure 层 archunit 架构测试）构建与测试通过。
   a. 验收条件：[执行 `mvn clean install`] → [BUILD SUCCESS；全部模块测试通过]

5. **行为不变性规则（Ubiquitous）**：系统必须保持升级前所有既有业务行为不变，即所有既有测试用例的断言条件在升级前后语义等价。
   a. 验收条件：[对比升级前后全部测试用例的断言] → [断言条件无语义变更；仅允许因 API 签名变更导致的 import/类型适配，断言值不变]

6. **禁止项：禁止禁用测试（Unwanted）**：如果升级后某测试因版本变更而失败，禁止通过 `@Disabled`、`@Ignore`、surefire `<excludes>` 或 `-DskipTests` 方式跳过该测试以制造"通过"假象。
   a. 验收条件：[检查升级后测试代码与 surefire 配置] → [无新增测试跳过标记、无新增 excludes 配置]

### 5.5.2 交互流程

```plantuml
@startuml
actor "维护工程师" as eng
participant "mvn clean install" as install
participant "mvn test -pl dsh-java-app" as appTest
participant "ApplicationIntegrationSmokeTest" as smoke
participant "PresetPluginLoaderTest" as preset

eng -> install : 执行全量构建+测试
install --> eng : BUILD SUCCESS（含 domain/infra 全部测试）
eng -> appTest : 执行 app 模块全量测试
appTest -> smoke : 运行冒烟测试（启动上下文+5端点）
smoke --> appTest : 5 端点断言通过
appTest -> preset : 运行 4 个预置插件测试
preset --> appTest : 4 测试通过
appTest --> eng : Tests run: N, Failures: 0, Errors: 0
@enduml
```

### 5.5.3 异常场景

1. **冒烟测试端点返回非 200**
   a. 触发条件：升级后某核心端点因自动配置变更、Bean 缺失或序列化变更返回 500/404。
   b. 系统行为：ApplicationIntegrationSmokeTest.assertEndpointOk 的 assertEquals(200, statusCode) 失败。
   c. 用户感知：测试失败，错误信息指明失败端点路径与实际状态码。

2. **冒烟测试响应体内容变更**
   a. 触发条件：升级后某端点响应体因 Jackson 版本变更或序列化行为调整不再包含预期内容片段。
   b. 系统行为：ApplicationIntegrationSmokeTest.assertEndpointOk 的 assertTrue(body.contains(expected)) 失败。
   c. 用户感知：测试失败，错误信息指明端点路径、预期内容与实际响应体。

3. **测试数量减少**
   a. 触发条件：升级后 surefire 未发现部分测试类（如因类名模式变更或 JUnit 引擎变更）。
   b. 系统行为：`mvn test` 的 Tests run 数量少于升级前基线。
   c. 用户感知：CI/CD 显示测试通过但数量异常减少，回归覆盖度下降。

4. **domain 层 archunit 架构测试失败**
   a. 触发条件：升级后 Spring Boot 3.5 引入的新依赖包或自动配置导致 archunit 架构规则（如包依赖约束）被违反。
   b. 系统行为：ScopeArchitectureTest 或 AgentRunArchitectureTest 断言失败。
   c. 用户感知：`mvn install` 在 dsh-java-domain 或 dsh-java-infrastructure 测试阶段失败。

---

# 6. 数据约束

## 6.1 版本属性对象

1. **spring-boot.version**：取值必须为符合 SemVer 规范的字符串，本次升级目标值精确为 `3.5.16`；该属性必须存在于根 pom.xml `<properties>` 节点下，且仅存在一处。
2. **mybatis-spring-boot.version**：取值为符合 SemVer 的字符串；升级后该值必须为与 Spring Boot 3.5.16 兼容的版本（保持 `3.0.4` 或升级至兼容版本）；必须存在于根 pom.xml `<properties>` 节点下。
3. **java.version**：取值必须为 `17`，本次升级不得变更。
4. **maven.compiler.source / maven.compiler.target**：必须引用 `${java.version}`，值为 `17`。

## 6.2 依赖声明对象

1. **BOM 引用（spring-boot-dependencies）**：必须存在于根 pom.xml dependencyManagement，type 为 `pom`，scope 为 `import`，version 引用 `${spring-boot.version}`。
2. **BOM 管理依赖（starter/jdbc/test 等）**：子模块中声明时必须省略 `<version>` 标签，版本由 BOM 决定。
3. **显式版本依赖（mybatis-spring-boot-starter）**：必须显式声明 `<version>${mybatis-spring-boot.version}</version>`，不由 BOM 管理。
4. **archunit-junit5**：版本保持 `1.3.0` 不变（除非与 Spring Boot 3.5.16 不兼容，则升级至兼容最低版本）。

## 6.3 插件声明对象

1. **spring-boot-maven-plugin**：在根 pom pluginManagement 中 version 引用 `${spring-boot.version}`；在 dsh-java-app 中使用时省略 version（由 pluginManagement 管理）；必须配置 repackage execution。
2. **maven-surefire-plugin**：在根 pom pluginManagement 中显式声明 version；升级后版本值必须为可正常执行 JUnit 5 测试的版本（保持 `2.22.2` 或升级至 3.x）。
3. **maven-compiler-plugin**：版本保持 `3.13.0` 不变（除非与 Spring Boot 3.5.16 或 Java 17 不兼容）。
4. **versions-maven-plugin**：版本保持 `2.16.2` 不变。

## 6.4 配置文件对象

1. **application.yml → spring.config.import**：升级后 `optional:classpath:harness.yml` 等 4 条 import 必须仍被正常解析。
2. **application.yml → spring.sql.init.mode**：升级后该配置键必须仍被识别，值 `always` 行为不变。
3. **application.yml → spring.datasource.hikari.***：升级后 HikariCP 配置键必须仍被识别，连接池行为不变。
4. **application.yml → mybatis.configuration.***：升级后 MyBatis 配置键必须仍被识别（取决于 mybatis-spring-boot-starter 版本）。
5. **application-standalone.yml → spring.datasource（H2）**：升级后 H2 驱动与连接 URL 必须仍可正常加载。

## 6.5 测试基线对象

1. **ApplicationIntegrationSmokeTest 端点数**：必须为 5 个，与升级前一致。
2. **ApplicationIntegrationSmokeTest 预期内容**：`"DeepSeek Harness"`、`"\"00000\""` 等断言片段在升级后必须不变且通过。
3. **PresetPluginLoaderTest 测试方法数**：必须为 4 个，与升级前一致。
4. **dsh-java-app 模块测试总数**：升级后 `mvn test -pl dsh-java-app` 的 Tests run 数量必须等于升级前基线数量。
5. **全项目测试总数**：升级后全量 `mvn install` 的 Tests run 数量必须等于升级前基线数量（59 个测试文件对应的全部测试方法）。
