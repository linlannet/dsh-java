package net.linlan.dsh.domain.tool.fs.model.valobj;

/**
 * 文件工具开关配置。
 *
 * <p>{@code applyPatch} 未显式配置时继承 {@code edit}，与上游 tool-fs 语义一致：
 * {@code applyPatch = 显式值 ?: edit}；当 {@code edit=false} 且未显式开启 {@code applyPatch} 时，
 * 两个工具都不注册（minimal 组合）。</p>
 *
 * @param edit       是否暴露 {@code fs_edit}
 * @param applyPatch 是否暴露 {@code apply_patch}
 */
public record FsToolConfig(boolean edit, boolean applyPatch) {

    /**
     * 解析开关。
     *
     * @param edit       显式 edit 值，null 视为 true
     * @param applyPatch 显式 applyPatch 值，null 时继承 edit
     * @return 解析后的配置
     */
    public static FsToolConfig resolve(Boolean edit, Boolean applyPatch) {
        boolean resolvedEdit = edit == null || edit;
        boolean resolvedApplyPatch = applyPatch != null ? applyPatch : resolvedEdit;
        return new FsToolConfig(resolvedEdit, resolvedApplyPatch);
    }

    /**
     * 默认配置：edit 与 apply_patch 均开启。
     *
     * @return 默认配置
     */
    public static FsToolConfig defaults() {
        return resolve(true, null);
    }
}
