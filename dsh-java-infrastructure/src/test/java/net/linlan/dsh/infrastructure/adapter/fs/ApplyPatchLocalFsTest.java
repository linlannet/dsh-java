package net.linlan.dsh.infrastructure.adapter.fs;

import net.linlan.dsh.domain.model.entity.ToolExecutionResult;
import net.linlan.dsh.domain.tool.fs.ApplyPatchTool;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("ApplyPatchTool workspace-write 边界")
class ApplyPatchLocalFsTest {

    private static String patch(String... lines) {
        return String.join("\n", lines);
    }

    private static String code(ToolExecutionResult result) {
        return ((ToolExecutionResult.Failure) result).error().info().code();
    }

    @Test
    @DisplayName("工作区内新增文件成功")
    void addInsideWorkspace(@TempDir Path base) throws Exception {
        var tool = new ApplyPatchTool(new LocalFsService(base.toString(), true));
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Add File: " + base.resolve("a.txt"),
                "+hello",
                "*** End Patch")), null).join();

        assertFalse(result.isError());
        assertEquals("hello\n", Files.readString(base.resolve("a.txt")));
    }

    @Test
    @DisplayName("越界写入被拒绝且不创建文件")
    void addOutsideWorkspaceRejected(@TempDir Path base) throws Exception {
        Path outside = base.resolveSibling(base.getFileName() + "-outside.txt");
        var tool = new ApplyPatchTool(new LocalFsService(base.toString(), true));
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Add File: " + outside,
                "+hello",
                "*** End Patch")), null).join();

        assertTrue(result.isError());
        assertEquals("PATCH_PATH_DENIED", code(result));
        assertFalse(Files.exists(outside));
    }

    @Test
    @DisplayName(".git 写入被拒绝")
    void gitWriteRejected(@TempDir Path base) throws Exception {
        Path gitConfig = base.resolve(".git").resolve("config");
        Files.createDirectories(gitConfig.getParent());
        Files.writeString(gitConfig, "old\n");
        var tool = new ApplyPatchTool(new LocalFsService(base.toString(), true));
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Update File: " + gitConfig,
                "-old",
                "+new",
                "*** End Patch")), null).join();

        assertTrue(result.isError());
        assertEquals("PATCH_PATH_DENIED", code(result));
        assertEquals("old\n", Files.readString(gitConfig));
    }

    @Test
    @DisplayName("删除越界文件被拒绝")
    void deleteOutsideWorkspaceRejected(@TempDir Path base) throws Exception {
        Path outside = base.resolveSibling(base.getFileName() + "-delete.txt");
        Files.writeString(outside, "keep\n");
        var tool = new ApplyPatchTool(new LocalFsService(base.toString(), true));
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Delete File: " + outside,
                "*** End Patch")), null).join();

        assertTrue(result.isError());
        assertEquals("PATCH_PATH_DENIED", code(result));
        assertTrue(Files.exists(outside));
    }
}
