# DeepSeek Harness Java 参考源 0.3.0-rc.4 对齐任务清单

> 覆盖：上游 `dsh-v0.2.3-alpha.4`（da0d984253）→ `dsh-v0.3.0-rc.4`（9e7a095561），1193 提交 / 899 非合并提交
> 参考：`design.md`、`spec.md` ｜ 完成状态：已完成（2026-12-23 全量回归通过）
> 前置：参考工程 `linlants/deepseek-harness` 已快进至 0.3.0-rc.4；产品版本已按 2026-12-23 决策六仓统一升至 0.3.0（见 §8）

## 1. 上游同步与适用性筛分
- [x] 参考工程快进至 `dsh-v0.3.0-rc.4`（9e7a095561），tags 补齐 `dsh-v0.3.0-alpha.1` / `rc.1` / `rc.2` / `rc.3` / `rc.4`
- [x] 提交类型与目录分布筛分（fix 289 / feat 153 / test 100 / docs 98 / refactor 92；热点为 CUA、exec-host、客户端 UI、账号导入、IM）
- [x] 采纳 4 项；上游已移除/已满足 12 项记录结论；排除 7 类口径落 `design.md` §3/§4

## 2. Session fork 仅基于已存储事件
- [x] 新增 `SessionForkError`（`INVALID_BOUNDARY`、`SESSION_FORK_PREFIX_NOT_PERSISTED`、`SESSION_FORK_PREFIX_MISMATCH`）
- [x] `SessionForkService` inclusive seq 重载收紧为“截点必须是父会话已存储事件”，越界/负数/空父/不在存储集合的 seq 一律拒绝且不落盘
- [x] `SessionForkService` 显式前缀重载增加父已存储前缀校验（数量、seq 从 0 连续、逐条相等），校验先于 `createSession`
- [x] `SessionForkServiceTest` 更新为 10 个用例：已存储截点、越界、崩溃补写事件、负数/空父、前缀超长、内容不匹配、非 0 连续、空白 ID 前置拒绝、持久化顺序

## 3. 阻塞式用户提问超时
- [x] 新增 `UserQuestionError`（`BAD_TIMEOUT`、`ASK_TIMED_OUT`）；`UserQuestionRequest` 增加可选 `timeoutMs` 并保留两参构造
- [x] `InMemoryUserQuestionGateway`：时长校验（1..2147483647）、到期 `ASK_TIMED_OUT` 并移除待回答项、迟到回答拒绝、`holdTimeout` 永久取消超时、`watchTimeout` 返回剩余/持有状态、元信息记录 `timeoutMs` 与截止时间
- [x] `AskUserTool` 将 `UserQuestionError` 的错误码直接映射为工具失败码（`ASK_TIMED_OUT` / `BAD_TIMEOUT`），Schema 不变
- [x] 新增 `InMemoryUserQuestionGatewayTest` 5 个用例：非法时长、到期与迟到拒绝、hold 后持续等待并接受回答、显式时长与观察、未知请求

## 4. PTC `disableNodeApi`
- [x] `PtcSecurityPolicy` 增加 `disableNodeApi`（默认 false）、保留三参构造、新增 `defaultsWithNodeApiDisabled()`
- [x] `PtcSecurityValidator` 在 `disableNodeApi=true` 时额外拒绝 `require`/`import`/`process`/`globalThis`/`WebAssembly`/`eval`/`Function`
- [x] `PtcSecurityValidatorTest` 补充 2 个用例（Node 表面拒绝 + console/定时器放行；默认策略不变），共 18 个

## 5. 多步工具执行进度更新提示
- [x] `ScopedSystemPromptAssembler` 默认注册 `behavior:progress-updates` 段落（order 1，紧随 persona），支持 `removeSection` 关闭
- [x] `ScopedSystemPromptAssemblerWaterfallTest` 补充 1 个用例（persona 之后 + 可移除），共 8 个

