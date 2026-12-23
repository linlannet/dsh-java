# 插件登记服务 Bean 实例化修复技术设计文档

> 本文档对应需求规格：`.codeartsdoer/specs/plugin_registry_fix/spec.md`
> 修复目标：消除 `PluginRegistryService` 的 Spring 构造函数注入歧义，使 `ApplicationIntegrationSmokeTest` 通过。
> 设计原则：最小化修复，与项目既有模式对齐，不引入新依赖，保留二进制/行为/接口兼容。

---

# 一、需求与存量功能关系分析

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
|---------|---------|---------|--------|
| `PluginRegistryService` 作为 `@Service` Bean 被容器管理 | 类已标注 `@Service`，实现 `IPluginRegistryService` | `dsh-java-domain/.../plugin/registry/service/PluginRegistryService.java:28-29` | 100% |
| 三参数构造函数 `PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort, IRuntimeResolutionPort)` 存在 | 三参数构造函数已存在并完成字段赋值 | `PluginRegistryService.java:42-50` | 100% |
| 两参数构造函数保留并委托三参数传 `null` | 两参数构造函数已存在，内部 `this(..., null)` 委托 | `PluginRegistryService.java:35-40` | 100% |
| `refreshResolution` 空值保护（`runtimeResolutionPort == null` 时安全返回） | 空值保护分支已存在 | `PluginRegistryService.java:185-188` | 100% |
| `IPluginRegistryService` 接口契约稳定 | 接口已定义 7 个方法，未含 `refreshResolution` | `dsh-java-domain/.../plugin/IPluginRegistryService.java:15-61` | 100% |
| `IRuntimeResolutionPort` 端口有可注入实现 | `InProcessRuntimeResolution implements IRuntimeResolutionPort` | `dsh-java-infrastructure/.../adapter/plugin/InProcessRuntimeResolution.java:16` | 100% |
| 各业务方法（`installPlugin`/`loadPlugin`/`refreshStatus`/`disable`/`enable`/`uninstall`）逻辑完整 | 业务方法均已实现 | `PluginRegistryService.java:59-177` | 100% |
| `PresetPluginLoaderTest` 通过匿名实现 `IPluginRegistryService` 完成测试 | 4 个用例使用匿名实现，不经过 Spring 容器 | `dsh-java-app/.../plugin/PresetPluginLoaderTest.java:185-210` | 100% |

### 1.1.2 需要扩展的功能

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
|---------|---------|---------|---------|
| Spring 容器能无歧义地选择三参数构造函数作为注入入口 | 三参数构造函数已存在但**未标注 `@Autowired`**；两参数构造函数同样未标注，导致容器无法在两个构造函数间抉择，回退尝试无参构造函数失败 | **输入差异**：容器需要显式注入指引信号（`@Autowired`），当前缺失。<br>**逻辑差异**：无业务逻辑差异，仅元配置差异。<br>**边界差异**：无；构造函数签名不变。 | 在三参数构造函数上新增 `@Autowired` 注解并补充 `import` 语句。改动范围限定于 `PluginRegistryService.java` 单文件两行（1 行注解 + 1 行 import）。无新增依赖（`spring-context` 已在 domain 模块 pom 中）。 |

### 1.1.3 需要新增的功能或接口

**无新增功能或接口。**

本次修复属于纯元配置补全（构造函数注入指引），不引入任何新公共方法、新公共字段、新公共构造函数、新接口或新模块。需求规格附录 D.2「修复约束」第 2、3 条明确禁止新增公共 API 与变更公开接口契约。

## 1.2 存量功能详细分析

### 1.2.1 `PluginRegistryService` 构造函数契约分析

**接口契约**：
- 两参数构造函数 `PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort)`：入参为仓储与安装端口；出参为实例且 `runtimeResolutionPort == null`；无副作用；当前**无注入注解**。
- 三参数构造函数 `PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort, IRuntimeResolutionPort)`：入参增加运行时解析端口；出参为实例且三个字段均被赋值；无副作用；当前**无注入注解**（缺陷根因）。

**业务规则**：
- 两参数构造函数内部通过 `this(harnessPluginRepository, pluginArtifactInstallerPort, null)` 委托三参数构造函数，保证两条构造路径的字段初始化逻辑统一。
- `refreshResolution` 方法以 `runtimeResolutionPort == null` 作为前置守卫，空值时立即返回，容忍两参数构造路径产生的 `null` 字段。

