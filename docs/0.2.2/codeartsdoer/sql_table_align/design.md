# 一、需求与存量功能关系分析

> 本设计针对需求规格 `.codeartsdoer/specs/sql_table_align/spec.md`，目标是消除仓库内 SQL 脚本的「定义漂移」：使 `schema.sql` 与 `dsh_java.sql`、`db/migration` 三处表集合口径一致（30 张全集），并同步修正文档表述。本阶段仅产出设计，不修改任何 SQL / 代码 / 文档文件。

## 1.1 需求功能与存量功能对比

### 1.1.1 已实现功能

需求的核心是"三处脚本表集合一致"。存量代码中，**核心 19 张表已在两份脚本中完全一致**，且 `dsh_java.sql` 与 `db/migration` 的 30 张全集已一致，这部分可直接复用，无需改造。

| 需求功能 | 存量功能 | 代码位置 | 匹配度 |
|---------|---------|---------|--------|
| 核心 Harness 会话/任务/事件表（10 张）与工具、模型配置表 | 已完整定义于三处脚本且结构与语义一致 | `dsh-java-app/src/main/resources/schema.sql:1-170`、`docs/dev-ops/mysql/sql/dsh_java.sql`、`db/migration/V20260912__harness_12tables.sql` | 100% |
| Token 快照表 `token_snapshot` | 已定义于 `schema.sql` 与 `dsh_java.sql`、`db/migration/V20261010__token_snapshot.sql`，且由启动器幂等兜底创建 | `schema.sql:125-134`、`dsh-java-app/src/main/java/net/linlan/dsh/app/model/SchemaMigrationRunner.java:94-104` | 100% |
| 数字人档案与协作房间 6 张表 | 已定义于三处脚本（2026-11-01 补建） | `schema.sql:172-270`、`db/migration/V20261101__digital_human_and_collaboration.sql` | 100% |
| 迁移目录表集合 = 参考转储表集合 | 两处均为 30 张，集合相等 | `db/migration/*.sql`、`docs/dev-ops/mysql/sql/dsh_java.sql` | 100% |
| 幂等建表写法 | `schema.sql` 全量使用 `CREATE TABLE IF NOT EXISTS`，跨库可重跑 | `schema.sql`（全文） | 100% |
| 跨库兼容子集 | `schema.sql` 已剔除 `ENGINE=`/`CHARSET=`/`COLLATE=`/`SET NAMES` 等 H2 不兼容语法 | `schema.sql`（全文）、`application-standalone.yml:3` | 100% |

**判定依据**：以脚本实际 `CREATE TABLE` 语句解析结果为准（忽略大小写与 `IF NOT EXISTS` 修饰），三处比对显示 `dsh_java.sql` 与 `db/migration` 集合差为空，与需求基线一致。

### 1.1.2 需要扩展的功能

以下存量能力与新需求**部分匹配**，需在现有基础上补齐或统一。

| 需求功能 | 存量功能 | 差异说明 | 扩展方向 |
|---------|---------|---------|---------|
| `schema.sql` 表集合对齐基线（30 张） | `schema.sql` 现仅 19 张 | 缺少 11 张表的建表语句（列、索引、注释全缺）；输入差异在于"生效脚本执行后缺表"，输出差异在于运行期访问 `agent_team` 等表抛 `table doesn't exist` | 在 `schema.sql` 末尾追加 11 张表的 `CREATE TABLE IF NOT EXISTS`（采用 H2/MySQL 兼容子集写法） |
| `agent_team` 同名表结构一致 | `dsh_java.sql` 用列 `lead`；迁移脚本 `V20261012__agent_team.sql` 用列 `leader` | **结构漂移**：同一业务对象在两组脚本中列名不同。`LEAD` 为 MySQL 8 / H2 保留关键字（窗口函数），直接用 `lead` 有解析与移植风险 | 裁定统一列名并三处同步（推荐以 `leader` 为准，规避保留字）；需用户确认漂移处理深度 |
| 时间列精度口径统一 | `dsh_java.sql` 用 `timestamp(3)`（毫秒）；迁移脚本多用 `TIMESTAMP`（等价 `TIMESTAMP(0)`） | 精度差异：毫秒级字段业务代码按 `TIMESTAMP(3)` 读取时，`TIMESTAMP(0)` 会截断毫秒 | 在 `schema.sql` 新增块与漂移修复中统一取 `TIMESTAMP(3)`（与既有 19 张表口径一致） |
| `slash_command.disabled` 布尔口径 | `dsh_java.sql` 用 `tinyint(1)`；迁移脚本用 `BOOLEAN` | 类型别名差异（MySQL 中 `BOOLEAN ≡ TINYINT(1)`；H2 中 `BOOLEAN` 更规范） | `schema.sql` 采用 `BOOLEAN NOT NULL DEFAULT FALSE`（与既有 `harness_model_setting` 写法一致） |
| 文档表数量口径 | `README.md` 与 `README.en.md` 均写"12 张" | 与脚本事实（30 张）不一致，属三重失真 | 回写为事实口径并补表清单，声明单一事实来源 |

### 1.1.3 需要新增的功能或接口

`schema.sql` 相对基线**完全缺失**的 11 张表，按业务模块分组如下（每张表给出输入/输出/核心逻辑与依赖）：

