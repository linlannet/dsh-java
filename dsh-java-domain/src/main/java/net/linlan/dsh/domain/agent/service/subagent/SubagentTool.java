package net.linlan.dsh.domain.agent.service.subagent;

import net.linlan.dsh.domain.agent.model.entity.AgentOptions;
import net.linlan.dsh.domain.agent.model.valobj.ApprovalModeVO;
import net.linlan.dsh.domain.model.valobj.ContentBlock;
import net.linlan.dsh.domain.model.valobj.TextBlock;
import net.linlan.dsh.domain.model.entity.ToolDefinition;
import net.linlan.dsh.domain.model.entity.ToolExecutionResult;
import net.linlan.dsh.domain.model.entity.ToolRunContext;
import net.linlan.dsh.domain.runtime.setting.IModelSettingQueryService;
import net.linlan.dsh.domain.runtime.setting.model.valobj.ModelSettingVO;
import net.linlan.dsh.domain.tool.model.error.ToolArgsError;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * SubagentTool 表示子智能体调用的领域工具定义。
 */
public class SubagentTool implements ToolDefinition {

    private static final String DEFAULT_TOOL_NAME = "subagent";
    private static final int DEFAULT_MAX_TOKENS = 4096;

    private final String toolName;
    private final SubagentRegistry registry;
    private final String providerName;
    private final Supplier<AgentOptions> parentOptionsSupplier;
    private final String parentSessionId;
    private final SubagentModelResolver defaultModelResolver;
    private final IModelSettingQueryService modelSettingQueryService;
    private final AtomicInteger nameCounter = new AtomicInteger(0);

    /**
     * 初始化子智能体工具。
     * <p>流程：注册可用提供者 → 校验工具参数 → 调用目标子智能体。</p>
     */
    public SubagentTool(
            SubagentRegistry registry,
            String providerName
    ) {
        this(registry, providerName, DEFAULT_TOOL_NAME);
    }

    /**
     * 初始化指定提供者名称的子智能体工具。
     * <p>流程：按 providerName 选择提供者 → 校验工具参数 → 调用目标子智能体。</p>
     */
    public SubagentTool(
            SubagentRegistry registry,
            String providerName,
            String toolName
    ) {
        this(registry, providerName, toolName, (Supplier<AgentOptions>) null);
    }

    /**
     * 初始化从父 Agent 动态读取模型渠道的子智能体工具。
     */
    public SubagentTool(
            SubagentRegistry registry,
            String providerName,
            String toolName,
            Supplier<AgentOptions> parentOptionsSupplier
    ) {
        this(registry, providerName, toolName, parentOptionsSupplier, null);
    }

    /**
     * 初始化携带父会话 id 的子智能体工具。
     * <p>父会话 id 用于将初始委派任务标记为 agent-message 来源。</p>
     */
    public SubagentTool(
            SubagentRegistry registry,
            String providerName,
            String toolName,
            Supplier<AgentOptions> parentOptionsSupplier,
            String parentSessionId
    ) {
        this(registry, providerName, toolName, parentOptionsSupplier, parentSessionId, null, null);
    }

    /**
     * 初始化支持实时默认模型和显式路由的进程内子智能体工具。
     */
    public SubagentTool(
            SubagentRegistry registry,
            String providerName,
            String toolName,
            Supplier<AgentOptions> parentOptionsSupplier,
            String parentSessionId,
            SubagentModelResolver defaultModelResolver,
            IModelSettingQueryService modelSettingQueryService
    ) {
        this.registry = registry;
        this.providerName = providerName;
        this.toolName = toolName;
        this.parentOptionsSupplier = parentOptionsSupplier;
        this.parentSessionId = parentSessionId;
        this.defaultModelResolver = defaultModelResolver;
        this.modelSettingQueryService = modelSettingQueryService;
    }

    @Override
    public String name() {
        return toolName;
    }
    /**
     * 返回 description。
     * 流程：应用领域规则 → 更新领域对象 → 返回结果。
     * @return 方法执行结果。
     */


