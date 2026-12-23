package net.linlan.dsh.domain.session.event.model.error;

import net.linlan.dsh.domain.common.error.HarnessError;

/**
 * SessionForkError 表示会话 fork 边界或父前缀不满足已存储事件约束。
 *
 * <p>调用流程：fork 校验父会话已存储前缀 → 不满足 → 抛出本错误。</p>
 * <p>示例：截点位于已存储事件之后返回 {@code INVALID_BOUNDARY}。</p>
 */
public class SessionForkError extends HarnessError {

    /** 截点不是父会话的已存储事件（含越界、负数与崩溃内存补写事件）。 */
    public static final String INVALID_BOUNDARY = "INVALID_BOUNDARY";
    /** 父会话已存储事件数少于声明的继承前缀长度。 */
    public static final String SESSION_FORK_PREFIX_NOT_PERSISTED = "SESSION_FORK_PREFIX_NOT_PERSISTED";
    /** 继承前缀与父会话已存储前缀不一致或非从 seq 0 连续。 */
    public static final String SESSION_FORK_PREFIX_MISMATCH = "SESSION_FORK_PREFIX_MISMATCH";

    /**
     * 使用错误码与消息创建。
     *
     * @param errorCode 错误码
     * @param message   可读消息
     */
    public SessionForkError(String errorCode, String message) {
        super(errorCode, message);
    }
}
