package net.linlan.dsh.domain.agent.service.subagent;

import net.linlan.dsh.domain.agent.model.entity.AgentOptions;
import net.linlan.dsh.domain.agent.service.ScopedSystemPromptAssembler;
import net.linlan.dsh.domain.model.entity.ToolExecutionResult;
import net.linlan.dsh.domain.model.valobj.ToolSchema;
import net.linlan.dsh.domain.runtime.setting.IModelSettingQueryService;
import net.linlan.dsh.domain.runtime.setting.model.valobj.ModelSettingVO;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SubagentToolModelSelectionTest {

    private static final String PROVIDER_NAME = "spawn-in-process";

    @Test
    void usesDefaultSubagentModelBeforeParentOptions() {
        AgentOptions parent = options("parent-channel", "parent-provider", "parent-model", "high");
        AgentOptions defaults = options("child-channel", "child-provider", "child-model", null);
        CapturingProvider provider = new CapturingProvider(true);
        SubagentTool tool = tool(provider, parent, () -> defaults, settings());

        ToolExecutionResult result = tool.execute(Map.of("prompt", "work"), null).join();

        assertFalse(result.isError());
        AgentOptions child = provider.requests.get(0).options();
        assertEquals("child-provider", child.provider());
        assertEquals("child-model", child.model());
        assertEquals("http://child-channel.example/v1", child.baseUrl());
        assertEquals("child-channel-key", child.apiKey());
    }

    @Test
    void explicitRouteRebuildsCredentialsAndClearsInheritedEffort() {
        AgentOptions parent = options("parent-channel", "parent-provider", "parent-model", "high");
        AgentOptions defaults = options("child-channel", "child-provider", "child-model", "medium");
        CapturingProvider provider = new CapturingProvider(true);
        SubagentTool tool = tool(provider, parent, () -> defaults, settings(
                setting("selected-channel", "selected-provider", "selected-model", true)
        ));

        ToolExecutionResult result = tool.execute(Map.of(
                "prompt", "work",
                "provider", "selected-provider",
                "model", "selected-model"
        ), null).join();

        assertFalse(result.isError());
        AgentOptions child = provider.requests.get(0).options();
        assertEquals("selected-channel", child.channelCode());
        assertEquals("selected-provider", child.provider());
        assertEquals("selected-model", child.model());
        assertEquals("http://selected-channel.example/v1", child.baseUrl());
        assertEquals("selected-channel-key", child.apiKey());
        assertEquals("openai", child.protocol());
        assertNull(child.reasoningEffort());
        assertEquals(defaults.maxTokens(), child.maxTokens());
        assertEquals(defaults.approvalMode(), child.approvalMode());

        tool.execute(Map.of(
                "prompt", "work",
                "provider", "selected-provider",
                "model", "selected-model",
                "reasoning_effort", " LOW "
        ), null).join();
        assertEquals("low", provider.requests.get(1).options().reasoningEffort());
    }

    @Test
    void usesParentOptionsWhenDefaultResolverIsAbsent() {
        AgentOptions parent = options("parent-channel", "parent-provider", "parent-model", "high");
        CapturingProvider provider = new CapturingProvider(true);
        SubagentTool tool = tool(provider, parent, null, settings());

        tool.execute(Map.of("prompt", "work"), null).join();

        assertEquals("parent-model", provider.requests.get(0).options().model());
        assertEquals("high", provider.requests.get(0).options().reasoningEffort());
    }

    @Test
    void effortOnlyUsesDefaultRouteAndNormalizesEffort() {
        AgentOptions parent = options("parent-channel", "parent-provider", "parent-model", "low");
        AgentOptions defaults = options("child-channel", "child-provider", "child-model", null);
        CapturingProvider provider = new CapturingProvider(true);
        SubagentTool tool = tool(provider, parent, () -> defaults, settings());

        ToolExecutionResult result = tool.execute(Map.of(
                "prompt", "work", "reasoning_effort", " HIGH "
        ), null).join();

        assertFalse(result.isError());
        AgentOptions child = provider.requests.get(0).options();
        assertEquals("child-provider", child.provider());
        assertEquals("child-model", child.model());
        assertEquals("high", child.reasoningEffort());
    }

    @Test
    void defaultResolverIsReadForEveryDelegation() {
        AtomicReference<AgentOptions> current = new AtomicReference<>(
                options("a-channel", "a-provider", "model-a", null));
        CapturingProvider provider = new CapturingProvider(true);
        SubagentTool tool = tool(provider, options("parent", "parent", "parent", null),
                current::get, settings());

        tool.execute(Map.of("prompt", "first"), null).join();
        current.set(options("b-channel", "b-provider", "model-b", null));
        tool.execute(Map.of("prompt", "second"), null).join();

        assertEquals(List.of("model-a", "model-b"), provider.requests.stream()
                .map(request -> request.options().model()).toList());
    }

    @Test
    void rejectsInvalidExplicitRoutesBeforeStartingProvider() {
        CapturingProvider provider = new CapturingProvider(true);
        SubagentTool tool = tool(provider,
                options("parent", "parent-provider", "parent-model", "high"),
                () -> options("child", "child-provider", "child-model", null),
                settings(
                        setting("disabled", "disabled-provider", "disabled-model", false),
                        setting("duplicate-a", "duplicate-provider", "duplicate-model", true),
                        setting("duplicate-b", "duplicate-provider", "duplicate-model", true)
                ));
        List<Map<String, Object>> calls = new ArrayList<>();
        calls.add(Map.of("prompt", "work", "provider", "child-provider"));
        calls.add(Map.of("prompt", "work", "model", "child-model"));
        calls.add(Map.of("prompt", "work", "provider", "missing", "model", "missing"));
        calls.add(Map.of("prompt", "work", "provider", "disabled-provider", "model", "disabled-model"));
        calls.add(Map.of("prompt", "work", "provider", "duplicate-provider", "model", "duplicate-model"));
        calls.add(Map.of("prompt", "work", "provider", 1, "model", "child-model"));

        for (Map<String, Object> call : calls) {
            ToolExecutionResult result = tool.execute(call, null).join();
            ToolExecutionResult.Failure failure = assertInstanceOf(ToolExecutionResult.Failure.class, result);
            assertEquals("INVALID_ARGS", failure.error().info().code());
        }
        assertTrue(provider.requests.isEmpty());
    }

    @Test
    void outOfProcessProviderDoesNotExposeOrAcceptModelSelection() {
        AgentOptions parent = options("parent", "parent-provider", "parent-model", "high");
        CapturingProvider provider = new CapturingProvider(false);
        SubagentTool tool = tool(provider, parent,
                () -> options("child", "child-provider", "child-model", null), settings());

        Map<String, Object> properties = properties(tool);
        assertFalse(properties.containsKey("model"));
        assertFalse(properties.containsKey("provider"));
        assertFalse(properties.containsKey("reasoning_effort"));

        tool.execute(Map.of("prompt", "ordinary"), null).join();
        assertEquals("parent-model", provider.requests.get(0).options().model());
        ToolExecutionResult.Failure failure = assertInstanceOf(ToolExecutionResult.Failure.class,
                tool.execute(Map.of("prompt", "work", "reasoning_effort", "low"), null).join());
        assertEquals("INVALID_ARGS", failure.error().info().code());
        assertEquals(1, provider.requests.size());
    }

    @Test
    void defaultRouteDoesNotLeakIntoModelFacingPromptOrSchema() {
        AgentOptions defaults = options("secret-channel", "secret-default-provider", "secret-default-model", null);
        CapturingProvider provider = new CapturingProvider(true);
        SubagentTool tool = tool(provider,
                options("parent", "parent-provider", "parent-model", null), () -> defaults, settings());
        ToolSchema schema = new ToolSchema(tool.name(), tool.description(), tool.parameters());

        var assembly = new ScopedSystemPromptAssembler("identity", "persona", List.of())
                .assemble("agent", options("parent", "parent-provider", "parent-model", null),
                        ".", List.of(schema))
                .join();
        String modelFacing = assembly.system() + assembly.tools();

        assertFalse(modelFacing.contains("secret-default-provider"));
        assertFalse(modelFacing.contains("secret-default-model"));
        assertFalse(modelFacing.contains("secret-channel-key"));
    }

    @Test
    void keepsProviderDefaultFallbackWhenNoParentOrResolverExists() {
        CapturingProvider provider = new CapturingProvider(true);
        SubagentTool tool = tool(provider, null, null, settings());

        tool.execute(Map.of("prompt", "work"), null).join();

        assertNull(provider.requests.get(0).options());
    }

    private static SubagentTool tool(
            CapturingProvider provider,
            AgentOptions parent,
            SubagentModelResolver defaults,
            IModelSettingQueryService settings
    ) {
        SubagentRegistry registry = new SubagentRegistry();
        registry.register(provider);
        return new SubagentTool(registry, PROVIDER_NAME, "subagent", () -> parent,
                "parent-session", defaults, settings);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(SubagentTool tool) {
        return (Map<String, Object>) tool.parameters().get("properties");
    }

    private static AgentOptions options(String channel, String provider, String model, String effort) {
        return new AgentOptions(channel, provider, model, 4096, effort,
                "http://" + channel + ".example/v1", channel + "-key", "openai");
    }

    private static ModelSettingVO setting(String channel, String provider, String model, boolean enabled) {
        return new ModelSettingVO(channel, channel, provider, model,
                "http://" + channel + ".example/v1", channel + "-key", "openai",
                enabled, false, Instant.parse("2026-01-01T00:00:00Z"));
    }

    private static IModelSettingQueryService settings(ModelSettingVO... values) {
        List<ModelSettingVO> settings = List.of(values);
        return new IModelSettingQueryService() {
            @Override
            public List<ModelSettingVO> queryAll() {
                return settings;
            }

            @Override
            public Optional<ModelSettingVO> findByChannelCode(String channelCode) {
                return settings.stream().filter(setting -> setting.channelCode().equals(channelCode)).findFirst();
            }

            @Override
            public Optional<ModelSettingVO> findActive() {
                return Optional.empty();
            }
        };
    }

    private static final class CapturingProvider implements SubagentProvider {
        private final boolean localAgent;
        private final List<SubagentStartRequest> requests = new ArrayList<>();

        private CapturingProvider(boolean localAgent) {
            this.localAgent = localAgent;
        }

        @Override
        public String name() {
            return PROVIDER_NAME;
        }

        @Override
        public CompletableFuture<SubagentResult> start(SubagentStartRequest request) {
            requests.add(request);
            return CompletableFuture.completedFuture(new SubagentResult("completed", List.of(), "run-1"));
        }

        @Override
        public SubagentCapabilities capabilities() {
            return new SubagentCapabilities(true, true, localAgent);
        }
    }
}
