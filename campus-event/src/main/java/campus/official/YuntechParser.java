package campus.official;

import java.io.IOException;
import java.net.URI;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

/**
 * 解析雲科的公開網頁。
 *
 * <p>網頁內容一律當成不可信的資料：只取純文字並限制長度，連結只用數字編號重新組成，不採用網頁提供的網址。
 * 找不到預期的結構時丟出 IOException，才不會把學校改版誤認成「沒有活動」。
 */
public final class YuntechParser {

    static final URI ACTIVITIES = URI.create("https://webapp.yuntech.edu.tw/Activities/Home/Index");
    private static final String CALENDAR = "https://events.yuntech.edu.tw/";

    private static final int MAX_TEXT_LENGTH = 200;
    private static final Pattern CALENDAR_HREF =
            Pattern.compile("[?&]y=(\\d{4})&m=(\\d{1,2})&d=(\\d{1,2})&eventdatetime_id=(\\d{1,15})(?:&|$)");
    private static final Pattern TIMED_TITLE = Pattern.compile("(\\d{1,2}):(\\d{2})\\s+(.+)");
    /** 「6 / 30」或「2 人」。 */
    private static final Pattern COUNT = Pattern.compile("(\\d{1,7})\\s*(?:/\\s*(\\d{1,7})|人)");
    private static final Pattern END = Pattern.compile(
            "(?:–|至)\\s*(?:(?:(\\d{4})/)?(\\d{1,2})/(\\d{1,2})\\s+)?(\\d{1,2}):(\\d{2})$");
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MM/dd");

    private static final String DETAILS_BUTTON = "報名資料";
    /** 「03/03（二）12:00」或「2026/03/03（二）」。 */
    private static final Pattern REGISTERED_DATE = Pattern.compile("(?<!\\d)(\\d{1,2})/(\\d{1,2})（");
    private static final Pattern ACTIVITY_ID = Pattern.compile("(?i)[?&]activityID=(\\d{1,18})(?!\\d)");

    private YuntechParser() {
    }

    static URI calendarOf(YearMonth month) {
        return URI.create(CALENDAR + "?y=" + month.getYear() + "&m=" + month.getMonthValue());
    }

    /**
     * 解析活動報名系統的列表。
     *
     * @param pageDate 取得網頁的日期，用來把「今天、明天」換成實際日期
     */
    static List<OfficialActivity> parseActivities(String html, LocalDate pageDate) throws IOException {
        Document page = Jsoup.parse(html);
        Elements rows = page.select("article[data-ya-row]");
        if (rows.isEmpty() && page.select("[data-ya-empty]").isEmpty()) {
            throw new IOException("活動報名系統的網頁格式已改變");
        }
        List<OfficialActivity> activities = new ArrayList<>();
        for (Element row : rows) {
            OfficialActivity activity = parseActivity(row, pageDate);
            if (activity != null) {
                activities.add(activity);
            }
        }
        if (activities.isEmpty() && !rows.isEmpty()) {
            throw new IOException("活動報名系統的網頁格式已改變");
        }
        return List.copyOf(activities);
    }

    /** 缺少編號、標題或時間的活動無法使用，回傳 null。 */
    private static OfficialActivity parseActivity(Element row, LocalDate pageDate) {
        String title = text(row, "h3");
        if (title.isEmpty()) {
            return null;
        }
        try {
            long id = parseId(row.attr("data-id"));
            LocalDateTime start = LocalDateTime.parse(row.select("time.ya-dateblock").attr("datetime"));
            Matcher count = COUNT.matcher(text(row, ".ya-meter-t"));
            boolean counted = count.find();
            return new OfficialActivity(id, title, start, parseEnd(text(row, ".ya-when"), start, pageDate),
                    withoutPrefix(text(row, ".ya-meta-loc")), withoutPrefix(text(row, ".ya-meta-org")),
                    withoutPrefix(text(row, ".ya-meta-cls")), RegistrationState.of(row.attr("data-state")),
                    counted ? Integer.parseInt(count.group(1)) : -1,
                    counted && count.group(2) != null ? Integer.parseInt(count.group(2)) : 0,
                    withDates(text(row, ".ya-dl-long"), pageDate),
                    OfficialActivity.detailsOf(id));
        } catch (NumberFormatException | DateTimeException e) {
            return null;
        }
    }

    /** 從「10:00 – 12:00」「進行中，至 12/24 09:00」這類說明取出結束時間；看不出來時回傳 null。 */
    private static LocalDateTime parseEnd(String when, LocalDateTime start, LocalDate pageDate) {
        Matcher end = END.matcher(when);
        if (!end.find()) {
            return null;
        }
        LocalDate date = start.toLocalDate();
        if (end.group(2) != null) {
            // 網頁只在不是今年時才寫年份。
            int year = end.group(1) == null ? pageDate.getYear() : Integer.parseInt(end.group(1));
            date = LocalDate.of(year, Integer.parseInt(end.group(2)), Integer.parseInt(end.group(3)));
        }
        LocalDateTime time = date.atTime(Integer.parseInt(end.group(4)), Integer.parseInt(end.group(5)));
        return time.isBefore(start) ? null : time;
    }

