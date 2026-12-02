package net.linlan.dsh.domain.tool.fs.patch;

import java.util.List;

/**
 * 补丁中的一个文件操作。
 *
 * <p>移动（move）表示为带 {@code moveTo} 的 {@link Kind#UPDATE}，与上游格式一致。</p>
 *
 * @param kind       操作类型
 * @param path       源文件路径（新增时为创建路径）
 * @param lineNumber 操作头在补丁中的行号（从 1 开始）
 * @param moveTo     移动目标路径，非移动为 null
 * @param content    新增文件内容（仅 {@link Kind#ADD} 使用）
 * @param hunks      更新片段（仅 {@link Kind#UPDATE} 使用）
 */
public record PatchOperation(
        Kind kind,
        String path,
        int lineNumber,
        String moveTo,
        String content,
        List<PatchHunk> hunks
) {

    /** 操作类型。 */
    public enum Kind { ADD, UPDATE, DELETE }

    public PatchOperation {
        hunks = hunks == null ? List.of() : List.copyOf(hunks);
    }

    /**
     * 是否为移动操作。
     *
     * @return 存在目标路径时为 true
     */
    public boolean isMove() {
        return kind == Kind.UPDATE && moveTo != null;
    }
}