**扩展点**：无显式扩展点。类为 `final` 语义（虽未声明 `final`），字段均为 `private final`，构造后不可变。

**约束**：
- 字段 `harnessPluginRepository`、`pluginArtifactInstallerPort` 在任一构造路径下必须非 `null`（业务方法直接调用，无空值保护）。
- 字段 `runtimeResolutionPort` 允许 `null`，但仅 `refreshResolution` 方法容忍；其余方法不引用该字段。
- 公开构造函数数量约束：必须保持 2 个，不得新增无参构造函数（需求规格 6.2 第 3 条、附录 D.3 第 2 条）。

### 1.2.2 项目既有注入模式先例：`PluginToolBridgeService`

**代码位置**：`dsh-java-domain/.../tool/plugin/PluginToolBridgeService.java:33-46`

**模式结构**：
- 两参数构造函数 `PluginToolBridgeService(ToolRegistry, IPluginToolBridge)`：**无注解**，内部 `this(toolRegistry, pluginToolBridge, null)` 委托三参数。
- 三参数构造函数 `PluginToolBridgeService(ToolRegistry, IPluginToolBridge, SystemPromptAssembler)`：**标注 `@Autowired`**，为 Spring 注入入口。

**与 `PluginRegistryService` 的同构关系**：两者结构完全同构——均为「两参数委托三参数传 `null` + 三参数为注入入口」模式。`PluginToolBridgeService` 已通过该模式成功被 Spring 容器实例化，证明该模式在本项目 Spring 版本下可行且为团队既定约定。

**结论**：在 `PluginRegistryService` 三参数构造函数上标注 `@Autowired` 不是引入新风格，而是**对齐项目既有模式**，消除同一模块内同类问题的风格分裂。

### 1.2.3 `GuardService` 模式对比（非适用先例）

**代码位置**：`dsh-java-domain/.../guard/service/GuardService.java:29-36`

`GuardService` 采用「无参构造函数标注 `@Autowired` 作为注入入口 + 有参构造函数不标注」模式，因其依赖 `RepeatToolReminderEngine` 有默认实例化路径（`new RepeatToolReminderEngine()`）。该模式与 `PluginRegistryService` 场景**不适用**：`PluginRegistryService` 的三个依赖均为容器 Bean，无默认实例化路径，且需求规格附录 D.3 第 2 条明确禁止引入无参构造函数。

### 1.2.4 依赖方与传递影响分析

`PluginRegistryService` 通过 `IPluginRegistryService` 接口被以下组件依赖（均为构造函数注入接口类型，不直接依赖具体类）：

| 依赖方 | 模块 | 注入方式 | 受影响情况 |
|--------|------|---------|-----------|
| `InstallPluginNode` | dsh-java-case | 构造函数注入 `IPluginRegistryService` | 修复后恢复可装配 |
| `BindBridgeNode` | dsh-java-case | 构造函数注入 `IPluginRegistryService` | 修复后恢复可装配 |
| `ResolvePluginNode` | dsh-java-case | 构造函数注入 `IPluginRegistryService` | 修复后恢复可装配 |
| `ManagePluginNode` | dsh-java-case | 构造函数注入 `IPluginRegistryService` | 修复后恢复可装配 |
| `ActivateHarnessPluginCaseImpl` | dsh-java-case | 构造函数注入 `IPluginRegistryService` | 修复后恢复可装配 |
| `PluginConfigService` | dsh-java-case | 构造函数注入 `IPluginRegistryService` | 修复后恢复可装配 |
| `PresetPluginLoader` | dsh-java-app | 构造函数注入 `IPluginRegistryService` | 修复后恢复可装配 |
| `PresetPluginLoaderTest` | dsh-java-app(test) | 匿名实现 `IPluginRegistryService`，不经容器 | **不受影响** |

**约束识别**：所有依赖方均通过接口 `IPluginRegistryService` 注入，修复不变更接口，故依赖方代码无需任何改动，传递影响为零代码改动、仅装配恢复。

---

# 二、增量设计方案

## 2.1 实现模型

### 2.1.1 上下文视图