**（A）会话与协作基础设施模块**

1. **`workspace`** — 工作空间定义表。
   - 输入：`workspace_id`、`root_path`、`created_at`
   - 输出：按主键 `workspace_id` 唯一确定一个工作空间
   - 核心逻辑：主键直接定位，无状态流转
   - 依赖：被 `session_workspace`、`collaboration_room` 逻辑引用
2. **`session_workspace`** — 工作空间与会话多对多关联表。
   - 输入：`workspace_id`、`session_id`
   - 输出：给定工作空间/会话可反查关联集合
   - 核心逻辑：自增主键 + 复合索引 `(workspace_id, session_id)`
   - 依赖：依赖 `workspace` 与 `harness_session` 的标识语义（脚本层不建外键）
3. **`checkpoint`** — 会话执行检查点（LLM 请求前 / 工具副作用前）。
   - 输入：`session_id`、`step_index`、`reason`、`context_snapshot_json`
   - 输出：按 `(session_id, step_index)` 检索检查点快照
   - 核心逻辑：自增主键，`reason` 取值受业务枚举约束（脚本层以 `VARCHAR(64)` 承载）
4. **`spill_ref`** — 溢出内容引用表。
   - 输入：`ref_id`、`content`、`created_at`
   - 输出：以 `ref_id` 换回完整长文本内容
   - 核心逻辑：主键即引用键，内容列为 `LONGTEXT`

**（B）匿名身份与消息反馈模块**

5. **`anonymous_user_id`** — 匿名用户稳定标识表。
   - 输入：`fingerprint`（唯一）、`anonymous_id`
   - 输出：由指纹唯一映射到匿名标识
   - 核心逻辑：自增主键 + `fingerprint` 唯一约束 + 同列索引
   - 依赖：无（脚本层独立）
6. **`message_feedback`** — 消息反馈表。
   - 输入：`message_id`、`rating`、`note`
   - 输出：按 `message_id` 唯一取反馈
   - 核心逻辑：自增主键 + `message_id` 唯一约束；`created_at`/`updated_at` 变更追踪

**（C）Slash 命令与数字人端点模块**

7. **`slash_command`** — Slash 命令注册表。
   - 输入：`name`（主键，不含前导斜杠）、`description`、`disabled`
   - 输出：命令名到描述与启停态的映射
   - 核心逻辑：以 `name` 为主键；`created_at`/`updated_at` 取 `CURRENT_TIMESTAMP` 默认值
8. **`digital_human_endpoint`** — 数字人远端端点与健康状态表。
   - 输入：`id`、`digital_human_id`、`endpoint_type`、`base_url`、`credential_ref`、`protocol_version`、`agent_card`、`health_state`、`last_checked_at`、`latency_ms`
   - 输出：按 `digital_human_id` 聚合端点、按 `health_state` 过滤
   - 核心逻辑：字符串主键 `id`；双二级索引
   - 依赖：逻辑关联 `digital_human`（已存在），通过 `digital_human_id` 关联

**（D）多代理团队模块**

9. **`agent_team`** — 团队花名册与消息投递策略表。
   - 输入：`team_id`、`leader`、`teammates_json`、`message_strategy`、`created_at`
   - 输出：按 `team_id` 取团队定义
   - 核心逻辑：字符串主键；**列名存在漂移**（`lead` vs `leader`），须统一
10. **`team_task`** — 团队共享任务板表。
    - 输入：`task_id`、`team_id`、`title`、`status`、`assignee`
    - 输出：按 `task_id` 取任务、按 `team_id` 取团队任务列表
    - 核心逻辑：字符串主键 + `team_id` 索引
11. **`team_message`** — 团队消息表。
    - 输入：`team_id`、`from_agent`、`to_agent`、`content`
    - 输出：按 `team_id` 取团队消息流
    - 核心逻辑：自增主键 + `team_id` 索引

> 上述 11 张表在 `dsh_java.sql` 中均已存在，本次「新增」指的是**新增到生效脚本 `schema.sql`**，而非新建业务对象。

## 1.2 存量功能详细分析

### 1.2.1 `schema.sql`（生效脚本）

- **接口契约**：由 Spring `spring.sql.init`（`mode: always`）在应用启动时执行；默认 profile 面向 MySQL 8，standalone profile 面向 H2（`MODE=MySQL;CASE_INSENSITIVE_IDENTIFIERS=TRUE`）。见 `application.yml:26-29`、`application-standalone.yml:3-10`。
- **业务规则**：全部 `CREATE TABLE IF NOT EXISTS`；种子数据用 `WHERE NOT EXISTS` 与 `INSERT IGNORE` 两种幂等写法。
- **扩展点**：末尾可按模块追加建表块，现有排版以注释分区（`── xxx ──`），扩展时沿用。
- **约束**：跨库兼容子集——不得出现 `ENGINE=`、`DEFAULT CHARSET=`、`COLLATE=`、`SET NAMES`、`utf8mb4_0900_ai_ci`；禁止 `DROP`/`TRUNCATE`（spec 5.2.4 禁止项）。表级 `COMMENT='...'` 与内联 `KEY`/`INDEX` 已被证明在本项目 H2 上可用（现有 `collaboration_room`、`harness_session_event` 即用），可沿用。

