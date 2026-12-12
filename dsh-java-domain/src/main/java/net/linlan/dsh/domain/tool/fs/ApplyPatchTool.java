package net.linlan.dsh.domain.tool.fs;

import net.linlan.dsh.domain.model.entity.ToolEnvironmentSupport;
import net.linlan.dsh.domain.model.entity.ToolDefinition;
import net.linlan.dsh.domain.model.entity.ToolExecutionResult;
import net.linlan.dsh.domain.model.entity.ToolRunContext;
import net.linlan.dsh.domain.model.valobj.TextBlock;
import net.linlan.dsh.domain.tool.fs.adapter.port.IFsPort;
import net.linlan.dsh.domain.tool.fs.patch.PatchOperation;
import net.linlan.dsh.domain.tool.fs.patch.PatchParseException;
import net.linlan.dsh.domain.tool.fs.patch.PatchParser;
import net.linlan.dsh.domain.tool.fs.patch.PatchText;
import net.linlan.dsh.domain.tool.model.error.ToolArgsError;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * 多文件补丁工具。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>解析 Codex 风格补丁（{@code *** Begin Patch} … {@code *** End Patch}）；</li>
 *   <li>预检全部操作：检查文件存在性、是否文本、片段是否可匹配；任一失败则整体拒绝且不写盘；</li>
 *   <li>预检通过后按补丁顺序提交，首个失败即停止，不自动回滚；</li>
 *   <li>返回完成/失败/未执行的操作摘要。</li>
 * </ol>
 *
 * <p>路径相对于 Session 工作目录解析；写入边界仍由 {@link IFsPort} 实现（工作区与 {@code .git} 策略）负责。</p>
 */
public class ApplyPatchTool implements ToolDefinition {

    private static final String NAME = "apply_patch";
    private static final String DESCRIPTION =
            "Create, update, delete, or move UTF-8 text files with one patch; "
                    + "prefer it over multiple edit calls when a change spans several files or separated regions.";
    private static final String INPUT_DESCRIPTION =
            "Patch text: start with *** Begin Patch and end with *** End Patch. "
                    + "Use *** Add File: path with + lines; *** Update File: path, optionally followed by *** Move to: path, "
                    + "with @@ or @@ context and space-prefixed context, + added, or - removed lines; "
                    + "*** End of File anchors the last hunk to the file end. Use *** Delete File: path to delete. "
                    + "Paths are relative to the Session working directory.";

    private final IFsPort fsService;
    private final Supplier<String> cwdSupplier;

    public ApplyPatchTool(IFsPort fsService) {
        this(fsService, () -> null);
    }

    public ApplyPatchTool(IFsPort fsService, Supplier<String> cwdSupplier) {
        this.fsService = fsService;
        this.cwdSupplier = cwdSupplier != null ? cwdSupplier : () -> null;
    }

