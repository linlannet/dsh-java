package net.linlan.dsh.domain.agent.service.run;

import net.linlan.dsh.domain.agent.model.entity.AgentOptions;
import net.linlan.dsh.domain.agent.model.valobj.InboxTarget;
import net.linlan.dsh.domain.agent.service.Inbox;
import net.linlan.dsh.domain.agent.service.LoggingInboxNotifications;
import net.linlan.dsh.domain.agent.service.ScopedSystemPromptAssembler;
import net.linlan.dsh.domain.agent.service.compaction.CompactionEngine;
import net.linlan.dsh.domain.agent.service.compaction.CompactionResult;
import net.linlan.dsh.domain.agent.service.run.tool.InMemoryToolRegistry;
import net.linlan.dsh.domain.llm.adapter.LlmAdapter;
import net.linlan.dsh.domain.llm.adapter.port.ILlmRuntimePort;
import net.linlan.dsh.domain.llm.model.valobj.FinishReason;
import net.linlan.dsh.domain.llm.model.valobj.GenerateOptions;
import net.linlan.dsh.domain.llm.model.valobj.StreamChunk;
import net.linlan.dsh.domain.model.entity.Message;
import net.linlan.dsh.domain.model.entity.MessageSource;
import net.linlan.dsh.domain.model.valobj.TextBlock;
import net.linlan.dsh.domain.session.event.model.entity.SessionEvent;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.model.entity.SessionLog;
import net.linlan.dsh.domain.session.event.model.valobj.TurnEndReason;
import net.linlan.dsh.domain.tool.service.ToolCallExecutor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ReactLoopAgentRecoveryTest {

    @Test
    void stepStartAndClaimedMessagesShareOneBatchBeforeModelBarrier() {
        AtomicInteger barriers = new AtomicInteger();
        RecordingSession session = new RecordingSession("batched", barriers);
        AtomicBoolean barrierBeforeModel = new AtomicBoolean();
        ILlmRuntimePort llm = llm(() -> barrierBeforeModel.set(barriers.get() > 0));
        ReactLoopAgent agent = agent("batched", session,
                new Inbox(session, LoggingInboxNotifications.INSTANCE), llm);

        agent.send(message("hello"), InboxTarget.NEXT_TURN, true);
        agent.whenIdle().join();

        assertFalse(session.batches.isEmpty());
        List<SessionEvent> firstBatch = session.batches.get(0);
        assertEquals(2, firstBatch.size());
        assertInstanceOf(SessionEvent.StepStart.class, firstBatch.get(0));
        assertInstanceOf(SessionEvent.UserMessage.class, firstBatch.get(1));
        assertTrue(barrierBeforeModel.get());
    }

    @Test
    void failureBeforeStepStartReturnsClaimBeforeTurnEnd() {
        SessionLog session = new SessionLog("failed-batch", header("failed-batch")) {
            @Override
            public synchronized List<SessionEvent> appendBatch(List<SessionEvent> batch) {
                throw new IllegalStateException("batch failed");
            }
        };
        Inbox inbox = new Inbox(session, LoggingInboxNotifications.INSTANCE);
        ReactLoopAgent agent = agent("failed-batch", session, inbox, llm(() -> { }));

        agent.send(message("recover"), InboxTarget.NEXT_TURN, true);
        agent.whenIdle().join();

        assertEquals(List.of("recover"), inbox.nextTurn().stream().map(Message::id).toList());
        assertTrue(session.events().stream().noneMatch(SessionEvent.StepStart.class::isInstance));
        SessionEvent.TurnEnd end = (SessionEvent.TurnEnd) session.lastEvent();
        TurnEndReason.Error error = assertInstanceOf(TurnEndReason.Error.class, end.reason());
        assertEquals("batch failed", error.message());
        int returnSplice = session.events().indexOf(session.events().stream()
                .filter(event -> event instanceof SessionEvent.AgentInboxSpliced spliced
                        && !spliced.data().inserted().isEmpty()
                        && spliced.data().inserted().get(0).id().equals("recover"))
                .reduce((first, second) -> second).orElseThrow());
        assertTrue(returnSplice < session.events().size() - 1);
    }

    private static ReactLoopAgent agent(String id, SessionLog session, Inbox inbox, ILlmRuntimePort llm) {
        var registry = new InMemoryToolRegistry();
        var executor = new ToolCallExecutor(registry, session, 1);
        var assembler = new ScopedSystemPromptAssembler(id, "test-persona", List.of());
        var options = new AgentOptions(
                "test-channel", "stub-provider", "stub-model", 4096,
                null, "http://localhost", "fake-key", "openai");
        return new ReactLoopAgent(id, options, "/tmp", session, inbox, llm, registry, executor,
                assembler, null, noopCompaction());
    }

    private static ILlmRuntimePort llm(Runnable beforeStream) {
        return new ILlmRuntimePort() {
            @Override public void registerAdapter(String provider, LlmAdapter adapter) { }
            @Override public void unregisterAdapter(String provider) { }
            @Override public List<LlmAdapter.LlmProviderInfo> listProviders() { return List.of(); }
            @Override public List<LlmAdapter.LlmModelInfo> listModels(String provider) { return List.of(); }
            @Override public LlmAdapter.LlmResolvedModelInfo resolveModel(String provider, String model) {
                throw new UnsupportedOperationException();
            }
            @Override public Flow.Publisher<StreamChunk> stream(GenerateOptions options) {
                beforeStream.run();
                return subscriber -> {
                    subscriber.onSubscribe(new Flow.Subscription() {
                        @Override public void request(long n) { }
                        @Override public void cancel() { }
                    });
                    subscriber.onNext(new StreamChunk.BlockStart(0, "text"));
                    subscriber.onNext(new StreamChunk.TextDelta(0, "done"));
                    subscriber.onNext(new StreamChunk.BlockEnd(0, new TextBlock("done")));
                    subscriber.onNext(new StreamChunk.Finish(new FinishReason.Stop()));
                    subscriber.onComplete();
                };
            }
        };
    }

    private static CompactionEngine noopCompaction() {
        return new CompactionEngine() {
            @Override public CompletableFuture<CompactionResult> compactIfNeeded(
                    SessionLog session, AgentOptions options, CompactionTrigger trigger) {
                return CompletableFuture.completedFuture(null);
            }
            @Override public CompletableFuture<CompactionResult> compactNow(
                    SessionLog session, AgentOptions options) {
                return CompletableFuture.completedFuture(null);
            }
        };
    }

    private static SessionHeader header(String id) {
        return SessionHeader.create(id, Instant.now(), "/tmp", null);
    }

    private static Message message(String id) {
        return new Message(id, "user", List.of(new TextBlock(id)), new MessageSource.UserSource());
    }

    private static final class RecordingSession extends SessionLog {
        private final List<List<SessionEvent>> batches = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final AtomicInteger barriers;

        private RecordingSession(String id, AtomicInteger barriers) {
            super(id, ReactLoopAgentRecoveryTest.header(id));
            this.barriers = barriers;
        }

        @Override
        public synchronized List<SessionEvent> appendBatch(List<SessionEvent> batch) {
            batches.add(List.copyOf(batch));
            return super.appendBatch(batch);
        }

        @Override
        public void awaitPersistence() {
            barriers.incrementAndGet();
        }
    }
}
