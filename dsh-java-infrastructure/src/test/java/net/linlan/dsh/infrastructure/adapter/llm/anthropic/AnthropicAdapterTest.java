package net.linlan.dsh.infrastructure.adapter.llm.anthropic;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import net.linlan.dsh.domain.llm.model.valobj.FinishReason;
import net.linlan.dsh.domain.llm.model.valobj.GenerateOptions;
import net.linlan.dsh.domain.llm.model.valobj.LlmErrorCodes;
import net.linlan.dsh.domain.llm.model.valobj.StreamChunk;
import net.linlan.dsh.domain.model.valobj.ToolCallBlock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Anthropic 完整工具参数校验")
class AnthropicAdapterTest {

    @Test
    void rejectsInvalidArgumentsAndAcceptsJsonObject() throws Exception {
        for (String raw : List.of("{\"value\":\"unfinished", "[]", "null", "42", "{} {}")) {
            List<StreamChunk> chunks = streamResponse(toolEvents(0, "write", raw)
                    + messageEvents("tool_use", false));

            FinishReason.Error error = assertInstanceOf(FinishReason.Error.class, lastFinish(chunks).reason());
            assertEquals(LlmErrorCodes.INVALID_TOOL_ARGUMENTS, error.failure().code());
            assertTrue(error.failure().message().contains(raw));
            assertTrue(chunks.stream().noneMatch(chunk -> chunk instanceof StreamChunk.BlockEnd end
                    && end.block() instanceof ToolCallBlock));
        }

        List<StreamChunk> valid = streamResponse(toolEvents(0, "write", "{}")
                + messageEvents("tool_use", false));
        assertInstanceOf(FinishReason.ToolCalls.class, lastFinish(valid).reason());
        assertTrue(valid.stream().anyMatch(chunk -> chunk instanceof StreamChunk.BlockEnd end
                && end.block() instanceof ToolCallBlock call && "{}".equals(call.arguments())));
    }

    @Test
    void preservesMaxTokensAndNativeProviderFailure() throws Exception {
        List<StreamChunk> truncated = streamResponse(toolEvents(0, "write", "{\"value\":")
                + messageEvents("max_tokens", false));
        assertInstanceOf(FinishReason.MaxTokens.class, lastFinish(truncated).reason());

        List<StreamChunk> failed = streamResponse(toolEvents(0, "write", "[]")
                + messageEvents("tool_use", true));
        FinishReason.Error error = assertInstanceOf(FinishReason.Error.class, lastFinish(failed).reason());
        assertEquals(LlmErrorCodes.SERVER, error.failure().code());
        assertEquals("upstream failure", error.failure().message());
    }

    @Test
    void retainsFirstInvalidToolArgumentFailure() throws Exception {
        String response = toolEvents(0, "first-tool", "[]")
                + toolEvents(1, "second-tool", "42")
                + messageEvents("tool_use", false);

        FinishReason.Error error = assertInstanceOf(FinishReason.Error.class,
                lastFinish(streamResponse(response)).reason());
        assertTrue(error.failure().message().startsWith("Tool call \"first-tool\":"));
    }

    private static String toolEvents(int index, String name, String arguments) throws Exception {
        String serializedArguments = new ObjectMapper().writeValueAsString(arguments);
        return "data: {\"type\":\"content_block_start\",\"index\":" + index
                + ",\"content_block\":{\"type\":\"tool_use\",\"id\":\"call-" + index
                + "\",\"name\":\"" + name + "\"}}\n\n"
                + "data: {\"type\":\"content_block_delta\",\"index\":" + index
                + ",\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":"
                + serializedArguments + "}}\n\n"
                + "data: {\"type\":\"content_block_stop\",\"index\":" + index + "}\n\n";
    }

    private static String messageEvents(String stopReason, boolean providerError) {
        if (providerError) {
            return "data: {\"type\":\"error\",\"error\":{\"message\":\"upstream failure\"}}\n\n";
        }
        return "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"" + stopReason
                + "\"}}\n\ndata: {\"type\":\"message_stop\"}\n\n";
    }

    private static List<StreamChunk> streamResponse(String response) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            AnthropicAdapter adapter = new AnthropicAdapter("anthropic", new ObjectMapper());
            GenerateOptions options = new GenerateOptions("anthropic", "claude-test", null, List.of(), null,
                    List.of(), null, null, null, null, null, baseUrl, "key", "anthropic");
            return collect(adapter.stream(options));
        } finally {
            server.stop(0);
        }
    }

    private static StreamChunk.Finish lastFinish(List<StreamChunk> chunks) {
        return chunks.stream()
                .filter(StreamChunk.Finish.class::isInstance)
                .map(StreamChunk.Finish.class::cast)
                .reduce((first, second) -> second)
                .orElseThrow();
    }

    private static List<StreamChunk> collect(Flow.Publisher<StreamChunk> publisher) throws Exception {
        List<StreamChunk> chunks = new java.util.concurrent.CopyOnWriteArrayList<>();
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        publisher.subscribe(new Flow.Subscriber<>() {
            @Override public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override public void onNext(StreamChunk item) {
                chunks.add(item);
            }

            @Override public void onError(Throwable throwable) {
                failure.set(throwable);
                completed.countDown();
            }

            @Override public void onComplete() {
                completed.countDown();
            }
        });
        assertTrue(completed.await(10, TimeUnit.SECONDS), "stream did not complete");
        if (failure.get() != null) fail(failure.get());
        return chunks;
    }
}