### 1.2.2 `dsh_java.sql`（参考转储）

- **接口契约**：供 DBA 独立执行；自带 `CREATE database if NOT EXISTS dsh_java`、`use dsh_java`、`SET NAMES utf8mb4`，每表前有 `DROP TABLE IF EXISTS`。
- **业务规则**：转储风格，含 `ENGINE=InnoDB`、`COLLATE=utf8mb4_0900_ai_ci`、反引号标识符。
- **约束**：本需求下**不得反向削减**（禁止删表对齐），仅允许"统一差异"级别的等义修订（如漂移列名同步）。

### 1.2.3 `db/migration/*.sql`（迁移来源目录）

- **接口契约**：11 个版本化脚本，**当前无迁移框架执行**，仅作为人工维护的建表来源。
- **业务规则**：11 张缺失表的权威定义来源（见 1.1.3）。其中 `agent_team` 用 `leader`，与 `dsh_java.sql` 的 `lead` 冲突。
- **约束**：迁移目录表集合 ⊆ 两脚本表集合（spec 5.3.4）。

### 1.2.4 `SchemaMigrationRunner`（启动期第四处口径）

- **职责**：`ApplicationRunner`（最高优先级）在启动时幂等执行列补齐与 `token_snapshot` 兜底建表。
- **对需求的影响**：它是**除三份 SQL 之外的第四处结构来源**（`ALTER TABLE ... ADD COLUMN`、`CREATE TABLE token_snapshot`）。因此"单一事实来源"不能只看 SQL，必须把该类的职责边界一并声明：**它只做演进期兜底，不作为表集合的权威来源**；本次不修改它（spec 职责边界）。
- **扩展点**：`addColumnIfMissing` 体现了"存在即跳过"的幂等模式，可作为脚本幂等约定的佐证。

# 二、增量设计方案

> 总体决策：**以功能全集（30 张）为唯一目标基线，补齐 `schema.sql`，不削减 `dsh_java.sql`、不重命名表、不引入迁移框架、不改业务代码**；同时把"结构漂移"（`agent_team.lead/leader`、时间精度、布尔口径）作为"统一差异"子项处理，并提供可复现的长期校验机制。

## 2.1 实现模型

### 2.1.1 上下文视图

本变更的"组件"是脚本治理本身，其上下文为三份 SQL 脚本、启动机制与两类数据库。

```plantuml
@startuml
skinparam componentStyle rectangle
actor "DBA / 运维" as DBA
actor "应用开发者" as DEV
actor "技术负责人" as LEAD

component "SQL 脚本一致性治理\n（本设计）" as GOV {
}
file "schema.sql\n（生效脚本 / H2+MySQL）" as SCH
file "dsh_java.sql\n（参考转储 / MySQL）" as DSH
folder "db/migration/*.sql\n（人工维护建表来源）" as MIG
database "MySQL 8" as MYSQL
database "H2 (MODE=MySQL)" as H2
component "Spring sql.init\n(mode=always)" as INIT

DBA --> DSH : 独立执行（建库+建表）
DEV --> SCH : 依赖其建表
LEAD --> GOV : 裁定对齐口径
GOV --> SCH : 追加 11 张表 DDL（幂等/兼容子集）
GOV --> DSH : 仅同义修订漂移列（禁止删表）
GOV --> MIG : 只读校验，不作变更源
INIT --> SCH : 启动执行
INIT --> MYSQL : 默认 profile
INIT --> H2 : standalone profile
@enduml
```

| 交互方 | 协议/方式 | 频率 |
|--------|-----------|------|
| Spring sql.init → `schema.sql` | 每次应用启动执行一次（幂等重跑） | 高（开发期频繁重启） |
| DBA → `dsh_java.sql` | 手工 `mysql < file`，按需 | 低 |
| 治理校验 → 三处脚本 | 静态文本解析（无数据库连接） | 低（提交前/CI） |

### 2.1.2 服务/组件总体架构

治理方案的内部组成与依赖关系：

```plantuml
@startuml
skinparam componentStyle rectangle
component "表名集合提取器\n（规范化：小写/去反引号/去修饰词）" as EXTRACT
component "差异比对器\n（集合差 + 结构差）" as DIFF
component "口径校验入口\n脚本 / CI hook" as CHECK

file "schema.sql" as SCH
file "dsh_java.sql" as DSH
file "db/migration" as MIG
file "README.md / README.en.md" as DOC

EXTRACT --> SCH
EXTRACT --> DSH
EXTRACT --> MIG
EXTRACT --> DIFF
DIFF --> CHECK
DIFF --> DOC : 校验声明值=实际值
CHECK --> DIFF
@enduml
```

- **职责划分**：
  - 提取器：只做"表"对象的解析与规范化（范围明确为表，不含视图/索引），忽略大小写、`IF NOT EXISTS`、反引号差异。
  - 差异器：输出"仅左有 / 仅右有"两个列表与结构漂移清单，差异数=0 即通过。
  - 校验入口：可被开发者手工调用，也可挂到提交/构建钩子。
- **配置项**：校验范围（默认 `schema.sql` vs `dsh_java.sql`，附加 `db/migration` 覆盖性检查）、表名规范化策略（默认忽略大小写）。

