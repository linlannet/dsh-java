# 插件登记服务 Bean 实例化修复需求规格

# **1. 组件定位**

## **1.1 核心职责**
本组件负责修复插件登记服务 `PluginRegistryService` 的 Spring Bean 实例化失败问题，使应用集成冒烟测试能够正常启动 Spring 上下文。

## **1.2 核心输入**
1. Spring 容器在启动阶段对 `PluginRegistryService` 发起的 Bean 创建请求（携带已解析的依赖候选：`IHarnessPluginRepository`、`IPluginArtifactInstallerPort`、`IRuntimeResolutionPort`）。
2. `ApplicationIntegrationSmokeTest` 在 `standalone` profile 下发起的完整 Spring Boot 上下文启动指令。
3. `PresetPluginLoaderTest` 在单元测试中对 `IPluginRegistryService` 接口的直接构造调用（通过匿名实现，不经过 Spring 容器）。

## **1.3 核心输出**
1. Spring 容器成功创建并注册 `PluginRegistryService` 单例 Bean，供下游 `installPluginNode`、`BindBridgeNode`、`ResolvePluginNode`、`ManagePluginNode`、`ActivateHarnessPluginCaseImpl`、`PluginConfigService` 等依赖方注入使用。
2. `ApplicationIntegrationSmokeTest` 上下文启动成功，核心端点（`/`、`/api/harness/config/effective`、`/api/harness/plugins`、`/api/harness/settings/models`、`/api/agent/workspaces`）可被访问并返回 HTTP 200。
3. `PresetPluginLoaderTest` 的 4 个用例继续全部通过，行为不变。

## **1.4 职责边界**
本组件**不负责**以下事项：
1. 不负责修改 `PluginRegistryService` 的任何业务方法行为（`installPlugin`、`loadPlugin`、`loadPluginOptional`、`refreshStatus`、`disablePlugin`、`enablePlugin`、`uninstallPlugin`、`refreshResolution` 的逻辑保持不变）。
2. 不负责变更 `IPluginRegistryService` 接口契约或新增公共 API。
3. 不负责调整 `IRuntimeResolutionPort` 及其实现的可装配性（该端口已存在可注入实现，问题仅在构造函数选择歧义）。
4. 不负责重构依赖链上的其他类（`PresetPluginLoader`、`InstallPluginNode` 等）。
5. 不负责改变 `refreshResolution` 方法中 `runtimeResolutionPort == null` 的空值保护逻辑。

# **2. 领域术语**

**PluginRegistryService**
: 插件登记服务，领域层 (`dsh-java-domain`) 的 Spring `@Service` Bean，负责插件登记、持久化状态变更与卸载清理。
: 备注：实现接口 `IPluginRegistryService`，被多个 case 层节点依赖。

**IRuntimeResolutionPort**
: 运行时解析端口，用于刷新指定模块的运行时解析映射，使新插件可被发现加载。
: 备注：仅在 `refreshResolution` 方法中使用，存在空值保护。

**ApplicationIntegrationSmokeTest**
: 应用集成冒烟测试，使用 `standalone` profile 启动完整 Spring Boot 上下文并验证核心端点可达性。
: 备注：位于 `dsh-java-app` 测试目录，是本次失败的入口。

**PresetPluginLoaderTest**
: 预置插件加载器单元测试，包含 4 个用例，通过匿名实现 `IPluginRegistryService` 接口完成构造，不经过 Spring 容器。
: 备注：当前全部通过，修复不得破坏其行为。

**构造函数注入歧义**
: 当一个 Spring 管理的类存在多个构造函数且无 `@Autowired` 标注指引时，容器无法确定注入入口，回退尝试无参构造函数并抛出 `NoSuchMethodException` 的状况。

# **3. 角色与边界**

## **3.1 核心角色**
- **构建/测试执行者**：通过 `mvn test -pl dsh-java-app` 触发测试构建，期望全部测试通过。

## **3.2 外部系统**
- **Spring IoC 容器**：在 `standalone` profile 下负责实例化 `PluginRegistryService` 并注入其依赖，是本次失败的发生点。
- **Maven 多模块构建系统**：`dsh-java-domain` 作为 jar 被 `dsh-java-case` 和 `dsh-java-app` 依赖，修复需在 domain 模块生效并向上传递。

