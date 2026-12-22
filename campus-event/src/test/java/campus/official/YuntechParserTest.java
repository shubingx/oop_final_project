package campus.official;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 範例網頁擷取自 2026-12-23 的公開頁面。 */
class YuntechParserTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);
    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);

    static String page(String name) throws IOException {
        try (InputStream in = YuntechParserTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<OfficialActivity> activities(String html) throws IOException {
        return YuntechParser.parseActivities(html, TODAY);
    }

    private static String row(String id, String state, String datetime, String title) {
        return "<article data-ya-row data-id=\"" + id + "\" data-state=\"" + state + "\">"
                + "<time class=\"ya-dateblock\" datetime=\"" + datetime + "\"></time><h3>" + title + "</h3></article>";
    }

    private static String calendar(String links) {
        return "<div id=\"calendar\"><ul class=\"days\"><li><div class=\"event-desc\">" + links + "</div></li></ul></div>";
    }

    // ---- 活動 ----

    @Test
    void 解析活動的每個欄位() throws Exception {
        List<OfficialActivity> activities = activities(page("activities.html"));
        assertEquals(List.of(95505L, 96886L, 96548L, 93865L, 96985L),
                activities.stream().map(OfficialActivity::id).toList());
        assertEquals(new OfficialActivity(96886, "孫子兵法與國防韌性：職場談判應用語文思辨能力素養提升策略",
                LocalDateTime.of(2026, 12, 23, 15, 0),
                LocalDateTime.of(2026, 12, 23, 17, 0), "人科一館 DH123 - 視聽教室",
                "漢學應用研究所碩士班", "講座", RegistrationState.OPEN, 6, 30, "報名截止 12/23 08:00",
                URI.create("https://webapp.yuntech.edu.tw/Activities/Activities/Details?activityID=96886")),
                activities.get(1));
    }

    @Test
    void 解析各種報名狀態() throws Exception {
        assertEquals(List.of(RegistrationState.CLOSED, RegistrationState.OPEN, RegistrationState.FULL,
                        RegistrationState.INTERNAL, RegistrationState.SOON),
                activities(page("activities.html")).stream().map(OfficialActivity::state).toList());
        assertEquals(RegistrationState.UNKNOWN,
                activities(row("1", "brand-new", "2026-12-23T10:00", "活動")).get(0).state());
    }

    @Test
    void 解析人數和結束時間() throws Exception {
        List<OfficialActivity> activities = activities(page("activities.html"));
        OfficialActivity full = activities.get(2);
        assertEquals(List.of(5, 5), List.of(full.registered(), full.capacity()));
        assertEquals(LocalDateTime.of(2026, 12, 24, 9, 0), full.endTime());
        OfficialActivity unlimited = activities.get(3);
        assertEquals(List.of(2, 0), List.of(unlimited.registered(), unlimited.capacity()));

        String row = row("1", "open", "2026-12-23T08:00", "活動");
        assertEquals(LocalDateTime.of(2027, 1, 24, 17, 0), endOf(row, "08:00 – 2027/01/24 17:00"));
        assertNull(endOf(row, "08:00 – 07:00"));
        assertNull(endOf(row, "整天"));
        assertEquals(-1, activities(row).get(0).registered());
    }

    private static LocalDateTime endOf(String row, String when) throws IOException {
        return activities(row.replace("</article>", "<p class=\"ya-when\">" + when + "</p></article>")).get(0).endTime();
    }

    @Test
    void 依日期_是否結束和關鍵字篩選() throws Exception {
        OfficialActivity activity = activities(page("activities.html")).get(2);
        assertTrue(activity.occursBetween(TODAY, TODAY));
        assertTrue(activity.occursBetween(LocalDate.of(2026, 12, 24), LocalDate.of(2027, 1, 1)));
        assertFalse(activity.occursBetween(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 1)));
        assertFalse(activity.occursBetween(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 6)));
        assertFalse(activity.hasEnded(LocalDateTime.of(2026, 12, 24, 8, 59)));
        assertTrue(activity.hasEnded(LocalDateTime.of(2026, 12, 24, 9, 0)));
        OfficialActivity unknownEnd = activities(row("1", "open", "2026-12-23T08:00", "Java 講座")).get(0);
        assertFalse(unknownEnd.hasEnded(LocalDateTime.of(2026, 12, 23, 23, 59)));
        assertTrue(unknownEnd.hasEnded(LocalDateTime.of(2026, 12, 24, 0, 0)));
        assertTrue(unknownEnd.matches(" java "));
        assertTrue(activity.matches("諮商"));
        assertFalse(activity.matches("java"));
    }

    @Test
    void 明天會換成日期_跨年也正確() throws Exception {
        String html = row("1", "open", "2027-01-01T10:00", "活動")
                .replace("</article>", "<span class=\"ya-dl-long\">報名截止 明天 08:00</span></article>");
        assertEquals("報名截止 01/01 08:00",
                YuntechParser.parseActivities(html, LocalDate.of(2026, 12, 31)).get(0).deadline());
    }

    @Test
    void 略過不完整的活動_保留其他活動() throws Exception {
        String html = row("", "open", "2026-12-23T10:00", "沒有編號")
                + row("-5", "open", "2026-12-23T10:00", "負的編號")
                + row("2", "open", "時間錯誤", "時間錯誤")
                + row("3", "open", "2026-12-23T10:00", " ")
                + row("4", "open", "2026-12-23T10:00", "正常");
        List<OfficialActivity> activities = activities(html);
        assertEquals(1, activities.size());
        assertEquals("正常", activities.get(0).title());
        assertEquals("", activities.get(0).location());
    }

    @Test
    void 沒有活動和網頁改版要分得出來() throws Exception {
        assertEquals(List.of(), activities("<div data-ya-empty>找不到符合的活動</div>"));
        assertThrows(IOException.class, () -> activities("<html><body>系統維護中</body></html>"));
        assertThrows(IOException.class, () -> activities(""));
        assertThrows(IOException.class, () -> activities(row("x", "open", "x", "全部都看不懂") + "<p data-ya-empty>"));
    }

    @Test
    void 不採用網頁裡的連結和標記_並限制長度() throws Exception {
        OfficialActivity activity = activities(row("7", "open", "2026-12-23T10:00",
                "<a href=\"https://evil.example/\"><script>alert(1)</script><b>標題</b>\u202E\u0007" + "長".repeat(500)
                        + "</a>")).get(0);
        assertEquals("webapp.yuntech.edu.tw", activity.link().getHost());
        assertTrue(activity.title().startsWith("標題 長"), activity.title());
        assertEquals(201, activity.title().length());
    }

    // ---- 行事曆 ----

    @Test
    void 解析行事曆_只留當月() throws Exception {
        List<CalendarEntry> entries = YuntechParser.parseCalendar(page("calendar-2026-12.html"), DECEMBER);
        assertTrue(entries.stream().allMatch(entry -> YearMonth.from(entry.date()).equals(DECEMBER)));
        assertEquals(new CalendarEntry(10376, LocalDate.of(2026, 12, 1), null, "弱勢學生生活助學金申請開始",
                URI.create("https://events.yuntech.edu.tw/?y=2026&m=12&d=1&eventdatetime_id=10376")), entries.get(0));
        CalendarEntry timed = entries.stream().filter(entry -> entry.id() == 10590).findFirst().orElseThrow();
        assertEquals("115滑板影片期末大會", timed.title());
        assertEquals(LocalDate.of(2026, 12, 23), timed.date());
        assertEquals(LocalTime.of(19, 0), timed.time());
    }

    @Test
    void 行事曆略過無效日期_改版時報錯() throws Exception {
        String good = "<a href=\"?&y=2026&m=12&d=09&eventdatetime_id=5&\">會議</a>";
        String badDate = "<a href=\"?&y=2026&m=13&d=40&eventdatetime_id=6&\">錯誤</a>";
        String badTime = "<a href=\"?&y=2026&m=12&d=09&eventdatetime_id=7&\">99:99 錯誤</a>";
        List<CalendarEntry> entries = YuntechParser.parseCalendar(calendar(badDate + good + badTime), DECEMBER);
        assertEquals(1, entries.size());
        assertNull(entries.get(0).time());
        assertEquals(List.of(), YuntechParser.parseCalendar(calendar(""), DECEMBER));
        assertThrows(IOException.class, () -> YuntechParser.parseCalendar("<p>維護中</p>", DECEMBER));
        assertThrows(IOException.class,
                () -> YuntechParser.parseCalendar(calendar("<a href=\"/new/5\">會議</a>"), DECEMBER));
    }
}
