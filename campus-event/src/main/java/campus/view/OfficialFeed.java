package campus.view;

import campus.official.CalendarEntry;
import campus.official.OfficialActivity;
import campus.official.OfficialPage;
import campus.official.YuntechService;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Platform;

/** 在背景讀取雲科的資料，讀完再通知畫面。除了實際讀取，都只在畫面執行緒執行。 */
final class OfficialFeed {

    /** 多久問一次有沒有新內容；要不要真的連線由 YuntechService 決定。 */
    private static final Duration CHECK_INTERVAL = Duration.ofMinutes(5);
    /** 只讀取前後一年的行事曆。 */
    private static final int MAX_MONTHS_AWAY = 12;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM/dd HH:mm");

    private final YuntechService service;
    private final Runnable onChange;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "yuntech");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<YearMonth, List<CalendarEntry>> calendars = new HashMap<>();
    private final Map<YearMonth, Instant> calendarChecks = new HashMap<>();
    private OfficialPage<OfficialActivity> page;
    private Instant lastCheck;
    private boolean loading;

    OfficialFeed(YuntechService service, Runnable onChange) {
        this.service = service;
        this.onChange = onChange;
    }

    /** 尚未結束的官方活動；還沒讀到時是空的。 */
    List<OfficialActivity> getActivities() {
        LocalDateTime now = LocalDateTime.now();
        return page == null ? List.of()
                : page.items().stream().filter(activity -> !activity.hasEnded(now)).toList();
    }

    /** 某個月的校務日程；還沒讀到或讀取失敗時是 null。第一次詢問時會在背景讀取。 */
    List<CalendarEntry> getCalendar(YearMonth month) {
        Instant checked = calendarChecks.get(month);
        YearMonth now = YearMonth.now();
        boolean near = !month.isBefore(now.minusMonths(MAX_MONTHS_AWAY)) && !month.isAfter(now.plusMonths(MAX_MONTHS_AWAY));
        if (near && isDue(checked)) {
            calendarChecks.put(month, Instant.now());
            worker.execute(() -> {
                try {
                    List<CalendarEntry> entries = service.getCalendar(month, false).items();
                    finish(() -> calendars.put(month, entries));
                } catch (IOException e) {
                    // 原因已由 YuntechService 記錄；畫面保留上次的內容。
                    finish(() -> { });
                }
            });
        }
        return calendars.get(month);
    }

    boolean isLoading() {
        return loading;
    }

    /** 內容是舊的，或完全讀不到。 */
    boolean hasProblem() {
        return !loading && (page == null || page.outdated());
    }

    String getStatus() {
        if (loading) {
            return "正在讀取雲科活動…";
        }
        if (page == null) {
            return "無法讀取雲科活動，請確認網路";
        }
        String time = TIME.format(LocalDateTime.ofInstant(page.fetchedAt(), ZoneId.systemDefault()));
        return page.outdated() ? "無法更新，顯示 " + time + " 的雲科活動" : "雲科活動更新於 " + time;
    }

    /**
     * 需要時在背景更新活動。
     *
     * @param refresh 使用者按了更新
     */
    void update(boolean refresh) {
        if (loading || !refresh && !isDue(lastCheck)) {
            return;
        }
        loading = true;
        lastCheck = Instant.now();
        worker.execute(() -> {
            OfficialPage<OfficialActivity> result = load(refresh);
            finish(() -> {
                loading = false;
                // 完全讀不到時保留先前的內容。
                page = result != null || page == null ? result
                        : new OfficialPage<>(page.items(), page.fetchedAt(), true);
            });
        });
    }

    private OfficialPage<OfficialActivity> load(boolean refresh) {
        try {
            return service.getActivities(refresh);
        } catch (IOException e) {
            // 原因已由 YuntechService 記錄。
            return null;
        }
    }

    private static boolean isDue(Instant last) {
        return last == null || Duration.between(last, Instant.now()).abs().compareTo(CHECK_INTERVAL) >= 0;
    }

    private void finish(Runnable change) {
        Platform.runLater(() -> {
            if (!worker.isShutdown()) {
                change.run();
                onChange.run();
            }
        });
    }

    void close() {
        worker.shutdownNow();
    }
}
