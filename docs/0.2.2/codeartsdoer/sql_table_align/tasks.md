---
feature: sql_table_align
version: 0.1.0
spec: .codeartsdoer/specs/sql_table_align/spec.md
design: .codeartsdoer/specs/sql_table_align/design.md
archive_dir: .codeartsdoer/specs/sql_table_align/
scope: SQL 脚本表集合一致性治理（仅治理 SQL 与配套文档）
tech_stack: Java 17 / Spring Boot / Maven / MySQL 8 / H2(MODE=MySQL)
constraint: 不修改业务 Java 代码、不重命名表、不引入 Flyway、不连库写数
status: 待评审
total_tasks: 29
total_groups: 4
---

# SQL 脚本表结构对齐（schema.sql 补齐至 30 张）编码任务清单

> 对应需求规格：`spec.md` | 对应技术设计：`design.md`
> 归档目录：`.codeartsdoer/specs/sql_table_align/`
> 核心目标：以 30 张全集为唯一目标基线，补齐 `dsh-java-app/src/main/resources/schema.sql` 缺失的 11 张表，使三方（`schema.sql` / `dsh_java.sql` / `db/migration`）表集合差异=0，并同步修正文档表述。
> 关键约束： **不修改任何业务 Java 代码（含 `SchemaMigrationRunner.java`）、不重命名现有表、不引入 Flyway/Liquibase、不连库写数**；`schema.sql` 必须兼容 MySQL 8 与 H2 (MODE=MySQL) 且幂等。

## 任务统计

| 统计项 | 值 |
|--------|----|
| 任务总数 | 29 |
| 分组数 | 4（G1 schema.sql 补齐 / G2 README 修正 / G3 校验脚本（可选）/ G4 验证） |
| 必做任务 | 25（G1 全 14 项 + G2 全 5 项 + G4 全 6 项） |
| 可选任务 | 4（T3.1~T3.3 + T1.14 条件项） |
| 涉及文件数 | 5（`schema.sql`、`README.md`、`README.en.md`、可选 `scripts/check-sql-parity.sh`、条件项 `dsh_java.sql`） |
| 需求覆盖 | spec 5.1/5.2/5.3/5.4、6.1（30 张表清单）、6.2 全部覆盖 |

---

## 1. G1：补齐 schema.sql 至 30 张表

> 本组为**核心变更组**，向生效脚本追加 11 张表的 `CREATE TABLE IF NOT EXISTS`，按来源迁移脚本分 3 批落写。
> 统一落写口径（11 张全部适用）：`IF NOT EXISTS` 起始；表级 `COMMENT='...'` + 列级中文注释；统一 `TIMESTAMP(3)`；布尔用 `BOOLEAN NOT NULL DEFAULT FALSE`；内联唯一约束改写为 `UNIQUE (...)`；不出现 `ENGINE/CHARSET/COLLATE/SET NAMES`；不使用 `ENUM/JSON`；无 `DROP/TRUNCATE`；不新增种子 `INSERT`；追加在文件末尾、沿用现有 `── xxx ──` 分区注释风格。
> 依赖：无（首个任务组）。

