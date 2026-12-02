package net.linlan.dsh.domain.tool.mcp;

import net.linlan.dsh.domain.agent.service.run.tool.InMemoryToolRegistry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McpBootstrapTest {

    @Test
    void connectsServersInOrderAndContinuesAfterPartialFailures() {
        FakeClient alpha = new FakeClient("alpha-one", "alpha-two");
        FakeClient connectDown = new FakeClient(true);
        FakeClient omega = new FakeClient("omega-one");
        InMemoryToolRegistry registry = new InMemoryToolRegistry();
        List<String> attempts = new ArrayList<>();
        McpBootstrap bootstrap = new McpBootstrap(registry, config -> {
            attempts.add(config.name());
            if ("factory-down".equals(config.name())) {
                throw new IllegalStateException("factory failed");
            }
            return switch (config.name()) {
                case "alpha" -> alpha;
                case "connect-down" -> connectDown;
                case "omega" -> omega;
                default -> throw new IllegalArgumentException("unexpected server");
            };
        });

        int registered = bootstrap.connectAll(List.of(
                config("alpha"), config("factory-down"), config("connect-down"), config("omega")));

        assertEquals(3, registered);
        assertEquals(List.of("alpha", "factory-down", "connect-down", "omega"), attempts);
        assertEquals(Set.of("alpha", "omega"), Set.copyOf(bootstrap.connectedServers()));
        assertTrue(registry.lookup("mcp__alpha__alpha-one").isPresent());
        assertTrue(registry.lookup("mcp__omega__omega-one").isPresent());
        assertEquals(1, connectDown.disconnectCount);
        assertEquals(2, bootstrap.errors().size());
    }

    @Test
    void replacingServerDisposesOldToolsAndDisconnectsOldClient() {
        FakeClient oldClient = new FakeClient("old-tool");
        FakeClient newClient = new FakeClient("new-tool");
        InMemoryToolRegistry registry = new InMemoryToolRegistry();
        List<FakeClient> clients = new ArrayList<>(List.of(oldClient, newClient));
        McpBootstrap bootstrap = new McpBootstrap(registry, config -> clients.remove(0));

        assertEquals(1, bootstrap.connectAndRegister(config("local")));
        assertEquals(1, bootstrap.connectAndRegister(config("local")));

        assertEquals(1, oldClient.disconnectCount);
        assertTrue(registry.lookup("mcp__local__old-tool").isEmpty());
        assertTrue(registry.lookup("mcp__local__new-tool").isPresent());
        assertEquals(List.of("local"), bootstrap.connectedServers());
    }

    @Test
    void partialToolRegistrationFailureRollsBackToolsAndConnectionState() {
        FakeClient client = new FakeClient("first", "second");
        InMemoryToolRegistry registry = new InMemoryToolRegistry();
        McpToolAdapter existing = new McpToolAdapter(
                "local", descriptor("second"), new FakeClient(), 60_000L);
        Runnable existingDisposer = registry.register(existing);
        McpBootstrap bootstrap = new McpBootstrap(registry, config -> client);

        assertEquals(0, bootstrap.connectAndRegister(config("local")));

        assertTrue(registry.lookup("mcp__local__first").isEmpty());
        assertSame(existing, registry.lookup("mcp__local__second").orElseThrow());
        assertFalse(bootstrap.isConnected("local"));
        assertEquals(1, client.disconnectCount);
        assertEquals(1, bootstrap.errors().size());
        existingDisposer.run();
    }

    @Test
    void disconnectAllDisposesToolsAndClosesEveryClient() {
        FakeClient alpha = new FakeClient("one");
        FakeClient omega = new FakeClient("two");
        InMemoryToolRegistry registry = new InMemoryToolRegistry();
        McpBootstrap bootstrap = new McpBootstrap(registry, config ->
                "alpha".equals(config.name()) ? alpha : omega);
        bootstrap.connectAll(List.of(config("alpha"), config("omega")));

        bootstrap.disconnectAll();

        assertTrue(registry.all().isEmpty());
        assertTrue(bootstrap.connectedServers().isEmpty());
        assertEquals(1, alpha.disconnectCount);
        assertEquals(1, omega.disconnectCount);
    }

    private static McpServerConfig config(String name) {
        return new McpServerConfig(name, "node", List.of("server.js"), Map.of(), null);
    }

    private static IMcpClient.McpToolDescriptor descriptor(String name) {
        return new IMcpClient.McpToolDescriptor(name, name, Map.of("type", "object"));
    }

    private static final class FakeClient implements IMcpClient {
        private final List<McpToolDescriptor> tools;
        private final boolean failConnect;
        private boolean connected;
        private int disconnectCount;

        private FakeClient(String... toolNames) {
            this(false, toolNames);
        }

        private FakeClient(boolean failConnect, String... toolNames) {
            this.failConnect = failConnect;
            this.tools = java.util.Arrays.stream(toolNames)
                    .map(McpBootstrapTest::descriptor)
                    .toList();
        }

        @Override
        public CompletableFuture<Void> connect() {
            if (failConnect) {
                return CompletableFuture.failedFuture(new IllegalStateException("connect failed"));
            }
            connected = true;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> disconnect() {
            disconnectCount++;
            connected = false;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public CompletableFuture<List<McpToolDescriptor>> listTools() {
            return CompletableFuture.completedFuture(tools);
        }

        @Override
        public CompletableFuture<McpToolResult> callTool(String toolName, Map<String, Object> arguments) {
            return CompletableFuture.completedFuture(new McpToolResult(List.of(), false));
        }
    }
}