```plantuml
@startuml
skinparam componentStyle rectangle
left to right direction

rectangle "dsh-java-app (测试入口)" as App {
  rectangle "ApplicationIntegrationSmokeTest\n(standalone profile)" as Smoke
  rectangle "PresetPluginLoaderTest\n(单元测试,不经容器)" as PresetTest
}

rectangle "dsh-java-domain (修复落点)" as Domain {
  rectangle "PluginRegistryService\n@Service" as Svc
}

rectangle "dsh-java-infrastructure" as Infra {
  rectangle "InProcessRuntimeResolution\nimplements IRuntimeResolutionPort" as RRP
}

rectangle "Spring IoC 容器" as Container

Dev --> App : mvn test -pl dsh-java-app
Smoke --> Container : 启动上下文
Container --> Svc : "@Autowired 三参数构造函数\n创建 Bean (修复后)"
Container --> RRP : 注入 IRuntimeResolutionPort
PresetTest --> Svc : 匿名实现 IPluginRegistryService\n(不触发容器,不受影响)
@enduml
```

**通信说明**：
- `ApplicationIntegrationSmokeTest` → Spring 容器：一次性上下文启动（`@BeforeAll`），修复前失败、修复后成功。
- Spring 容器 → `PluginRegistryService`：单例 Bean 创建，通过三参数构造函数注入三个依赖，调用频率 1 次/上下文生命周期。
- Spring 容器 → `InProcessRuntimeResolution`：依赖解析，调用频率 1 次/上下文生命周期。
- `PresetPluginLoaderTest` → `IPluginRegistryService` 匿名实现：直接 Java 构造，不经过容器，修复无影响。

### 2.1.2 服务/组件总体架构

```plantuml
@startuml
skinparam componentStyle rectangle

package "dsh-java-domain" {
  rectangle "PluginRegistryService" as Svc {
    rectangle "- harnessPluginRepository\n  : IHarnessPluginRepository" as F1
    rectangle "- pluginArtifactInstallerPort\n  : IPluginArtifactInstallerPort" as F2
    rectangle "- runtimeResolutionPort\n  : IRuntimeResolutionPort" as F3
    rectangle "ctor(2参) : 委托ctor(3参,null)" as C2
    rectangle "ctor(3参) : @Autowired [修复点]" as C3
  }
  rectangle "IPluginRegistryService\n(接口,不变)" as Iface
}

package "dsh-java-infrastructure" {
  rectangle "InProcessRuntimeResolution" as RRP
}

Iface <|.. Svc : implements
RRP ..up.. Svc : 注入(经容器)
C2 ..> C3 : this(...,null)
@enduml
```

**模块划分与职责**：
- 修复仅涉及 `dsh-java-domain` 模块内 `PluginRegistryService` 一个类的元配置（构造函数注解）。
- 不涉及 `dsh-java-case`、`dsh-java-app`、`dsh-java-infrastructure` 任何代码改动。
- 配置项：无新增配置项，无取值策略变更。

### 2.1.3 实现设计文档

**状态机设计**：不适用（`PluginRegistryService` 无实例状态流转，字段构造后不可变）。

**流程分支设计（Spring 实例化决策流程）**：

```plantuml
@startuml
start
:Spring 容器解析 @Service 候选\nPluginRegistryService;
:发现 2 个构造函数;
if (存在 @Autowired 标注的构造函数?) then (是 [修复后])
  :选择该构造函数为唯一注入入口;
  :解析三参数依赖\n(IHarnessPluginRepository,\nIPluginArtifactInstallerPort,\nIRuntimeResolutionPort);
  :通过三参数构造函数创建实例\nruntimeResolutionPort 非 null;
  :Bean 注册成功;
else (否 [修复前,缺陷状态])
  :无法确定注入入口;
  :回退尝试无参构造函数 <init>();
  :类无无参构造函数;
  :抛出 NoSuchMethodException;
  :上下文启动失败;
endif
stop
@enduml
```

**扩展点设计**：无扩展点。修复不引入钩子、回调或可替换实现。

**事务设计**：不适用。Bean 实例化由 Spring 容器管理，无业务事务边界变更。

## 2.2 候选方案对比与推荐

### 2.2.1 候选方案

