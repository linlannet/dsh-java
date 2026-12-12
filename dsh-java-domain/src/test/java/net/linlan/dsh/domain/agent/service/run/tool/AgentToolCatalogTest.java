package net.linlan.dsh.domain.agent.service.run.tool;

import net.linlan.dsh.domain.model.entity.ToolDefinition;
import net.linlan.dsh.domain.model.entity.ToolEnvironmentSupport;
import net.linlan.dsh.domain.skill.ISkillService;
import net.linlan.dsh.domain.storage.deliverable.adapter.port.IGitPort;
import net.linlan.dsh.domain.skill.office.OfficeSkill;
import net.linlan.dsh.domain.skill.service.SkillService;
import net.linlan.dsh.domain.skill.model.entity.SkillDefinition;
import net.linlan.dsh.domain.skill.model.entity.SkillSummary;
import net.linlan.dsh.domain.skill.model.valobj.SkillInvocationPolicy;
import net.linlan.dsh.domain.skill.model.valobj.SkillSource;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.model.entity.SessionLog;
import net.linlan.dsh.domain.tool.web.computer.adapter.port.IComputerUsePort;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class AgentToolCatalogTest {

    @Test
    void exposesSkillToolWhenSkillServiceIsConfigured() {
        AgentToolCatalog catalog = new AgentToolCatalog(
                null, null, null, null, null, null, null, null, skillService(),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);

        var registry = catalog.createRegistry(
                new AgentToolCatalog.AgentToolContext("agent", "session", null, null, null),
                new InMemoryToolRegistry());

        assertTrue(registry.lookup("skill").isPresent());
        assertTrue(registry.lookup("plugin_status").isPresent());
    }

    @Test
    void builtinToolsDeclareEnvironmentModeWithoutChangingSchemas() {
        AgentToolCatalog catalog = new AgentToolCatalog(
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);
        var registry = catalog.createRegistry(
                new AgentToolCatalog.AgentToolContext("agent", "session", null, null, null),
                new InMemoryToolRegistry());

        var boundTools = java.util.Set.of(
                "fs_read", "fs_write", "fs_search", "str_replace_editor", "fs_grep", "fs_read_image",
                "fs_edit", "apply_patch", "shell_execute", "job_run", "job_kill");
        int checked = 0;
        for (ToolDefinition definition : registry.all()) {
            assertTrue(definition.environmentMode() != null, definition.name() + " 缺少 environmentMode 声明");
            var expected = boundTools.contains(definition.name())
                    ? ToolEnvironmentSupport.BOUND
                    : ToolEnvironmentSupport.INDEPENDENT;
            assertEquals(expected, definition.environmentMode(), definition.name());
            checked++;
        }
        assertTrue(checked > 0);
        assertEquals(registry.all().size(), registry.schemas().size());
        assertTrue(registry.schemas().stream().allMatch(schema -> schema.name() != null && schema.parameters() != null));
    }

    @Test
    void exposesEnterWorktreeWithoutRemovedDirectoryTools() {
        AgentToolCatalog catalog = new AgentToolCatalog(
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                gitPort(), null, null, null);

        var registry = catalog.createRegistry(
                new AgentToolCatalog.AgentToolContext("agent", "session", null, null, null),
                new InMemoryToolRegistry());

        assertTrue(registry.lookup("enter_worktree").isPresent());
        assertFalse(registry.lookup("create_worktree").isPresent());
        assertFalse(registry.lookup("working_directory").isPresent());
    }

    @Test
    void officeToolsActivateAfterOfficeSkillLoads() {
        AgentToolCatalog catalog = new AgentToolCatalog(
                null, null, null, null, null, null, null, null,
                new SkillService(List.of(new OfficeSkill())),
                null, null, null, null, null, null, null, null, null,
                (inputPath, outputDir) -> "out/report.pdf", null, null, null, null, null, null, null);
        var registry = catalog.createRegistry(
                new AgentToolCatalog.AgentToolContext("agent", "session", null, null, null),
                new InMemoryToolRegistry());

        assertFalse(registry.lookup("document_render").isPresent());
        assertFalse(registry.lookup("propose_action").isPresent());
        registry.lookup("skill").orElseThrow().execute(Map.of("name", "office"), null).join();

        assertTrue(registry.lookup("document_render").isPresent());
        assertTrue(registry.lookup("document_convert").isPresent());
        assertTrue(registry.lookup("document_recalculate").isPresent());
    }

    @Test
    void agentWithoutPresetGetsCuaRunCode() {
        AgentToolCatalog catalog = catalogWithCua();

        var registry = catalog.createRegistry(
                contextWithPreset(null), new InMemoryToolRegistry());

        assertTrue(registry.lookup("cua_run_code").isPresent());
        assertFalse(registry.lookup("cua").isPresent());
    }

    @Test
    void cuaPresetGetsRawTool() {
        AgentToolCatalog catalog = catalogWithCua();

        var registry = catalog.createRegistry(
                contextWithPreset("cua"), new InMemoryToolRegistry());

        assertTrue(registry.lookup("cua").isPresent());
        assertFalse(registry.lookup("cua_run_code").isPresent());
    }

    @Test
    void cuaPresetWithoutRuntimeFailsWithReadableReason() {
        AgentToolCatalog catalog = new AgentToolCatalog(
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> catalog.createRegistry(contextWithPreset("cua"), new InMemoryToolRegistry()));

        assertTrue(error.getMessage().contains("CUA program tool is unavailable"));
    }

    @Test
    void exposesEditAndApplyPatchByDefault() {
        var registry = catalogWithFsTools(null).createRegistry(
                new AgentToolCatalog.AgentToolContext("agent", "session", null, null, null),
                new InMemoryToolRegistry());

        assertTrue(registry.lookup("fs_edit").isPresent());
        assertTrue(registry.lookup("apply_patch").isPresent());
    }

    @Test
    void minimalPresetHidesEditTools() {
        var registry = catalogWithFsTools(
                net.linlan.dsh.domain.tool.fs.model.valobj.FsToolConfig.resolve(false, null))
                .createRegistry(
                        new AgentToolCatalog.AgentToolContext("agent", "session", null, null, null),
                        new InMemoryToolRegistry());

        assertFalse(registry.lookup("fs_edit").isPresent());
        assertFalse(registry.lookup("apply_patch").isPresent());
    }

    @Test
    void applyPatchCanBeEnabledWithoutEdit() {
        var registry = catalogWithFsTools(
                net.linlan.dsh.domain.tool.fs.model.valobj.FsToolConfig.resolve(false, true))
                .createRegistry(
                        new AgentToolCatalog.AgentToolContext("agent", "session", null, null, null),
                        new InMemoryToolRegistry());

        assertFalse(registry.lookup("fs_edit").isPresent());
        assertTrue(registry.lookup("apply_patch").isPresent());
    }

    private AgentToolCatalog catalogWithFsTools(
            net.linlan.dsh.domain.tool.fs.model.valobj.FsToolConfig fsToolConfig) {
        return new AgentToolCatalog(
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, fsToolConfig);
    }

    private AgentToolCatalog catalogWithCua() {
        return new AgentToolCatalog(
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, computerUsePort(), null, null, null, null);
    }

    private AgentToolCatalog.AgentToolContext contextWithPreset(String preset) {
        SessionLog session = new SessionLog("session",
                SessionHeader.create("session", Instant.EPOCH, null, preset));
        return new AgentToolCatalog.AgentToolContext("agent", "session", null, session, null);
    }

    private IGitPort gitPort() {
        return new IGitPort() {
            @Override
            public String createWorktree(String repoPath, String branch, String targetPath) {
                return targetPath;
            }

            @Override
            public String currentCommit(String repoPath) {
                return "commit";
            }

            @Override
            public boolean isClean(String repoPath) {
                return true;
            }
        };
    }

    private IComputerUsePort computerUsePort() {
        return new IComputerUsePort() {
            @Override
            public byte[] screenshot() {
                return new byte[]{1};
            }

            @Override
            public void mouseClick(int x, int y) {
            }

            @Override
            public void mouseMove(int x, int y) {
            }

            @Override
            public void keyType(String text) {
            }

            @Override
            public void keyPress(String key) {
            }
        };
    }

    private ISkillService skillService() {
        return new ISkillService() {
            @Override
            public List<SkillSummary> list(String cwd) {
                return List.of(new SkillSummary(
                        "example", "Example", Optional.empty(),
                        SkillInvocationPolicy.both(), SkillSource.RUNTIME, "test", Optional.empty()));
            }

            @Override
            public Optional<SkillDefinition> get(String name, String cwd) {
                return Optional.empty();
            }
        };
    }
}