## **3.3 交互上下文**
```plantuml
@startuml
skinparam componentStyle rectangle
actor "构建/测试执行者" as Dev
rectangle "dsh-java-app" as App {
  rectangle "ApplicationIntegrationSmokeTest" as Smoke
  rectangle "PresetPluginLoaderTest" as PresetTest
}
rectangle "dsh-java-domain" as Domain {
  rectangle "PluginRegistryService" as Svc
}
rectangle "Spring IoC 容器" as Container

Dev --> App : mvn test -pl dsh-java-app
Smoke --> Container : 启动上下文(standalone)
Container --> Svc : 创建 Bean(失败点)
PresetTest --> Svc : 直接构造(匿名实现,不经容器)
@enduml
```

# **4. DFX约束**

## **4.1 性能**
1. 修复不得引入额外的 Bean 初始化耗时开销（不得新增代理、工厂或运行时反射解析逻辑）。
2. Spring 上下文启动时间应恢复至该缺陷引入前的基线水平。

## **4.2 可靠性**
1. 修复后 `ApplicationIntegrationSmokeTest.startApplication` 必须稳定通过，不得出现间歇性失败。
2. 修复不得降低 `PluginRegistryService` 在生产环境的实例化可靠性。

## **4.3 安全性**
1. 修复不涉及任何认证、鉴权或数据加密变更，无新增安全要求。

## **4.4 可维护性**
1. 修复方式应使后续维护者能从类定义直接读出 Spring 注入意图，消除"构造函数选择歧义"这一隐性维护陷阱。
2. 不得引入需要额外注释才能理解的注入约定。

## **4.5 兼容性**
1. **二进制兼容**：`PluginRegistryService` 的公开构造函数签名不得变更，两参数构造函数与三参数构造函数均须保留。
2. **行为兼容**：两参数构造函数将 `runtimeResolutionPort` 置为 `null` 的语义须保留，以维持旧代码/测试兼容。
3. **接口兼容**：`IPluginRegistryService` 接口不得变更。

# **5. 核心能力**

## **5.1 Spring Bean 实例化能力**

### **5.1.1 业务规则**

1. **注入构造函数明确性规则**：当 `PluginRegistryService` 作为 Spring `@Service` Bean 被容器管理时，系统必须向容器明确指派唯一的注入构造函数，消除构造函数选择歧义。
a. 验收条件：[Spring 容器启动并创建 `PluginRegistryService` Bean] → [容器使用三参数构造函数完成实例化，不抛出 `NoSuchMethodException`]

2. **三参数构造函数为注入入口规则**：系统应当以三参数构造函数 `PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort, IRuntimeResolutionPort)` 作为 Spring 注入入口，使 `runtimeResolutionPort` 在容器环境下被实际注入而非 `null`。
a. 验收条件：[Spring 上下文启动完成后获取 `PluginRegistryService` Bean] → [其 `runtimeResolutionPort` 依赖为容器中 `IRuntimeResolutionPort` 的实际实现实例，非 `null`]

3. **两参数构造函数保留规则**：系统必须保留两参数构造函数 `PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort)`，且其内部须继续委托给三参数构造函数并传 `null` 作为 `runtimeResolutionPort`。
a. 验收条件：[以两参数构造函数直接实例化 `PluginRegistryService`] → [`runtimeResolutionPort` 字段为 `null`，与修复前行为一致]

4. **禁止项**：禁止删除或改变 `refreshResolution` 方法中 `runtimeResolutionPort == null` 的空值保护分支。
a. 验收条件：[通过两参数构造函数创建实例后调用 `refreshResolution(moduleId)`] → [方法立即返回，不抛出 `NullPointerException`]

5. **禁止项**：禁止新增公共方法、禁止变更 `IPluginRegistryService` 接口、禁止变更任何现有业务方法的方法体逻辑。
a. 验收条件：[对比修复前后 `PluginRegistryService` 的公开方法签名与 `IPluginRegistryService` 接口] → [完全一致，无新增、无删除、无签名变更]