| 方案编号 | 方案描述 | 改动量 | 是否引入新依赖 | 是否保留两参数构造函数 | 是否符合项目既有模式 | 是否满足全部 AC |
|---------|---------|--------|--------------|---------------------|---------------------|----------------|
| **方案 A** | 在三参数构造函数上新增 `@Autowired` 注解（+ 1 行 import） | 极小（2 行） | 否（`spring-context` 已存在） | 是 | **是**（与 `PluginToolBridgeService` 同构） | **是** |
| 方案 B | 删除两参数构造函数，仅保留三参数构造函数（Spring 单构造函数自动注入） | 小（删 6 行） | 否 | **否** | 否 | **否**（违反 AC-5、AC-10、附录 D.3 第 3 条） |
| 方案 C | 改用 Lombok `@RequiredArgsConstructor`，删除手写构造函数 | 中（需重构字段 + 删构造函数 + 加注解） | **是**（需引入 lombok 依赖） | 否（仅生成三参数构造函数） | 否（项目未使用 Lombok） | **否**（违反 AC-5、AC-10、最小化原则、引入新依赖） |
| 方案 D | 新增无参构造函数并标注 `@Autowired`，字段改用 setter/字段注入 | 大（破坏不可变性） | 否 | 是 | 否 | **否**（违反附录 D.3 第 2 条、4.5 兼容性、破坏 `final` 字段） |
| 方案 E | 在两参数构造函数上标注 `@Autowired` | 极小 | 否 | 是 | 否 | **否**（容器将用两参数构造函数，`runtimeResolutionPort` 恒为 `null`，违反 5.1.1 规则 2、AC-6 语义） |

### 2.2.2 方案排除理由

- **方案 B（删除两参数构造函数）**：直接违反需求规格 4.5.1 二进制兼容、6.2.1 构造函数契约、附录 D.3 第 3 条非目标。虽然 `PresetPluginLoaderTest` 当前使用匿名实现而非两参数构造函数，但需求规格明确要求保留两参数构造函数以维持非 Spring 路径兼容性，且 AC-5、AC-10 明确验收此点。
- **方案 C（Lombok `@RequiredArgsConstructor`）**：三重违反。① `dsh-java-domain/pom.xml` 无 Lombok 依赖，引入新依赖违反附录 D.2 最小化原则；② `@RequiredArgsConstructor` 仅对 `final` 字段生成构造函数，会生成三参数构造函数但**消灭两参数构造函数**，违反 AC-5、AC-10；③ 项目零 Lombok 使用记录，引入将造成风格分裂。
- **方案 D（无参构造函数 + 字段注入）**：违反附录 D.3 第 2 条非目标；破坏 `private final` 字段的不可变性约定；将构造函数注入降级为字段注入，违反 4.4.1 可维护性（注入意图不再可从构造函数直接读出）。
- **方案 E（两参数构造函数标注 `@Autowired`）**：容器将选择两参数构造函数作为注入入口，`runtimeResolutionPort` 恒为 `null`，违反 5.1.1 规则 2「三参数构造函数为注入入口」及 AC-6 语义（三参数构造函数须为注入入口）。虽不抛异常，但 `refreshResolution` 在容器环境下永远空转，属隐性功能缺陷。

### 2.2.3 推荐方案

**推荐方案 A：在 `PluginRegistryService` 三参数构造函数上新增 `@Autowired` 注解。**

**推荐理由**：
1. **最小化**：改动仅 2 行（1 行 `import` + 1 行 `@Autowired`），不触碰任何业务方法、字段、接口、其他类，严格符合附录 D.2 最小化原则。
2. **项目模式对齐**：与同模块 `PluginToolBridgeService`（`PluginToolBridgeService.java:37-46`）的解决模式完全同构，消除风格分裂，符合 4.4.1 可维护性「从类定义直接读出 Spring 注入意图」。
3. **零新依赖**：`org.springframework.beans.factory.annotation.Autowired` 随 `spring-context`（已在 domain pom）提供，无构建变更。
4. **全 AC 满足**：保留两个构造函数（AC-5、AC-10）、三参数为注入入口（AC-6）、`refreshResolution` 空值保护不变（AC-7）、接口不变（AC-8）、业务方法体不变（AC-9）、冒烟测试通过（AC-1、AC-3、AC-4）、单元测试通过（AC-2）。
5. **二进制兼容**：构造函数签名不变，仅新增注解（注解不影响字节码方法签名，仅影响运行时元信息），符合 4.5.1。

## 2.3 详细改动清单

### 2.3.1 文件级改动

| 模块 | 文件路径 | 改动类型 | 改动行数 |
|------|---------|---------|---------|
| dsh-java-domain | `src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java` | 修改（新增注解 + import） | +2 行 |