### 2.1.3 实现设计文档

#### （1）变更点清单（文件级）

**变更点 A：`dsh-java-app/src/main/resources/schema.sql`（主要变更，唯一需要新增 DDL 的文件）**

在文件末尾（现有协作事件块之后）追加 11 张表的建表块，来源与写法口径如下：

| # | 新增表 | 来源迁移脚本 | schema.sql 采用写法要点 | 兼容性处理 |
|---|--------|--------------|--------------------------|------------|
| 1 | `digital_human_endpoint` | `V20260922__digital_human_endpoint.sql` | 字符串主键 `id`；`INDEX idx_dhe_digital_human_id`、`INDEX idx_dhe_health_state` | 去 `ENGINE/CHARSET`；`TIMESTAMP(3)`；`TEXT` 承载 `agent_card` |
| 2 | `workspace` | `V20261011__workspace.sql` | 主键 `workspace_id`；`created_at` 统一为 `TIMESTAMP(3)` | 精度由 `TIMESTAMP` 提升为 `TIMESTAMP(3)` |
| 3 | `session_workspace` | `V20261011__workspace.sql` | 自增主键；`INDEX idx_session_workspace (workspace_id, session_id)` | 内联 `INDEX` 已属兼容子集 |
| 4 | `checkpoint` | `V20261011__checkpoint.sql` | 自增主键；`INDEX idx_checkpoint_session (session_id, step_index)` | `TIMESTAMP(3)` 统一 |
| 5 | `message_feedback` | `V20261011__message_feedback.sql` | 自增主键；`UNIQUE (message_id)` | 内联 `UNIQUE INDEX` 改写为 `UNIQUE (...)`（与现有 `harness_session_event_log` 一致，规避 H2 内联唯一索引风险） |
| 6 | `slash_command` | `V20261011__slash_command.sql` | 主键 `name`；`disabled BOOLEAN NOT NULL DEFAULT FALSE` | `tinyint(1)`→`BOOLEAN`；`DEFAULT CURRENT_TIMESTAMP` 两库均支持 |
| 7 | `spill_ref` | `V20261011__spill_ref.sql` | 主键 `ref_id`；`content LONGTEXT` | `LONGTEXT` 已在现有 schema 使用，兼容 |
| 8 | `anonymous_user_id` | `V20261011__anonymous_user_id.sql` | 自增主键；`fingerprint VARCHAR(255) NOT NULL` + `UNIQUE (fingerprint)` + `INDEX idx_anonymous_fingerprint` | 唯一约束与索引分离书写 |
| 9 | `agent_team` | `V20261012__agent_team.sql` | 主键 `team_id`；**列名裁定为 `leader`**（规避 `LEAD` 保留字） | 需与 `dsh_java.sql` 同步（见变更点 B） |
| 10 | `team_task` | `V20261012__agent_team.sql` | 主键 `task_id`；`INDEX idx_team_task_team (team_id)` | `TIMESTAMP(3)` 统一 |
| 11 | `team_message` | `V20261012__agent_team.sql` | 自增主键；`INDEX idx_team_message_team (team_id)` | `TIMESTAMP(3)` 统一 |

统一写法约束（全部 11 张）：
- 语句均以 `CREATE TABLE IF NOT EXISTS` 起始；
- 均携带表级 `COMMENT='...'` 与列级中文 `COMMENT '...'`（对齐 `dsh_java.sql` 与迁移脚本的注释，满足 spec 6.2.4）；
- 不引入 `ENGINE`、`DEFAULT CHARSET`、`COLLATE`、`SET NAMES`；
- 不新增任何种子数据 `INSERT`（本次 11 张表无种子需求）。

**变更点 B：`docs/dev-ops/mysql/sql/dsh_java.sql`（最小同义修订，条件性）**

仅当用户确认"处理结构漂移"时执行，且**禁止删表**：
- `agent_team.lead` → 统一为 `leader`（与迁移脚本、schema.sql 一致），同步更新该表的注释块；
- 其余表保持转储风格不变（`ENGINE=InnoDB`、`utf8mb4_0900_ai_ci`、`DROP TABLE IF EXISTS` 保留）。

> 若用户选择"本次只对齐表集合、不对齐列结构"，则变更点 B 降级为"仅登记漂移清单、暂不修改"，`schema.sql` 新增块按迁移脚本原样落 `leader`，并在文档中显式记录两者的差异与风险。

**变更点 C：`README.md` 与 `README.en.md`（文档修正）**

详见表数表述修正方案（2.5）。

**变更点 D（可选，推荐）：新增校验脚本 `scripts/check-sql-parity.sh` + 可选 CI 钩子**

详见 2.4。

**不在变更范围**：Java 代码、MyBatis 映射、`SchemaMigrationRunner`、`db/migration` 内容、`application*.yml`、表命名。

#### （2）对齐方向决策（基线裁定）