### **5.1.2 交互流程**
```plantuml
@startuml
actor "测试执行者" as Dev
participant "ApplicationIntegrationSmokeTest" as Smoke
participant "Spring IoC 容器" as Container
participant "PluginRegistryService" as Svc

Dev -> Smoke : 执行 startApplication()
Smoke -> Container : run(standalone profile)
Container -> Container : 解析 @Service 候选
Container -> Svc : 通过指派的注入构造函数创建实例
Svc --> Container : 实例就绪(runtimeResolutionPort 已注入)
Container --> Smoke : 上下文启动成功
Smoke -> Smoke : 验证核心端点返回 200
Smoke --> Dev : 测试通过
@enduml
```

### **5.1.3 异常场景**

1. **构造函数选择歧义异常（本次修复目标）**
a. 触发条件：`PluginRegistryService` 存在两个构造函数且均无 `@Autowired` 指引，Spring 容器无法确定注入入口。
b. 系统行为：容器回退尝试无参构造函数 `<init>()`，实例化失败。
c. 用户感知：`java.lang.NoSuchMethodException: net.linlan.dsh.domain.plugin.registry.service.PluginRegistryService.<init>()`，`ApplicationIntegrationSmokeTest.startApplication` 抛出异常，构建失败。

2. **IRuntimeResolutionPort 无可用实现异常（非本次范围，须排除）**
a. 触发条件：容器中不存在 `IRuntimeResolutionPort` 的可注入实现。
b. 系统行为：三参数构造函数依赖解析失败。
c. 用户感知：`NoSuchBeanDefinitionException`。
: 备注：当前环境已存在该端口实现，本场景仅作完整性记录，不在本次修复范围。

3. **PresetPluginLoaderTest 回归异常（须防止）**
a. 触发条件：修复方式误删两参数构造函数或改变其委托语义。
b. 系统行为：`PresetPluginLoaderTest` 编译失败或行为变更。
c. 用户感知：4 个用例中出现编译错误或断言失败。

## **5.2 现有测试保持能力**

### **5.2.1 业务规则**

1. **PresetPluginLoaderTest 全量保持规则**：当执行 `PresetPluginLoaderTest` 的 4 个用例时，系统必须维持修复前的全部通过状态。
a. 验收条件：[执行 `PresetPluginLoaderTest`] → [4 个用例全部通过，无编译错误、无断言失败]

2. **非 Spring 路径不受影响规则**：当不经过 Spring 容器直接构造 `PluginRegistryService` 或其接口匿名实现时，系统应当与修复前行为完全一致。
a. 验收条件：[单元测试中以两参数构造函数或匿名实现方式使用 `IPluginRegistryService`] → [行为与修复前一致]

### **5.2.2 交互流程**
```plantuml
@startuml
actor "测试执行者" as Dev
participant "PresetPluginLoaderTest" as Test
participant "IPluginRegistryService\n(匿名实现)" as Stub

Dev -> Test : 执行 4 个用例
Test -> Stub : 直接构造(不经 Spring 容器)
Stub --> Test : 行为与修复前一致
Test --> Dev : 4 用例全部通过
@enduml
```

### **5.2.3 异常场景**

1. **修复引入回归异常**
a. 触发条件：修复改动意外影响了非 Spring 构造路径或接口契约。
b. 系统行为：`PresetPluginLoaderTest` 用例失败。
c. 用户感知：用例断言不通过或编译错误。

# **6. 数据约束**

## **6.1 PluginRegistryService 依赖字段**

1. **harnessPluginRepository**：类型为 `IHarnessPluginRepository`，在任一构造函数下均必须被赋值为非 `null` 的仓储实例。
2. **pluginArtifactInstallerPort**：类型为 `IPluginArtifactInstallerPort`，在任一构造函数下均必须被赋值为非 `null` 的安装端口实例。
3. **runtimeResolutionPort**：类型为 `IRuntimeResolutionPort`，其取值约束如下：
   - 经 Spring 容器（三参数构造函数）实例化时，必须为容器注入的非 `null` 实例。
   - 经两参数构造函数直接实例化时，必须为 `null`（保持兼容语义）。
   - `refreshResolution` 方法必须容忍该字段为 `null`。

## **6.2 构造函数契约约束**

1. **两参数构造函数**：`PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort)` 必须保留，且等价于调用三参数构造函数并传 `null` 作为第三参数。
2. **三参数构造函数**：`PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort, IRuntimeResolutionPort)` 必须保留，且为 Spring 容器实例化时的唯一注入入口。
3. **构造函数数量**：公开构造函数数量不得变更（仍为 2 个），不得新增无参构造函数。

