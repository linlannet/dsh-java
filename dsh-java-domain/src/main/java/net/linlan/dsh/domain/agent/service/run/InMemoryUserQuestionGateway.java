package net.linlan.dsh.domain.agent.service.run;

import net.linlan.dsh.domain.agent.contract.outbound.UserQuestionGateway;
import net.linlan.dsh.domain.agent.service.ask.UserQuestionError;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Simple in-memory implementation of {@link UserQuestionGateway}.
 * <p>
 * Stores pending questions in a map keyed by request id. When a user
 * response arrives (via REST endpoint or other channel), it completes
 * the future. This enables blocking-wait semantics for the agent loop
 * without requiring WebSocket or SSE infrastructure.
 *
 * <p>阻塞提问超时语义对齐上游 0.3.0-rc.2：显式 {@code timeoutMs} 必须为平台范围内的正整数
 * （否则 {@code BAD_TIMEOUT}），到期以 {@code ASK_TIMED_OUT} 失败且问题不再接受回答；
 * 所有者可通过 {@link #holdTimeout(String)} 永久取消本次超时。</p>
 */
public class InMemoryUserQuestionGateway implements UserQuestionGateway {

    /** 平台计时器上限（毫秒），与上游一致。 */
    public static final long MAX_TIMEOUT_MS = 2_147_483_647L;

    private final ConcurrentMap<String, PendingEntry> pending = new ConcurrentHashMap<>();
    private final long defaultTimeoutMs;

    /**
     * 处理In Memory 用户 Questions Port。
     * 流程：适配外部协议或资源 → 调用底层能力 → 返回结果。
     * @return 方法执行结果。
     */
    public InMemoryUserQuestionGateway() {
        this(300_000); // 5 min default timeout
    }

    /**
     * 处理In Memory 用户 Questions Port。
     * 流程：适配外部协议或资源 → 调用底层能力 → 返回结果。
     * @param defaultTimeoutMs default Timeout Ms参数。
     * @return 方法执行结果。
     */
    public InMemoryUserQuestionGateway(long defaultTimeoutMs) {
        validateTimeout(defaultTimeoutMs);
        this.defaultTimeoutMs = defaultTimeoutMs;
    }

    @Override
    public UserAnswer ask(UserQuestionRequest request) {
        long waitMs = request.timeoutMs() == null
                ? defaultTimeoutMs
                : validateTimeout(request.timeoutMs());
        String requestId = UUID.randomUUID().toString();
        CompletableFuture<UserAnswer> future = new CompletableFuture<>();
        long now = System.currentTimeMillis();
        PendingEntry entry = new PendingEntry(
                new PendingQuestion(requestId, request.agentId(), request.questions(), now, waitMs, now + waitMs),
                future);
        pending.put(requestId, entry);
        try {
            long deadline = now + waitMs;
            while (!entry.held) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    throw new UserQuestionError(
                            UserQuestionError.ASK_TIMED_OUT,
                            "user question timed out before the user answered");
                }
                try {
                    return future.get(Math.min(remaining, 50L), TimeUnit.MILLISECONDS);
                } catch (TimeoutException ignored) {
                    // 继续按截止时间或 hold 状态重新判断
                }
            }
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("User question interrupted", e);
        } catch (ExecutionException e) {
            throw new RuntimeException("User question failed", e);
        } finally {
            pending.remove(requestId);
        }
    }

    /**
     * 判断当前状态是否满足条件。
     * 流程：适配外部协议或资源 → 调用底层能力 → 返回结果。
     * @return 布尔结果：满足条件为 true，否则 false。
     */
    @Override
    public boolean isAvailable() {
        return true;
    }

    /**
     * 永久取消指定待回答问题的超时倒计时（仅持有该请求的所有者调用）。
     *
     * @param requestId 待回答请求 ID
     * @return 问题仍处于待回答状态时为 true
     */
    public boolean holdTimeout(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return false;
        }
        PendingEntry entry = pending.get(requestId);
        if (entry == null || entry.future.isDone()) {
            return false;
        }
        entry.held = true;
        return true;
    }

    /**
     * 观察阻塞提问的倒计时；已 hold 时 {@code remainingMs} 为 null。
     *
     * @param requestId 待回答请求 ID
     * @return 超时观察值；问题不存在或已结束时返回 null
     */
    public TimeoutView watchTimeout(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return null;
        }
        PendingEntry entry = pending.get(requestId);
        if (entry == null || entry.future.isDone()) {
            return null;
        }
        if (entry.held) {
            return new TimeoutView(null, true);
        }
        long remaining = Math.max(0L, entry.meta.deadlineEpochMs() - System.currentTimeMillis());
        return new TimeoutView(remaining, false);
    }

    /**
     * Submit a user's answer to a pending question.
     *
     * @param requestId the request id (returned from {@link #getPendingRequestId})
     * @param answer    the user's answer
     * @return true if the answer was accepted
     */
    public boolean submitAnswer(String requestId, UserAnswer answer) {
        PendingEntry entry = pending.get(requestId);
        if (entry != null) {
            return entry.future.complete(answer);
        }
        return false;
    }

    /**
     * Get the current pending request ids (for UI polling).
     */
    public Map<String, CompletableFuture<UserAnswer>> getPending() {
        Map<String, CompletableFuture<UserAnswer>> result = new ConcurrentHashMap<>();
        pending.forEach((id, entry) -> result.put(id, entry.future));
        return Map.copyOf(result);
    }

    /**
     * 获取当前待回答问题的元信息列表（按创建时间升序，供 UI 轮询）。
     */
    public List<PendingQuestion> getPendingQuestions() {
        return pending.values().stream()
                .map(entry -> entry.meta)
                .sorted(Comparator.comparingLong(PendingQuestion::createdAt))
                .toList();
    }

    /**
     * 校验阻塞提问时长：正整数且不超过平台计时器上限。
     *
     * @param timeoutMs 时长（毫秒）
     * @return 原值
     */
    public static long validateTimeout(long timeoutMs) {
        if (timeoutMs < 1 || timeoutMs > MAX_TIMEOUT_MS) {
            throw new UserQuestionError(
                    UserQuestionError.BAD_TIMEOUT, "timeout must fit a positive platform timer");
        }
        return timeoutMs;
    }

    /**
     * 待回答问题的元信息。
     * @param requestId      请求 ID
     * @param agentId        智能体 ID
     * @param questions      问题列表
     * @param createdAt      创建时间戳（毫秒）
     * @param timeoutMs      本次阻塞等待时长（毫秒）
     * @param deadlineEpochMs 截止时间戳（毫秒）
     */
    public record PendingQuestion(
            String requestId,
            String agentId,
            List<Question> questions,
            long createdAt,
            long timeoutMs,
            long deadlineEpochMs
    ) {
    }

    /**
     * 阻塞提问倒计时观察值。
     *
     * @param remainingMs 剩余毫秒；已 hold 时为 null
     * @param held        是否已永久取消超时
     */
    public record TimeoutView(Long remainingMs, boolean held) {
    }

    private static final class PendingEntry {
        private final PendingQuestion meta;
        private final CompletableFuture<UserAnswer> future;
        private volatile boolean held;

        private PendingEntry(PendingQuestion meta, CompletableFuture<UserAnswer> future) {
            this.meta = meta;
            this.future = future;
        }
    }
}
