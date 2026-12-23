# 插件登记服务 Bean 实例化修复 — 编码任务清单

> 对应需求规格：`.codeartsdoer/specs/plugin_registry_fix/spec.md`
> 对应技术设计：`.codeartsdoer/specs/plugin_registry_fix/design.md`
> 推荐方案：方案 A — 在 `PluginRegistryService` 三参数构造函数上新增 `@Autowired` 注解（仅 2 行改动）
> 改动落点：`dsh-java-domain` 模块单文件
> 验收标准：AC-1 ~ AC-10（见 spec.md 附录 C）

---

## 1. 实施构造函数注入指引修复

### 1.1 新增 `@Autowired` 的 import 语句
- [ ] 在 `dsh-java-domain/src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java` 的 import 区，于第 17 行 `import org.springframework.stereotype.Service;` **之前**新增一行：`import org.springframework.beans.factory.annotation.Autowired;`
  - 依据：design.md 2.3.2 改动点 1；按包名字典序 `beans.factory.annotation` 应排在 `stereotype` 之前
  - 预期：import 区新增 1 行，不删除、不修改任何既有 import

### 1.2 在三参数构造函数上标注 `@Autowired`
- [ ] 在同一文件中，于第 42 行三参数构造函数声明 `public PluginRegistryService(` **正上方**新增一行注解 `@Autowired`（独占一行，缩进与构造函数声明对齐）
  - 依据：design.md 2.3.2 改动点 2；与同模块 `PluginToolBridgeService.java:37` 风格一致
  - 约束：两参数构造函数（第 35-40 行）**不得**加任何注解；三参数构造函数方法体（第 47-49 行字段赋值）**不得**改动
  - 预期：三参数构造函数上方新增 1 行 `@Autowired`，其余构造函数与方法体零变更

### 1.3 确认改动范围最小化
- [ ] 执行 `git diff dsh-java-domain/src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java`，确认 diff **仅含 2 行新增**（1 行 import + 1 行 `@Autowired`），无任何删除或修改行
  - 对应 AC：AC-5、AC-6、AC-8、AC-9、AC-10
  - 预期：diff 统计为 `+2 -0`，且新增行内容分别为 `import org.springframework.beans.factory.annotation.Autowired;` 与 `@Autowired`

---

## 2. 编译验证

### 2.1 domain 模块独立编译
- [ ] 执行 `mvn clean compile -pl dsh-java-domain`，确认编译成功、无错误、无警告新增
  - 依据：design.md 2.8.1 验证步骤 1
  - 预期：`BUILD SUCCESS`，`@Autowired` 注解及其 import 可被 `spring-context`（已在 domain pom）解析
  - 失败处理：若编译失败，检查 import 路径拼写与注解位置；不得通过删除两参数构造函数等方式绕过

---

## 3. 冒烟测试验证

### 3.1 执行应用集成冒烟测试
- [ ] 执行 `mvn test -pl dsh-java-app -Dtest=ApplicationIntegrationSmokeTest -Dsurefire.useFile=false`，确认测试通过
  - 对应 AC：AC-1、AC-4
  - 预期：`ApplicationIntegrationSmokeTest.startApplication` 通过，Spring 上下文在 `standalone` profile 下成功启动，5 个核心端点（`/`、`/api/harness/config/effective`、`/api/harness/plugins`、`/api/harness/settings/models`、`/api/agent/workspaces`）均返回 HTTP 200
  - 预期：测试日志中**不出现** `java.lang.NoSuchMethodException: net.linlan.dsh.domain.plugin.registry.service.PluginRegistryService.<init>()`
  - 失败处理：若仍出现 `NoSuchMethodException`，检查 `@Autowired` 是否标注在三参数构造函数（而非两参数）；若出现 `NoSuchBeanDefinitionException` 关于 `IRuntimeResolutionPort`，属 spec 范围外问题（R-2），单独处理

---

## 4. 回归测试验证

### 4.1 执行预置插件加载器单元测试
- [ ] 执行 `mvn test -pl dsh-java-app -Dtest=PresetPluginLoaderTest -Dsurefire.useFile=false`，确认 4 个用例全部通过
  - 对应 AC：AC-2
  - 依据：`PresetPluginLoaderTest` 通过匿名实现 `IPluginRegistryService` 完成构造，不经过 Spring 容器，修复不应影响其行为
  - 预期：4 个用例全部通过，无编译错误、无断言失败
  - 失败处理：若失败，说明改动意外影响了非 Spring 构造路径或接口契约，立即回滚（见 6.1）并重新审视改动

---

## 5. 全量测试与契约验证

### 5.1 执行 app 模块全量测试
- [ ] 执行 `mvn test -pl dsh-java-app -Dsurefire.useFile=false`，确认全量测试通过、构建成功
  - 对应 AC：AC-3
  - 预期：`BUILD SUCCESS`，无测试失败、无编译错误
  - 依据：改动仅元注解，不应影响其他 Bean 装配与测试行为

