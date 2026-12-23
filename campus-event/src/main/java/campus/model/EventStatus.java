package campus.model;

/** 活動狀態，除了「已取消」，都由時間和人數即時計算，不存進檔案。 */
public enum EventStatus {
    OPEN("開放中"),
    FULL("額滿"),
    ONGOING("進行中"),
    ENDED("已結束"),
    CANCELLED("已取消");

    private final String label;

    EventStatus(String label) {
        this.label = label;
    }

    /** 活動是否還會舉行或正在舉行。 */
    public boolean isActive() {
        return this != ENDED && this != CANCELLED;
    }

    /** 畫面顯示的文字。 */
    public String getLabel() {
        return label;
    }
}
