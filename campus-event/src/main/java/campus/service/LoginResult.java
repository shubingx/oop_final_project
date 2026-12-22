package campus.service;

/** 登入的結果，以及要顯示給使用者的訊息。 */
public enum LoginResult {
    SUCCESS("登入成功"),
    BLANK_ID("請輸入學號或員工編號"),
    /** 帳號不存在和密碼錯誤用同一個結果，避免被用來試出哪些帳號存在。 */
    INVALID("帳號或密碼錯誤"),
    LOCKED("嘗試次數過多，請 30 秒後再試");

    private final String message;

    LoginResult(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
