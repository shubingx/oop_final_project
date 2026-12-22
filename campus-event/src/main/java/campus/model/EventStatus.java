package campus.model;

/** 活動狀態，由時間和人數即時計算，不存進檔案。 */
public enum EventStatus {
    OPEN("開放中"),
    FULL("額滿"),
    ONGOING("進行中"),
    ENDED("已結束");

    private final String label;

    EventStatus(String label) {
        this.label = label;
    }

    /** 畫面顯示的文字。 */
    public String getLabel() {
        return label;
    }
}
