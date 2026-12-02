package net.linlan.dsh.domain.agent.service.run;

import net.linlan.dsh.domain.session.event.adapter.repository.ISessionEventStore;
import net.linlan.dsh.domain.session.event.model.entity.SessionEvent;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.service.SessionEventFactory;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class PersistingSessionLogTest {

    @Test
    void barrierWaitsForPreviouslySubmittedWrites() throws Exception {
        CountDownLatch writeEntered = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        List<SessionEvent> persisted = new CopyOnWriteArrayList<>();
        ISessionEventStore store = store((method, args) -> {
            if ("append".equals(method)) {
                writeEntered.countDown();
                try {
                    if (!releaseWrite.await(2, TimeUnit.SECONDS)) throw new IllegalStateException("write not released");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(exception);
                }
                persisted.add((SessionEvent) args[1]);
            }
            return null;
        });
        PersistingSessionLog session = new PersistingSessionLog("barrier", header("barrier"), store);
        session.append(SessionEventFactory.turnStart());

        CompletableFuture<Void> barrier = CompletableFuture.runAsync(session::awaitPersistence);
        assertTrue(writeEntered.await(2, TimeUnit.SECONDS));
        assertFalse(barrier.isDone(), "此前写入尚未完成时屏障不应返回");

        releaseWrite.countDown();
        barrier.get(2, TimeUnit.SECONDS);
        assertEquals(1, persisted.size());
    }

    @Test
    void barrierPropagatesEarlierWriteFailure() {
        ISessionEventStore store = store((method, args) -> {
            if ("append".equals(method)) throw new IllegalStateException("database unavailable");
            return null;
        });
        PersistingSessionLog session = new PersistingSessionLog("failure", header("failure"), store);
        session.append(SessionEventFactory.turnStart());

        IllegalStateException failure = assertThrows(IllegalStateException.class, session::awaitPersistence);
        assertTrue(hasCauseMessage(failure, "database unavailable"));
        assertThrows(IllegalStateException.class, session::awaitPersistence);
    }

    private static boolean hasCauseMessage(Throwable error, String message) {
        Throwable current = error;
        while (current != null) {
            if (message.equals(current.getMessage())) return true;
            current = current.getCause();
        }
        return false;
    }

    private static SessionHeader header(String id) {
        return SessionHeader.create(id, Instant.now(), "/tmp", null);
    }

    private static ISessionEventStore store(StoreInvocation invocation) {
        return (ISessionEventStore) Proxy.newProxyInstance(
                PersistingSessionLogTest.class.getClassLoader(),
                new Class<?>[]{ISessionEventStore.class},
                (proxy, method, args) -> {
                    Object result = invocation.invoke(method.getName(), args);
                    if (result != null) return result;
                    return switch (method.getName()) {
                        case "readAll", "readAfter", "readRange", "listHeaders" -> List.of();
                        case "getHeader" -> Optional.empty();
                        case "getLastSeq", "count" -> 0L;
                        default -> null;
                    };
                });
    }

    @FunctionalInterface
    private interface StoreInvocation {
        Object invoke(String method, Object[] args) throws Throwable;
    }
}