| 决策项 | 选项 | 采纳 | 理由 |
|--------|------|------|------|
| 目标基线 | 30 张全集 vs 19 张 | **30 张全集** | 生效脚本缺表会导致运行期 `table doesn't exist`；削减转储会破坏开发环境一致性（spec 5.1.3/5.1.4） |
| 变更载体 | 改 `schema.sql` vs 改 `dsh_java.sql` | **改 `schema.sql`（补齐）** | `schema.sql` 是启动生效脚本，是缺表风险的直接来源；`dsh_java.sql` 为已完整基线 |
| 迁移目录 | 是否需变更 | **不变更** | 迁移目录已是 30 张权威来源之一；无迁移框架执行它，无需新增脚本 |
| 迁移框架 | 引入 Flyway vs 维持 `sql.init` | **维持 `sql.init`** | spec 1.4.4 明确禁止引入新迁移框架，避免范围蔓延 |
| 结构漂移 | 处理 vs 仅对齐集合 | **推荐处理（用户待确认）** | `LEAD` 保留字在双库下有解析风险，且属 spec 5.1.3 异常场景 2 |

#### （3）幂等性设计（对应验收 4.2.1 / 5.2.1）

1. **建表层**：全部 `CREATE TABLE IF NOT EXISTS` → 重复执行不报错、不清表、不改已存在表结构。
2. **种子数据层**：本次不新增 `INSERT`；既有种子沿用 `WHERE NOT EXISTS` / `INSERT IGNORE` 幂等写法。
3. **与启动兜底的关系**：`SchemaMigrationRunner` 的 `token_snapshot` 兜底建表在本次后与 `schema.sql` 重复但同构，`IF NOT EXISTS` 保证不冲突（幂等叠加安全）。
4. **`dsh_java.sql`**：保留其 `DROP TABLE IF EXISTS` 转储风格（spec 5.2.3 允许），该文件非启动生效脚本，幂等要求不适用于它。

#### （4）MySQL 8 与 H2 双库兼容实现细节

| 兼容维度 | MySQL 8 支持 | H2(MODE=MySQL) | schema.sql 采用写法 |
|----------|--------------|----------------|---------------------|
| 字符集/排序规则 | `utf8mb4_0900_ai_ci` | **不支持** | 全部省略，不出现 `CHARSET/COLLATE` |
| 存储引擎 | `ENGINE=InnoDB` | **不支持** | 全部省略 `ENGINE` |
| 客户端指令 | `SET NAMES utf8mb4` | **不支持** | 不在 `schema.sql` 出现（仅保留在 `dsh_java.sql`） |
| `ENUM` 类型 | 支持 | 兼容性弱 | **不使用**，一律以 `VARCHAR(n)` + 业务枚举承载（现状即如此） |
| `JSON` 类型 | 支持 | 兼容性弱 | **不使用**，以 `TEXT`/`LONGTEXT` 承载 JSON 文本（现状即如此） |
| 布尔 | `BOOLEAN≡TINYINT(1)` | `BOOLEAN` | 统一 `BOOLEAN NOT NULL DEFAULT FALSE` |
| 时间精度 | `TIMESTAMP(3)` | 支持 | 统一 `TIMESTAMP(3)`；默认值用 `DEFAULT CURRENT_TIMESTAMP` |
| 自增 | `AUTO_INCREMENT` | 支持 | 沿用 `BIGINT AUTO_INCREMENT` |
| 内联索引 | `INDEX/KEY (...)` | 现有先例可用 | 沿用内联 `INDEX idx_x (...)` |
| 内联唯一索引 | `UNIQUE INDEX uk_x (...)` | 有解析风险 | 改写为 `UNIQUE (...)`（与现有写法一致） |
| 表/列注释 | `COMMENT` | 支持 | 保留 `COMMENT='...'` 与列注释 |
| 标识符反引号 | 支持 | 支持 | `schema.sql` 不加反引号（现有风格），避免与 H2 大小写策略纠缠 |
| 保留字 | `LEAD` 等为保留字 | 同为保留字 | 规避：`agent_team` 列名用 `leader` |

> 上面每一条"不采用"均对应 spec 4.5.1 的兼容性禁令，且与现有 19 张表的既有写法完全一致（有先例可循，非新引入风险）。

## 2.2 接口设计

> 本项目的"接口"即**脚本契约**：`schema.sql` 对启动机制暴露的建表契约、三份脚本对校验器暴露的表名契约。

### 2.2.1 总体设计

接口（契约）分类与稳定性：

| 契约 | 提供方 | 消费方 | 稳定性 |
|------|--------|--------|--------|
| 建表契约：`CREATE TABLE IF NOT EXISTS <table>(...)` | `schema.sql` | Spring sql.init → MySQL/H2 | 稳定 |
| 表名集合契约：表集合 = 30 张 | 三份 SQL 脚本 | 校验器 | 稳定 |
| 转储契约：可独立建库+建表 | `dsh_java.sql` | DBA | 稳定 |
| 文档契约：声明的表数量 = 实际值 | `README*.md` | 校验器 / 读者 | 稳定 |

**接口命名与业务语言一致**：新增表名沿用业务语义命名（如 `workspace`、`team_message`、`digital_human_endpoint`），不引入 `SYS_`/`GWY_` 等新前缀（spec 1.4.3、6.2.5 明确本次禁止改名）。

**变更策略**：`schema.sql` 只做"追加式"变更（新增表块），不改变已存在的 19 张表定义，保证向后兼容（spec 4.5.2）；接口版本以"表集合快照"形式在文档中留痕（spec 4.4.3）。

