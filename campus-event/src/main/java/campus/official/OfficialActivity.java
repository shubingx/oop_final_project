package campus.official;

import java.net.URI;
import java.time.LocalDateTime;

/**
 * 雲科活動報名系統上的一場活動，只供瀏覽。
 *
 * @param when     網頁上的時間說明，例如「10:00 – 12:00」
 * @param quota    報名人數，例如「已報名 6 / 30」；沒有時是空字串
 * @param deadline 報名期限的說明；沒有時是空字串
 * @param link     官方詳情頁
 */
public record OfficialActivity(long id, String title, LocalDateTime startTime, String when, String location,
                               String organizer, String category, RegistrationState state, String quota,
                               String deadline, URI link) {
}
