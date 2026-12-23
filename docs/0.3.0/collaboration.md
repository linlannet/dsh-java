# dsh-java × dsh-rust 0.3.0 协同对账

> 对账日期：2026-12-23 ｜ 上游基线：`dsh-v0.2.3-alpha.4`（da0d984253）→ `dsh-v0.3.0-rc.4`（9e7a095561）
> 配对文档：`dsh-rust/docs/0.3.0/collaboration.md`（同内容，按仓库路径各自维护）
> 结论：两端按自身能力面完成 0.3.0-rc.4 采纳项；共享项（提问超时语义、进度更新提示）行为对齐；能力面差异（fork / PTC）不机械补齐；桌面运行时策略与契约（1.0.0）保持不变；2026-12-23 产品确认六仓统一升至 0.3.0。

## 1. 两端采纳项对照

| 上游 0.3.0-rc.4 项 | dsh-java | dsh-rust | 一致性 |
| --- | --- | --- | --- |
| 阻塞式提问超时（rc.2 user-questions） | 已实施：`UserQuestionRequest.timeoutMs` 可选（空则默认 300000ms）；`BAD_TIMEOUT` / `ASK_TIMED_OUT`；`holdTimeout` / `watchTimeout` | 已实施：宿主超时经 `ToolPolicyRuntime::approval_timeout()`（默认 300s）；`BAD_TIMEOUT` / `ASK_TIMED_OUT`（`ErrorCode::InvalidRequest` / `ErrorCode::Timeout` + 消息前缀）；`hold_question_timeout` / `question_timeout` | 共享语义对齐，表征差异见 §2 |
| 进度更新提示（progress-updates） | 已实施：`ScopedSystemPromptAssembler` 默认段落 `behavior:progress-updates`（order 1，紧随 persona，可 `removeSection`） | 已实施：`PromptSet::with_builtin_defaults()` 内置段落 `behavior:progress-updates`（order 1，可 `remove_section`），runtime 始终注入 | 一致（文本、排序语义、可卸载性均相同） |
| Session fork 存储截点（rc.2） | 已实施：`SessionForkService` + `SessionForkError`（`INVALID_BOUNDARY` / `SESSION_FORK_PREFIX_NOT_PERSISTED` / `SESSION_FORK_PREFIX_MISMATCH`） | 不适用：未提供 `session.fork` 能力 | 能力面差异（后续引入 fork 时按同口径实现） |
| PTC `disableNodeApi` | 已实施：`PtcSecurityPolicy.disableNodeApi` + `PtcSecurityValidator` | 不适用：无 PTC / Typert 运行时 | 能力面差异 |
| `session/page` 移除、fork origin 移除 | 已满足（无 page 端点 / 无 origin 入参） | 已满足（无 page 端点 / 无 fork） | 一致 |
| workflow / Ralph 模型工具移除 | 模型工具面无；REST `WorkflowCommandController` 与 `RalphLoopTool` 暂保留，待产品确认是否下线 | 无对应实现，已满足 | 一致（待办见 §4） |
| chat preset / bash / fs_search / MCP / latest-reminder / pi-ai | 不适用或排除（见 `docs/0.3.0/spec.md` §6/§7） | 不适用或排除（见 `dsh-rust/docs/0.3.0/spec.md` §3/§4） | 排除口径一致：CUA 全家、exec-host、Client/Desktop UI、IM、telemetry、内部重构 |

## 2. 行为一致性核对

### 2.1 相同点（已由两端测试覆盖）

1. 超时上限一致：`1..2147483647` 毫秒；非法时长以 `BAD_TIMEOUT` 拒绝且不挂起问题。
2. 到期语义一致：问题单立即终态、退出待回答列表、迟到回答被拒绝（Java 返回失败 / Rust `conflict`）；工具调用以 `ASK_TIMED_OUT` 失败，运行继续走模型后续步骤。
3. `hold` 语义一致：取消本次超时后无限等待，随后回答可成功；`watch` 返回剩余毫秒或 `held=true`（`remainingMs=null`）；已决/未知问题无超时状态。
4. 进度更新段落一致：同一段英文文本；均排在 persona（order 0）之后（order 1）；均默认启用且可编程移除；仅注入模型 system 消息，不落会话历史。

### 2.2 已登记差异（本轮不改，避免改契约/改桌面行为）