**不改动文件清单**（明确排除）：
- `IPluginRegistryService.java`（接口不变）
- `IRuntimeResolutionPort.java`（端口不变）
- `InProcessRuntimeResolution.java`（实现不变）
- `ApplicationIntegrationSmokeTest.java`（测试不变）
- `PresetPluginLoaderTest.java`（测试不变）
- `dsh-java-domain/pom.xml`（无新依赖）
- 所有 `dsh-java-case` 下依赖方节点（通过接口注入，无需改动）

### 2.3.2 行级改动

**目标文件**：`dsh-java-domain/src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java`

**改动点 1：新增 import 语句**

- 位置：import 区，建议置于 `import org.springframework.stereotype.Service;` 之前（按包名字典序，`beans.factory.annotation` 在 `stereotype` 之前）。
- 新增内容：`import org.springframework.beans.factory.annotation.Autowired;`
- 改动后 import 区局部形态（仅示意顺序，非完整代码）：
  - `import java.time.Instant;`
  - `import org.springframework.beans.factory.annotation.Autowired;` ← 新增
  - `import org.springframework.stereotype.Service;`

**改动点 2：三参数构造函数新增 `@Autowired` 注解**

- 位置：当前第 42 行 `public PluginRegistryService(` 之前（三参数构造函数声明行）。
- 新增内容：`@Autowired`（独占一行，位于构造函数声明上方，与 `PluginToolBridgeService.java:37` 风格一致）。
- 两参数构造函数（第 35-40 行）**不加注解**，保持其作为非注入入口的兼容构造路径。

**改动后构造函数区结构**（示意，非代码片段）：
- 两参数构造函数：无注解，`this(..., null)` 委托不变。
- 三参数构造函数：`@Autowired` 标注，方法体不变。

### 2.3.3 改动不变性保证

| 不变项 | 验证方式 |
|--------|---------|
| 所有业务方法体逻辑 | `installPlugin`/`loadPlugin`/`loadPluginOptional`/`refreshStatus`/`disablePlugin`/`enablePlugin`/`uninstallPlugin`/`refreshResolution` 方法体零字符变更 |
| `IPluginRegistryService` 接口 | 文件零改动 |
| 字段声明 | `harnessPluginRepository`/`pluginArtifactInstallerPort`/`runtimeResolutionPort` 三个 `private final` 字段零改动 |
| 构造函数签名 | 两个构造函数的参数列表零改动 |
| 构造函数方法体 | 两参数委托逻辑、三参数赋值逻辑零改动 |

## 2.4 接口设计

### 2.4.1 总体设计

本次修复**不新增、不变更任何接口**。接口分类与稳定性说明如下：

| 接口 | 类型 | 稳定性 | 本次变更 |
|------|------|--------|---------|
| `IPluginRegistryService` | 公共领域接口（`dsh-java-domain`） | 稳定 | 无变更 |
| `PluginRegistryService` 公开构造函数（2 个） | 公共构造函数契约 | 稳定 | 签名无变更，仅三参数构造函数新增 `@Autowired` 元注解 |
| `PluginRegistryService` 公开方法 | 接口方法实现 | 稳定 | 无变更 |

**接口变更策略**：本次修复属于「元配置补全」而非「接口变更」，不涉及接口版本管理。`@Autowired` 是运行时元注解，不进入接口契约，对调用方透明。

### 2.4.2 接口清单

**无新增接口。** 现有接口契约维持不变：

- `IPluginRegistryService`：7 个方法（`installPlugin`、`loadPlugin`、`loadPluginOptional`、`refreshStatus`、`disablePlugin`、`enablePlugin`、`uninstallPlugin`），签名见 `IPluginRegistryService.java:15-61`，本次零变更。
- `PluginRegistryService.refreshResolution(String moduleId)`：为类内公开方法（未在接口中声明），本次零变更，空值保护逻辑保留。

## 2.5 数据模型

### 2.5.1 设计目标

本次修复**不涉及数据模型变更**。数据模型设计目标仅作完整性记录：

- **支持的业务场景**：Spring 容器实例化 `PluginRegistryService` 单例 Bean，供 6 个 case 层节点 + `PresetPluginLoader` 注入。
- **性能/容量/扩展性目标**：无新增 Bean 初始化开销（`@Autowired` 构造函数注入是 Spring 最轻量注入方式，无代理、无反射工厂）。
- **与存量数据兼容策略**：构造函数签名不变，二进制兼容；`runtimeResolutionPort` 在两参数构造路径下仍为 `null`，行为兼容。

### 2.5.2 模型实现

**核心领域对象类图**（无变更，仅记录现状）：

