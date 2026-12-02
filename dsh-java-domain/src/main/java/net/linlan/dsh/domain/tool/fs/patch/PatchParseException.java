package net.linlan.dsh.domain.tool.fs.patch;

/**
 * 补丁语法错误，携带原始输入中的行号。
 */
public class PatchParseException extends RuntimeException {

    private final int lineNumber;
    private final String reason;

    /**
     * 创建补丁语法错误。
     *
     * @param lineNumber 出错行号（从 1 开始）
     * @param reason     具体原因
     */
    public PatchParseException(int lineNumber, String reason) {
        super("Invalid patch at line " + lineNumber + ": " + reason);
        this.lineNumber = lineNumber;
        this.reason = reason;
    }

    /** 出错行号。 */
    public int lineNumber() {
        return lineNumber;
    }

    /** 具体原因。 */
    public String reason() {
        return reason;
    }
}
