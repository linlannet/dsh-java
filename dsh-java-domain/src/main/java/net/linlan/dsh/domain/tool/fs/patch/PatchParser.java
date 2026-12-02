package net.linlan.dsh.domain.tool.fs.patch;

import java.util.ArrayList;
import java.util.List;

/**
 * Codex 风格补丁解析器（纯文本，不访问文件系统）。
 *
 * <p>格式：</p>
 * <pre>
 * *** Begin Patch
 * *** Add File: path
 * +line
 * *** Update File: path
 * *** Move to: newPath
 * @@ optional anchor
 *  context
 * -removed
 * +added
 * *** End of File
 * *** Delete File: path
 * *** End Patch
 * </pre>
 *
 * <p>路径不在解析阶段解析，由调用方按工作目录解析。</p>
 */
public final class PatchParser {

    private static final String BEGIN = "*** Begin Patch";
    private static final String END = "*** End Patch";
    private static final String END_OF_FILE = "*** End of File";
    private static final String MOVE = "*** Move to: ";
    private static final String ADD = "*** Add File: ";
    private static final String DELETE = "*** Delete File: ";
    private static final String UPDATE = "*** Update File: ";

    private PatchParser() {
    }

    /**
     * 解析完整补丁。
     *
     * @param patch 补丁文本，可用 {@code <<EOF} 包裹
     * @return 按补丁顺序排列的操作；空补丁返回空列表
     * @throws PatchParseException 语法错误
     */
    public static List<PatchOperation> parse(String patch) {
        List<InputLine> lines = patchLines(patch);
        List<MutableOperation> operations = new ArrayList<>();
        boolean ended = false;
        for (int index = 1; index < lines.size(); index++) {
            InputLine line = lines.get(index);
            boolean last = index == lines.size() - 1;
            MutableOperation operation = operations.isEmpty() ? null : operations.get(operations.size() - 1);
            String header = operation != null && operation.kind == PatchOperation.Kind.UPDATE && !last
                    ? trimEnd(line.text)
                    : trim(line.text);
            if (ended && !last) {
                if (!trim(line.text).isEmpty()) {
                    throw new PatchParseException(line.number, "Unexpected content after '" + END + "'");
                }
                continue;
            }
            if (header.equals(END)) {
                ensureUpdate(operation, line.number);
                ended = true;
            } else if (header.startsWith(ADD)) {
                ensureUpdate(operation, line.number);
                operations.add(new MutableOperation(
                        PatchOperation.Kind.ADD, header.substring(ADD.length()), line.number));
            } else if (header.startsWith(DELETE)) {
                ensureUpdate(operation, line.number);
                operations.add(new MutableOperation(
                        PatchOperation.Kind.DELETE, header.substring(DELETE.length()), line.number));
            } else if (header.startsWith(UPDATE)) {
                ensureUpdate(operation, line.number);
                operations.add(new MutableOperation(
                        PatchOperation.Kind.UPDATE, header.substring(UPDATE.length()), line.number));
            } else if (operations.isEmpty() && header.startsWith("*** Environment ID:")) {
                throw new PatchParseException(line.number,
                        "Environment ID headers are unsupported; the caller selects the filesystem provider");
            } else if (operation != null && operation.kind == PatchOperation.Kind.ADD
                    && line.text.startsWith("+")) {
                operation.content.append(line.text.substring(1)).append('\n');
            } else if (operation != null && operation.kind == PatchOperation.Kind.UPDATE) {
                readUpdate(operation, line);
            } else {
                throw new PatchParseException(line.number,
                        "Expected an Add File, Delete File, or Update File header; added content must start with +");
            }
        }
        List<PatchOperation> result = new ArrayList<>(operations.size());
        for (MutableOperation operation : operations) {
            result.add(operation.toImmutable());
        }
        return result;
    }

    private static void ensureUpdate(MutableOperation operation, int lineNumber) {
        if (operation == null || operation.kind != PatchOperation.Kind.UPDATE) {
            return;
        }
        if (operation.hunks.isEmpty()) {
            throw new PatchParseException(operation.lineNumber,
                    "Update for '" + operation.path + "' requires at least one hunk");
        }
        MutableHunk last = operation.hunks.get(operation.hunks.size() - 1);
        if (last.isEmpty()) {
            throw new PatchParseException(lineNumber,
                    "Update hunk must contain context, added, or removed lines");
        }
    }