```plantuml
@startuml
class PluginRegistryService {
  - harnessPluginRepository : IHarnessPluginRepository
  - pluginArtifactInstallerPort : IPluginArtifactInstallerPort
  - runtimeResolutionPort : IRuntimeResolutionPort
  + PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort)
  + PluginRegistryService(IHarnessPluginRepository, IPluginArtifactInstallerPort, IRuntimeResolutionPort) «@Autowired»
  + installPlugin(...) : PluginInstallationResultVO
  + loadPlugin(String) : HarnessPluginEntity
  + loadPluginOptional(String) : Optional<HarnessPluginEntity>
  + refreshStatus(HarnessPluginEntity, boolean) : PluginInstallStatusEnumVO
  + disablePlugin(String) : PluginInstallStatusEnumVO
  + enablePlugin(String) : PluginInstallStatusEnumVO
  + uninstallPlugin(String) : PluginInstallStatusEnumVO
  + refreshResolution(String) : void
}
interface IPluginRegistryService
IPluginRegistryService <|.. PluginRegistryService
@enduml
```

**对象关系**：`PluginRegistryService` 聚合三个端口/仓储接口引用，生命周期随 Bean 单例，无创建/销毁策略变更。

**持久化策略**：不适用（本类为领域服务，持久化由 `IHarnessPluginRepository` 端口实现负责，本次不涉及）。

## 2.6 方案与需求规格追溯矩阵

| 验收标准 | 对应需求规格条款 | 本方案满足方式 | 验证手段 |
|---------|----------------|--------------|---------|
| AC-1 `ApplicationIntegrationSmokeTest` 通过 | 5.1.1 规则 1、B.1、B.3 | 三参数构造函数标注 `@Autowired` 后，容器以此构造函数注入三个依赖，上下文启动成功，5 端点返回 200 | `mvn test -pl dsh-java-app -Dtest=ApplicationIntegrationSmokeTest` |
| AC-2 `PresetPluginLoaderTest` 4 用例全通过 | 5.2.1 规则 1、B.3 | 测试使用匿名实现 `IPluginRegistryService`，不经容器实例化 `PluginRegistryService`；修复不触碰接口与匿名实现，行为不变 | `mvn test -pl dsh-java-app -Dtest=PresetPluginLoaderTest` |
| AC-3 `mvn test -pl dsh-java-app` 全量通过 | 5.1.1、5.2.1 | AC-1 + AC-2 + 无其他回归（改动仅元注解，不影响其他 Bean） | `mvn test -pl dsh-java-app` |
| AC-4 无 `NoSuchMethodException` | 5.1.3 异常 1、A.2 | `@Autowired` 消除构造函数选择歧义，容器不再回退无参构造函数 | 检查测试日志无 `PluginRegistryService.<init>()` |
| AC-5 两参数构造函数保留 | 6.2.1、4.5.1、D.3 第 3 条 | 改动不触碰两参数构造函数，其 `this(..., null)` 委托语义保留 | 反射检查 `getConstructor(IHarnessPluginRepository, IPluginArtifactInstallerPort)` 存在 |
| AC-6 三参数构造函数保留且为注入入口 | 5.1.1 规则 2、6.2.2 | 三参数构造函数签名不变，新增 `@Autowired` 使其为容器唯一注入入口；`runtimeResolutionPort` 被注入非 null 实例 | 反射检查 + 上下文启动后 `getBean(PluginRegistryService)` 的 `runtimeResolutionPort` 非 null |
| AC-7 `refreshResolution` 空值保护保留 | 5.1.1 规则 4、6.1 第 3 条 | `refreshResolution` 方法体零改动，`if (runtimeResolutionPort == null) return;` 保留 | 两参数构造函数创建实例后调用 `refreshResolution`，安全返回 |
| AC-8 接口契约不变 | 5.1.1 规则 5、4.5.3、D.2 第 3 条 | `IPluginRegistryService.java` 零改动 | 对比修复前后文件 hash 一致 |
| AC-9 业务方法体逻辑不变 | 5.1.1 规则 5、D.2 第 4 条 | 8 个业务方法体零字符变更 | `git diff` 仅显示 import 行与 `@Autowired` 行 |
| AC-10 公开构造函数数量不变 | 6.2 第 3 条、D.3 第 2 条 | 不新增无参构造函数，不删除现有构造函数，数量保持 2 | 反射 `getConstructors().length == 2` |

