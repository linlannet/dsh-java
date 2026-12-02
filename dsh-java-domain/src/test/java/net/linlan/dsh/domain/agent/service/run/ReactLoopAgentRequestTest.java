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
import net.linlan.dsh.domain.llm.model.valobj.TokenUsage;
import net.linlan.dsh.domain.model.entity.Message;
import net.linlan.dsh.domain.model.entity.MessageSource;
import net.linlan.dsh.domain.model.valobj.TextBlock;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.model.entity.SessionLog;
import net.linlan.dsh.domain.tool.service.ToolCallExecutor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Flow;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReactLoopAgentRequestTest {

    @Test
    void modelRequestUsesAgentReasoningEffort() {
        CapturingLlmRuntime llm = new CapturingLlmRuntime();
        ReactLoopAgent agent = buildAgent(llm);

        agent.send(Message.createUser(List.of(new TextBlock("hello")), new MessageSource.UserSource()),
                InboxTarget.NEXT_TURN, true);
        agent.whenIdle().join();

        assertEquals(1, llm.requests.size());
        GenerateOptions request = llm.requests.get(0);
        assertEquals("test-provider", request.provider());
        assertEquals("test-model", request.model());
        assertEquals("high", request.reasoningEffort());
    }

    private static ReactLoopAgent buildAgent(ILlmRuntimePort llm) {
        SessionLog session = new SessionLog("request-session",
                SessionHeader.create("request-session", Instant.now(), "/tmp", null));
        Inbox inbox = new Inbox(session, LoggingInboxNotifications.INSTANCE);
        InMemoryToolRegistry registry = new InMemoryToolRegistry();
        ToolCallExecutor executor = new ToolCallExecutor(registry, session, 1);
        AgentOptions options = new AgentOptions("test-channel", "test-provider", "test-model", 4096,
                "high", "http://localhost", "test-key", "openai");
        return new ReactLoopAgent("request-agent", options, "/tmp", session, inbox, llm, registry, executor,
                new ScopedSystemPromptAssembler("identity", "persona", List.of()), null, noopCompaction());
    }

    private static CompactionEngine noopCompaction() {
        return new CompactionEngine() {
            @Override
            public CompletableFuture<CompactionResult> compactIfNeeded(
                    SessionLog session, AgentOptions options, CompactionTrigger trigger) {
                return CompletableFuture.completedFuture(null);
            }

            @Override
            public CompletableFuture<CompactionResult> compactNow(SessionLog session, AgentOptions options) {
                return CompletableFuture.completedFuture(null);
            }
        };
    }

    private static Flow.Publisher<StreamChunk> completedResponse() {
        return subscriber -> subscriber.onSubscribe(new Flow.Subscription() {
            private boolean emitted;

            @Override
            public void request(long count) {
                if (emitted) {
                    return;
                }
                emitted = true;
                subscriber.onNext(new StreamChunk.BlockStart(0, "text"));
                subscriber.onNext(new StreamChunk.TextDelta(0, "done"));
                subscriber.onNext(new StreamChunk.BlockEnd(0, new TextBlock("done")));
                subscriber.onNext(new StreamChunk.Usage(new TokenUsage(1, 1)));
                subscriber.onNext(new StreamChunk.Finish(new FinishReason.Stop()));
                subscriber.onComplete();
            }

            @Override
            public void cancel() {
            }
        });
    }

    private static final class CapturingLlmRuntime implements ILlmRuntimePort {
        private final List<GenerateOptions> requests = new CopyOnWriteArrayList<>();

        @Override
        public void registerAdapter(String provider, LlmAdapter adapter) {
        }

        @Override
        public void unregisterAdapter(String provider) {
        }

        @Override
        public List<LlmAdapter.LlmProviderInfo> listProviders() {
            return List.of();
        }

        @Override
        public List<LlmAdapter.LlmModelInfo> listModels(String provider) {
            return List.of();
        }

        @Override
        public LlmAdapter.LlmResolvedModelInfo resolveModel(String provider, String model) {
            return new LlmAdapter.LlmResolvedModelInfo(provider, model, model, "test", List.of("text"),
                    new LlmAdapter.LlmModelContext(128000), 4096, null);
        }

        @Override
        public Flow.Publisher<StreamChunk> stream(GenerateOptions options) {
            requests.add(options);
            return completedResponse();
        }
    }
}