    private static void readUpdate(MutableOperation operation, InputLine line) {
        String text = trimEnd(line.text);
        MutableHunk previous = operation.hunks.isEmpty()
                ? null : operation.hunks.get(operation.hunks.size() - 1);
        boolean marker = text.equals("@@") || text.startsWith("@@ ");
        if (previous != null && previous.endOfFile) {
            if (text.isEmpty()) {
                return;
            }
            if (!marker) {
                throw new PatchParseException(line.number, "Expected '@@' after '" + END_OF_FILE + "'");
            }
        }
        if (previous == null && operation.moveTo == null && text.startsWith(MOVE)) {
            operation.moveTo = text.substring(MOVE.length());
            return;
        }
        if (marker) {
            if (previous != null && previous.isEmpty()) {
                throw new PatchParseException(line.number,
                        "Update hunk must contain context, added, or removed lines");
            }
            String context = text.startsWith("@@ ") ? text.substring(3) : null;
            operation.hunks.add(new MutableHunk(line.number, context));
            return;
        }
        if (text.equals(END_OF_FILE)) {
            if (previous != null) {
                if (previous.isEmpty()) {
                    throw new PatchParseException(line.number,
                            "Update hunk must contain context, added, or removed lines");
                }
                previous.endOfFile = true;
            }
            return;
        }
        char prefix = line.text.isEmpty() ? '\0' : line.text.charAt(0);
        if (!line.text.isEmpty() && prefix != ' ' && prefix != '+' && prefix != '-') {
            throw new PatchParseException(line.number,
                    "Expected a context (' '), added ('+'), removed ('-') line, or '@@'");
        }
        MutableHunk hunk = previous;
        if (hunk == null) {
            hunk = new MutableHunk(line.number, null);
            operation.hunks.add(hunk);
        }
        String content = line.text.isEmpty() ? "" : line.text.substring(1);
        if (prefix == '+') {
            hunk.newLines.add(content);
        } else if (prefix == '-') {
            hunk.oldLines.add(content);
        } else {
            hunk.oldLines.add(content);
            hunk.newLines.add(content);
        }
    }

    private static List<InputLine> patchLines(String patch) {
        String leading = leadingWhitespace(patch);
        int offset = countNewlines(leading);
        String trimmed = trim(patch);
        String[] raw = trimmed.split("\\r?\\n", -1);
        List<InputLine> lines = new ArrayList<>(raw.length);
        for (int index = 0; index < raw.length; index++) {
            lines.add(new InputLine(raw[index], offset + index + 1));
        }
        if (lines.size() >= 4 && isHeredocStart(lines.get(0).text)
                && lines.get(lines.size() - 1).text.endsWith("EOF")) {
            lines = new ArrayList<>(lines.subList(1, lines.size() - 1));
        }
        InputLine start = lines.get(0);
        InputLine end = lines.get(lines.size() - 1);
        if (!trim(start.text).equals(BEGIN)) {
            throw new PatchParseException(start.number, "Expected '" + BEGIN + "'");
        }
        if (!trim(end.text).equals(END)) {
            throw new PatchParseException(end.number, "Expected '" + END + "'");
        }
        for (int index = 0; index < lines.size() - 1; index++) {
            InputLine line = lines.get(index);
            if (line.text.endsWith("\r")) {
                lines.set(index, new InputLine(line.text.substring(0, line.text.length() - 1), line.number));
            }
        }
        return lines;
    }

    private static boolean isHeredocStart(String text) {
        return "<<EOF".equals(text) || "<<'EOF'".equals(text) || "<<\"EOF\"".equals(text);
    }

    private static int countNewlines(String value) {
        int count = 0;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == '\n') {
                count++;
            }
        }
        return count;
    }

    private static String leadingWhitespace(String value) {
        int index = 0;
        while (index < value.length() && isWhiteSpace(value.charAt(index))) {
            index++;
        }
        return value.substring(0, index);
    }

    /** Unicode White_Space 判定，与上游 Rust {@code char::is_whitespace} 对齐。 */
    static boolean isWhiteSpace(char value) {
        return value == '\t' || value == '\n' || value == 0x0B || value == '\f' || value == '\r'
                || value == ' ' || value == 0x85 || value == 0xA0 || value == 0x1680
                || (value >= 0x2000 && value <= 0x200A)
                || value == 0x2028 || value == 0x2029 || value == 0x202F
                || value == 0x205F || value == 0x3000;
    }

    static String trim(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && isWhiteSpace(value.charAt(start))) {
            start++;
        }
        while (end > start && isWhiteSpace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(start, end);
    }

    static String trimEnd(String value) {
        int end = value.length();
        while (end > 0 && isWhiteSpace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }

    private record InputLine(String text, int number) {
    }

    private static final class MutableHunk {
        private final int lineNumber;
        private final String context;
        private final List<String> oldLines = new ArrayList<>();
        private final List<String> newLines = new ArrayList<>();
        private boolean endOfFile;

        private MutableHunk(int lineNumber, String context) {
            this.lineNumber = lineNumber;
            this.context = context;
        }

        private boolean isEmpty() {
            return oldLines.isEmpty() && newLines.isEmpty();
        }

        private PatchHunk toImmutable() {
            return new PatchHunk(lineNumber, context, oldLines, newLines, endOfFile);
        }
    }

    private static final class MutableOperation {
        private final PatchOperation.Kind kind;
        private final String path;
        private final int lineNumber;
        private String moveTo;
        private final StringBuilder content = new StringBuilder();
        private final List<MutableHunk> hunks = new ArrayList<>();

        private MutableOperation(PatchOperation.Kind kind, String path, int lineNumber) {
            this.kind = kind;
            this.path = path;
            this.lineNumber = lineNumber;
        }

        private PatchOperation toImmutable() {
            List<PatchHunk> immutableHunks = new ArrayList<>(hunks.size());
            for (MutableHunk hunk : hunks) {
                immutableHunks.add(hunk.toImmutable());
            }
            return new PatchOperation(kind, path, lineNumber, moveTo, content.toString(), immutableHunks);
        }
    }
}