| 差异 | dsh-java | dsh-rust | 影响与后续 |
| --- | --- | --- | --- |
| 超时来源 | 请求级 `timeoutMs`，为空取网关默认 300000ms | 宿主配置 `approval_timeout`（默认 300s，受 `DSH_APPROVAL_TIMEOUT_S` 影响） | 默认值相同；若调整审批超时，Rust 提问超时随之变化。如需独立配置，两端协同新增 `DSH_QUESTION_TIMEOUT_S` |
| 工具失败错误码 | `errorCode = ASK_TIMED_OUT` / `BAD_TIMEOUT` | `ErrorCode::Timeout` + 消息前缀 `ASK_TIMED_OUT:`；`InvalidRequest` + `BAD_TIMEOUT:` | 契约 `errorCode` 枚举 0.2.3 已冻结（只允许追加），本轮不新增枚举；桌面按状态/消息展示不受阻 |
| HTTP 倒计时面 | 仅领域/网关层，无 HTTP 端点 | 仅 `RunRegistry` 层，无 HTTP 端点 | 两端一致；若桌面/移动端需要倒计时或 hold，两端需同步新增 `GET .../questions/runtime/{id}/timeout` 与 `POST .../hold` 并评估契约版本 |
| 进度段卸载入口 | `removeSection` 编程接口 | `remove_section` 编程接口 | 均未暴露用户配置开关，一致 |
| fork / PTC | 已实现 | 无对应能力 | 不机械移植；Rust 如需引入再按 `dsh-rust/docs/0.3.0/spec.md` 口径实现 |

### 2.3 双运行时冒烟观察（2026-12-23）

以最新工作区产物同时启动：dsh-rust（`--bind 127.0.0.1:18091 --data-dir /tmp/dsh-smoke/rust`，FakeModel + memory）与 dsh-java（`dsh-java-app-0.3.0-exec.jar --spring.profiles.active=standalone --server.port=18092`，H2 临时目录）。

| 端点 | dsh-rust | dsh-java | 结论 |
| --- | --- | --- | --- |
| `GET /health` | 200 `{"status":"ok","version":"0.3.0","contractVersion":"1.0.0"}` | 404（未提供该路径） | 0.2.3 联调已登记差异，本轮未变 |
| `GET /api/harness/config/effective` | 200，`data = {version, contractVersion, runtime, capabilities}` | 200，`data` 为生效配置快照（llm/approval/sandbox/agent/tools/...） | 既有形态差异，本轮未改 |
| `GET /api/harness/questions/runtime/pending` | 200 `{"code":"00000","info":"ok","data":[]}` | 200 `{"code":"00000","info":"success","data":[]}` | `code` 一致；`info` 文案差异（`ok` vs `success`）为 0.2.3 既有形态，未改 |
| `GET /api/harness/approvals/runtime/pending` | 200 `{"code":"00000","info":"ok","data":[]}` | 200 `{"code":"00000","info":"success","data":[]}` | 同上 |

> 说明：两端启动正常、信封 `code` 与 `data` 结构一致；0.3.0 新增行为（提问超时失败、hold、进度更新提示、fork、PTC）分别由各仓库单测/集成测试验证（dsh-java 2302 个、dsh-rust 332 个测试通过）。上述 `info` / `/health` / `config/effective` 差异属 0.2.3 已交付形态，不在本轮 0.3.0 内核变更范围；如需统一，须三仓（含 dsh-desktop）协同并同步契约与测试后再改。

## 3. 桌面与运行时协同策略（沿用 0.2.3，不变）

1. `dsh-desktop` Managed 默认仍拉起内嵌 Java JAR（EMIS / Bot / 数字人 / 完整连接器等由 dsh-java 提供）；`DSH_AGENT_RUNTIME=rust` 或 `DSH_RUST_BIN` 显式切换到 dsh-rust sidecar，Java 运行时 / JAR 缺失时自动回退 Rust。
2. 0.3.0 采纳项不改变桌面 HTTP/SSE 兼容面：两端均未新增、改名或删除既有端点与 DTO 字段；SSE 事件名与顺序不变。
3. 产品版本：2026-12-23 产品确认六仓统一升至 `0.3.0`（dsh-java / dsh-rust / dsh-desktop / dsh-mobile / dsh-java-plugins / dsh-java-release）；契约版本保持 `1.0.0`；`docs/0.3.0/` 记录本版参考源对齐、协同对账与版本联动。

## 4. 后续协同待办（按优先级，待确认后推进）

1. ~~**版本与发布节奏**~~（已完成：2026-12-23 产品确认六仓统一升至 `0.3.0`；pom / Cargo / `/health` / fixture / README / CHANGELOG / 发布产物已同步）。
2. **契约错误码**：如需机器可读的超时码，按「schema + fixture 先行 → `contracts/CHANGELOG` → 错误码枚举追加」评估 `ask_timed_out` / `bad_timeout`，并同步 dsh-java 错误码映射与桌面消费端。
3. **提问倒计时/hold 远程面**：如桌面或移动端需要倒计时 UI，两端同步新增 runtime `timeout` / `hold` 端点与 DTO 字段，并评估契约版本。
4. **dsh-java workflow / Ralph 去留**：Java 的 REST `WorkflowCommandController` 与 `RalphLoopTool` 未进入模型工具目录；是否随上游移除需产品确认。
5. **dsh-rust fork / PTC 引入评估**：当前不适用；若后续补齐，按 0.3.0-rc.4 对应规则实现（fork 已存储截点、`disableNodeApi` 接口面收敛）。
6. **桌面兼容面统一**（低优先，三仓协同）：`info` 文案（`ok`/`success`）、Java 是否补 `GET /health`、`config/effective` 体结构统一；改动会影响 dsh-desktop 与契约测试，需单独评估。
