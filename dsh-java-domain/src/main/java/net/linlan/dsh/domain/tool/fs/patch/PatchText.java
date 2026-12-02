package net.linlan.dsh.domain.tool.fs.patch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 将补丁片段应用到 LF 文本（纯函数，不做 IO）。
 *
 * <p>匹配顺序与上游 Codex {@code seek_sequence} 一致：精确匹配 → 忽略行尾空白 →
 * 忽略首尾空白 → 标点归一化。所有片段都在原始文本上搜索；失败时不返回部分结果。</p>
 */
public final class PatchText {

    private PatchText() {
    }

    /**
     * 应用片段。
     *
     * @param before 原始文本（调用方已按 LF 归一）
     * @param hunks  有序片段
     * @return 成功时含新文本，失败时含首个未匹配片段信息
     */
    public static Result apply(String before, List<PatchHunk> hunks) {
        List<String> lines = new ArrayList<>(Arrays.asList(before.split("\n", -1)));
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        List<Replacement> replacements = new ArrayList<>();
        int lineIndex = 0;
        for (PatchHunk hunk : hunks) {
            if (hunk.context() != null) {
                List<String> pattern = List.of(hunk.context());
                int found = seekSequence(lines, pattern, lineIndex, false);
                if (found < 0) {
                    return Result.failure(new Failure(hunk.lineNumber(), Stage.CONTEXT, lineIndex, pattern));
                }
                lineIndex = found + 1;
            }
            if (hunk.oldLines().isEmpty()) {
                int start = !lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()
                        ? lines.size() - 1 : lines.size();
                replacements.add(new Replacement(start, 0, hunk.newLines()));
                continue;
            }
            List<String> pattern = hunk.oldLines();
            List<String> newLines = hunk.newLines();
            int found = seekSequence(lines, pattern, lineIndex, hunk.endOfFile());
            if (found < 0 && !pattern.isEmpty() && pattern.get(pattern.size() - 1).isEmpty()) {
                pattern = pattern.subList(0, pattern.size() - 1);
                if (!newLines.isEmpty() && newLines.get(newLines.size() - 1).isEmpty()) {
                    newLines = newLines.subList(0, newLines.size() - 1);
                }
                found = seekSequence(lines, pattern, lineIndex, hunk.endOfFile());
            }
            if (found < 0) {
                return Result.failure(new Failure(hunk.lineNumber(), Stage.OLD_LINES, lineIndex,
                        hunk.oldLines()));
            }
            replacements.add(new Replacement(found, pattern.size(), newLines));
            lineIndex = found + pattern.size();
        }

        replacements.sort(Comparator.comparingInt(Replacement::start));
        List<String> result = new ArrayList<>(lines);
        for (int index = replacements.size() - 1; index >= 0; index--) {
            Replacement replacement = replacements.get(index);
            result.subList(replacement.start, replacement.start + replacement.oldLength).clear();
            result.addAll(replacement.start, replacement.newLines);
        }
        if (result.isEmpty() || !result.get(result.size() - 1).isEmpty()) {
            result.add("");
        }
        return Result.success(String.join("\n", result));
    }

    private static int seekSequence(List<String> lines, List<String> pattern, int start, boolean eof) {
        if (pattern.isEmpty()) {
            return start;
        }
        if (pattern.size() > lines.size()) {
            return -1;
        }
        int last = lines.size() - pattern.size();
        int first = eof ? last : start;
        List<Normalizer> passes = List.of(
                value -> value,
                value -> trimTrailing(value),
                value -> trimBoth(value),
                PatchText::normalizePunctuation
        );
        for (Normalizer normalize : passes) {
            List<String> expected = new ArrayList<>(pattern.size());
            for (String line : pattern) {
                expected.add(normalize.normalize(line));
            }
            for (int index = first; index <= last; index++) {
                boolean matched = true;
                for (int offset = 0; offset < expected.size(); offset++) {
                    if (!normalize.normalize(lines.get(index + offset)).equals(expected.get(offset))) {
                        matched = false;
                        break;
                    }
                }
                if (matched) {
                    return index;
                }
            }
        }
        return -1;
    }

    private static String trimTrailing(String value) {
        int end = value.length();
        while (end > 0 && PatchParser.isWhiteSpace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }

    private static String trimBoth(String value) {
        return trimLeading(trimTrailing(value));
    }

    private static String trimLeading(String value) {
        int start = 0;
        while (start < value.length() && PatchParser.isWhiteSpace(value.charAt(start))) {
            start++;
        }
        return value.substring(start);
    }

    private static String normalizePunctuation(String value) {
        StringBuilder builder = new StringBuilder(value.length());
        String trimmed = trimLeading(value);
        for (int index = 0; index < trimmed.length(); index++) {
            char current = trimmed.charAt(index);
            if (current >= 0x2010 && current <= 0x2015 || current == 0x2212) {
                builder.append('-');
            } else if (current >= 0x2018 && current <= 0x201B) {
                builder.append('\'');
            } else if (current >= 0x201C && current <= 0x201F) {
                builder.append('"');
            } else if (current == 0xA0 || (current >= 0x2002 && current <= 0x200A)
                    || current == 0x202F || current == 0x205F || current == 0x3000) {
                builder.append(' ');
            } else {
                builder.append(current);
            }
        }
        return builder.toString();
    }

    private interface Normalizer {
        String normalize(String value);
    }

    private record Replacement(int start, int oldLength, List<String> newLines) {
    }

    /** 失败的匹配阶段。 */
    public enum Stage { CONTEXT, OLD_LINES }

    /**
     * 首个无法定位的片段。
     *
     * @param hunkLineNumber 补丁行号
     * @param stage          失败阶段（锚点或旧内容）
     * @param searchStart    顺序搜索游标
     * @param pattern        原始锚点或旧内容
     */
    public record Failure(int hunkLineNumber, Stage stage, int searchStart, List<String> pattern) {
        public Failure {
            pattern = pattern == null ? List.of() : List.copyOf(pattern);
        }
    }

    /**
     * 应用结果：成功时 {@code failure} 为 null。
     *
     * @param after   新文本
     * @param failure 失败信息
     */
    public record Result(String after, Failure failure) {

        public static Result success(String after) {
            return new Result(after, null);
        }

        public static Result failure(Failure failure) {
            return new Result(null, failure);
        }

        public boolean ok() {
            return failure == null;
        }
    }
}
