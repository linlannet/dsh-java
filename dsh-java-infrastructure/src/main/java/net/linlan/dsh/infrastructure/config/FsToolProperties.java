package net.linlan.dsh.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * FsToolProperties 绑定 {@code harness.tools.fs.*} 文件工具开关。
 *
 * <p>调用流程：配置绑定 → 解析 {@code applyPatch = 显式值 ?: edit} → 工具目录注册。</p>
 * <p>示例：{@code harness.tools.fs.edit=false} 同时关闭 edit 与 apply_patch；
 * 再显式设置 {@code harness.tools.fs.apply-patch=true} 可只开启 apply_patch。</p>
 */
@Component
@ConfigurationProperties(prefix = "harness.tools.fs")
public class FsToolProperties {

    private Boolean edit = Boolean.TRUE;
    private Boolean applyPatch;

    public Boolean getEdit() {
        return edit;
    }

    public void setEdit(Boolean edit) {
        this.edit = edit;
    }

    public Boolean getApplyPatch() {
        return applyPatch;
    }

    public void setApplyPatch(Boolean applyPatch) {
        this.applyPatch = applyPatch;
    }
}
