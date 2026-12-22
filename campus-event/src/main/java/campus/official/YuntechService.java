package campus.official;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 提供雲科的官方活動和行事曆。
 *
 * <p>網頁原文存在快取資料夾，修改時間就是取得時間；和系統自己的三個 CSV 檔完全分開。
 * 方法會連線，不可在畫面執行緒呼叫。
 */
public class YuntechService {

    private static final Logger LOGGER = Logger.getLogger("campus.official");
    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    /** 內容多久內不重抓。 */
    static final Duration ACTIVITIES_MAX_AGE = Duration.ofMinutes(30);
    static final Duration CALENDAR_MAX_AGE = Duration.ofHours(6);
    /** 不論成功或失敗，同一頁兩次連線至少間隔這麼久，使用者連按更新也一樣。 */
    static final Duration MIN_INTERVAL = Duration.ofMinutes(1);

    private final Path directory;
    private final PageLoader loader;
    private final Clock clock;
    private final Map<URI, Instant> attempts = new HashMap<>();

    /** 把網頁內容轉成資料。 */
    private interface Parser<T> {
        List<T> parse(String html, LocalDate pageDate) throws IOException;
    }

    public YuntechService(Path directory) {
        this(directory, new HttpPageLoader(), Clock.systemUTC());
    }

    public YuntechService(Path directory, PageLoader loader, Clock clock) {
        this.directory = directory;
        this.loader = loader;
        this.clock = clock;
    }

    /**
     * 取得目前公開的活動。
     *
     * @param refresh 使用者要求更新，即使快取還新也重抓
     * @throws IOException 無法連線，也沒有可用的快取
     */
    public OfficialPage<OfficialActivity> getActivities(boolean refresh) throws IOException {
        return get(YuntechParser.ACTIVITIES, "activities.html", refresh ? Duration.ZERO : ACTIVITIES_MAX_AGE,
                YuntechParser::parseActivities);
    }

    /** 取得某個月的行事曆，規則和 {@link #getActivities} 相同。 */
    public OfficialPage<CalendarEntry> getCalendar(YearMonth month, boolean refresh) throws IOException {
        return get(YuntechParser.calendarOf(month), "calendar-" + month + ".html",
                refresh ? Duration.ZERO : CALENDAR_MAX_AGE,
                (html, pageDate) -> YuntechParser.parseCalendar(html, month));
    }

    private synchronized <T> OfficialPage<T> get(URI address, String fileName, Duration maxAge, Parser<T> parser)
            throws IOException {
        Path file = directory.resolve(fileName);
        OfficialPage<T> cached = readCache(file, parser);
        // 檔案系統存的時間比較粗，先捨去到毫秒，兩邊才能比較。
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        // 電腦時鐘往回調時，未來的時間不算新。
        if (cached != null && isWithin(cached.fetchedAt(), now, maxAge)) {
            return cached;
        }
        Instant attempt = attempts.get(address);
        if (attempt != null && isWithin(attempt, now, MIN_INTERVAL)) {
            if (cached == null) {
                throw new IOException("剛才無法讀取學校網站，請稍後再試");
            }
            boolean failed = cached.fetchedAt().isBefore(attempt);
            return new OfficialPage<>(cached.items(), cached.fetchedAt(), failed);
        }
        attempts.put(address, now);
        try {
            String html = loader.load(address);
            // 先確認看得懂才存，改版或錯誤頁不會蓋掉上次的內容。
            List<T> items = parser.parse(html, LocalDate.ofInstant(now, TAIPEI));
            writeCache(file, html, now);
            return new OfficialPage<>(items, now, false);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "無法更新 " + address, e);
            if (cached == null) {
                throw e;
            }
            return new OfficialPage<>(cached.items(), cached.fetchedAt(), true);
        }
    }

    private static boolean isWithin(Instant time, Instant now, Duration limit) {
        return !time.isAfter(now) && now.isBefore(time.plus(limit));
    }

    private static <T> OfficialPage<T> readCache(Path file, Parser<T> parser) {
        try {
            Instant fetchedAt = Files.getLastModifiedTime(file).toInstant();
            String html = Files.readString(file);
            return new OfficialPage<>(parser.parse(html, LocalDate.ofInstant(fetchedAt, TAIPEI)), fetchedAt, false);
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "快取無法使用，會重新下載：" + file, e);
            return null;
        }
    }

    /** 快取寫不進去時仍可使用這次的內容，只記錄下來。 */
    private void writeCache(Path file, String html, Instant fetchedAt) {
        try {
            Files.createDirectories(directory);
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, html);
            Files.setLastModifiedTime(temporary, FileTime.from(fetchedAt));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "無法寫入快取：" + file, e);
        }
    }
}