| 编号 | 任务描述 | 涉及文件 | 验收标准 | 依赖 | 状态 |
|------|----------|----------|----------|------|------|
| T1.1 | 追加第 1 批表块：`digital_human_endpoint`（字符串主键 `id`，`agent_card TEXT`，`latency_ms INT`，含 `idx_dhe_digital_human_id`、`idx_dhe_health_state` 两索引） | `dsh-java-app/src/main/resources/schema.sql` | 表块以 `CREATE TABLE IF NOT EXISTS digital_human_endpoint` 起始，含 2 索引与表/列注释，无 `ENGINE/CHARSET/COLLATE` | 无 | [x] |
| T1.2 | 追加第 1 批表块：`workspace`（主键 `workspace_id VARCHAR(64)`，`root_path VARCHAR(1024)`，`created_at TIMESTAMP(3)`） | `dsh-java-app/src/main/resources/schema.sql` | 表名与主键正确；`created_at` 为 `TIMESTAMP(3) NOT NULL` | 无 | [x] |
| T1.3 | 追加第 1 批表块：`session_workspace`（自增主键 `id`，`workspace_id`/`session_id` 均 NOT NULL，含 `idx_session_workspace (workspace_id, session_id)`） | `dsh-java-app/src/main/resources/schema.sql` | 含复合索引；两列均 NOT NULL；幂等写法 | 无 | [x] |
| T1.4 | 追加第 1 批表块：`checkpoint`（自增主键 `id`，`session_id`/`step_index`/`reason`/`created_at`，含 `idx_checkpoint_session (session_id, step_index)`；`context_snapshot_json TEXT`） | `dsh-java-app/src/main/resources/schema.sql` | 索引存在；`reason VARCHAR(64)`；`TIMESTAMP(3)` 统一 | 无 | [x] |
| T1.5 | 追加第 1 批表块：`spill_ref`（主键 `ref_id VARCHAR(64)`，`content LONGTEXT`，`created_at TIMESTAMP(3)`） | `dsh-java-app/src/main/resources/schema.sql` | 主键为 `ref_id`；`content` 使用 `LONGTEXT` | 无 | [x] |
| T1.6 | 追加第 2 批表块：`anonymous_user_id`（自增主键 `id`，`fingerprint VARCHAR(255) NOT NULL`，`UNIQUE (fingerprint)`，`INDEX idx_anonymous_fingerprint (fingerprint)`，`anonymous_id VARCHAR(128)`） | `dsh-java-app/src/main/resources/schema.sql` | 唯一约束写作 `UNIQUE (fingerprint)`（非 `UNIQUE INDEX`）；索引与唯一约束分离书写 | T1.1~T1.5 | [x] |
| T1.7 | 追加第 2 批表块：`message_feedback`（自增主键 `id`，`message_id VARCHAR(64)` 唯一，`rating INT`，`note TEXT`，`created_at`/`updated_at` 均 `TIMESTAMP(3)`） | `dsh-java-app/src/main/resources/schema.sql` | 唯一约束为 `UNIQUE (message_id)`；两时间列均 `TIMESTAMP(3) NOT NULL` | T1.1~T1.5 | [x] |
| T1.8 | 追加第 2 批表块：`slash_command`（主键 `name VARCHAR(128)`，`description VARCHAR(512) DEFAULT ''`，`disabled BOOLEAN NOT NULL DEFAULT FALSE`，`created_at`/`updated_at` 默认 `CURRENT_TIMESTAMP`） | `dsh-java-app/src/main/resources/schema.sql` | `disabled` 为 `BOOLEAN NOT NULL DEFAULT FALSE`（非 `tinyint(1)`）；时间列 `TIMESTAMP(3)` | T1.1~T1.5 | [x] |
| T1.9 | 追加第 3 批表块：`agent_team`（主键 `team_id VARCHAR(64)`，**列名裁定为 `leader`** 规避 `LEAD` 保留字，`teammates_json TEXT`，`message_strategy VARCHAR(32)`，`created_at TIMESTAMP(3)`） | `dsh-java-app/src/main/resources/schema.sql` | 列名为 `leader`（非 `lead`）；主键 `team_id` | T1.1~T1.8 | [x] |
| T1.10 | 追加第 3 批表块：`team_task`（主键 `task_id VARCHAR(64)`，`team_id`/`title`/`status`，`assignee VARCHAR(128)`，含 `idx_team_task_team (team_id)`） | `dsh-java-app/src/main/resources/schema.sql` | 索引 `idx_team_task_team` 存在；`TIMESTAMP(3)` 统一 | T1.1~T1.8 | [x] |
| T1.11 | 追加第 3 批表块：`team_message`（自增主键 `id`，`team_id`/`from_agent`/`to_agent`/`content TEXT`，含 `idx_team_message_team (team_id)`） | `dsh-java-app/src/main/resources/schema.sql` | 索引 `idx_team_message_team` 存在；`IF NOT EXISTS` 起始 | T1.1~T1.8 | [x] |
| T1.12 | 新增块统一写法自检：对 11 张新增表逐条核对兼容性约束（`IF NOT EXISTS`、无 `ENGINE/CHARSET/COLLATE/SET NAMES`、无 `ENUM/JSON`、无 `DROP/TRUNCATE`、`TIMESTAMP(3)`、`UNIQUE (...)` 写法、含表级与列级注释） | `dsh-java-app/src/main/resources/schema.sql` | 逐项核对全部通过；产出自检结论（11/11 合规） | T1.1~T1.11 | [x] |
| T1.13 | 确认既有 19 张表定义零改动（仅"追加式"变更，未修改任何既有表/列/索引/种子） | `dsh-java-app/src/main/resources/schema.sql` | 与改动前版本对比，既有 19 张表相关行无 diff（新增块之外无变更） | T1.1~T1.11 | [x] |
| T1.14 | **（条件项，需用户确认后执行）** 同步 `dsh_java.sql` 中 `agent_team.lead` 列名为 `leader` 并更新其注释块；若用户选择"仅对齐集合"，则本项降级为登记漂移清单、不改文件 | `docs/dev-ops/mysql/sql/dsh_java.sql` | 若执行：仅改该列名与注释，其余转储风格（`ENGINE=InnoDB`/`DROP TABLE IF EXISTS`）保持不变，禁止删表；若降级：文档中显式记录 `lead`/`leader` 差异与风险 | T1.9 + 用户确认 | [x] |