---

# 附录 A：问题背景与现状

## A.1 现象描述
执行 `mvn test -pl dsh-java-app` 时，`ApplicationIntegrationSmokeTest.startApplication` 抛出异常，Spring 上下文启动失败。异常信息为：
```
java.lang.NoSuchMethodException: net.linlan.dsh.domain.plugin.registry.service.PluginRegistryService.<init>()
```

## A.2 根因分析
`PluginRegistryService`（位于 `dsh-java-domain` 模块）被 `@Service` 标注，同时存在两个构造函数：
1. 两参数构造函数 `PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort)`，内部委托给三参数构造函数并传 `null`。
2. 三参数构造函数 `PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort, IRuntimeResolutionPort)`。

两个构造函数均未标注 `@Autowired`。Spring 在存在多个构造函数且无 `@Autowired` 指引时，无法确定注入构造函数，最终回退尝试无参构造函数 `<init>()`，因该类不存在无参构造函数而抛出 `NoSuchMethodException`。

依赖链：`presetPluginLoader` → `installHarnessPluginCaseImpl` → `pluginInstallPipelineFactory` → `installPluginNode` → `pluginRegistryService`（失败点）。

## A.3 影响范围
- **直接影响**：`dsh-java-app` 模块的 `ApplicationIntegrationSmokeTest` 无法通过，`mvn test -pl dsh-java-app` 构建失败。
- **间接影响**：任何依赖完整 Spring 上下文启动的流程均受阻。
- **不受影响**：`PresetPluginLoaderTest`（4 个用例）通过匿名实现 `IPluginRegistryService` 接口完成构造，不经过 Spring 容器实例化 `PluginRegistryService`，当前全部通过。

# 附录 B：需求陈述（EARS 格式）

> 本附录使用 EARS（Easy Approach to Requirements Syntax）句式集中陈述需求。句式说明：
> - **Ubiquitous（无处不在）**：系统应当 `<行为>`。
> - **Event-driven（事件驱动）**：当 `<触发条件>` 时，系统应当 `<行为>`。
> - **State-driven（状态驱动）**：在 `<状态>` 下，系统应当 `<行为>`。
> - **Optional（可选）**：若 `<特性启用>`，系统应当 `<行为>`。
> - **Unwanted（不希望）**：若 `<触发条件>`，则系统不应当 `<行为>`。

## B.1 核心修复需求

- **[Event-driven]** 当 Spring 容器在 `standalone` profile 下启动并创建 `PluginRegistryService` Bean 时，系统应当通过明确指派的注入构造函数完成实例化，而不应当回退尝试无参构造函数。
- **[Ubiquitous]** 系统应当以三参数构造函数作为 Spring 注入入口，使 `IRuntimeResolutionPort` 在容器环境下被实际注入。
- **[State-driven]** 在 `PluginRegistryService` 被标注为 `@Service` 且存在多个构造函数的状态下，系统应当向容器无歧义地指明唯一注入构造函数。

## B.2 兼容性保持需求

- **[Ubiquitous]** 系统应当保留两参数构造函数，且其行为等价于委托三参数构造函数并传 `null` 作为 `runtimeResolutionPort`。
- **[State-driven]** 在 `runtimeResolutionPort` 为 `null` 的状态下，系统应当使 `refreshResolution` 方法安全返回，而不应当抛出 `NullPointerException`。
- **[Ubiquitous]** 系统应当保持 `IPluginRegistryService` 接口不变，不新增、不删除、不变更任何公共方法签名。

## B.3 测试保持需求

- **[Event-driven]** 当执行 `PresetPluginLoaderTest` 的 4 个用例时，系统应当维持全部通过状态。
- **[Event-driven]** 当执行 `ApplicationIntegrationSmokeTest` 时，系统应当成功启动 Spring 上下文并使核心端点返回 HTTP 200。
- **[Unwanted]** 若修复改动涉及 `PluginRegistryService` 的业务方法体逻辑，则系统不应当通过该改动（属于禁止范围）。

## B.4 非目标（明确排除）

