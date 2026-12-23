package campus.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** 帳號編號和密碼的規則，系統和帳號管理工具共用。 */
public final class AccountRules {

    public static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_NAME_LENGTH = 30;
    private static final Pattern STUDENT_ID = Pattern.compile("[A-Z0-9]{4,20}");

    private AccountRules() {
    }

    /** 統一編號的寫法：去掉前後空白，全形換成半形，英文一律大寫。 */
    public static String normalizeId(String id) {
        return id == null ? "" : Normalizer.normalize(id, Normalizer.Form.NFKC).strip().toUpperCase(Locale.ROOT);
    }

    /** 檢查自行註冊的學號，回傳統一後的寫法。 */
    static String requireStudentId(String id) {
        String normalized = normalizeId(id);
        if (!STUDENT_ID.matcher(normalized).matches()) {
            throw new IllegalArgumentException("學號要是 4 到 20 個英文字母或數字");
        }
        return normalized;
    }

    static void requireName(String name) {
        if (name != null && name.strip().length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("姓名不可超過 " + MAX_NAME_LENGTH + " 個字");
        }
    }

    /** 檢查新密碼的長度，以及兩次輸入是否相同。 */
    public static void requirePassword(String password, String confirmation) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("密碼至少要 " + MIN_PASSWORD_LENGTH + " 個字元");
        }
        if (!password.equals(confirmation)) {
            throw new IllegalArgumentException("兩次輸入的密碼不同");
        }
    }
}
