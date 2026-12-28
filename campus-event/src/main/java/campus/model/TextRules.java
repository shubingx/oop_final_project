package campus.model;

import java.util.regex.Pattern;

/** 文字欄位的共用檢查，確保資料能安全存進 CSV。 */
final class TextRules {

    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    private TextRules() {
    }

    /** 檢查必填且不可含半形逗號的欄位，回傳去掉前後空白的內容。 */
    static String requireField(String value, String label) {
        String text = requireSingleLine(value, label);
        if (text.isEmpty()) {
            throw new IllegalArgumentException(label + "不可空白");
        }
        if (text.contains(",")) {
            throw new IllegalArgumentException(label + "不可包含半形逗號");
        }
        return text;
    }

    /** 去掉前後空白，並把各種換行字元統一成 \n。 */
    static String normalizeLines(String value) {
        return value == null ? "" : LINE_BREAK.matcher(value.strip()).replaceAll("\n");
    }

    private static String requireSingleLine(String value, String label) {
        String text = value == null ? "" : value.strip();
        if (LINE_BREAK.matcher(text).find()) {
            throw new IllegalArgumentException(label + "不可換行");
        }
        return text;
    }

    static void requireLength(String value, String label, int max) {
        String text = value == null ? "" : value.strip();
        if (text.codePointCount(0, text.length()) > max) {
            throw new IllegalArgumentException(label + "不可超過 " + max + " 個字");
        }
    }
}