### 5.2 反射验证构造函数契约
- [ ] 编写一次性反射断言（可在 IDE 断点或临时 main 中执行，验证后删除临时代码），确认以下三项均成立：
  - `PluginRegistryService.class.getConstructors().length == 2`（对应 AC-10）
  - `PluginRegistryService.class.getConstructor(IHarnessPluginRepository.class, IPluginArtifactInstallerPort.class)` 不抛 `NoSuchMethodException`（对应 AC-5）
  - `PluginRegistryService.class.getConstructor(IHarnessPluginRepository.class, IPluginArtifactInstallerPort.class, IRuntimeResolutionPort.class)` 不抛 `NoSuchMethodException`（对应 AC-6）
  - 预期：三个断言全部成立；临时验证代码不得提交
  - 备注：若不便编写反射代码，可通过 5.1 全量测试通过 + 1.3 git diff 仅 2 行新增 间接确认契约不变

### 5.3 验证 `refreshResolution` 空值保护保留
- [ ] 通过 `git diff` 确认 `refreshResolution` 方法体（当前第 185-188 行附近的 `if (runtimeResolutionPort == null) return;` 分支）零字符变更
  - 对应 AC：AC-7
  - 预期：diff 不涉及 `refreshResolution` 方法任何行
  - 备注：两参数构造函数创建实例后调用 `refreshResolution` 将安全返回，不抛 NPE

---

## 6. 应急回滚与最终确认

### 6.1 回滚预案（仅在验证失败时执行）
- [ ] 若 AC-1 或 AC-2 未通过，或引入未预期回归，执行回滚：`git checkout -- dsh-java-domain/src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java`
  - 依据：design.md 2.7.2 回滚策略
  - 预期：文件恢复至缺陷状态，改动完全可逆，无数据迁移、无配置变更、无依赖变更
  - 回滚后行动：重新分析根因，确认是否选错方案或存在 spec 范围外问题

### 6.2 改动范围最终确认
- [ ] 执行 `git status` 与 `git diff --stat`，确认本次修复**仅改动 1 个文件**（`PluginRegistryService.java`），**仅新增 2 行**，不涉及 `IPluginRegistryService.java`、`IRuntimeResolutionPort.java`、`InProcessRuntimeResolution.java`、`ApplicationIntegrationSmokeTest.java`、`PresetPluginLoaderTest.java`、任何 `pom.xml` 及 `dsh-java-case` 下任何文件
  - 对应 AC：AC-8、AC-9、AC-10
  - 预期：`git diff --stat` 仅显示 `PluginRegistryService.java | +2`，无其他文件

### 6.3 验收标准对照确认
- [ ] 逐项核对 AC-1 ~ AC-10 全部满足：
  - AC-1：冒烟测试通过（任务 3.1）
  - AC-2：`PresetPluginLoaderTest` 4 用例全通过（任务 4.1）
  - AC-3：`mvn test -pl dsh-java-app` 全量通过（任务 5.1）
  - AC-4：日志无 `NoSuchMethodException`（任务 3.1）
  - AC-5：两参数构造函数保留（任务 5.2 / 1.3）
  - AC-6：三参数构造函数保留且为注入入口（任务 5.2 / 3.1）
  - AC-7：`refreshResolution` 空值保护保留（任务 5.3）
  - AC-8：`IPluginRegistryService` 接口不变（任务 6.2）
  - AC-9：业务方法体逻辑不变（任务 1.3 / 6.2）
  - AC-10：公开构造函数数量为 2（任务 5.2）
  - 预期：10 项验收标准全部通过，修复完成

---

## 任务依赖与执行顺序

```
1.1 (新增 import) ──┐
                     ├──> 1.2 (标注 @Autowired) ──> 1.3 (确认 diff) ──> 2.1 (编译)
                     │                                                      │
                     │                                                      v
                     │                                                   3.1 (冒烟测试)
                     │                                                      │
                     │                                                      v
                     │                                                   4.1 (回归测试)
                     │                                                      │
                     │                                                      v
                     │                                                   5.1 (全量测试) ──> 5.2 (反射) ──> 5.3 (空值保护)
                     │                                                                          │
                     │                                                                          v
                     │                                                                       6.2 (改动确认) ──> 6.3 (AC 对照)
                     │
                     └──> 6.1 (回滚预案，仅在 3.1/4.1/5.1 失败时触发)
```

**执行顺序**：1.1 → 1.2 → 1.3 → 2.1 → 3.1 → 4.1 → 5.1 → 5.2 → 5.3 → 6.2 → 6.3
**条件分支**：6.1 仅在 3.1、4.1 或 5.1 任一失败时执行，执行后停止后续任务并重新分析

---

## 验证命令速查

| 用途 | 命令 |
|------|------|
| domain 编译 | `mvn clean compile -pl dsh-java-domain` |
| 冒烟测试 | `mvn test -pl dsh-java-app -Dtest=ApplicationIntegrationSmokeTest -Dsurefire.useFile=false` |
| 回归测试 | `mvn test -pl dsh-java-app -Dtest=PresetPluginLoaderTest -Dsurefire.useFile=false` |
| 全量测试 | `mvn test -pl dsh-java-app -Dsurefire.useFile=false` |
| 改动范围 | `git diff dsh-java-domain/src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java` |
| 回滚 | `git checkout -- dsh-java-domain/src/main/java/net/linlan/dsh/domain/plugin/registry/service/PluginRegistryService.java` |