    @Override
    public String description() {
        return """
                Delegate a task to a subagent (child agent). The subagent runs in its own \
                session with its own context and tools. Use this for complex subtasks that \
                benefit from focused multi-step reasoning. The subagent's final answer is \
                returned as this tool's result.""";
    }
    /**
     * 返回 parameters。
     * 流程：应用领域规则 → 更新领域对象 → 返回结果。
     * @return 方法执行结果。
     */


    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("type", "object");

        Map<String, Object> properties = new LinkedHashMap<>();

        Map<String, Object> promptProp = new LinkedHashMap<>();
        promptProp.put("type", "string");
        promptProp.put("description", "The task description / prompt for the subagent.");
        properties.put("prompt", promptProp);

        Map<String, Object> bgProp = new LinkedHashMap<>();
        bgProp.put("type", "boolean");
        bgProp.put("description", "If true, run the subagent in the background (default: false).");
        properties.put("run_in_background", bgProp);

        Map<String, Object> nameProp = new LinkedHashMap<>();
        nameProp.put("type", "string");
        nameProp.put("description", "Optional sibling-unique name for the subagent.");
        properties.put("name", nameProp);

        if (registry.resolve(providerName).capabilities().localAgent()) {
            Map<String, Object> modelProp = new LinkedHashMap<>();
            modelProp.put("type", "string");
            modelProp.put("description", "Exact model id for the subagent. Supply it together with `provider`.");
            properties.put("model", modelProp);

            Map<String, Object> providerProp = new LinkedHashMap<>();
            providerProp.put("type", "string");
            providerProp.put("description", "Exact provider id for the subagent. Supply it together with `model`.");
            properties.put("provider", providerProp);

            Map<String, Object> effortProp = new LinkedHashMap<>();
            effortProp.put("type", "string");
            effortProp.put("description", "Optional reasoning effort id. Without an explicit route, it applies to the default subagent model.");
            properties.put("reasoning_effort", effortProp);
        }

        props.put("properties", properties);
        props.put("required", List.of("prompt"));

