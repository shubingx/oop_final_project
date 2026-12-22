package campus.official;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class YuntechServiceTest {

    private static final Instant START = Instant.parse("2026-12-22T19:06:30.123456789Z");

    @TempDir
    private Path parent;
    private Path dir;
    private Instant now = START;
    private String html;
    private final List<URI> requests = new ArrayList<>();
    private YuntechService service;

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    @BeforeEach
    void setUp() throws Exception {
        dir = parent.resolve("cache");
        html = YuntechParserTest.page("activities.html");
        service = create();
    }

    /** html 是 null 代表斷線。 */
    private YuntechService create() {
        return new YuntechService(dir, address -> {
            requests.add(address);
            if (html == null) {
                throw new IOException("斷線");
            }
            return html;
        }, clock);
    }

    private void pass(Duration time) {
        now = now.plus(time);
    }

    private void check(OfficialPage<?> page, boolean outdated, int requestCount) {
        assertEquals(5, page.items().size());
        assertEquals(outdated, page.outdated());
        assertEquals(requestCount, requests.size());
    }

    @Test
    void 期限內使用快取_過期才重抓() throws Exception {
        check(service.getActivities(false), false, 1);
        pass(YuntechService.ACTIVITIES_MAX_AGE.minusSeconds(1));
        check(service.getActivities(false), false, 1);
        pass(Duration.ofSeconds(1));
        check(service.getActivities(false), false, 2);
        assertEquals(YuntechParser.ACTIVITIES, requests.get(0));
    }

    @Test
    void 重新啟動後仍使用快取_日期依當時取得的日子() throws Exception {
        service.getActivities(false);
        pass(Duration.ofDays(3));
        html = null;
        OfficialPage<OfficialActivity> page = create().getActivities(false);
        check(page, true, 2);
        assertEquals(START.toEpochMilli(), page.fetchedAt().toEpochMilli());
        assertEquals("報名截止 12/23 08:00", page.items().get(1).deadline());
    }

    @Test
    void 手動更新也有最短間隔() throws Exception {
        service.getActivities(false);
        check(service.getActivities(true), false, 1);
        pass(YuntechService.MIN_INTERVAL);
        check(service.getActivities(true), false, 2);
    }

    @Test
    void 斷線後不會一直重試_恢復後正常() throws Exception {
        String page = html;
        html = null;
        assertThrows(IOException.class, () -> service.getActivities(false));
        assertThrows(IOException.class, () -> service.getActivities(true));
        assertEquals(1, requests.size());

        html = page;
        pass(YuntechService.MIN_INTERVAL);
        check(service.getActivities(false), false, 2);
        html = null;
        pass(YuntechService.ACTIVITIES_MAX_AGE);
        check(service.getActivities(false), true, 3);
        check(service.getActivities(false), true, 3);
    }

    @Test
    void 網頁改版時保留上次內容() throws Exception {
        service.getActivities(false);
        html = "<html>維護中</html>";
        pass(YuntechService.ACTIVITIES_MAX_AGE);
        check(service.getActivities(false), true, 2);
        assertTrue(Files.readString(dir.resolve("activities.html")).contains("96886"));
    }

    @Test
    void 快取損壞時重新下載() throws Exception {
        service.getActivities(false);
        Files.write(dir.resolve("activities.html"), new byte[] {(byte) 0xff, 0, 1});
        pass(YuntechService.MIN_INTERVAL);
        check(service.getActivities(false), false, 2);
    }

    @Test
    void 時鐘往回調時重新下載() throws Exception {
        service.getActivities(false);
        pass(Duration.ofDays(-1));
        check(create().getActivities(false), false, 2);
    }

    @Test
    void 無法寫入快取時仍能使用() throws Exception {
        Files.writeString(dir, "同名檔案擋住資料夾");
        check(service.getActivities(false), false, 1);
    }

    @Test
    void 行事曆每個月分開儲存() throws Exception {
        html = YuntechParserTest.page("calendar-2026-12.html");
        YearMonth december = YearMonth.of(2026, 12);
        assertFalse(service.getCalendar(december, false).items().isEmpty());
        assertEquals(1, service.getCalendar(december.plusMonths(1), false).items().size());
        service.getCalendar(december, false);
        assertEquals(List.of(URI.create("https://events.yuntech.edu.tw/?y=2026&m=12"),
                URI.create("https://events.yuntech.edu.tw/?y=2027&m=1")), requests);
    }
}
