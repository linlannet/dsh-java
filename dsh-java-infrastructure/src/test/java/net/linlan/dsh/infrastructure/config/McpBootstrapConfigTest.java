package net.linlan.dsh.infrastructure.config;

import net.linlan.dsh.infrastructure.adapter.extension.McpRuntime;
import org.junit.jupiter.api.Test;
import org.springframework.context.event.ContextClosedEvent;

import java.util.List;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class McpBootstrapConfigTest {

    @Test
    void runMapsIndependentServerRowsInConfiguredOrder() {
        HarnessExtensionsProperties properties = new HarnessExtensionsProperties();
        HarnessExtensionsProperties.McpServer first = server("first", "command-a");
        HarnessExtensionsProperties.McpServer blank = server(" ", "ignored");
        HarnessExtensionsProperties.McpServer second = server("second", "command-b");
        properties.getMcp().setServers(List.of(first, blank, second));
        McpRuntime runtime = mock(McpRuntime.class);
        McpBootstrapConfig config = new McpBootstrapConfig(properties, runtime);

        config.run(null);

        verify(runtime).connectAll(argThat(configs ->
                configs.size() == 2
                        && configs.get(0).name().equals("first")
                        && configs.get(0).command().equals("command-a")
                        && configs.get(1).name().equals("second")
                        && configs.get(1).command().equals("command-b")));
    }

    @Test
    void contextCloseDisconnectsAllServers() {
        McpRuntime runtime = mock(McpRuntime.class);
        McpBootstrapConfig config = new McpBootstrapConfig(new HarnessExtensionsProperties(), runtime);

        config.onApplicationEvent(mock(ContextClosedEvent.class));

        verify(runtime).disconnectAll();
    }

    private static HarnessExtensionsProperties.McpServer server(String name, String command) {
        HarnessExtensionsProperties.McpServer server = new HarnessExtensionsProperties.McpServer();
        server.setName(name);
        server.setCommand(command);
        return server;
    }
}