    /** 解析行事曆的月檢視；前後月份的日期不列入。 */
    static List<CalendarEntry> parseCalendar(String html, YearMonth month) throws IOException {
        Document page = Jsoup.parse(html);
        if (page.select("#calendar ul.days").isEmpty()) {
            throw new IOException("行事曆的網頁格式已改變");
        }
        Elements links = page.select("#calendar .event-desc a");
        List<CalendarEntry> entries = new ArrayList<>();
        boolean recognized = links.isEmpty();
        for (Element link : links) {
            CalendarEntry entry = parseEntry(link);
            recognized |= entry != null;
            if (entry != null && YearMonth.from(entry.date()).equals(month)) {
                entries.add(entry);
            }
        }
        if (!recognized) {
            throw new IOException("行事曆的網頁格式已改變");
        }
        return List.copyOf(entries);
    }

    /**
     * 解析登入後的「個人報名管理」。只靠文字和「報名資料」按鈕找出每一筆，不依賴樣式名稱。
     *
     * @return 不是這個頁面，或找不到任何一筆時是 null，代表無法判斷
     */
    public static List<SchoolRegistration> parseRegistrations(String html) {
        Document page = Jsoup.parse(html);
        if (!page.text().contains("個人報名管理")) {
            return null;
        }
        List<SchoolRegistration> registrations = new ArrayList<>();
        for (Element button : page.select("a, button")) {
            if (!clean(button.text()).equals(DETAILS_BUTTON)) {
                continue;
            }
            // 往外找到包住整筆的區塊：第一個含有日期的上層。
            Element card = button.parent();
            while (card != null && !REGISTERED_DATE.matcher(card.text()).find()) {
                card = card.parent();
            }
            if (card == null || countDetailsButtons(card) != 1) {
                continue;
            }
            Matcher date = REGISTERED_DATE.matcher(clean(card.text()));
            MonthDay start = null;
            if (date.find()) {
                try {
                    start = MonthDay.of(Integer.parseInt(date.group(1)), Integer.parseInt(date.group(2)));
                } catch (DateTimeException e) {
                    // 不是日期，只用標題比對。
                }
            }
            List<String> texts = card.getAllElements().stream()
                    .filter(element -> element.children().isEmpty() || !element.ownText().isBlank())
                    .map(element -> clean(element.ownText())).filter(text -> !text.isEmpty()).toList();
            registrations.add(new SchoolRegistration(findActivityId(card), texts, start));
        }
        return registrations.isEmpty() ? null : List.copyOf(registrations);
    }

    private static long countDetailsButtons(Element card) {
        return card.select("a, button").stream().filter(link -> clean(link.text()).equals(DETAILS_BUTTON)).count();
    }

    private static long findActivityId(Element card) {
        for (Element link : card.select("[href]")) {
            Matcher id = ACTIVITY_ID.matcher(link.attr("href"));
            if (id.find()) {
                return Long.parseLong(id.group(1));
            }
        }
        return 0;
    }

    private static CalendarEntry parseEntry(Element link) {
        Matcher href = CALENDAR_HREF.matcher(link.attr("href"));
        String title = clean(link.text());
        if (!href.find() || title.isEmpty()) {
            return null;
        }
        try {
            LocalDate date = LocalDate.of(Integer.parseInt(href.group(1)), Integer.parseInt(href.group(2)),
                    Integer.parseInt(href.group(3)));
            long id = parseId(href.group(4));
            LocalTime time = null;
            Matcher timed = TIMED_TITLE.matcher(title);
            if (timed.matches()) {
                time = LocalTime.of(Integer.parseInt(timed.group(1)), Integer.parseInt(timed.group(2)));
                title = timed.group(3);
            }
            return new CalendarEntry(id, date, time, title, URI.create(CALENDAR + "?y=" + date.getYear()
                    + "&m=" + date.getMonthValue() + "&d=" + date.getDayOfMonth() + "&eventdatetime_id=" + id));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static long parseId(String value) {
        long id = Long.parseLong(value);
        if (id <= 0) {
            throw new NumberFormatException(value);
        }
        return id;
    }

    private static String text(Element row, String query) {
        Element element = row.selectFirst(query);
        return element == null ? "" : clean(element.text());
    }

    private static String clean(String text) {
        String cleaned = text.replaceAll("[\\p{Cntrl}\\p{Cf}\\p{Z}]+", " ").strip();
        return cleaned.codePointCount(0, cleaned.length()) <= MAX_TEXT_LENGTH ? cleaned
                : cleaned.substring(0, cleaned.offsetByCodePoints(0, MAX_TEXT_LENGTH)) + "…";
    }

    /** 去掉給螢幕報讀軟體的「地點：」等前綴。 */
    private static String withoutPrefix(String text) {
        return text.replaceFirst("^(地點|主辦單位|類別)：\\s*", "");
    }

    /** 快取的內容隔天還會顯示，所以「今天、明天」要換成日期。 */
    private static String withDates(String text, LocalDate pageDate) {
        return text.replace("今天", SHORT_DATE.format(pageDate))
                .replace("明天", SHORT_DATE.format(pageDate.plusDays(1)));
    }
}