## 2.7 风险分析与回滚策略

### 2.7.1 风险分析

| 风险编号 | 风险描述 | 可能性 | 影响 | 缓解措施 |
|---------|---------|--------|------|---------|
| R-1 | `@Autowired` 注解的构造函数未被容器识别（Spring 配置异常） | 极低 | 高（上下文启动失败） | 该模式已被 `PluginToolBridgeService` 验证可行；修复后执行 AC-1 验证 |
| R-2 | `IRuntimeResolutionPort` 在 `standalone` profile 下无可用 Bean | 低（spec 声明已存在） | 中（三参数依赖解析失败，`NoSuchBeanDefinitionException`） | `InProcessRuntimeResolution` 已存在于 infrastructure 模块；修复后执行 AC-1 验证；若发生则属 spec 范围外问题，单独处理 |
| R-3 | 修复引入其他测试回归 | 极低 | 中 | 改动仅元注解，不影响其他 Bean 装配；执行 AC-3 全量验证 |
| R-4 | IDE/构建缓存导致注解未生效 | 低 | 低 | `mvn clean test` 强制全量重编译 |
| R-5 | 后续维护者误删两参数构造函数 | 低（有 spec 约束） | 中（破坏兼容） | spec.md 已明确非目标；本 design.md 记录约束；建议代码审查关注 |

**残余风险**：R-2 是唯一非本方案可控的风险，但 spec.md 5.1.3 异常 2 已明确「当前环境已存在该端口实现，不在本次修复范围」，且 `InProcessRuntimeResolution` 已确认存在，故残余风险可接受。

### 2.7.2 回滚策略

**回滚条件**：修复后 AC-1 或 AC-2 未通过，或引入未预期回归。

**回滚操作**：
- 撤销 `PluginRegistryService.java` 的 2 行改动（删除新增的 `import org.springframework.beans.factory.annotation.Autowired;` 与三参数构造函数上的 `@Autowired` 注解）。
- 回滚命令：`git checkout -- dsh-java-domain/src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java`
- 回滚后状态：恢复至缺陷状态（`ApplicationIntegrationSmokeTest` 失败），不影响其他文件。
- 回滚成本：零风险，改动可逆，无数据迁移、无配置变更、无依赖变更。

## 2.8 验证方案

### 2.8.1 验证步骤

| 步骤 | 命令/操作 | 预期结果 | 对应 AC |
|------|----------|---------|---------|
| 1 | `mvn clean compile -pl dsh-java-domain` | 编译成功，无错误 | — |
| 2 | `mvn test -pl dsh-java-app -Dtest=ApplicationIntegrationSmokeTest -Dsurefire.useFile=false` | 测试通过，5 端点返回 200，日志无 `NoSuchMethodException` | AC-1、AC-4 |
| 3 | `mvn test -pl dsh-java-app -Dtest=PresetPluginLoaderTest -Dsurefire.useFile=false` | 4 个用例全部通过 | AC-2 |
| 4 | `mvn test -pl dsh-java-app -Dsurefire.useFile=false` | 全量测试通过，构建成功 | AC-3 |
| 5 | `git diff dsh-java-domain/src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java` | 仅 2 行新增（1 import + 1 `@Autowired`），无其他改动 | AC-5、AC-6、AC-8、AC-9、AC-10 |
| 6 | 反射验证构造函数数量：`PluginRegistryService.class.getConstructors().length` | 返回 `2` | AC-10 |
| 7 | 反射验证两参数构造函数存在：`PluginRegistryService.class.getConstructor(IHarnessPluginRepository.class, IPluginArtifactInstallerPort.class)` | 不抛 `NoSuchMethodException` | AC-5 |
| 8 | 反射验证三参数构造函数存在：`PluginRegistryService.class.getConstructor(IHarnessPluginRepository.class, IPluginArtifactInstallerPort.class, IRuntimeResolutionPort.class)` | 不抛 `NoSuchMethodException` | AC-6 |

### 2.8.2 验证完成判据

全部满足以下条件即判定修复有效：
1. 步骤 1-4 全部通过（功能验证）。
2. 步骤 5 的 `git diff` 仅含 2 行新增（改动范围验证）。
3. 步骤 6-8 反射断言全部成立（契约验证）。
4. 测试日志中不出现 `java.lang.NoSuchMethodException: net.linlan.dsh.domain.plugin.registry.service.PluginRegistryService.<init>()`（根因消除验证）。
