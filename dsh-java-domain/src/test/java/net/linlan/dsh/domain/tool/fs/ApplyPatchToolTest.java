package net.linlan.dsh.domain.tool.fs;

import net.linlan.dsh.domain.model.entity.ToolExecutionResult;
import net.linlan.dsh.domain.model.valobj.TextBlock;
import net.linlan.dsh.domain.tool.fs.adapter.port.IFsPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("ApplyPatchTool 多文件补丁")
class ApplyPatchToolTest {

    static final class StubFsPort implements IFsPort {
        final Map<String, String> files = new HashMap<>();
        final List<String> writeCalls = new ArrayList<>();
        final List<String> deleteCalls = new ArrayList<>();

        @Override
        public String read(String path, int offset, int limit) {
            return files.getOrDefault(path, "");
        }

        @Override
        public void write(String path, String content) {
            writeCalls.add(path);
            files.put(path, content);
        }

        @Override
        public void delete(String path) {
            deleteCalls.add(path);
            files.remove(path);
        }

        @Override
        public List<String> search(String directory, String pattern, int maxResults) { return List.of(); }

        @Override
        public boolean exists(String path) { return files.containsKey(path); }

        @Override
        public List<DirEntry> listDir(String directory) { throw new UnsupportedOperationException("not a directory"); }

        @Override
        public List<String> grep(String directory, String pattern, String include, boolean isRegex, int maxResults) { return List.of(); }

        @Override
        public byte[] readBytes(String path) { return new byte[0]; }
    }

    private static String patch(String... lines) {
        return String.join("\n", lines);
    }

    private static String text(ToolExecutionResult result) {
        return ((TextBlock) result.content().get(0)).text();
    }

    private static String code(ToolExecutionResult result) {
        return ((ToolExecutionResult.Failure) result).error().info().code();
    }

    @Test
    @DisplayName("Add File 创建新文件")
    void addFileCreatesContent() {
        var stub = new StubFsPort();
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Add File: /w/a.txt",
                "+hello",
                "+world",
                "*** End Patch")), null).join();

        assertFalse(result.isError());
        assertEquals("hello\nworld\n", stub.files.get("/w/a.txt"));
        assertTrue(text(result).contains("A /w/a.txt"));
    }

    @Test
    @DisplayName("Update File 多片段按原文本匹配")
    void updateMultipleHunks() {
        var stub = new StubFsPort();
        stub.files.put("/w/a.txt", "foo\nbar\nbaz\nqux");
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Update File: /w/a.txt",
                "@@",
                " foo",
                "-bar",
                "+BAR",
                "@@",
                " baz",
                "-qux",
                "+QUX",
                "*** End Patch")), null).join();

        assertFalse(result.isError());
        assertEquals("foo\nBAR\nbaz\nQUX\n", stub.files.get("/w/a.txt"));
    }

    @Test
    @DisplayName("Delete File 删除文件")
    void deleteFileRemoves() {
        var stub = new StubFsPort();
        stub.files.put("/w/a.txt", "old\n");
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Delete File: /w/a.txt",
                "*** End Patch")), null).join();

        assertFalse(result.isError());
        assertFalse(stub.files.containsKey("/w/a.txt"));
        assertEquals(List.of("/w/a.txt"), stub.deleteCalls);
    }

    @Test
    @DisplayName("Move to 移动文件并保留修改")
    void moveFile() {
        var stub = new StubFsPort();
        stub.files.put("/w/a.txt", "a\nb");
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Update File: /w/a.txt",
                "*** Move to: /w/b.txt",
                "-b",
                "+B",
                "*** End Patch")), null).join();

        assertFalse(result.isError());
        assertFalse(stub.files.containsKey("/w/a.txt"));
        assertEquals("a\nB\n", stub.files.get("/w/b.txt"));
    }

    @Test
    @DisplayName("片段不匹配时整体拒绝且不写盘")
    void mismatchRejectsWithoutWriting() {
        var stub = new StubFsPort();
        stub.files.put("/w/a.txt", "a");
        stub.files.put("/w/b.txt", "b");
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Update File: /w/a.txt",
                "-a",
                "+A",
                "*** Update File: /w/b.txt",
                "-missing",
                "+M",
                "*** End Patch")), null).join();

        assertTrue(result.isError());
        assertEquals("PATCH_HUNK_MISMATCH", code(result));
        assertTrue(stub.writeCalls.isEmpty());
        assertEquals("a", stub.files.get("/w/a.txt"));
        assertEquals("b", stub.files.get("/w/b.txt"));
    }

    @Test
    @DisplayName("语法错误返回 PATCH_SYNTAX 且不写盘")
    void syntaxErrorRejects() {
        var stub = new StubFsPort();
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", "*** Add File: a\n+hello"), null).join();

        assertTrue(result.isError());
        assertEquals("PATCH_SYNTAX", code(result));
        assertTrue(text(result).contains("Expected '*** Begin Patch'"));
        assertTrue(stub.writeCalls.isEmpty());
    }

    @Test
    @DisplayName("Add File 目标已存在时拒绝")
    void addExistingFileRefused() {
        var stub = new StubFsPort();
        stub.files.put("/w/a.txt", "old");
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Add File: /w/a.txt",
                "+new",
                "*** End Patch")), null).join();

        assertTrue(result.isError());
        assertEquals("PATCH_TARGET_EXISTS", code(result));
        assertEquals("old", stub.files.get("/w/a.txt"));
        assertTrue(stub.writeCalls.isEmpty());
    }

    @Test
    @DisplayName("Update 目标不存在时拒绝")
    void updateMissingFileRefused() {
        var stub = new StubFsPort();
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Update File: /w/missing.txt",
                "-a",
                "+b",
                "*** End Patch")), null).join();

        assertTrue(result.isError());
        assertEquals("PATCH_NOT_FOUND", code(result));
        assertTrue(stub.writeCalls.isEmpty());
    }

    @Test
    @DisplayName("行尾空白差异仍可匹配")
    void trailingWhitespaceTolerated() {
        var stub = new StubFsPort();
        stub.files.put("/w/a.txt", "foo   \nbar");
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** Update File: /w/a.txt",
                "-foo",
                "-bar",
                "+done",
                "*** End Patch")), null).join();

        assertFalse(result.isError());
        assertEquals("done\n", stub.files.get("/w/a.txt"));
    }

    @Test
    @DisplayName("空补丁返回成功且不改文件")
    void emptyPatchSucceeds() {
        var stub = new StubFsPort();
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of("input", patch(
                "*** Begin Patch",
                "*** End Patch")), null).join();

        assertFalse(result.isError());
        assertTrue(text(result).contains("No operations"));
        assertTrue(stub.writeCalls.isEmpty());
    }

    @Test
    @DisplayName("input 缺失返回 INVALID_ARGS")
    void missingInputInvalidArgs() {
        var stub = new StubFsPort();
        var tool = new ApplyPatchTool(stub);
        var result = tool.execute(Map.of(), null).join();

        assertTrue(result.isError());
        assertEquals("INVALID_ARGS", code(result));
    }
}
