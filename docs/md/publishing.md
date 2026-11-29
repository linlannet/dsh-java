# dsh-java 发布指南（双通道）

> 本文档说明如何将 `dsh-java` 构件发布到 Maven 仓库。项目支持两个通道，共享同一份构件（源码包 + Javadoc 包）。

## 通道对比

| 通道 | 命令 | 仓库 | 认证 | GPG |
| --- | --- | --- | --- | --- |
| **GitHub Packages**（默认） | `mvn deploy` | `https://maven.pkg.github.com/linlannet/dsh-java` | classic PAT（`write:packages`） | 不需要 |
| **Maven Central** | `mvn -Pcentral deploy` | Sonatype Central | Sonatype token | 需要 |

默认通道是 GitHub Packages：无需 GPG、无需 Sonatype 账号，`activeByDefault` 的 `github` profile 提供 `distributionManagement`。`-Pcentral` 会失活默认 profile 并启用 GPG + `central-publishing-maven-plugin`，恢复原有发布方式。

## 一、发布到 GitHub Packages

### 1. 本地认证

在 `~/.m2/settings.xml` 配置（仓库已有 `<id>github</id>` server 则确认其 password 为有效 PAT）：

```xml
<servers>
  <server>
    <id>github</id>
    <username>你的 GitHub 用户名</username>
    <!-- classic PAT，需 write:packages 权限 -->
    <password>ghp_xxxxxxxxxxxx</password>
  </server>
</servers>
```

> 注意：GitHub Packages **只支持 classic PAT**（fine-grained token 不适用）。

### 2. 发布

```bash
mvn deploy -DskipTests
```

所有模块（除 archetype）会发布到 `linlannet/dsh-java` 这个 GitHub 仓库的 Packages。archetype 模块通过 `maven-deploy-plugin skip` 跳过。

### 3. 消费方配置

其他项目要从 GitHub Packages 拉取这些包，需在 `~/.m2/settings.xml` 配置：

```xml
<servers>
  <server>
    <id>github</id>
    <username>你的 GitHub 用户名</username>
    <password>ghp_xxxxxxxxxxxx（需 read:packages）</password>
  </server>
</servers>
```

并在 `pom.xml` 或 `settings.xml` 的 profile 里声明仓库：

```xml
<repositories>
  <repository>
    <id>github</id>
    <url>https://maven.pkg.github.com/linlannet/dsh-java</url>
  </repository>
</repositories>
```

> 公开仓库的包仍需认证才能拉取（匿名访问返回 401）。私有仓库的包仅对有权限的用户可见。

## 二、发布到 Maven Central

```bash
mvn -Pcentral deploy -DskipTests
```

前置条件（与改动前一致）：
- `~/.m2/settings.xml` 中 `<id>central</id>` server 配置 Sonatype token
- GPG 私钥已导入，`keyname=linlannet` 可用
- 版本满足 Central 要求（非 `SNAPSHOT` 需走 release 流程）

## 三、CI 发布

`.github/workflows/publish.yml` 支持两种触发：

| 触发方式 | 通道 |
| --- | --- |
| 发布 GitHub Release（`release: published`） | GitHub Packages（默认） |
| 手动 Run workflow → 选择 `github` | GitHub Packages |
| 手动 Run workflow → 选择 `central` | Maven Central |

**GitHub 通道**使用 `GITHUB_TOKEN`（`packages: write` 权限），无需配置 secrets。

**Central 通道**需在仓库 Secrets 配置：
- `CENTRAL_USERNAME` / `CENTRAL_PASSWORD`：Sonatype token
- `MAVEN_GPG_PRIVATE_KEY`：GPG 私钥（ASCII armored）
- `MAVEN_GPG_PASSPHRASE`：GPG 密码

## 四、注意事项

1. **artifactId 小写**：GitHub Packages 要求 artifactId 只含小写字母/数字/连字符；当前所有模块（`dsh-java-app`、`dsh-emis-plugin` 等）符合。
2. **版本不可覆盖**：GitHub Packages 同一版本上传后不能重复发布（409）；CI 手动重复触发会失败，属预期行为。
3. **source/javadoc 共享**：两个通道都会发布源码包和 Javadoc 包（`maven-source-plugin` / `maven-javadoc-plugin` 在全局 build 中）。
4. **archetype 不发布**：`plugins/dsh-plugin-archetype` 仅本地生成插件骨架用，两个通道均跳过。
5. **本地 settings.xml 已存在**：`~/.m2/settings.xml` 已有 `github` / `central` 两个 server 配置，按通道确认对应凭据有效即可。
