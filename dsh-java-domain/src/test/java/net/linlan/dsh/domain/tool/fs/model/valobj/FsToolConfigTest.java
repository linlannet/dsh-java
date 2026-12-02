package net.linlan.dsh.domain.tool.fs.model.valobj;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("FsToolConfig 文件工具开关")
class FsToolConfigTest {

    @Test
    @DisplayName("默认开启 edit 与 apply_patch")
    void defaultsEnableBoth() {
        FsToolConfig config = FsToolConfig.defaults();
        assertTrue(config.edit());
        assertTrue(config.applyPatch());
    }

    @Test
    @DisplayName("applyPatch 未配置时继承 edit")
    void applyPatchFollowsEdit() {
        assertTrue(FsToolConfig.resolve(true, null).applyPatch());
        assertFalse(FsToolConfig.resolve(false, null).applyPatch());
    }

    @Test
    @DisplayName("显式 applyPatch 覆盖 edit")
    void explicitApplyPatchOverridesEdit() {
        FsToolConfig config = FsToolConfig.resolve(false, true);
        assertFalse(config.edit());
        assertTrue(config.applyPatch());
    }

    @Test
    @DisplayName("显式关闭 applyPatch")
    void explicitDisableApplyPatch() {
        FsToolConfig config = FsToolConfig.resolve(true, false);
        assertTrue(config.edit());
        assertFalse(config.applyPatch());
    }

    @Test
    @DisplayName("edit 为 null 视为开启")
    void nullEditDefaultsTrue() {
        assertTrue(FsToolConfig.resolve(null, null).edit());
    }
}
