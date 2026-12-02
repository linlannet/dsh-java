package net.linlan.dsh.domain.tool.fs.patch;

import java.util.List;

/**
 * 一个连续的补丁片段（hunk）。
 *
 * <p>字段含义与上游 Codex 补丁格式保持一致：{@code oldLines}/{@code newLines} 分别保存
 * 去除前缀后的上下文与删除/新增行；{@code context} 为 {@code @@ } 后的搜索锚点；
 * {@code endOfFile} 表示该片段后跟 {@code *** End of File}。</p>
 *
 * @param lineNumber 补丁输入中的行号（从 1 开始）
 * @param context    可选搜索锚点
 * @param oldLines   上下文与删除行
 * @param newLines   上下文与新增行
 * @param endOfFile  是否锚定文件末尾
 */
public record PatchHunk(
        int lineNumber,
        String context,
        List<String> oldLines,
        List<String> newLines,
        boolean endOfFile
) {

    public PatchHunk {
        oldLines = oldLines == null ? List.of() : List.copyOf(oldLines);
        newLines = newLines == null ? List.of() : List.copyOf(newLines);
    }
}
