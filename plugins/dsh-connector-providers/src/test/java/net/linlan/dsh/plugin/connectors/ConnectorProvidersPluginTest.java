package net.linlan.dsh.plugin.connectors;

import net.linlan.dsh.domain.spi.ConnectorAccountProvider;
import net.linlan.dsh.domain.spi.PluginContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectorProvidersPluginTest {

    private static final class StubContext implements PluginContext {
        private final Map<String, String> config = new HashMap<>();
        final List<String> registered = new ArrayList<>();

        StubContext with(String key, String value) {
            config.put(key, value);
            return this;
        }

        @Override
        public String pluginId() {
            return "dsh-connector-providers";
        }

        @Override
        public AutoCloseable registerTool(net.linlan.dsh.domain.model.entity.ToolDefinition tool) {
            return () -> { };
        }

        @Override
        public AutoCloseable registerConnectorAccount(ConnectorAccountProvider provider) {
            registered.add(provider.connectorId());
            return () -> { };
        }

        @Override
        public void registerDisposer(AutoCloseable disposer) {
        }

        @Override
        public AutoCloseable subscribe(String eventName, net.linlan.dsh.domain.spi.PluginEventHandler handler) {
            return () -> { };
        }

        @Override
        public void emit(String eventName, Object payload) {
        }

        @Override
        public AutoCloseable registerHook(String hookPoint, net.linlan.dsh.domain.spi.PluginHook hook) {
            return () -> { };
        }

        @Override
        public Optional<String> getConfig(String key) {
            return Optional.ofNullable(config.get(key));
        }

        @Override
        public AutoCloseable registerSystemPrompt(String name, int order, String text) {
            return () -> { };
        }
    }

    @Test
    void registersFeishuWecomDingtalkAlways() {
        StubContext ctx = new StubContext();
        new ConnectorProvidersPlugin().configure(ctx);

        assertTrue(ctx.registered.contains("feishu"));
        assertTrue(ctx.registered.contains("wecom"));
        assertTrue(ctx.registered.contains("dingtalk"));
    }

    @Test
    void doesNotRegisterNotionWithoutCredentials() {
        StubContext ctx = new StubContext();
        new ConnectorProvidersPlugin().configure(ctx);

        assertFalse(ctx.registered.contains("notion"));
        assertFalse(ctx.registered.contains("linear"));
    }

    @Test
    void registersNotionWhenCredentialsConfigured() {
        StubContext ctx = new StubContext()
                .with("notion.clientId", "nid")
                .with("notion.clientSecret", "nsec");
        new ConnectorProvidersPlugin().configure(ctx);

        assertTrue(ctx.registered.contains("notion"));
    }

    @Test
    void registersLinearWhenCredentialsConfigured() {
        StubContext ctx = new StubContext()
                .with("linear.clientId", "lid")
                .with("linear.clientSecret", "lsec");
        new ConnectorProvidersPlugin().configure(ctx);

        assertTrue(ctx.registered.contains("linear"));
    }

    @Test
    void registrationOrderAndCountWithAllProviders() {
        StubContext ctx = new StubContext()
                .with("notion.clientId", "nid").with("notion.clientSecret", "nsec")
                .with("linear.clientId", "lid").with("linear.clientSecret", "lsec");
        new ConnectorProvidersPlugin().configure(ctx);

        assertEquals(List.of("feishu", "wecom", "dingtalk", "notion", "linear"), ctx.registered);
    }
}
