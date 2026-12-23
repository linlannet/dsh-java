package net.linlan.dsh.cases.session;

import net.linlan.dsh.domain.session.ISessionEventLogService;
import net.linlan.dsh.domain.session.event.model.entity.SessionEvent;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.model.entity.SessionLog;
import net.linlan.dsh.domain.session.event.model.error.SessionForkError;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 创建共享 fork：父前缀只能取自父会话的已存储事件，并先于返回的 Session 对象落盘。
 */
@Service
public class SessionForkService {

    private final ISessionEventLogService eventLogService;

    public SessionForkService(ISessionEventLogService eventLogService) {
        this.eventLogService = Objects.requireNonNull(eventLogService, "eventLogService");
    }

    public SessionLog fork(
            String parentSessionId,
            List<SessionEvent> parentPrefix,
            String forkSessionId,
            String cwd,
            String agentPreset
    ) {
        requireText(parentSessionId, "parentSessionId");
        requireText(forkSessionId, "forkSessionId");
        if (parentPrefix == null) {
            throw new IllegalArgumentException("SESSION_PARENT_PREFIX_REQUIRED");
        }
        List<SessionEvent> prefix = List.copyOf(parentPrefix);
        List<SessionEvent> stored = eventLogService.readAll(parentSessionId);
        validateStoredPrefix(parentSessionId, prefix, stored);
        return persistFork(parentSessionId, prefix, forkSessionId, cwd, agentPreset);
    }

    /**
     * 按包含事件序号（inclusive seq）创建共享 fork：截点必须是父会话的已存储事件。
     * 语义对齐上游 0.3.0-rc.2 adc8554c03（fork only at stored events）：截点位于或超过
     * 已存储事件范围（含读取崩溃会话时在内存补写的 interrupted turn/end）时以
     * {@code INVALID_BOUNDARY} 拒绝，父前缀只包含已存储事件。
     *
     * @param inclusiveSeq 包含事件序号；必须等于父会话某个已存储事件的 seq
     */
    public SessionLog fork(
            String parentSessionId,
            long inclusiveSeq,
            String forkSessionId,
            String cwd,
            String agentPreset
    ) {
        requireText(parentSessionId, "parentSessionId");
        requireText(forkSessionId, "forkSessionId");
        List<SessionEvent> stored = eventLogService.readAll(parentSessionId);
        if (inclusiveSeq < 0) {
            throw new SessionForkError(
                    SessionForkError.INVALID_BOUNDARY,
                    "fork boundary " + inclusiveSeq + " is not a stored event of session \"" + parentSessionId + "\"");
        }
        boolean boundaryStored = stored.stream().anyMatch(event -> event.seq() == inclusiveSeq);
        if (!boundaryStored) {
            long lastStored = stored.stream().mapToLong(SessionEvent::seq).max().orElse(-1);
            throw new SessionForkError(
                    SessionForkError.INVALID_BOUNDARY,
                    "fork boundary " + inclusiveSeq + " is not stored in session \"" + parentSessionId
                            + "\" (last stored seq: " + (lastStored < 0 ? "none" : lastStored) + ")");
        }
        List<SessionEvent> prefix = stored.stream()
                .filter(event -> event.seq() <= inclusiveSeq)
                .toList();
        validateStoredPrefix(parentSessionId, prefix, stored);
        return persistFork(parentSessionId, prefix, forkSessionId, cwd, agentPreset);
    }

    private SessionLog persistFork(
            String parentSessionId,
            List<SessionEvent> prefix,
            String forkSessionId,
            String cwd,
            String agentPreset
    ) {
        SessionHeader header = SessionHeader.forFork(
                forkSessionId, Instant.now(), cwd, parentSessionId, prefix.size(), agentPreset);
        eventLogService.createSession(header);
        if (!prefix.isEmpty()) {
            eventLogService.appendBatch(forkSessionId, prefix);
        }

        SessionLog fork = new SessionLog(forkSessionId, header);
        fork.restore(eventLogService.readAll(forkSessionId));
        return fork;
    }

    /**
     * 校验继承前缀是父会话已存储日志的连续前缀：数量不得超出父已存储数，
     * 事件 seq 必须从 0 连续且逐条等于父已存储事件。
     */
    private static void validateStoredPrefix(
            String parentSessionId,
            List<SessionEvent> prefix,
            List<SessionEvent> stored
    ) {
        if (prefix.size() > stored.size()) {
            throw new SessionForkError(
                    SessionForkError.SESSION_FORK_PREFIX_NOT_PERSISTED,
                    "session \"" + parentSessionId + "\" stores " + stored.size()
                            + " events but fork inherits " + prefix.size());
        }
        for (int i = 0; i < prefix.size(); i++) {
            SessionEvent event = prefix.get(i);
            if (event.seq() != i) {
                throw new SessionForkError(
                        SessionForkError.SESSION_FORK_PREFIX_MISMATCH,
                        "fork prefix event at index " + i + " has seq " + event.seq() + ", expected " + i);
            }
            if (!Objects.equals(event, stored.get(i))) {
                throw new SessionForkError(
                        SessionForkError.SESSION_FORK_PREFIX_MISMATCH,
                        "fork prefix event at seq " + i + " differs from stored parent event");
            }
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
