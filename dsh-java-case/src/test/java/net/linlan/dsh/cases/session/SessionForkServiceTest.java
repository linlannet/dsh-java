package net.linlan.dsh.cases.session;

import net.linlan.dsh.domain.session.ISessionEventLogService;
import net.linlan.dsh.domain.session.event.model.entity.SessionEvent;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.model.valobj.SessionEventType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SessionForkServiceTest {

    @Test
    void missingParentPrefixFailsBeforePersistence() {
        List<String> operations = new ArrayList<>();
        SessionForkService service = new SessionForkService(eventLog(operations, List.of()));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.fork("parent", null, "fork", "/tmp", "general"));

        assertEquals("SESSION_PARENT_PREFIX_REQUIRED", error.getMessage());
        assertTrue(operations.isEmpty());
    }

    @Test
    void prefixIsPersistedBeforeForkIsReturned() {
        List<String> operations = new ArrayList<>();
        SessionEvent prefixEvent = new SessionEvent.Generic(
                0, Instant.now(), SessionEventType.SESSION_END_SEED, "");
        SessionForkService service = new SessionForkService(eventLog(operations, List.of(prefixEvent)));

        var fork = service.fork("parent", List.of(prefixEvent), "fork", "/tmp", "general");

        assertEquals(List.of("createSession", "appendBatch", "readAll"), operations);
        assertEquals("parent", fork.header().parentSession());
        assertEquals(1, fork.header().seedLength());
        assertEquals(1, fork.events().size());
    }

    @Test
    void inclusiveSeqIncludesBoundaryEvent() {
        List<String> operations = new ArrayList<>();
        List<List<SessionEvent>> appended = new ArrayList<>();
        SessionForkService service = new SessionForkService(eventLog(operations, events(1, 2, 3), appended));

        var fork = service.fork("parent", 2L, "fork", "/tmp", "general");

        assertEquals(1, appended.size());
        assertEquals(List.of(1L, 2L), appended.get(0).stream().map(SessionEvent::seq).toList());
        assertEquals(2, fork.header().seedLength());
        assertEquals("parent", fork.header().parentSession());
    }

    @Test
    void inclusiveSeqBeyondMaxUsesAvailableEvents() {
        List<String> operations = new ArrayList<>();
        List<List<SessionEvent>> appended = new ArrayList<>();
        SessionForkService service = new SessionForkService(eventLog(operations, events(1, 2, 3), appended));

        var fork = service.fork("parent", 99L, "fork", "/tmp", "general");

        assertEquals(List.of(1L, 2L, 3L), appended.get(0).stream().map(SessionEvent::seq).toList());
        assertEquals(3, fork.header().seedLength());
    }

    @Test
    void nonPositiveOrEmptyParentYieldsEmptyPrefix() {
        for (long seq : new long[]{0L, -1L}) {
            List<String> operations = new ArrayList<>();
            List<List<SessionEvent>> appended = new ArrayList<>();
            SessionForkService service = new SessionForkService(eventLog(operations, events(1, 2, 3), appended));

            var fork = service.fork("parent", seq, "fork", "/tmp", "general");

            assertTrue(appended.isEmpty());
            assertEquals(0, fork.header().seedLength());
            assertEquals(List.of("readAll", "createSession", "readAll"), operations);
        }

        List<String> operations = new ArrayList<>();
        List<List<SessionEvent>> appended = new ArrayList<>();
        SessionForkService service = new SessionForkService(eventLog(operations, List.of(), appended));
        var fork = service.fork("parent", 5L, "fork", "/tmp", "general");
        assertTrue(appended.isEmpty());
        assertEquals(0, fork.header().seedLength());
    }

    @Test
    void inclusiveSeqRejectsBlankIdsBeforePersistence() {
        List<String> operations = new ArrayList<>();
        SessionForkService service = new SessionForkService(eventLog(operations, events(1, 2, 3), new ArrayList<>()));

        assertThrows(IllegalArgumentException.class,
                () -> service.fork(" ", 1L, "fork", "/tmp", "general"));
        assertThrows(IllegalArgumentException.class,
                () -> service.fork("parent", 1L, "", "/tmp", "general"));
        assertTrue(operations.isEmpty());
    }

    private static List<SessionEvent> events(long... seqs) {
        List<SessionEvent> events = new ArrayList<>();
        for (long seq : seqs) {
            events.add(new SessionEvent.Generic(seq, Instant.now(), SessionEventType.SESSION_END_SEED, ""));
        }
        return events;
    }

    private static ISessionEventLogService eventLog(List<String> operations, List<SessionEvent> events) {
        return eventLog(operations, events, new ArrayList<>());
    }

    private static ISessionEventLogService eventLog(
            List<String> operations, List<SessionEvent> events, List<List<SessionEvent>> appended) {
        return (ISessionEventLogService) Proxy.newProxyInstance(
                SessionForkServiceTest.class.getClassLoader(),
                new Class<?>[]{ISessionEventLogService.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "createSession" -> operations.add(method.getName());
                        case "appendBatch" -> {
                            operations.add(method.getName());
                            appended.add(List.copyOf((List<SessionEvent>) args[1]));
                        }
                        case "readAll" -> {
                            operations.add("readAll");
                            return events;
                        }
                        case "getLastSeq" -> {
                            return (long) events.size();
                        }
                        default -> {
                            return null;
                        }
                    }
                    return null;
                });
    }
}
