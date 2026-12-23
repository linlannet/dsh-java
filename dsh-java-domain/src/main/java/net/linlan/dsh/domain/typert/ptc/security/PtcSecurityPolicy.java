package net.linlan.dsh.domain.typert.ptc.security;

import java.util.Set;

/**
 * PtcSecurityPolicy 定义 PTC 沙箱安全策略。
 *
 * <p>{@code disableNodeApi} 对齐上游 0.3.0 的实验选项：把程序可见 API 面收敛为 ECMAScript
 * 内建对象、定时器、console、inspect、Image 与宿主绑定，拒绝模块加载与 Node 全局对象，
 * 并禁用 eval/Function 字符串代码生成。</p>
 */
public record PtcSecurityPolicy(
        int maxScriptLength,
        Set<String> blockedEnvVars,
        Set<String> blockedScriptPatterns,
        boolean disableNodeApi
) {
    public PtcSecurityPolicy {
        blockedEnvVars = blockedEnvVars == null ? Set.of() : Set.copyOf(blockedEnvVars);
        blockedScriptPatterns = blockedScriptPatterns == null ? Set.of() : Set.copyOf(blockedScriptPatterns);
    }

    /**
     * 兼容既有三参构造，{@code disableNodeApi} 默认 false。
     */
    public PtcSecurityPolicy(
            int maxScriptLength,
            Set<String> blockedEnvVars,
            Set<String> blockedScriptPatterns
    ) {
        this(maxScriptLength, blockedEnvVars, blockedScriptPatterns, false);
    }

    public static PtcSecurityPolicy defaults() {
        return new PtcSecurityPolicy(
                65536,
                Set.of("SECRET", "TOKEN", "PASSWORD", "API_KEY", "PRIVATE_KEY", "CREDENTIALS"),
                Set.of("child_process", "eval(", "Function(", "require('child_process')", "process.exit", "fs.writeFileSync")
        );
    }

    public static PtcSecurityPolicy lenient() {
        return new PtcSecurityPolicy(1048576, Set.of(), Set.of());
    }

    /**
     * 默认策略并开启 Node API 禁用面。
     */
    public static PtcSecurityPolicy defaultsWithNodeApiDisabled() {
        PtcSecurityPolicy base = defaults();
        return new PtcSecurityPolicy(
                base.maxScriptLength(), base.blockedEnvVars(), base.blockedScriptPatterns(), true);
    }
}
