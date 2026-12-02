package net.linlan.dsh.infrastructure.adapter.llm.deepseek;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import net.linlan.dsh.domain.llm.adapter.LlmAdapter;
import net.linlan.dsh.domain.llm.model.valobj.FinishReason;
import net.linlan.dsh.domain.llm.model.valobj.GenerateOptions;
import net.linlan.dsh.domain.llm.model.valobj.LlmErrorCodes;
import net.linlan.dsh.domain.llm.model.valobj.StreamChunk;
import net.linlan.dsh.domain.model.valobj.ToolCallBlock;
import net.linlan.dsh.infrastructure.adapter.llm.LlmAdapterFactory;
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

@DisplayName("DeepSeek 流式协议验收")
class DeepSeekAdapterAcceptanceTest {

    @Test
    @DisplayName("路由通过认证提供方签名，内容拒答返回 CONTENT_REFUSED")
    void routeSignsAndMapsStreamingRefusal() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] response = ("data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n"
                    + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"refusal\"}]}\n\n"
                    + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            DeepSeekAuthProvider auth = DeepSeekAuthProvider.bearer("provider-key");
            LlmAdapter route = new LlmAdapterFactory(new ObjectMapper(), auth).create("deepseek");
            List<StreamChunk> chunks = collect(route.stream(options(baseUrl)));

            StreamChunk.Finish finish = chunks.stream()
                    .filter(StreamChunk.Finish.class::isInstance)
                    .map(StreamChunk.Finish.class::cast)
                    .reduce((first, second) -> second)
                    .orElseThrow();
            FinishReason.Error error = assertInstanceOf(FinishReason.Error.class, finish.reason());
            assertEquals(LlmErrorCodes.CONTENT_REFUSED, error.failure().code());
            assertEquals("Bearer provider-key", authorization.get());
            assertTrue(chunks.stream().anyMatch(chunk -> chunk instanceof StreamChunk.TextDelta delta
                    && "partial".equals(delta.text())));
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("完整工具参数必须是 JSON object，非法调用不发布成功 BlockEnd")
    void rejectsInvalidCompletedToolArguments() throws Exception {
        for (String raw : List.of("{\"value\":\"unfinished", "[]", "null", "42", "{} {}")) {
            List<StreamChunk> chunks = streamResponse(toolResponse(raw, "tool_calls"));

            StreamChunk.Finish finish = lastFinish(chunks);
            FinishReason.Error error = assertInstanceOf(FinishReason.Error.class, finish.reason());
            assertEquals(LlmErrorCodes.INVALID_TOOL_ARGUMENTS, error.failure().code());
            assertTrue(error.failure().message().contains(raw));
            assertTrue(chunks.stream().noneMatch(chunk -> chunk instanceof StreamChunk.BlockEnd end
                    && end.block() instanceof ToolCallBlock));
        }

        List<StreamChunk> valid = streamResponse(toolResponse("{}", "tool_calls"));
        assertInstanceOf(FinishReason.ToolCalls.class, lastFinish(valid).reason());
        assertTrue(valid.stream().anyMatch(chunk -> chunk instanceof StreamChunk.BlockEnd end
                && end.block() instanceof ToolCallBlock call && "{}".equals(call.arguments())));
    }

    @Test
    @DisplayName("MaxTokens 和 Provider 原生错误优先于工具参数错误")
    void terminalReasonTakesPriorityOverInvalidToolArguments() throws Exception {
        List<StreamChunk> truncated = streamResponse(toolResponse("{\"value\":", "length"));
        assertInstanceOf(FinishReason.MaxTokens.class, lastFinish(truncated).reason());

        List<StreamChunk> refused = streamResponse(toolResponse("[]", "refusal"));
        FinishReason.Error error = assertInstanceOf(FinishReason.Error.class, lastFinish(refused).reason());
        assertEquals(LlmErrorCodes.CONTENT_REFUSED, error.failure().code());
    }

    @Test
    @DisplayName("多个非法工具调用保留第一个错误")
    void retainsFirstInvalidToolArgumentFailure() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String first = "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"first\","
                + "\"function\":{\"name\":\"first-tool\",\"arguments\":" + mapper.writeValueAsString("[]") + "}}]}}]}";
        String second = "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":1,\"id\":\"second\","
                + "\"function\":{\"name\":\"second-tool\",\"arguments\":" + mapper.writeValueAsString("42")
                + "}}]}}]}";
        String response = "data: " + first + "\n\ndata: " + second
                + "\n\ndata: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\ndata: [DONE]\n\n";

        FinishReason.Error error = assertInstanceOf(FinishReason.Error.class,
                lastFinish(streamResponse(response)).reason());
        assertTrue(error.failure().message().startsWith("Tool call \"first-tool\":"));
    }

    @Test
    @DisplayName("非流式回退同样拒绝非法工具参数")
    void nonStreamFallbackRejectsInvalidToolArguments() throws Exception {
        java.util.concurrent.atomic.AtomicInteger requests = new java.util.concurrent.atomic.AtomicInteger();
        ObjectMapper mapper = new ObjectMapper();
        String json = "{\"choices\":[{\"finish_reason\":\"tool_calls\",\"message\":{\"tool_calls\":[{"
                + "\"id\":\"call-1\",\"function\":{\"name\":\"write\",\"arguments\":"
                + mapper.writeValueAsString("[]") + "}}]}}]}";
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            boolean fallback = requests.getAndIncrement() > 0;
            byte[] body = (fallback ? json : ": ping\n\n").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            DeepSeekAdapter adapter = new DeepSeekAdapter(
                    new DeepSeekAdapterOptions(baseUrl, "key", 8192, 128000, 30000, List.of(), null), mapper);
            List<StreamChunk> chunks = collect(adapter.stream(options(baseUrl)));

            assertEquals(2, requests.get());
            FinishReason.Error error = assertInstanceOf(FinishReason.Error.class, lastFinish(chunks).reason());
            assertEquals(LlmErrorCodes.INVALID_TOOL_ARGUMENTS, error.failure().code());
            assertTrue(chunks.stream().noneMatch(chunk -> chunk instanceof StreamChunk.BlockEnd end
                    && end.block() instanceof ToolCallBlock));
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("旧错误码仍用于 malformed SSE，而不是内容拒答")
    void malformedResponseKeepsLegacyCode() {
        assertEquals("MALFORMED_RESPONSE", LlmErrorCodes.MALFORMED_RESPONSE);
        assertNotEquals(LlmErrorCodes.MALFORMED_RESPONSE, LlmErrorCodes.CONTENT_REFUSED);
    }

    private static String toolResponse(String arguments, String finishReason) throws Exception {
        String call = "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call-1\","
                + "\"function\":{\"name\":\"write\",\"arguments\":"
                + new ObjectMapper().writeValueAsString(arguments) + "}}]}}]}";
        return "data: " + call + "\n\ndata: {\"choices\":[{\"delta\":{},\"finish_reason\":\""
                + finishReason + "\"}]}\n\ndata: [DONE]\n\n";
    }

    private static List<StreamChunk> streamResponse(String response) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            DeepSeekAdapter adapter = new DeepSeekAdapter(
                    new DeepSeekAdapterOptions(baseUrl, "key", 8192, 128000, 30000, List.of(), null),
                    new ObjectMapper());
            return collect(adapter.stream(options(baseUrl)));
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

    private static GenerateOptions options(String baseUrl) {
        return new GenerateOptions("deepseek", "deepseek-chat", null, List.of(), null,
                List.of(), null, null, null, null, null, baseUrl, null, "openai");
    }

    private static List<StreamChunk> collect(Flow.Publisher<StreamChunk> publisher) throws Exception {
        List<StreamChunk> chunks = new java.util.concurrent.CopyOnWriteArrayList<>();
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        publisher.subscribe(new Flow.Subscriber<>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(StreamChunk item) {
                chunks.add(item);
            }

            @Override
            public void onError(Throwable throwable) {
                failure.set(throwable);
                completed.countDown();
            }

            @Override
            public void onComplete() {
                completed.countDown();
            }
        });
        assertTrue(completed.await(10, TimeUnit.SECONDS), "stream did not complete");
        if (failure.get() != null) {
            fail(failure.get());
        }
        return chunks;
    }
}