### 2.2.2 接口清单（新增表的字段级契约）

> 以下为设计级契约（列/类型/约束/注释），用于指导实现；实现时按 2.1.3 的兼容子集落写。类型 `TS3` 表示 `TIMESTAMP(3)`，`AI` 表示 `AUTO_INCREMENT`。

**(A) 会话与协作基础设施**

`digital_human_endpoint`（来源 `V20260922`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| id | VARCHAR(128) | PK | 主键ID |
| digital_human_id | VARCHAR(128) | NOT NULL | 数字人ID |
| endpoint_type | VARCHAR(64) | NOT NULL | 端点类型 |
| base_url | VARCHAR(512) | NULL | 服务端点基地址 |
| credential_ref | VARCHAR(128) | NULL | 凭据引用（仅存引用不存明文） |
| protocol_version | VARCHAR(32) | NULL | 协议版本 |
| agent_card | TEXT | NULL | Agent Card 内容（JSON） |
| health_state | VARCHAR(32) | NOT NULL | 健康状态 |
| last_checked_at | TS3 | NULL | 最近健康检查时间 |
| latency_ms | INT | NULL | 最近健康检查延迟（毫秒） |

索引：`idx_dhe_digital_human_id(digital_human_id)`、`idx_dhe_health_state(health_state)`。

`workspace`（来源 `V20261011__workspace`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| workspace_id | VARCHAR(64) | PK | 工作空间ID（主键） |
| root_path | VARCHAR(1024) | NOT NULL | 工作空间根目录路径 |
| created_at | TS3 | NOT NULL | 创建时间 |

`session_workspace`（来源 `V20261011__workspace`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| id | BIGINT AI | PK | 主键ID |
| workspace_id | VARCHAR(64) | NOT NULL | 工作空间ID |
| session_id | VARCHAR(64) | NOT NULL | 会话ID |

索引：`idx_session_workspace(workspace_id, session_id)`。

`checkpoint`（来源 `V20261011__checkpoint`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| id | BIGINT AI | PK | 主键ID |
| session_id | VARCHAR(64) | NOT NULL | 会话ID |
| step_index | BIGINT | NOT NULL | 会话步次索引 |
| reason | VARCHAR(64) | NOT NULL | 检查点原因 |
| context_snapshot_json | TEXT | NULL | 上下文快照 JSON |
| created_at | TS3 | NOT NULL | 创建时间 |

索引：`idx_checkpoint_session(session_id, step_index)`。

`spill_ref`（来源 `V20261011__spill_ref`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| ref_id | VARCHAR(64) | PK | 溢出引用ID（主键） |
| content | LONGTEXT | NULL | 溢出的完整内容 |
| created_at | TS3 | NOT NULL | 创建时间 |

**(B) 匿名身份与消息反馈**

`anonymous_user_id`（来源 `V20261011__anonymous_user_id`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| id | BIGINT AI | PK | 主键ID |
| fingerprint | VARCHAR(255) | NOT NULL, UNIQUE | 客户端指纹（唯一） |
| anonymous_id | VARCHAR(128) | NOT NULL | 匿名标识 |
| created_at | TS3 | NOT NULL, DEFAULT CURRENT_TIMESTAMP | 创建时间 |

索引：`idx_anonymous_fingerprint(fingerprint)`；唯一约束 `UNIQUE(fingerprint)`。

`message_feedback`（来源 `V20261011__message_feedback`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| id | BIGINT AI | PK | 主键ID |
| message_id | VARCHAR(64) | NOT NULL, UNIQUE | 消息ID（唯一） |
| rating | INT | NULL | 用户评分 |
| note | TEXT | NULL | 用户备注 |
| created_at | TS3 | NOT NULL | 创建时间 |
| updated_at | TS3 | NOT NULL | 更新时间 |

唯一约束：`UNIQUE(message_id)`。

**(C) Slash 命令与数字人端点**

`slash_command`（来源 `V20261011__slash_command`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| name | VARCHAR(128) | PK | 命令名称（主键，不含前导斜杠） |
| description | VARCHAR(512) | NOT NULL, DEFAULT '' | 命令描述 |
| disabled | BOOLEAN | NOT NULL, DEFAULT FALSE | 是否禁用 |
| created_at | TS3 | NOT NULL, DEFAULT CURRENT_TIMESTAMP | 创建时间 |
| updated_at | TS3 | NOT NULL, DEFAULT CURRENT_TIMESTAMP | 更新时间 |

**(D) 多代理团队**

`agent_team`（来源 `V20261012__agent_team`）— 列名裁定为 `leader`

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| team_id | VARCHAR(64) | PK | 团队ID（主键） |
| leader | VARCHAR(128) | NOT NULL | Leader 代理名称 |
| teammates_json | TEXT | NULL | 团队成员花名册 JSON |
| message_strategy | VARCHAR(32) | NOT NULL | 团队消息投递策略 |
| created_at | TS3 | NOT NULL | 创建时间 |

`team_task`（来源 `V20261012__agent_team`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| task_id | VARCHAR(64) | PK | 任务ID（主键） |
| team_id | VARCHAR(64) | NOT NULL | 所属团队ID |
| title | VARCHAR(255) | NOT NULL | 任务标题 |
| status | VARCHAR(32) | NOT NULL | 任务状态 |
| assignee | VARCHAR(128) | NULL | 任务指派代理名称 |
| created_at | TS3 | NOT NULL | 创建时间 |