        return props;
    }
    /**
     * 返回 output Schema。
     * 流程：应用领域规则 → 更新领域对象 → 返回结果。
     * @return 方法执行结果。
     */


    @Override
    public Map<String, Object> outputSchema() {
        return Map.of();
    }

    @Override
    /**
     * 执行工具调用。
     * 流程：应用领域规则 → 更新领域对象 → 返回结果。
     * @param args 启动参数。
     * @param exec exec参数。
     * @return 方法执行结果。
     */

    @SuppressWarnings("unchecked")
    public CompletableFuture<ToolExecutionResult> execute(Object args, ToolRunContext exec) {
        Map<String, Object> argMap;
        if (args instanceof Map) {
            argMap = (Map<String, Object>) args;
        } else {
            return CompletableFuture.completedFuture(
                    ToolExecutionResult.fail("Invalid args type", "BAD_ARGS")
            );
        }

        String prompt = argMap.get("prompt") instanceof String s ? s : "";
        if (prompt.isEmpty()) {
            return CompletableFuture.completedFuture(
                    ToolExecutionResult.fail("prompt is required", "MISSING_PROMPT")
            );
        }

        SubagentProvider provider = registry.resolve(providerName);
        AgentOptions childOptions;
        try {
            childOptions = resolveChildOptions(argMap, provider.capabilities().localAgent());
        } catch (ToolArgsError error) {
            return CompletableFuture.completedFuture(ToolExecutionResult.fail(error.toFailure()));
        }

        String requestedName = argMap.get("name") instanceof String n && !n.isBlank() ? n.trim() : null;
        String agentName = requestedName != null
                ? requestedName
                : providerName + "-" + nameCounter.incrementAndGet();

        SubagentProvider.SubagentStartRequest request = new SubagentProvider.SubagentStartRequest(
                prompt,
                childOptions,
                parentSessionId,
                0,              // delegationDepth (top-level)
                List.of(),      // enabledTools (all)
                List.of(),      // allowedToolNames (all)
                agentName
        );

        return provider.start(request).<ToolExecutionResult>thenApply(result -> {
            List<ContentBlock> content = new ArrayList<>();
            content.add(new TextBlock("started subagent " + agentName));
            if (result.output() != null && !result.output().isEmpty()) {
                content.addAll(result.output());
            } else {
                content.add(new TextBlock(
                        "[subagent ended with reason: " + result.stopReason() + " and no output]"
                ));
            }

            if ("error".equals(result.stopReason()) || "aborted".equals(result.stopReason())) {
                return ToolExecutionResult.fail(
                        "Subagent ended with reason: " + result.stopReason(),
                        "SUBAGENT_" + result.stopReason().toUpperCase()
                );
            }

            return new ToolExecutionResult.Success(null, content,
                    Map.of("kind", "activation", "name", agentName), List.of(), false);
        }).exceptionally(e -> ToolExecutionResult.fail(
                "Subagent execution failed: " + e.getMessage(),
                "SUBAGENT_ERROR"
        ));
    }

    private AgentOptions resolveChildOptions(Map<String, Object> args, boolean localAgent) {
        String model = optionalText(args, "model");
        String provider = optionalText(args, "provider");
        String reasoningEffort = optionalText(args, "reasoning_effort");
        boolean hasModelRequest = model != null || provider != null || reasoningEffort != null;

        if (!localAgent) {
            if (hasModelRequest) {
                throw new ToolArgsError("model selection is only supported by in-process subagents");
            }
            return parentOptionsSupplier == null ? null : parentOptionsSupplier.get();
        }
        if ((model == null) != (provider == null)) {
            throw new ToolArgsError("child LLM `provider` and `model` must be supplied together");
        }

        if (model == null) {
            AgentOptions defaults = defaultOptions();
            if (reasoningEffort == null) {
                return defaults;
            }
            if (defaults == null) {
                throw new ToolArgsError("reasoning_effort requires an effective subagent model");
            }
            return defaults.withReasoningEffort(reasoningEffort);
        }

        ModelSettingVO setting = resolveExplicitRoute(provider, model);
        AgentOptions defaults = defaultOptions();
        Integer maxTokens = defaults == null || defaults.maxTokens() == null
                ? DEFAULT_MAX_TOKENS : defaults.maxTokens();
        ApprovalModeVO approvalMode = defaults == null || defaults.approvalMode() == null
                ? ApprovalModeVO.REQUEST_APPROVAL : defaults.approvalMode();
        AgentOptions selected = new AgentOptions(
                setting.channelCode(),
                setting.providerCode(),
                setting.modelCode(),
                maxTokens,
                null,
                setting.baseUrl(),
                setting.apiKeyRef(),
                setting.protocol(),
                approvalMode
        );
        return selected.withReasoningEffort(reasoningEffort);
    }

    private AgentOptions defaultOptions() {
        if (defaultModelResolver != null) {
            return defaultModelResolver.resolve();
        }
        return parentOptionsSupplier == null ? null : parentOptionsSupplier.get();
    }

    private ModelSettingVO resolveExplicitRoute(String provider, String model) {
        if (modelSettingQueryService == null) {
            throw new ToolArgsError("explicit subagent model selection is not configured");
        }
        List<ModelSettingVO> matches = modelSettingQueryService.queryAll().stream()
                .filter(ModelSettingVO::enabled)
                .filter(setting -> provider.equals(setting.providerCode()))
                .filter(setting -> model.equals(setting.modelCode()))
                .toList();
        if (matches.size() != 1) {
            throw new ToolArgsError(matches.isEmpty()
                    ? "child LLM route is unknown or disabled: " + provider + "/" + model
                    : "child LLM route is ambiguous: " + provider + "/" + model);
        }
        return matches.get(0);
    }

    private static String optionalText(Map<String, Object> args, String name) {
        Object value = args.get(name);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw new ToolArgsError(name + " must be a string");
        }
        return text.isBlank() ? null : text.trim();
    }

    /**
     * 判断当前状态是否满足条件。
     * 流程：应用领域规则 → 更新领域对象 → 返回结果。
     * @param args 启动参数。
     * @return 布尔结果：满足条件为 true，否则 false。
     */


    @Override
    public boolean isConcurrencySafe(Object args) {
        // Subagent runs are exclusive — they create child agents
        return false;
    }
    /**
     * 返回 timeout Ms。
     * 流程：应用领域规则 → 更新领域对象 → 返回结果。
     * @return 方法执行结果。
     */


    @Override
    public long timeoutMs() {
        return 300_000; // 5 minutes default
    }
}
