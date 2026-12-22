package campus.official;

/** 官方活動的報名狀態，對應活動報名系統網頁的 data-state。 */
public enum RegistrationState {
    OPEN("開放中"),
    /** 要登入學校帳號才能報名。 */
    INTERNAL("需登入"),
    SOON("未開放"),
    FULL("額滿"),
    CLOSED("已截止"),
    /** 學校新增了我們不認得的狀態時使用。 */
    UNKNOWN("見官網");

    private final String label;

    RegistrationState(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    static RegistrationState of(String value) {
        for (RegistrationState state : values()) {
            if (state.name().equalsIgnoreCase(value)) {
                return state;
            }
        }
        return UNKNOWN;
    }
}
