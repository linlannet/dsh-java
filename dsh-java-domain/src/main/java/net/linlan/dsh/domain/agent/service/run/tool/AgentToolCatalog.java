package net.linlan.dsh.domain.agent.service.run.tool;

import net.linlan.dsh.domain.agent.contract.outbound.UserQuestionGateway;
import net.linlan.dsh.domain.agent.model.entity.AgentOptions;
import net.linlan.dsh.domain.agent.service.ask.AskUserTool;
import net.linlan.dsh.domain.agent.service.subagent.SubagentModelResolver;
import net.linlan.dsh.domain.agent.service.subagent.SubagentRegistry;
import net.linlan.dsh.domain.agent.service.subagent.SubagentTool;
import net.linlan.dsh.domain.runtime.setting.IModelSettingQueryService;
import net.linlan.dsh.domain.goal.IGoalCommandService;
import net.linlan.dsh.domain.goal.IGoalQueryService;
import net.linlan.dsh.domain.jobs.IJobRegistryService;
import net.linlan.dsh.domain.lsp.ILspService;
import net.linlan.dsh.domain.plan.ExitPlanModeTool;
import net.linlan.dsh.domain.plan.model.valobj.PlanModeState;
import net.linlan.dsh.domain.plan.service.PlanModeService;
import net.linlan.dsh.domain.schedule.IScheduleService;
import net.linlan.dsh.domain.session.event.model.entity.SessionLog;
import net.linlan.dsh.domain.session.IConversationQueryService;
import net.linlan.dsh.domain.session.event.adapter.repository.ISessionEventStore;
import net.linlan.dsh.domain.storage.deliverable.adapter.port.IGitPort;
import net.linlan.dsh.domain.todo.service.TodoWriteService;
import net.linlan.dsh.domain.todo.service.TodoWriteTool;
import net.linlan.dsh.domain.tool.adapter.ToolRegistry;
import net.linlan.dsh.domain.tool.fs.ApplyPatchTool;
import net.linlan.dsh.domain.tool.fs.FsEditTool;
import net.linlan.dsh.domain.tool.fs.FsGrepTool;
import net.linlan.dsh.domain.tool.fs.FsReadImageTool;
import net.linlan.dsh.domain.tool.fs.FsReadTool;
import net.linlan.dsh.domain.tool.fs.FsSearchTool;
import net.linlan.dsh.domain.tool.fs.FsWriteTool;
import net.linlan.dsh.domain.tool.fs.StrReplaceEditorTool;
import net.linlan.dsh.domain.tool.fs.CwdResolvingFsPort;
import net.linlan.dsh.domain.tool.fs.adapter.port.IFsPort;
import net.linlan.dsh.domain.tool.fs.model.valobj.FsToolConfig;
import net.linlan.dsh.domain.tool.goal.GoalTools;
import net.linlan.dsh.domain.tool.jobs.JobKillTool;
import net.linlan.dsh.domain.tool.jobs.JobListTool;
import net.linlan.dsh.domain.tool.jobs.JobOutputTool;
import net.linlan.dsh.domain.tool.jobs.JobRunTool;
import net.linlan.dsh.domain.tool.lsp.LspTool;
import net.linlan.dsh.domain.tool.office.ToolOfficeRegistrar;
import net.linlan.dsh.domain.tool.web.model.valobj.WebToolConfig;
import net.linlan.dsh.domain.document.office.model.valobj.OfficeKitConfig;
import net.linlan.dsh.domain.storage.conversion.adapter.port.IOfficeConverterPort;
import net.linlan.dsh.domain.tool.schedule.ScheduleTools;
import net.linlan.dsh.domain.tool.session.SessionSearchTool;
import net.linlan.dsh.domain.tool.shell.IShellExecutor;
import net.linlan.dsh.domain.tool.shell.ShellExecuteTool;
import net.linlan.dsh.domain.tool.plugin.PluginStatusTool;
import net.linlan.dsh.domain.tool.terminal.TerminalTools;
import net.linlan.dsh.domain.tool.web.WebFetchTool;
import net.linlan.dsh.domain.tool.web.WebSearchTool;
import net.linlan.dsh.domain.tool.web.adapter.port.IWebPort;
import net.linlan.dsh.domain.tool.web.computer.CuaRunCodeTool;
import net.linlan.dsh.domain.tool.web.computer.CuaTool;
import net.linlan.dsh.domain.tool.web.computer.adapter.port.IComputerUsePort;
import net.linlan.dsh.domain.tool.worktree.EnterWorktreeTool;
import net.linlan.dsh.domain.skill.ISkillService;
import net.linlan.dsh.domain.tool.skill.SkillTool;
import net.linlan.dsh.domain.plugin.IPluginRuntimeService;
import net.linlan.dsh.domain.plugin.registry.adapter.repository.IHarnessPluginRepository;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public final class AgentToolCatalog {

    private final IShellExecutor shellExecutor;
    private final IFsPort fsPort;
    private final IShellExecutor unrestrictedShellExecutor;
    private final IFsPort unrestrictedFsPort;
    private final IWebPort webPort;
    private final PlanModeService planModeService;
    private final TodoWriteService todoWriteService;
    private final SubagentRegistry subagentRegistry;
    private final ISkillService skillService;
    private final IJobRegistryService jobRegistryService;
    private final IGoalQueryService goalQueryService;
    private final IGoalCommandService goalCommandService;
    private final IScheduleService scheduleService;
    private final ILspService lspService;
    private final IConversationQueryService conversationQueryService;
    private final net.linlan.dsh.domain.terminal.adapter.port.ITerminalPort terminalPort;
    private final IHarnessPluginRepository pluginRepository;
    private final IPluginRuntimeService pluginRuntimeService;
    private final IOfficeConverterPort officeConverter;
    private final OfficeKitConfig officeKitConfig;
    private final WebToolConfig webToolConfig;
    private final IComputerUsePort computerUsePort;
    private final IGitPort gitPort;
    private final ISessionEventStore sessionEventStore;
    private final SubagentModelResolver subagentModelResolver;
    private final IModelSettingQueryService modelSettingQueryService;
    private final FsToolConfig fsToolConfig;

    public AgentToolCatalog(
            IShellExecutor shellExecutor,
            IFsPort fsPort,
            IShellExecutor unrestrictedShellExecutor,
            IFsPort unrestrictedFsPort,
            IWebPort webPort,
            PlanModeService planModeService,
            TodoWriteService todoWriteService,
            SubagentRegistry subagentRegistry,
            ISkillService skillService,
            IJobRegistryService jobRegistryService,
            IGoalQueryService goalQueryService,
            IGoalCommandService goalCommandService,
            IScheduleService scheduleService,
            ILspService lspService,
            IConversationQueryService conversationQueryService,
            net.linlan.dsh.domain.terminal.adapter.port.ITerminalPort terminalPort,
            IHarnessPluginRepository pluginRepository,
            IPluginRuntimeService pluginRuntimeService,
            IOfficeConverterPort officeConverter,
            OfficeKitConfig officeKitConfig,
            WebToolConfig webToolConfig,
            IComputerUsePort computerUsePort,
            IGitPort gitPort,
            ISessionEventStore sessionEventStore,
            SubagentModelResolver subagentModelResolver,
            IModelSettingQueryService modelSettingQueryService
    ) {
        this(shellExecutor, fsPort, unrestrictedShellExecutor, unrestrictedFsPort, webPort,
                planModeService, todoWriteService, subagentRegistry, skillService, jobRegistryService,
                goalQueryService, goalCommandService, scheduleService, lspService,
                conversationQueryService, terminalPort, pluginRepository, pluginRuntimeService,
                officeConverter, officeKitConfig, webToolConfig, computerUsePort, gitPort,
                sessionEventStore, subagentModelResolver, modelSettingQueryService, null);
    }

    public AgentToolCatalog(
            IShellExecutor shellExecutor,
            IFsPort fsPort,
            IShellExecutor unrestrictedShellExecutor,
            IFsPort unrestrictedFsPort,
            IWebPort webPort,
            PlanModeService planModeService,
            TodoWriteService todoWriteService,
            SubagentRegistry subagentRegistry,
            ISkillService skillService,
            IJobRegistryService jobRegistryService,
            IGoalQueryService goalQueryService,
            IGoalCommandService goalCommandService,
            IScheduleService scheduleService,
            ILspService lspService,
            IConversationQueryService conversationQueryService,
            net.linlan.dsh.domain.terminal.adapter.port.ITerminalPort terminalPort,
            IHarnessPluginRepository pluginRepository,
            IPluginRuntimeService pluginRuntimeService,
            IOfficeConverterPort officeConverter,
            OfficeKitConfig officeKitConfig,
            WebToolConfig webToolConfig,
            IComputerUsePort computerUsePort,
            IGitPort gitPort,
            ISessionEventStore sessionEventStore,
            SubagentModelResolver subagentModelResolver,
            IModelSettingQueryService modelSettingQueryService,
            FsToolConfig fsToolConfig
    ) {
        this.shellExecutor = shellExecutor;
        this.fsPort = fsPort;
        this.unrestrictedShellExecutor = unrestrictedShellExecutor;
        this.unrestrictedFsPort = unrestrictedFsPort;
        this.webPort = webPort;
        this.planModeService = planModeService;
        this.todoWriteService = todoWriteService;
        this.subagentRegistry = subagentRegistry;
        this.skillService = skillService;
        this.jobRegistryService = jobRegistryService;
        this.goalQueryService = goalQueryService;
        this.goalCommandService = goalCommandService;
        this.scheduleService = scheduleService;
        this.lspService = lspService;
        this.conversationQueryService = conversationQueryService;
        this.terminalPort = terminalPort;
        this.pluginRepository = pluginRepository;
        this.pluginRuntimeService = pluginRuntimeService;
        this.officeConverter = officeConverter;
        this.officeKitConfig = officeKitConfig == null ? OfficeKitConfig.defaults() : officeKitConfig;
        this.webToolConfig = webToolConfig == null ? WebToolConfig.defaults() : webToolConfig;
        this.computerUsePort = computerUsePort;
        this.gitPort = gitPort;
        this.sessionEventStore = sessionEventStore;
        this.subagentModelResolver = subagentModelResolver;
        this.modelSettingQueryService = modelSettingQueryService;
        this.fsToolConfig = fsToolConfig == null ? FsToolConfig.defaults() : fsToolConfig;
    }

    public ToolRegistry createRegistry(AgentToolContext context, ToolRegistry sharedRegistry) {
        InMemoryToolRegistry localRegistry = new InMemoryToolRegistry();
        AtomicReference<PlanModeState> planState =
                new AtomicReference<>(new PlanModeState.Off());
        Supplier<AgentOptions> optionsSupplier = context.optionsSupplier();
        IShellExecutor effectiveShellExecutor = unrestrictedShellExecutor == null || optionsSupplier == null
                ? shellExecutor
                : new ApprovalAwareShellExecutor(shellExecutor, unrestrictedShellExecutor, optionsSupplier);
        IFsPort effectiveFsPort = unrestrictedFsPort == null || optionsSupplier == null
                ? fsPort
                : new ApprovalAwareFsPort(fsPort, unrestrictedFsPort, optionsSupplier);
        AtomicReference<String> cwdRef = context.cwdRef() != null
                ? context.cwdRef() : new AtomicReference<>(context.cwd());
        CwdResolvingFsPort agentFsPort = new CwdResolvingFsPort(effectiveFsPort, cwdRef);
        Supplier<String> cwdSupplier = cwdRef::get;

        localRegistry.register(new TodoWriteTool(context.session(), false, todoWriteService));
        localRegistry.register(new AskUserTool(context.userQuestions(), context.agentId()));
        localRegistry.register(new ExitPlanModeTool(context.session(), planState, planModeService));
        localRegistry.register(new ShellExecuteTool(effectiveShellExecutor, cwdSupplier));
        localRegistry.register(new FsReadTool(agentFsPort));
        localRegistry.register(new FsWriteTool(agentFsPort, cwdSupplier));
        localRegistry.register(new FsSearchTool(agentFsPort));
        localRegistry.register(new StrReplaceEditorTool(agentFsPort, cwdSupplier));
        localRegistry.register(new FsGrepTool(agentFsPort));
        localRegistry.register(new FsReadImageTool(agentFsPort));
        if (fsToolConfig.edit()) {
            localRegistry.register(new FsEditTool(agentFsPort, cwdSupplier));
        }
        if (fsToolConfig.applyPatch()) {
            localRegistry.register(new ApplyPatchTool(agentFsPort, cwdSupplier));
        }
        localRegistry.register(new PluginStatusTool(pluginRepository, pluginRuntimeService));
        if (gitPort != null) {
            localRegistry.register(new EnterWorktreeTool(gitPort, sessionEventStore, context.sessionId(), cwdRef));
        }
        registerComputerUse(localRegistry, context);
        localRegistry.register(new WebSearchTool(webPort, webToolConfig));
        localRegistry.register(new WebFetchTool(webPort, webToolConfig));
        if (lspService != null) {
            localRegistry.register(new LspTool(lspService, agentFsPort));
        }
        if (terminalPort != null) {
            localRegistry.register(new TerminalTools.Open(terminalPort));
            localRegistry.register(new TerminalTools.Send(terminalPort));
            localRegistry.register(new TerminalTools.Read(terminalPort));
            localRegistry.register(new TerminalTools.Close(terminalPort));
            localRegistry.register(new TerminalTools.ListSessions(terminalPort));
        }
        if (jobRegistryService != null) {
            localRegistry.register(new JobRunTool(jobRegistryService, shellExecutor, context.sessionId(), context.cwd()));
            localRegistry.register(new JobListTool(jobRegistryService, context.sessionId()));
            localRegistry.register(new JobOutputTool(jobRegistryService, context.sessionId()));
            localRegistry.register(new JobKillTool(jobRegistryService, context.sessionId()));
        }
        if (context.session() != null) {
            if (goalQueryService != null) {
                localRegistry.register(new GoalTools.Get(goalQueryService, context.sessionId()));
            }
            if (goalCommandService != null) {
                localRegistry.register(new GoalTools.Create(goalCommandService, context.sessionId()));
                localRegistry.register(new GoalTools.Update(goalCommandService, context.sessionId()));
            }
            if (scheduleService != null) {
                localRegistry.register(new ScheduleTools.Create(scheduleService, context.sessionId()));
                localRegistry.register(new ScheduleTools.ListAll(scheduleService, context.sessionId()));
                localRegistry.register(new ScheduleTools.ViewOne(scheduleService, context.sessionId()));
                localRegistry.register(new ScheduleTools.Edit(scheduleService, context.sessionId()));
            }
        }
        if (conversationQueryService != null) {
            localRegistry.register(new SessionSearchTool(conversationQueryService));
        }
        if (skillService != null) {
            ToolOfficeRegistrar officeRegistrar = new ToolOfficeRegistrar(officeConverter, officeKitConfig);
            localRegistry.register(new SkillTool(skillService, context.cwd(),
                    skill -> officeRegistrar.register(localRegistry, skill)));
        }

        if (subagentRegistry != null && !subagentRegistry.listProviderNames().isEmpty()) {
            String providerName = subagentRegistry.listProviderNames().get(0);
            localRegistry.register(new SubagentTool(
                    subagentRegistry, providerName, "subagent", context.optionsSupplier(),
                    context.sessionId(), subagentModelResolver, modelSettingQueryService));
        }

        return new CompositeToolRegistry(localRegistry, sharedRegistry);
    }

    /**
     * 按 agentPreset 选择 CUA 工具：配置了 {@code cua} preset 时暴露原始 {@code cua}，
     * 其余情况（含未组合 preset）暴露 {@code cua_run_code}。
     *
     * @param registry 本地工具注册表
     * @param context  工具上下文
     */
    private void registerComputerUse(InMemoryToolRegistry registry, AgentToolContext context) {
        String preset = context.session() == null || context.session().header() == null
                ? null : context.session().header().agentPreset();
        boolean rawTool = "cua".equalsIgnoreCase(preset);
        boolean requiresCua = rawTool || "cua_run_code".equalsIgnoreCase(preset);
        if (computerUsePort == null) {
            if (requiresCua) {
                throw new IllegalStateException("CUA program tool is unavailable");
            }
            return;
        }
        registry.register(rawTool ? new CuaTool(computerUsePort) : new CuaRunCodeTool(computerUsePort));
    }

    public record AgentToolContext(
            String agentId,
            String sessionId,
            String cwd,
            SessionLog session,
            UserQuestionGateway userQuestions,
            Supplier<AgentOptions> optionsSupplier,
            AtomicReference<String> cwdRef
    ) {
        public AgentToolContext(
                String agentId,
                String sessionId,
                String cwd,
                SessionLog session,
                UserQuestionGateway userQuestions,
                Supplier<AgentOptions> optionsSupplier
        ) {
            this(agentId, sessionId, cwd, session, userQuestions, optionsSupplier, null);
        }

        public AgentToolContext(
                String agentId,
                String sessionId,
                String cwd,
                SessionLog session,
                UserQuestionGateway userQuestions
        ) {
            this(agentId, sessionId, cwd, session, userQuestions, () -> null, null);
        }
    }
}
