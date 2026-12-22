package campus.official;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 雲科行事曆上的一筆日程。
 *
 * @param time 開始時間；整天的日程是 null
 * @param link 官方詳情頁
 */
public record CalendarEntry(long id, LocalDate date, LocalTime time, String title, URI link) {
}