索引：`idx_team_task_team(team_id)`。

`team_message`（来源 `V20261012__agent_team`）

| 列 | 类型 | 约束 | 注释 |
|----|------|------|------|
| id | BIGINT AI | PK | 主键ID |
| team_id | VARCHAR(64) | NOT NULL | 所属团队ID |
| from_agent | VARCHAR(128) | NOT NULL | 发送方代理名称 |
| to_agent | VARCHAR(128) | NOT NULL | 接收方代理名称 |
| content | TEXT | NULL | 消息内容 |
| created_at | TS3 | NOT NULL | 创建时间 |

索引：`idx_team_message_team(team_id)`。

**前置/后置条件**：调用者（Spring sql.init）须在库可连接后触发；执行后系统状态为"30 张表齐备，已有数据不变"。
**异常映射**：既有库中已存在同名表 → `IF NOT EXISTS` 静默跳过（非异常）；H2 解析失败 → 视为阻断缺陷，回退到兼容子集写法。

## 2.3 数据模型

### 2.3.1 设计目标

1. **业务场景**：支撑应用启动即建全 30 张表，覆盖会话/协作/团队/反馈等模块，消除运行期缺表。
2. **兼容目标**：`schema.sql` 单份文件同时服务 MySQL 8 与 H2(MODE=MySQL)。
3. **扩展性**：表集合以"追加式"演进，新增模块只追加建表块，不改既有表。
4. **与存量数据兼容**：全部 `IF NOT EXISTS`，存量已入库数据不删除、不改写（spec 4.5.3）。
5. **单一事实来源**：以"三份脚本表集合 + 迁移目录"为结构事实来源，`SchemaMigrationRunner` 仅作演进兜底，不作为表集合权威。

### 2.3.2 模型实现

核心领域对象关系（仅表对象与关联语义，不含技术字段细节）：

```plantuml
@startuml
skinparam classAttributeIconSize 0

class workspace {
  workspace_id
  root_path
  created_at
}
class session_workspace {
  id
  workspace_id
  session_id
}
class checkpoint {
  id
  session_id
  step_index
  reason
}
class spill_ref {
  ref_id
  content
}
class anonymous_user_id {
  id
  fingerprint
  anonymous_id
}
class message_feedback {
  id
  message_id
  rating
}
class slash_command {
  name
  disabled
}
class digital_human {
  id
  display_name
}
class digital_human_endpoint {
  id
  digital_human_id
  health_state
}
class agent_team {
  team_id
  leader
}
class team_task {
  task_id
  team_id
}
class team_message {
  id
  team_id
}

workspace "1" -- "0..*" session_workspace : 关联会话
session_workspace "0..*" -- "1" harness_session : 引用(仅标识)
digital_human "1" -- "0..*" digital_human_endpoint : 端点
agent_team "1" -- "0..*" team_task : 任务板
agent_team "1" -- "0..*" team_message : 消息流
@enduml
```

- **关系多重性**：`workspace 1 — 0..* session_workspace`；`digital_human 1 — 0..* digital_human_endpoint`；`agent_team 1 — 0..* team_task / team_message`。
- **对象创建/销毁**：由业务代码在运行期创建；脚本层只负责建表，不管理生命周期（无 `DROP`/`TRUNCATE`）。
- **持久化策略**：单库单表，无分区、无外键约束（现状即为"逻辑外键"，脚本层不引入 `FOREIGN KEY`，避免 H2/MySQL 差异与部署顺序约束）。
- **技术字段**：`id`/`created_at`/`updated_at` 属于存储实现，不在领域语义图中强调，但契约表（2.2.2）已明确其类型与约束。

## 2.4 对齐策略：如何保证三处口径长期一致

**短期（本次）**：一次性补齐 11 张表并统一漂移项，使三方集合差=0。

**长期（防再漂移）**，采用"声明单一事实来源 + 机械化校验 + 流程约束"三层：

1. **单一事实来源声明**：在 `README.md` 持久化模型章节明确——"表结构事实来源为 `db/migration/*.sql` 与 `schema.sql` 的并集；`schema.sql` 是启动生效脚本；`SchemaMigrationRunner` 仅做演进兜底，不定义表集合"。
2. **校验脚本（推荐新增 `scripts/check-sql-parity.sh`）**：
   - 接口：无参数运行，退出码 0=一致、1=有差异；
   - 输入：`schema.sql`、`dsh_java.sql`、`db/migration/*.sql`、`README*.md`；
   - 逻辑：提取 `CREATE TABLE [IF NOT EXISTS] <name>` → 规范化（小写、去反引号/修饰词）→ 计算集合差 → 附加校验"迁移目录 ⊆ 两脚本"与"文档声明值=实际值"；
   - 输出：三方表名数量 + 差异清单 + 结论。
3. **CI / 提交钩子（可选）**：仓库当前无 CI 配置（`scripts/` 下无校验脚本，仅打包脚本），建议：
   - 轻量方案：在 `scripts/` 增加校验脚本并在贡献说明中要求提交前执行；
   - 增强方案：在后续若引入 CI 时，将 `check-sql-parity.sh` 作为必过门禁。
   - 说明：本次不引入 Flyway，也不新增构建插件依赖，避免范围蔓延。