---

## 2. G2：README 表数量与来源声明修正

> 将文档中失真的"12 张"表述回写为事实口径（30 张），并声明表结构单一事实来源/维护约定。
> 依赖：T1.13 完成后（表集合事实确定后）执行。

| 编号 | 任务描述 | 涉及文件 | 验收标准 | 依赖 | 状态 |
|------|----------|----------|----------|------|------|
| T2.1 | 修正 `README.md:204`（"包含 12 张 Harness 表"）为"包含 30 张表（其中 `harness_*` 相关 12 张）" | `README.md` | 该行表述为 30 张，且注明 12 张为 `harness_*` 子集 | T1.13 | [x] |
| T2.2 | 修正 `README.md:1186`（"`schema.sql` 当前初始化的主要表（共 12 张）"）为"共 30 张"，并将表清单补全为 30 张 | `README.md` | 表述为 30 张，表清单列出 30 张表名且与脚本一致 | T2.1 | [x] |
| T2.3 | 修正 `README.en.md:196`（"contains 12 Harness tables"）为"contains 30 tables (12 `harness_*` related)" | `README.en.md` | 与中文版口径一致 | T1.13 | [x] |
| T2.4 | 修正 `README.en.md:1178`（"12 in total"）为"30 in total" | `README.en.md` | 与中文版口径一致 | T2.3 | [x] |
| T2.5 | 在持久化模型章节新增"表结构来源 / 维护约定"段落：声明事实来源为 `db/migration/*.sql` 与 `schema.sql` 的并集、`schema.sql` 为启动生效脚本、`SchemaMigrationRunner` 仅为演进兜底不作表集合权威；说明 standalone 与默认 profile 共用 `schema.sql` | `README.md`、`README.en.md` | 两版文档均含来源声明段落，内容对应 | T2.2、T2.4 | [x] |

---

## 3. G3：一致性校验脚本（可选，推荐新增）

> 提供可复现的长期防漂移校验机制（spec 5.3.1、design 2.4）。不新增构建插件依赖、不引入 Flyway。
> 依赖：G1 完成后执行。

| 编号 | 任务描述 | 涉及文件 | 验收标准 | 依赖 | 状态 |
|------|----------|----------|----------|------|------|
| T3.1 | 新增 `scripts/check-sql-parity.sh`：无参运行；提取 `schema.sql`、`dsh_java.sql`、`db/migration/*.sql` 的 `CREATE TABLE [IF NOT EXISTS] <name>` 表名，规范化（小写、去反引号/修饰词）后计算集合差；附加校验"迁移目录 ⊆ 两脚本"与"README 声明值=实际值"；输出三方表数量+差异清单+结论；退出码 0=一致、1=有差异 | `scripts/check-sql-parity.sh` | 脚本存在、可运行；对当前仓库输出 `schema.sql=30, dsh_java.sql=30, db/migration=30, 仅左有=0, 仅右有=0`；无差异时退出码 0 | T1.13、T2.2 | [x] |
| T3.2 | 为校验脚本赋可执行权限并本地跑通：`chmod +x scripts/check-sql-parity.sh` 后执行，确认输出与退出码符合预期 | `scripts/check-sql-parity.sh` | `chmod +x` 生效；本地执行输出 PASS 且 `echo $?` 为 0 | T3.1 | [x] |
| T3.3 | **（可选）** 在贡献说明/README 中约定"提交前执行 `scripts/check-sql-parity.sh`"；不新增 CI 配置 | `README.md` | 文档含提交前校验约定描述 | T3.2 | [x] |

---

## 4. G4：验证与验收

> 覆盖 spec 4.2/5.2/5.3 的验收项，全部为可复现校验。依赖 G1（必需）与 G3（若采纳校验脚本）。

