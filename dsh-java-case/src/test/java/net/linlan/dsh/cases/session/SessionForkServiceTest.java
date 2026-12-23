package net.linlan.dsh.cases.session;

import net.linlan.dsh.domain.session.ISessionEventLogService;
import net.linlan.dsh.domain.session.event.model.entity.SessionEvent;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.model.error.SessionForkError;
import net.linlan.dsh.domain.session.event.model.valobj.SessionEventType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SessionForkServiceTest {

    @Test
    void missingParentPrefixFailsBeforePersistence() {
        List<String> operations = new ArrayList<>();
        SessionForkService service = new SessionForkService(eventLog(operations, List.of(), new ArrayList<>()));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.fork("parent", null, "fork", "/tmp", "general"));

        assertEquals("SESSION_PARENT_PREFIX_REQUIRED", error.getMessage());
        assertTrue(operations.isEmpty());
    }

    @Test
    void prefixIsPersistedBeforeForkIsReturned() {
        List<String> operations = new ArrayList<>();
        List<SessionEvent> parentEvents = List.of(event(0));
        SessionForkService service = new SessionForkService(
                eventLog(operations, parentEvents, new ArrayList<>()));

        var fork = service.fork("parent", parentEvents, "fork", "/tmp", "general");

        assertEquals(List.of("readAll", "createSession", "appendBatch", "readAll"), operations);
        assertEquals("parent", fork.header().parentSession());
        assertEquals(1, fork.header().seedLength());
        assertEquals(1, fork.events().size());
    }

    @Test
    void inclusiveSeqIncludesBoundaryEvent() {
        List<String> operations = new ArrayList<>();
        List<List<SessionEvent>> appended = new ArrayList<>();
        SessionForkService service = new SessionForkService(
                eventLog(operations, List.of(event(0), event(1), event(2)), appended));

        var fork = service.fork("parent", 1L, "fork", "/tmp", "general");

        assertEquals(1, appended.size());
        assertEquals(List.of(0L, 1L), appended.get(0).stream().map(SessionEvent::seq).toList());
        assertEquals(2, fork.header().seedLength());
        assertEquals("parent", fork.header().parentSession());
    }

    @Test
    void inclusiveSeqBeyondStoredEventsIsInvalidBoundary() {
        List<String> operations = new ArrayList<>();
        List<List<SessionEvent>> appended = new ArrayList<>();
        SessionForkService service = new SessionForkService(
                eventLog(operations, List.of(event(0), event(1), event(2)), appended));

        SessionForkError error = assertThrows(SessionForkError.class,
                () -> service.fork("parent", 99L, "fork", "/tmp", "general"));

        assertEquals(SessionForkError.INVALID_BOUNDARY, error.errorCode());
        assertTrue(appended.isEmpty());
        assertEquals(List.of("readAll"), operations);
    }

    @Test
    void inclusiveSeqAtSynthesizedCrashCloserIsInvalidBoundary() {
        List<String> operations = new ArrayList<>();
        List<List<SessionEvent>> appended = new ArrayList<>();
        // 崩溃会话只存储了 seq 0；读取时内存补写的 interrupted turn/end 不在存储中
        SessionForkService service = new SessionForkService(
                eventLog(operations, List.of(event(0)), appended));

        SessionForkError error = assertThrows(SessionForkError.class,
                () -> service.fork("parent", 1L, "fork", "/tmp", "general"));

        assertEquals(SessionForkError.INVALID_BOUNDARY, error.errorCode());
        assertTrue(appended.isEmpty());
    }

    @Test
    void negativeOrEmptyParentBoundaryIsInvalid() {
        for (long seq : new long[]{-1L, 0L}) {
            List<String> operations = new ArrayList<>();
            List<List<SessionEvent>> appended = new ArrayList<>();
            SessionForkService service = new SessionForkService(
                    eventLog(operations, List.of(), appended));

            SessionForkError error = assertThrows(SessionForkError.class,
                    () -> service.fork("parent", seq, "fork", "/tmp", "general"));

            assertEquals(SessionForkError.INVALID_BOUNDARY, error.errorCode());
            assertTrue(appended.isEmpty());
        }
    }

    @Test
    void prefixLongerThanStoredParentIsRejected() {
        List<String> operations = new ArrayList<>();
        SessionForkService service = new SessionForkService(
                eventLog(operations, List.of(event(0)), new ArrayList<>()));

        SessionForkError error = assertThrows(SessionForkError.class,
                () -> service.fork("parent", List.of(event(0), event(1)), "fork", "/tmp", "general"));

        assertEquals(SessionForkError.SESSION_FORK_PREFIX_NOT_PERSISTED, error.errorCode());
        assertTrue(operations.stream().noneMatch("createSession"::equals));
    }

    @Test
    void prefixMustMatchStoredParentEvents() {
        List<String> operations = new ArrayList<>();
        SessionEvent stored = event(0);
        SessionEvent different = new SessionEvent.Generic(
                0, Instant.now().plusSeconds(5), SessionEventType.SESSION_END_SEED, "different");
        SessionForkService service = new SessionForkService(
                eventLog(operations, List.of(stored), new ArrayList<>()));

        SessionForkError error = assertThrows(SessionForkError.class,
                () -> service.fork("parent", List.of(different), "fork", "/tmp", "general"));

        assertEquals(SessionForkError.SESSION_FORK_PREFIX_MISMATCH, error.errorCode());
        assertTrue(operations.stream().noneMatch("createSession"::equals));
    }

    @Test
    void prefixMustBeContiguousFromZero() {
        List<String> operations = new ArrayList<>();
        SessionEvent seqOne = event(1);
        SessionForkService service = new SessionForkService(
                eventLog(operations, List.of(seqOne), new ArrayList<>()));

        SessionForkError error = assertThrows(SessionForkError.class,
                () -> service.fork("parent", List.of(seqOne), "fork", "/tmp", "general"));

        assertEquals(SessionForkError.SESSION_FORK_PREFIX_MISMATCH, error.errorCode());
    }

    @Test
    void inclusiveSeqRejectsBlankIdsBeforePersistence() {
        List<String> operations = new ArrayList<>();
        SessionForkService service = new SessionForkService(
                eventLog(operations, List.of(event(0), event(1)), new ArrayList<>()));

        assertThrows(IllegalArgumentException.class,
                () -> service.fork(" ", 1L, "fork", "/tmp", "general"));
        assertThrows(IllegalArgumentException.class,
                () -> service.fork("parent", 1L, "", "/tmp", "general"));
        assertTrue(operations.isEmpty());
    }

    private static SessionEvent event(long seq) {
        return new SessionEvent.Generic(seq, Instant.now(), SessionEventType.SESSION_END_SEED, "");
    }

    private static ISessionEventLogService eventLog(
            List<String> operations, List<SessionEvent> parentEvents, List<List<SessionEvent>> appended) {
        AtomicReference<String> createdId = new AtomicReference<>();
        return (ISessionEventLogService) Proxy.newProxyInstance(
                SessionForkServiceTest.class.getClassLoader(),
                new Class<?>[]{ISessionEventLogService.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "createSession" -> {
                            operations.add(method.getName());
                            createdId.set(((SessionHeader) args[0]).sessionId());
                        }
                        case "appendBatch" -> {
                            operations.add(method.getName());
                            List<SessionEvent> batch = List.copyOf((List<SessionEvent>) args[1]);
                            appended.add(batch);
                        }
                        case "readAll" -> {
                            operations.add("readAll");
                            String sessionId = (String) args[0];
                            if (sessionId != null && sessionId.equals(createdId.get())) {
                                return appended.isEmpty() ? List.of() : appended.get(appended.size() - 1);
                            }
                            return parentEvents;
                        }
                        case "getLastSeq" -> {
                            return (long) parentEvents.size();
                        }
                        default -> {
                            return null;
                        }
                    }
                    return null;
                });
    }
}
