package campus.model;

/** 報名的結果，以及要顯示給學生的訊息。 */
public enum RegisterResult {
    SUCCESS("報名成功"),
    CANCELLED("活動已取消，不能報名"),
    CLOSED("活動已開始，報名截止"),
    ALREADY_REGISTERED("你已報名這個活動"),
    FULL("活動已額滿，無法報名");

    private final String message;

    RegisterResult(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
