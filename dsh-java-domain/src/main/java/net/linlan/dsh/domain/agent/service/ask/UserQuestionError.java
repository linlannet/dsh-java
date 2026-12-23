package net.linlan.dsh.domain.agent.service.ask;

import net.linlan.dsh.domain.common.error.HarnessError;

/**
 * UserQuestionError 表示阻塞式用户问答的超时或参数错误。
 *
 * <p>调用流程：提问校验/等待 → 超时或时长非法 → 抛出本错误。</p>
 * <p>示例：阻塞提问到期返回 {@code ASK_TIMED_OUT}，时长越界返回 {@code BAD_TIMEOUT}。</p>
 */
public class UserQuestionError extends HarnessError {

    /** 提问时长不是正整数或超出平台计时器范围。 */
    public static final String BAD_TIMEOUT = "BAD_TIMEOUT";
    /** 阻塞式提问在用户回答前到期。 */
    public static final String ASK_TIMED_OUT = "ASK_TIMED_OUT";

    /**
     * 使用错误码与消息创建。
     *
     * @param errorCode 错误码
     * @param message   可读消息
     */
    public UserQuestionError(String errorCode, String message) {
        super(errorCode, message);
    }
}
