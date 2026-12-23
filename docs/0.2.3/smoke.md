# 0.2.3 冒烟记录

- 全量回归日期：2026-11-15
- 连接器增量日期：2026-11-28
- alpha.4 增量日期：2026-12-11
- 范围：迭代二（参考源平台能力对齐）+ 多渠道连接器 Provider + 迭代四 alpha.4 增量
- 环境：macOS / Java 17 / Maven

## 全量回归（2026-11-15）

| 命令 | 结果 |
| --- | --- |
| `mvn test` | 通过（exit 0） |
| `mvn clean package` | BUILD SUCCESS，产物 `dsh-java-app/target/dsh-java-app-0.2.3-exec.jar` |

## 连接器增量（2026-11-28）

| 链路 | 命令 | 结果 |
| --- | --- | --- |
| Provider 取号（飞书/企微/钉钉） | `mvn -q -pl plugins/dsh-connector-providers -am test -Dtest='FeishuAccountProviderTest,WeComAccountProviderTest,DingTalkAccountProviderTest' -Dsurefire.failIfNoSpecifiedTests=false` | 通过 |
| 领域状态机与注册表 | `mvn -q -pl dsh-java-domain,dsh-java-trigger -am test -Dtest='ConnectorAccountRegistryTest,ConnectorAccountServiceTest,ConnectorApiTest' -Dsurefire.failIfNoSpecifiedTests=false` | 通过 |

覆盖点：

1. 缺凭据返回 `*_CREDENTIALS_REQUIRED`，不发起外部请求。
2. 上游拒绝/响应缺字段返回 `*_TOKEN_REJECTED`；网络/5xx 返回 `*_TOKEN_FETCH_FAILED` 并标记可重试。
3. 注册表重复 `connectorId` 拒绝；`unregister` 幂等并清状态。
4. OAuth `state` 10 分钟 TTL、一次性；回调缺 code/未发起/超时/不匹配分别返回对应码。
5. 过期授予被动刷新；刷新失败进入 `ERROR` 并保留诊断。
6. DTO 仅含状态/诊断/授权 URL，不含 accessToken/refreshToken/授权码。

## 能力链路（2026-11-15）

| 链路 | 命令 | 结果 |
| --- | --- | --- |
| Office 转换 | `mvn -q -pl dsh-java-domain -am test -Dtest='OfficeToolsTest,OfficeSkillTest' -Dsurefire.failIfNoSpecifiedTests=false` | 通过 |
| Worktree 归档 | `mvn -q -pl dsh-java-domain -am test -Dtest='WorktreeArchiveCleanerTest' -Dsurefire.failIfNoSpecifiedTests=false` | 通过 |
| WebServer 鉴权 | `mvn -q -pl dsh-java-trigger -am test -Dtest='ApiKeyAuthInterceptorTest,DefaultWebAuthProviderTest,RouteAuthResolverTest,ConnectionOriginGuardTest' -Dsurefire.failIfNoSpecifiedTests=false` | 通过 |
| Subagent 名称链路 | `mvn -q -pl dsh-java-domain -am test -Dtest='SubagentControlToolsTest,InProcessSubagentDriverTest' -Dsurefire.failIfNoSpecifiedTests=false` | 通过 |

## alpha.4 增量（2026-12-11）

| 链路 | 命令 | 结果 |
| --- | --- | --- |
| fork inclusive seq | `mvn -pl dsh-java-case -am test -Dtest=SessionForkServiceTest -Dsurefire.failIfNoSpecifiedTests=false` | 通过（6 个测试） |
| environmentMode / 压缩交接 / 原型名防护 | `mvn -pl dsh-java-domain -am test -Dtest=AgentToolCatalogTest,BasicCompactionEngineTest,ToolDeclarationGuardTest -Dsurefire.failIfNoSpecifiedTests=false` | 通过（24 个测试） |
| 工具目录解析 | `mvn -pl dsh-java-infrastructure -am test -Dtest=ToolCatalogGatewayServiceTest -Dsurefire.failIfNoSpecifiedTests=false` | 通过（1 个测试） |
| 全量回归 | `mvn test` | BUILD SUCCESS，12 个 reactor 模块全部 SUCCESS，2276 个测试，0 failure / 0 error / 3 skipped |

