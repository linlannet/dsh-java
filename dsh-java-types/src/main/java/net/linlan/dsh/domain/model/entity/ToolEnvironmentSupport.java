package net.linlan.dsh.domain.model.entity;

/**
 * 工具执行环境声明，对齐上游 alpha.4 a6ed4eae37（declare each tool's environmentMode）。
 *
 * <p>纯元数据声明：当前 harness 始终在本机执行工具调用，运行时行为零变化；
 * 该声明为将来把工具调度到远程执行环境（remote execution environment）铺路。</p>
 *
 * <ul>
 *   <li>{@link #BOUND} —— 工具读写调用所在机器的文件系统/进程/桌面（如 fs、shell、lsp、cua、office）。</li>
 *   <li>{@link #EXPLICIT} —— 工具经由显式指定的执行环境运行（保留位，当前无内置工具使用）。</li>
 *   <li>{@link #INDEPENDENT} —— 工具不触任何机器状态（如规划、提问、会话管理、子代理、web 检索）。</li>
 * </ul>
 */
public enum ToolEnvironmentSupport {
    BOUND,
    EXPLICIT,
    INDEPENDENT
}
