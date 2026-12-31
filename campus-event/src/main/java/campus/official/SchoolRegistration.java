package campus.official;

import java.time.MonthDay;
import java.util.List;

/**
 * 學校「個人報名管理」頁面上的一筆報名。
 *
 * @param activityId 活動編號；頁面上沒有時是 0，改用標題和日期比對
 * @param texts      這一筆的所有文字，依畫面順序排列
 * @param start      開始日期；看不出來時是 null
 */
public record SchoolRegistration(long activityId, List<String> texts, MonthDay start) {

    private static final String CANCELLED = "活動取消";
    private static final int MAX_RESULT_LENGTH = 8;

    /** 是不是這場活動的報名。 */
    public boolean matches(OfficialActivity activity) {
        if (activityId > 0) {
            return activityId == activity.id();
        }
        return texts.contains(activity.title())
                && (start == null || start.equals(MonthDay.from(activity.startTime())));
    }

    /** 學校顯示的結果；標題前面第一個不是出席紀錄的標籤。認不出來時是「已報名」。 */
    public String result(OfficialActivity activity) {
        if (texts.contains(CANCELLED)) {
            return CANCELLED;
        }
        int title = texts.indexOf(activity.title());
        return texts.subList(0, Math.max(0, title)).stream()
                .filter(text -> !text.contains("出席") && text.length() <= MAX_RESULT_LENGTH && !text.contains(","))
                .findFirst().orElse("已報名");
    }
}
