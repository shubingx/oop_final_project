package campus.official;

import java.io.IOException;
import java.net.URI;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
final class YuntechParser {

    static final URI ACTIVITIES = URI.create("https://webapp.yuntech.edu.tw/Activities/Home/Index");
    private static final String ACTIVITY_LINK = "https://webapp.yuntech.edu.tw/Activities/Activities/Details?activityID=";
    private static final String CALENDAR = "https://events.yuntech.edu.tw/";

    private static final int MAX_TEXT_LENGTH = 200;
    private static final Pattern CALENDAR_HREF =
            Pattern.compile("[?&]y=(\\d{4})&m=(\\d{1,2})&d=(\\d{1,2})&eventdatetime_id=(\\d{1,15})(?:&|$)");
    private static final Pattern TIMED_TITLE = Pattern.compile("(\\d{1,2}):(\\d{2})\\s+(.+)");
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MM/dd");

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
            return new OfficialActivity(id, title, start, text(row, ".ya-when"),
                    withoutPrefix(text(row, ".ya-meta-loc")), withoutPrefix(text(row, ".ya-meta-org")),
                    withoutPrefix(text(row, ".ya-meta-cls")), RegistrationState.of(row.attr("data-state")),
                    clean(String.join(" ", row.select(".ya-meter-t > span").eachText())), withDates(text(row, ".ya-dl-long"), pageDate),
                    URI.create(ACTIVITY_LINK + id));
        } catch (NumberFormatException | DateTimeException e) {
            return null;
        }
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