    @Override
    public ToolEnvironmentSupport environmentMode() {
        return ToolEnvironmentSupport.BOUND;
    }

    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return DESCRIPTION;
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of(
                        "input", Map.of(
                                "type", "string",
                                "description", INPUT_DESCRIPTION
                        )
                ),
                "required", List.of("input")
        );
    }

    @Override
    public Map<String, Object> outputSchema() {
        return Map.of(
                "type", "object",
                "additionalProperties", true,
                "properties", Map.of(
                        "phase", Map.of("type", "string"),
                        "affectedPaths", Map.of("type", "array", "items", Map.of("type", "string"))
                )
        );
    }

    @Override
    @SuppressWarnings("unchecked")
    public CompletableFuture<ToolExecutionResult> execute(Object args, ToolRunContext ctx) {
        try {
            if (!(args instanceof Map<?, ?>)) {
                return CompletableFuture.completedFuture(
                        ToolExecutionResult.fail(new ToolArgsError("arguments must be an object").toFailure()));
            }
            Map<String, Object> argMap = (Map<String, Object>) args;
            Object inputObj = argMap.get("input");
            String input = inputObj == null ? null : String.valueOf(inputObj);
            if (input == null || input.isBlank()) {
                return CompletableFuture.completedFuture(
                        ToolExecutionResult.fail(new ToolArgsError("input is required").toFailure()));
            }

            List<PatchOperation> operations;
            try {
                operations = PatchParser.parse(input);
            } catch (PatchParseException e) {
                return CompletableFuture.completedFuture(
                        ToolExecutionResult.fail(e.getMessage(), "PATCH_SYNTAX"));
            }
            for (PatchOperation operation : operations) {
                if (operation.path() == null || operation.path().isBlank()) {
                    return CompletableFuture.completedFuture(ToolExecutionResult.fail(
                            new PatchParseException(operation.lineNumber(), "path is required").getMessage(),
                            "PATCH_SYNTAX"));
                }
                if (operation.isMove() && (operation.moveTo() == null || operation.moveTo().isBlank())) {
                    return CompletableFuture.completedFuture(ToolExecutionResult.fail(
                            new PatchParseException(operation.lineNumber(), "move destination is required").getMessage(),
                            "PATCH_SYNTAX"));
                }
            }
            if (operations.isEmpty()) {
                return CompletableFuture.completedFuture(ToolExecutionResult.ok(List.of(
                        new TextBlock("Success. No operations in patch."))));
            }

            Simulation simulation = simulate(operations);
            if (!simulation.refusals.isEmpty()) {
                Refusal first = simulation.refusals.get(0);
                StringBuilder message = new StringBuilder("Patch rejected before any change (")
                        .append(simulation.refusals.size()).append(" problems):");
                for (Refusal refusal : simulation.refusals) {
                    message.append("\n- operation ").append(refusal.operationIndex + 1)
                            .append(" (").append(label(refusal.operation)).append(", patch line ")
                            .append(refusal.operation.lineNumber()).append("): ").append(refusal.message);
                }
                return CompletableFuture.completedFuture(
                        ToolExecutionResult.fail(message.toString(), first.code));
            }

            return CompletableFuture.completedFuture(commit(simulation.planned, ctx));
        } catch (Exception e) {
            return CompletableFuture.completedFuture(
                    ToolExecutionResult.fail("apply_patch failed: " + e.getMessage(), "EXECUTION_ERROR"));
        }
    }

    @Override
    public boolean isConcurrencySafe(Object args) {
        return false;
    }

    private Simulation simulate(List<PatchOperation> operations) {
        Simulation simulation = new Simulation();
        Map<String, SimulatedFile> states = new HashMap<>();
        for (int index = 0; index < operations.size(); index++) {
            PatchOperation operation = operations.get(index);
            String path = resolve(operation.path());
            String destination = operation.isMove() ? resolve(operation.moveTo()) : null;
            switch (operation.kind()) {
                case ADD -> {
                    SimulatedFile state = state(states, path);
                    if (state.exists) {
                        simulation.refuse(index, operation, "PATCH_TARGET_EXISTS",
                                "cannot create \"" + path + "\": file already exists");
                        break;
                    }
                    state.exists = true;
                    state.content = operation.content();
                    simulation.planned.add(new Planned(operation, path, null, operation.content()));
                }
                case DELETE -> {
                    SimulatedFile state = state(states, path);
                    if (!state.exists) {
                        simulation.refuse(index, operation, "PATCH_NOT_FOUND",
                                "cannot delete \"" + path + "\": not found");
                        break;
                    }
                    state.exists = false;
                    state.content = null;
                    simulation.planned.add(new Planned(operation, path, null, null));
                }
                case UPDATE -> {
                    SimulatedFile state = state(states, path);
                    if (!state.exists) {
                        simulation.refuse(index, operation, "PATCH_NOT_FOUND",
                                "cannot patch \"" + path + "\": not found");
                        break;
                    }
                    if (state.content == null) {
                        String content = readText(path);
                        if (content == null) {
                            simulation.refuse(index, operation, "PATCH_NOT_FOUND",
                                    "cannot patch \"" + path + "\": not found");
                            break;
                        }
                        state.content = content;
                    }
                    if (state.content.indexOf('\0') >= 0) {
                        simulation.refuse(index, operation, "PATCH_NOT_TEXT",
                                "cannot patch \"" + path + "\": binary file");
                        break;
                    }
                    if (destination != null) {
                        if (destination.equals(path)) {
                            simulation.refuse(index, operation, "PATCH_SAME_TARGET",
                                    "cannot move \"" + path + "\" to itself");
                            break;
                        }
                        SimulatedFile destinationState = state(states, destination);
                        if (destinationState.exists) {
                            simulation.refuse(index, operation, "PATCH_TARGET_EXISTS",
                                    "cannot move \"" + path + "\": destination \"" + destination
                                            + "\" already exists");
                            break;
                        }
                    }
                    PatchText.Result applied = PatchText.apply(state.content, operation.hunks());
                    if (!applied.ok()) {
                        simulation.refuse(index, operation, "PATCH_HUNK_MISMATCH",
                                mismatchMessage(path, applied.failure()));
                        break;
                    }
                    if (destination == null) {
                        state.content = applied.after();
                        simulation.planned.add(new Planned(operation, path, null, applied.after()));
                    } else {
                        state.exists = false;
                        state.content = null;
                        SimulatedFile destinationState = state(states, destination);
                        destinationState.exists = true;
                        destinationState.content = applied.after();
                        simulation.planned.add(new Planned(operation, path, destination, applied.after()));
                    }
                }
                default -> {
                }
            }
        }
        return simulation;
    }

    private ToolExecutionResult commit(List<Planned> planned, ToolRunContext ctx) {
        int completed = 0;
        int failedIndex = -1;
        String failedMessage = null;
        String failedCode = null;
        for (int index = 0; index < planned.size(); index++) {
            Planned entry = planned.get(index);
            try {
                if (entry.operation.kind() == PatchOperation.Kind.DELETE) {
                    fsService.delete(entry.path);
                    if (ctx != null) {
                        ctx.recordArtifact(entry.path);
                    }
                } else {
                    String target = entry.destination != null ? entry.destination : entry.path;
                    fsService.write(target, entry.content);
                    if (ctx != null) {
                        ctx.recordArtifact(target);
                    }
                    if (entry.destination != null) {
                        fsService.delete(entry.path);
                        if (ctx != null) {
                            ctx.recordArtifact(entry.path);
                        }
                    }
                }
                completed++;
            } catch (RuntimeException e) {
                failedIndex = index;
                failedMessage = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                failedCode = e instanceof SecurityException ? "PATCH_PATH_DENIED" : "EXECUTION_ERROR";
                break;
            }
        }
        if (failedIndex < 0) {
            List<String> lines = new ArrayList<>();
            lines.add("Success. Updated the following files:");
            lines.addAll(completedLines(planned, 0, planned.size()));
            return ToolExecutionResult.ok(List.of(new TextBlock(String.join("\n", lines))));
        }
        StringBuilder message = new StringBuilder("Patch stopped after ")
                .append(completed).append(" of ").append(planned.size()).append(" operations.");
        if (completed > 0) {
            message.append("\nCompleted:");
            message.append('\n').append(String.join("\n", completedLines(planned, 0, completed)));
        }
        Planned failed = planned.get(failedIndex);
        message.append("\nFailed:\n- operation ").append(failedIndex + 1)
                .append(" (").append(label(failed.operation)).append(", patch line ")
                .append(failed.operation.lineNumber()).append("): ").append(failedMessage);
        if (failedIndex + 1 < planned.size()) {
            message.append("\nNot executed:");
            for (int index = failedIndex + 1; index < planned.size(); index++) {
                Planned skipped = planned.get(index);
                message.append("\n- operation ").append(index + 1)
                        .append(" (").append(label(skipped.operation)).append(")");
            }
        }
        return ToolExecutionResult.fail(message.toString(), failedCode);
    }

    private List<String> completedLines(List<Planned> planned, int from, int to) {
        List<String> lines = new ArrayList<>();
        for (PatchOperation.Kind kind : List.of(
                PatchOperation.Kind.ADD, PatchOperation.Kind.UPDATE, PatchOperation.Kind.DELETE)) {
            for (int index = from; index < to; index++) {
                Planned entry = planned.get(index);
                PatchOperation.Kind entryKind = entry.operation.kind();
                if (entryKind != kind) {
                    continue;
                }
                String marker = entryKind == PatchOperation.Kind.ADD ? "A"
                        : entryKind == PatchOperation.Kind.DELETE ? "D" : "M";
                lines.add(marker + " " + (entry.destination != null ? entry.destination : entry.path));
            }
        }
        return lines;
    }

    private String mismatchMessage(String path, PatchText.Failure failure) {
        String preview = failure.pattern().isEmpty() ? "" : failure.pattern().get(0);
        if (preview.length() > 80) {
            preview = preview.substring(0, 80) + "…";
        }
        String stage = failure.stage() == PatchText.Stage.CONTEXT ? "context" : "oldLines";
        return "cannot patch \"" + path + "\": hunk at patch line "
                + failure.hunkLineNumber() + " (" + stage + ") does not match — " + preview;
    }

    private SimulatedFile state(Map<String, SimulatedFile> states, String path) {
        SimulatedFile state = states.get(path);
        if (state != null) {
            return state;
        }
        state = new SimulatedFile();
        if (fsService != null && fsService.exists(path)) {
            state.exists = true;
            state.content = readText(path);
        }
        states.put(path, state);
        return state;
    }

    private String readText(String path) {
        try {
            String content = fsService.read(path, 1, -1);
            return content == null ? "" : content.replace("\r\n", "\n");
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String resolve(String path) {
        Path resolved = Paths.get(path);
        String cwd = cwdSupplier.get();
        if (!resolved.isAbsolute() && cwd != null && !cwd.isBlank()) {
            return Paths.get(cwd).toAbsolutePath().normalize().resolve(resolved).normalize().toString();
        }
        return resolved.toAbsolutePath().normalize().toString();
    }

    private static String label(PatchOperation operation) {
        return operation.kind().name().toLowerCase() + " " + operation.path()
                + (operation.moveTo() != null ? " -> " + operation.moveTo() : "");
    }

    private static final class SimulatedFile {
        private boolean exists;
        private String content;
    }

    private static final class Simulation {
        private final List<Planned> planned = new ArrayList<>();
        private final List<Refusal> refusals = new ArrayList<>();

        private void refuse(int index, PatchOperation operation, String code, String message) {
            refusals.add(new Refusal(index, operation, code, message));
        }
    }

    private record Refusal(int operationIndex, PatchOperation operation, String code, String message) {
    }

    private record Planned(PatchOperation operation, String path, String destination, String content) {
    }
}
