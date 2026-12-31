package campus.official;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * 雲科活動報名系統上的一場活動。報名在學校網站完成，本系統只記下使用者回報的結果。
 *
 * @param endTime    結束時間；網頁上看不出來時是 null
 * @param registered 已報名人數；沒有顯示時是 -1
 * @param capacity   名額；0 代表不限或沒有顯示
 * @param deadline   報名期限的說明；沒有時是空字串
 * @param link       官方詳情頁
 */
public record OfficialActivity(long id, String title, LocalDateTime startTime, LocalDateTime endTime,
                               String location, String organizer, String category, RegistrationState state,
                               int registered, int capacity, String deadline, URI link) {

    private static final int LONG_RUNNING_DAYS = 7;
    private static final String SITE = "https://webapp.yuntech.edu.tw";
    private static final String DETAILS = "/Activities/Activities/Details?activityID=";
    private static final String REGISTER = "/Activities/ActivityUsers/Create?activityID=";
    private static final String LOGIN = "/Activities/Home/Login?redirectUrl=";

    /** 某場活動的官方詳情頁。 */
    public static URI detailsOf(long id) {
        return URI.create(SITE + DETAILS + id);
    }

    /** 學校網站上可以直接報名的網址；要登入的活動會先到學校的登入頁。目前不能報名時是詳情頁。 */
    public URI registrationLink() {
        String form = REGISTER + id + "#register";
        return switch (state) {
            case OPEN -> URI.create(SITE + form);
            case INTERNAL -> URI.create(SITE + LOGIN + URLEncoder.encode(form, StandardCharsets.UTF_8));
            case SOON, FULL, CLOSED, UNKNOWN -> link;
        };
    }

    /** 時間是否和這段期間重疊；不知道結束時間，或是長期開放的服務時不算。 */
    public boolean overlaps(LocalDateTime from, LocalDateTime to) {
        return endTime != null && !isLongRunning() && startTime.isBefore(to) && from.isBefore(endTime);
    }

    /** 是否在這段日期內舉行，頭尾兩天都算。 */
    public boolean occursBetween(LocalDate from, LocalDate to) {
        return !lastDay().isBefore(from) && !startTime.toLocalDate().isAfter(to);
    }

    /** 是否已經結束；不知道結束時間時，開始那天過完才算。 */
    public boolean hasEnded(LocalDateTime now) {
        return endTime == null ? startTime.toLocalDate().isBefore(now.toLocalDate()) : !now.isBefore(endTime);
    }

    /** 標題、地點、主辦單位或類別是否包含關鍵字，不分大小寫。 */
    public boolean matches(String keyword) {
        String target = keyword.strip().toLowerCase(Locale.ROOT);
        return String.join("\n", title, location, organizer, category).toLowerCase(Locale.ROOT).contains(target);
    }

    /** 是否連續超過一週，例如開放整學期的諮詢服務。 */
    public boolean isLongRunning() {
        return !lastDay().isBefore(startTime.toLocalDate().plusDays(LONG_RUNNING_DAYS));
    }

    /** 最後一天；不知道結束時間時視為當天結束，午夜 0 點結束時算前一天。 */
    public LocalDate lastDay() {
        return endTime == null || !endTime.isAfter(startTime) ? startTime.toLocalDate()
                : endTime.minusNanos(1).toLocalDate();
    }
}
