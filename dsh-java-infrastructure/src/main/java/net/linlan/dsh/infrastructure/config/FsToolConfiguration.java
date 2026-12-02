package net.linlan.dsh.infrastructure.config;

import net.linlan.dsh.domain.tool.fs.model.valobj.FsToolConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * FsToolConfiguration 将 {@code harness.tools.fs.*} 转换为领域开关配置。
 */
@Configuration
public class FsToolConfiguration {

    /**
     * 装配文件工具开关。
     *
     * @param properties 外部配置
     * @return 解析后的开关（applyPatch 未配置时继承 edit）
     */
    @Bean
    public FsToolConfig fsToolConfig(FsToolProperties properties) {
        return FsToolConfig.resolve(properties.getEdit(), properties.getApplyPatch());
    }
}