| 编号 | 任务描述 | 涉及文件 | 验收标准 | 依赖 | 状态 |
|------|----------|----------|----------|------|------|
| T4.1 | 表集合差异校验：运行校验脚本或等价文本解析，比对 `schema.sql` vs `dsh_java.sql` 表集合 | `schema.sql`、`dsh_java.sql`、`scripts/check-sql-parity.sh` | 输出"仅左有=0 且 仅右有=0"，三方表数均为 30 | G1、G3 | [x] |
| T4.2 | 迁移目录覆盖校验：`db/migration/*.sql`（11 脚本）表集合 ⊆ 两脚本表集合 | `db/migration/*.sql` | 迁移目录中出现过的每张表均能在两脚本中找到，差集为空 | T4.1 | [x] |
| T4.3 | 文档一致性校验：`README.md` / `README.en.md` 声明的表数量 = 实际值（30） | `README.md`、`README.en.md` | 两版文档声明值均为 30，与校验结果一致 | G2、T4.1 | [x] |
| T4.4 | 幂等重跑校验：对同一库连续执行 `schema.sql` 两次 | `schema.sql` | 两次执行均无错误、表数量不变为 30、既有数据不变 | T4.1 | [x] |
| T4.5 | 双库执行校验：分别在 MySQL 8 与 H2(MODE=MySQL) 上执行 `schema.sql` | `schema.sql` | 两库均成功建表 30 张；standalone profile 启动无缺表异常；默认 profile 启动无缺表异常 | T4.1 | [ ] |
| T4.6 | 禁止项扫描：扫描 `schema.sql` 不得出现 `DROP` / `TRUNCATE` / `ENGINE` / `CHARSET` / `COLLATE` / `SET NAMES` / `ENUM` / `JSON` | `schema.sql` | 扫描结果为零命中（除注释文字说明外无实际语句） | G1 | [x] |
| T4.7 | 存量 19 张表结构回归确认：抽查既有表（如 `harness_session`、`collaboration_room`、`token_snapshot`）在变更后定义与变更前一致 | `schema.sql` | 既有 19 张表定义无 diff，查询兼容性不受影响 | T4.5 | [x] |

---

## 5. 执行顺序与依赖

**推荐顺序（串行主线）：**

1. **G1（T1.1 → T1.11 → T1.12 → T1.13）**：先补齐 11 张表，再做统一写法自检与既有表零改动确认。批次顺序：第 1 批 `digital_human_endpoint`/`workspace`/`session_workspace`/`checkpoint`/`spill_ref`（T1.1~T1.5）→ 第 2 批 `anonymous_user_id`/`message_feedback`/`slash_command`（T1.6~T1.8）→ 第 3 批 `agent_team`/`team_task`/`team_message`（T1.9~T1.11）。
2. **T1.14（条件项）**：仅在用户确认"处理结构漂移"时执行，且需先静态核对 DAO/PO 实际列名（不改业务代码）；未确认则降级为登记漂移清单。
3. **G2（T2.1 → T2.5）**：表集合事实确定后修正中英文 README 并补来源声明。
4. **G3（可选，T3.1 → T3.3）**：新增校验脚本并跑通。
5. **G4（T4.1 → T4.7）**：端到端验证，其中 T4.1/T4.2 可用 G3 脚本自动完成，T4.4/T4.5 需双库执行，T4.6/T4.7 为静态与回归核查。

**并行可行性：** G1 与 G2 在文件层面互不冲突（不同文件），但 G2 依赖 T1.13 确定的事实值，故建议 G1 收尾后再做 G2。G3 依赖 G1、G2 完成后才能得到全绿结果。

**验证方式汇总：**

| 验证维度 | 方式 | 通过判定 |
|----------|------|----------|
| 表集合一致 | 运行 `scripts/check-sql-parity.sh` 或等价文本解析 | 三方均 30 张，仅左有=0、仅右有=0 |
| 覆盖性 | 迁移目录表集合 vs 两脚本 | 差集为空 |
| 文档一致 | README 声明值 vs 实际值 | 均为 30 |
| 幂等 | 连续执行两次 | 无错、表数不变、数据不变 |
| 双库兼容 | MySQL8 + H2(MODE=MySQL) 各执行一次 | 均成功建 30 张表 |
| 禁止项 | 静态扫描 | 零命中 |
| 回归 | 既有 19 表 diff | 无差异 |

**期望结论模板：** `schema.sql=30, dsh_java.sql=30, db/migration=30, 仅左有=0, 仅右有=0, 文档声明=30 → PASS`

## 6. 范围边界（禁止项）

- 不修改任何业务 Java 代码、MyBatis 映射、`SchemaMigrationRunner.java`、`application*.yml`。
- 不重命名任何现有表；不引入 `SYS_`/`GWY_` 等新前缀。
- 不引入 Flyway / Liquibase 或任何新迁移框架、构建插件依赖。
- 不执行任何数据库写入/导入操作，不连库改真实数据。
- `db/migration` 内容保持不变（仅作为只读校验来源）。
- `schema.sql` 中禁止 `DROP` / `TRUNCATE`；`dsh_java.sql` 保留其转储风格但禁止删表。