## 2.5 README 表数量表述修正方案

| 文件:行 | 现状 | 修正为 | 说明 |
|---------|------|--------|------|
| `README.md:204` | "它包含 12 张 Harness 表" | "它包含 30 张表（其中 `harness_*` 相关 12 张）" | dump 实际含 30 张 |
| `README.md:1186` | "`schema.sql` 当前初始化的主要表（共 12 张）" | "共 30 张"，并将表清单补全为 30 张 | 对齐后 schema.sql=30 |
| `README.en.md:196` | "contains 12 Harness tables" | "contains 30 tables (12 `harness_*` related)" | 与中文版一致 |
| `README.en.md:1178` | "12 in total" | "30 in total" | 与中文版一致 |

同步补充：在持久化模型章节新增"表结构来源/维护约定"段落（对应 2.4 第 1 条），并说明 standalone 与默认 profile 共用 `schema.sql`。

## 2.6 验证方案

**自动校验（可复现，spec 5.3.1）**

1. **表集合差校验**：运行校验脚本，期望输出"仅 `schema.sql` 有=0 且 仅 `dsh_java.sql` 有=0"，即差异表数量=0。
2. **迁移目录覆盖校验**：`db/migration` 表集合 ⊆ 两脚本表集合。
3. **文档一致性校验**：`README*.md` 声明值 = 校验得到的实际值（30）。
4. **幂等校验**：对同一库连续执行 `schema.sql` 两次，期望无错误、表数量不变、数据不变。
5. **双库执行校验**：分别在 MySQL 8 与 H2(MODE=MySQL) 上执行 `schema.sql`，期望均成功建表（standalone profile 启动即验证 H2 路径）。
6. **禁止项扫描**：`schema.sql` 中不得出现 `DROP`/`TRUNCATE`、`ENGINE`、`CHARSET`、`COLLATE`、`SET NAMES`。

**手工核对**

- 应用以 standalone profile 启动（H2）与默认 profile 启动（MySQL）各一次，确认无缺表异常；
- `SHOW TABLES` / H2 元数据查询确认表数量为 30。

**期望结论模板**：`schema.sql=30, dsh_java.sql=30, db/migration=30, 仅左有=0, 仅右有=0, 文档声明=30 → PASS`。

## 2.7 风险与回滚

| # | 风险 | 影响 | 缓解措施 | 回滚 |
|---|------|------|----------|------|
| R1 | H2 不解析某新增语法（如内联 `UNIQUE INDEX`） | standalone 启动失败 | 采用兼容子集：唯一约束改写 `UNIQUE (...)`；新增前以 H2 启动验证 | 移除该表块或改写语法后重跑（`IF NOT EXISTS` 已建表不受影响） |
| R2 | `agent_team` 列名漂移裁定引发代码不一致 | 若 DAO/PO 用 `lead` 则列名改 `leader` 后查询失败 | 本次**不改业务代码**，需先静态核对 DAO/PO 实际列名再裁定；不确定则暂不处理漂移，仅记录 | 保持 `dsh_java.sql` 原 `lead` 不动，`schema.sql` 亦按 `lead` + 反引号兜底（若 H2 兼容） |
| R3 | 时间精度统一为 `TIMESTAMP(3)` 与既有库结构不一致 | 新库与旧库列精度不同 | `IF NOT EXISTS` 不改已有表；仅在新建库生效，且与既有 19 张表口径一致 | 无需回滚（对已有库无副作用） |
| R4 | 新增表块位置/注释破坏既有解析 | 启动失败 | 追加在文件末尾、沿用现有分区注释风格；改动后立即跑幂等+双库校验 | 按版本回退 `schema.sql` 本次变更 |
| R5 | README 修正引入声明值与实际不符 | 文档再次失真 | 由校验脚本第 3 条自动核对 | 回退文档修改 |
| R6 | 漂移未处理导致"对齐不彻底" | 集合一致但列不一致 | 在校验输出中纳入"结构漂移清单"，显式登记为已知差异 | 不阻塞本次表集合对齐验收 |

**回滚粒度**：本次变更文件独立（`schema.sql`、可选 `dsh_java.sql`、`README*.md`、可选 `scripts/check-sql-parity.sh`），可逐文件回退，互不牵连；且对既有数据库无破坏性操作，无需数据级回滚。

## 2.8 待用户确认项（承接 spec 第 7 章）

1. **对齐方向**：确认"以 30 张全集为准、补齐 `schema.sql`"（本设计默认采纳）。
2. **结构对齐深度**：本次是仅对齐"表集合/数量"，还是同时处理 `agent_team.lead/leader`、时间精度等结构漂移？（本设计推荐一并处理漂移，但标注为条件项。）
3. **文档范围**：确认将 `README.md` + `README.en.md` 的"12 张"表述一并修正。
4. **迁移目录**：确认 `db/migration` 保持不变（本设计结论：无需变更）。
5. **校验脚本**：是否新增 `scripts/check-sql-parity.sh` 并纳入提交约定（本设计推荐新增）。