## 6. 文档与验证
- [x] 新增 `docs/0.3.0/spec.md`、`design.md`、`tasks.md`；CHANGELOG 新增 `0.3.0` 章节；AGENTS.md Key Docs 增补
- [x] 聚焦测试 41 个通过（fork 10 / 问答 5 / PTC 18 / 提示 8）
- [x] 全量 `mvn test`：12 个 reactor 模块全部 SUCCESS，合计 2302 个测试，0 failure / 0 error / 3 skipped
- [x] 未新增 Maven 模块、第三方依赖或数据库表；未修改下游仓库代码（版本联动见 §8）

## 7. 跨仓协同对账（dsh-java × dsh-rust）

- [x] 产出 `docs/0.3.0/collaboration.md`（与 `dsh-rust/docs/0.3.0/collaboration.md` 同内容）：4+2 采纳项对照、行为一致性核对、差异登记、桌面运行时策略与后续协同待办
- [x] 共享项对账：提问超时（上限 2147483647ms、`BAD_TIMEOUT`/`ASK_TIMED_OUT`、hold/watch、迟到拒绝、默认 300s）与进度更新提示（同文本、order 1 位于 persona 后、可卸载）行为一致；已登记超时来源、错误码表征、无 HTTP 倒计时面三项差异
- [x] 双运行时冒烟（2026-12-23，dsh-rust 18091 / dsh-java 18092，均以 0.3.0 产物：Rust `version=0.3.0`、Java `dsh-java-app-0.3.0-exec.jar`）：两端启动正常；`/api/harness/questions/runtime/pending` 与 `/approvals/runtime/pending` 均 200 信封 `code=00000`、`data=[]`；既有差异未变（Rust 独有 `/health`、`info` 为 `ok`/`success`、`config/effective` 体结构不同）
- [x] 协同策略确认：Managed 默认 Java JAR、`DSH_AGENT_RUNTIME=rust`/`DSH_RUST_BIN` 显式切换；契约 1.0.0，不改既有端点/DTO/SSE
- [x] 后续协作待办登记于 `collaboration.md` §4（版本升级节奏、错误码追加、提问倒计时 HTTP 面、Java workflow/Ralph 去留、Rust fork/PTC 评估、桌面兼容面统一）

## 8. 版本联动（六仓统一升至 0.3.0，2026-12-23 产品确认）

- [x] **dsh-java**：12 个 pom（根 pom + 8 子模块 + 4 插件）、15 处 `<version>` 与插件 `dsh-java-types` 依赖 0.2.3 → 0.3.0；`app.js` 品牌版本、`AGENTS.md`、`llms.txt`、CHANGELOG 新增 `0.3.0` 章节
- [x] **dsh-rust**：workspace `Cargo.toml` / `Cargo.lock`、`/health` 与 ready 行运行版本、`config/effective` fixture、README/AGENTS/llms/CHANGELOG、`docs/0.3.0/`
- [x] **dsh-desktop**：`package.json` / `package-lock.json` / `src-tauri/Cargo.toml` / `Cargo.lock` / `tauri.conf.json`、`UI_BUILD_ID`、`UpdateStatusBadge` 默认版本、README badge/llms/CHANGELOG
- [x] **dsh-mobile**：壳版本 0.2.2 → 0.3.0（`package.json`、`package-lock.json` 根包、`src-tauri/Cargo.toml`/`Cargo.lock`/`tauri.conf.json`、iOS `project.yml`/`Info.plist`、HarmonyOS `app.json5`、`miniapp/package.json`/lock）、README/AGENTS/llms/CHANGELOG
- [x] **dsh-java-plugins**：顶层及 12 个子模块 pom、`dsh-java-types` 依赖、4 个 `plugin.yaml`、README/插件 README/AGENTS/llms/CHANGELOG
- [x] **dsh-java-release**：`package.sh` 默认版本与示例、CHANGELOG，及 0.3.0 构建产物（`dsh-java-app.jar`、`apps/*-app.jar`、`plugins/*-plugin.jar`）
- [x] **验证**：dsh-java 全量 `mvn test` 通过并打包 `dsh-java-app-0.3.0-exec.jar`；dsh-rust 全量 `cargo test --workspace --all-features` 通过；0.3.0 产物双运行时冒烟通过（见 `collaboration.md` §2.3）
- [x] 契约版本保持 `1.0.0`（未改既有 schema/端点/DTO/SSE）；`docs/0.2.x` 与历史 CHANGELOG 保持原样
