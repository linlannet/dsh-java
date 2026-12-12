package net.linlan.dsh.domain.session.event.model.valobj;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 会话工具历史声明的原型名防护。
 *
 * <p>对齐上游 alpha.4 {@code fix(session-store): guard tool history declarations against prototype names}：
 * 读取/回放工具声明时跳过含 {@code __proto__} / {@code constructor} / {@code prototype}
 * 原型危险名的声明并记录审计日志，防止污染下游声明目录。</p>
 *
 * <p>Java 的 {@code Map} 本身不受 JS 原型链污染影响，此处防护保证声明在导出/回放链路上的一致性。</p>
 */
public final class ToolDeclarationGuard {

    private static final Logger log = LoggerFactory.getLogger(ToolDeclarationGuard.class);
    private static final Set<String> PROTOTYPE_NAMES = Set.of("__proto__", "constructor", "prototype");

    private ToolDeclarationGuard() {}

    /** 是否属于原型危险键名。 */
    public static boolean isPrototypeName(String key) {
        return key != null && PROTOTYPE_NAMES.contains(key);
    }

    /**
     * 过滤工具声明列表：键名命中原型危险名的整条声明跳过并记审计日志。
     *
     * @param declarations 反序列化得到的工具声明
     * @return 安全声明列表（不可变）；入参为 null 时返回 null
     */
    public static List<Map<String, Object>> sanitize(List<Map<String, Object>> declarations) {
        if (declarations == null) {
            return null;
        }
        List<Map<String, Object>> safe = new ArrayList<>();
        for (Map<String, Object> declaration : declarations) {
            if (declaration == null) {
                continue;
            }
            List<String> dangerous = declaration.keySet().stream()
                    .filter(ToolDeclarationGuard::isPrototypeName)
                    .sorted()
                    .toList();
            if (!dangerous.isEmpty()) {
                log.warn("[tool_catalog] skip tool declaration with prototype keys={}, tool={}",
                        dangerous, declaration.get("name"));
                continue;
            }
            safe.add(declaration);
        }
        return List.copyOf(safe);
    }

    /**
     * 过滤工具名称列表：原型危险名直接跳过并记审计日志。
     *
     * @param names 请求的工具名称
     * @return 安全名称列表（不可变）
     */
    public static List<String> sanitizeNames(List<String> names) {
        if (names == null) {
            return null;
        }
        List<String> safe = new ArrayList<>();
        for (String name : names) {
            if (isPrototypeName(name)) {
                log.warn("[tool_catalog] skip prototype tool name={}", name);
                continue;
            }
            safe.add(name);
        }
        return List.copyOf(safe);
    }
}