覆盖点：

1. fork 边界：seq 命中首/末事件、越界按实际最大截取、seq ≤ 0 与空父会话为空前缀、空白 ID 不落盘；父前缀在 fork 返回前批量持久化。
2. 声明完备性：注册表内每个工具非 null（BOUND 显式或默认 INDEPENDENT），`ToolSchema` 仍为 name/description/parameters 三元组；枚举 Jackson 序列化/反序列化按名称往返。
3. 压缩交接：摘要请求的 system 提示保留 unresolved tool calls / resume anchors / context boundaries / 未决问题约束。
4. 原型名防护：请求头工具声明中 `__proto__`/`constructor`/`prototype` 整条跳过并记审计日志；目录解析跳过同名工具名并去重。

## Notion / Linear 能力补齐（2026-12-12）

| 链路 | 命令 | 结果 |
| --- | --- | --- |
| Provider 刷新 + 账号监听器 + MCP 桥接 | `mvn -pl dsh-java-domain,dsh-java-infrastructure,plugins/dsh-connector-providers -am test -Dtest=NotionAccountProviderTest,LinearAccountProviderTest,ConnectorAccountServiceTest,ConnectorMcpBridgeTest -Dsurefire.failIfNoSpecifiedTests=false` | 通过（36 个测试） |
| 全量回归 | `mvn clean package` | BUILD SUCCESS，12 个 reactor 模块 SUCCESS，2290 个测试，0 failure / 0 error / 3 skipped |

覆盖点：refreshToken 缺失返回 REFRESH_UNSUPPORTED；刷新成功含轮换与保留旧 refreshToken；HTTP 失败映射与 5xx/429 可重试；JDK 客户端 refresh_token grant 请求体与认证头；状态监听器通知与异常隔离；Bridge 的 CONNECTED 注册（Bearer header 不泄漏）、DISCONNECTED 撤销、无令牌跳过、启动恢复、连接失败隔离与同令牌幂等。

## 参考源 0.3.0-rc.4 内核对齐（2026-12-23）

| 链路 | 命令 | 结果 |
| --- | --- | --- |
| fork 已存储截点 / 问答超时 / PTC disableNodeApi / progress-updates 提示 | `mvn -q -o -pl dsh-java-domain,dsh-java-case -am test -Dtest='PtcSecurityValidatorTest,InMemoryUserQuestionGatewayTest,ScopedSystemPromptAssemblerWaterfallTest,SessionForkServiceTest' -Dsurefire.failIfNoSpecifiedTests=false` | 通过（41 个测试） |
| 全量回归 | `mvn -o test` | BUILD SUCCESS，12 个 reactor 模块 SUCCESS，2302 个测试，0 failure / 0 error / 3 skipped |

覆盖点：inclusive seq 截点必须为父已存储事件（越界/负数/空父/崩溃补写事件拒绝且不落盘）；显式前缀数量与内容须等于父已存储前缀；阻塞提问 `BAD_TIMEOUT`/`ASK_TIMED_OUT` 与迟到回答拒绝、`holdTimeout`/`watchTimeout`；disableNodeApi 拒绝 Node 模块与全局、放行 console/定时器；progress-updates 段落位于 persona 之后且可移除。

## 未覆盖

1. 真实飞书/企微/钉钉租户凭据取号未联调（需企业应用凭据与网络）。
2. 插件热重载/停止时的 Provider 回收仅由单测覆盖，未做运行期重启验证。
3. 多实例共享令牌缓存未验证（当前为进程内实现）。

## 结论

全量回归与连接器增量单测均通过；真实厂商凭据与运行期热重载待环境验证，无代码阻塞项。