- **[Unwanted]** 若提议引入无参构造函数作为修复手段，则系统不应当采纳（该方式会破坏依赖注入语义并掩盖真实依赖）。
- **[Unwanted]** 若提议删除两参数构造函数，则系统不应当采纳（会破坏非 Spring 路径的兼容性）。
- **[Unwanted]** 若提议变更 `refreshResolution` 的空值保护逻辑，则系统不应当采纳（超出修复范围）。
- **[Unwanted]** 若提议重构依赖链上的其他类或新增公共 API，则系统不应当采纳（违反最小化修复约束）。

# 附录 C：验收标准

| 编号 | 验收项 | 验证方式 | 预期结果 |
|------|--------|----------|----------|
| AC-1 | `ApplicationIntegrationSmokeTest` 通过 | `mvn test -pl dsh-java-app -Dtest=ApplicationIntegrationSmokeTest` | 测试通过，Spring 上下文成功启动，5 个端点断言通过 |
| AC-2 | `PresetPluginLoaderTest` 4 用例全通过 | `mvn test -pl dsh-java-app -Dtest=PresetPluginLoaderTest` | 4 个用例全部通过 |
| AC-3 | `mvn test -pl dsh-java-app` 全量通过 | 执行全量测试 | 构建成功，无测试失败 |
| AC-4 | 无 `NoSuchMethodException` | 检查测试日志 | 不出现 `PluginRegistryService.<init>()` 异常 |
| AC-5 | 两参数构造函数保留 | 编译期/反射检查 `PluginRegistryService` 类 | 两参数构造函数存在且委托三参数传 `null` |
| AC-6 | 三参数构造函数保留 | 编译期/反射检查 `PluginRegistryService` 类 | 三参数构造函数存在且为 Spring 注入入口 |
| AC-7 | `refreshResolution` 空值保护保留 | 两参数构造函数创建实例后调用 `refreshResolution` | 安全返回，不抛出 NPE |
| AC-8 | 接口契约不变 | 对比修复前后 `IPluginRegistryService` | 方法签名完全一致 |
| AC-9 | 业务方法体逻辑不变 | 对比修复前后 `PluginRegistryService` 各业务方法 | 逻辑一致，无行为变更 |
| AC-10 | 公开构造函数数量不变 | 反射获取 `PluginRegistryService` 公开构造函数 | 数量为 2，无新增无参构造函数 |

# 附录 D：影响范围与约束

## D.1 影响范围
- **修改范围**：仅限 `dsh-java-domain` 模块的 `PluginRegistryService.java` 一个文件。
- **验证范围**：`dsh-java-app` 模块全量测试（至少包含 `ApplicationIntegrationSmokeTest` 与 `PresetPluginLoaderTest`）。
- **传递影响**：修复通过 `dsh-java-domain` jar 向 `dsh-java-case`、`dsh-java-app` 上游传递，所有依赖 `PluginRegistryService` Bean 的节点（`InstallPluginNode`、`BindBridgeNode`、`ResolvePluginNode`、`ManagePluginNode`、`ActivateHarnessPluginCaseImpl`、`PluginConfigService`）均恢复可装配。

## D.2 修复约束
1. **最小化原则**：修复须最小化，仅消除构造函数注入歧义，不附带任何其他改动。
2. **不引入新公共 API**：不得新增公共方法、公共字段或公共构造函数。
3. **不变更公开接口契约**：`IPluginRegistryService` 接口与 `PluginRegistryService` 公开签名不变。
4. **保留业务行为**：所有业务方法逻辑与 `refreshResolution` 空值保护逻辑保持不变。
5. **保留兼容构造函数**：两参数构造函数及其委托语义保持不变。

## D.3 非目标（明确排除的范围）
1. **不**重构 `PluginRegistryService` 的依赖注入方式（如改为字段注入或 setter 注入）。
2. **不**引入无参构造函数作为修复手段。
3. **不**删除两参数构造函数。
4. **不**变更 `refreshResolution` 的空值保护逻辑。
5. **不**重构依赖链上的其他类。
6. **不**新增任何公共 API。
7. **不**变更 `IPluginRegistryService` 接口。
8. **不**调整 `IRuntimeResolutionPort` 及其实现的可装配性。
9. **不**改动 `ApplicationIntegrationSmokeTest` 或 `PresetPluginLoaderTest` 的测试代码。
