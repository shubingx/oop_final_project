package campus.view;

import campus.model.Event;
import campus.model.EventStatus;
import campus.model.RegisterResult;
import campus.official.CalendarEntry;
import campus.official.OfficialActivity;
import campus.official.OfficialRegistration;
import campus.official.SchoolRegistration;
import campus.service.EventManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** 學生首頁：瀏覽、報名和取消活動。 */
public class StudentController implements ScreenController {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M 月 d 日 EEEE", Locale.TAIWAN);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy 年 M 月");
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("M/d");

    @FXML
    private MenuButton accountMenu;
    @FXML
    private TabPane tabs;
    @FXML
    private TextField searchField;
    @FXML
    private MonthCalendar calendar;
    @FXML
    private ToggleGroup range;
    @FXML
    private RadioButton todayButton;
    @FXML
    private RadioButton monthButton;
    @FXML
    private RadioButton allButton;
    @FXML
    private Label rangeLabel;
    @FXML
    private SourceBar sources;
    @FXML
    private Label scheduleTitle;
    @FXML
    private VBox scheduleList;
    @FXML
    private EventTableController eventsTableController;
    @FXML
    private EventTableController registrationsTableController;
    @FXML
    private EventDetailController detailController;
    @FXML
    private Label registeredLabel;
    @FXML
    private Button registerButton;
    @FXML
    private Button officialButton;
    @FXML
    private Button reportButton;
    @FXML
    private Button cancelButton;

    private List<CalendarEntry> shownSchedule;
    private SceneManager scenes;
    private EventManager manager;

    @Override
    public void open(SceneManager sceneManager, EventManager eventManager) {
        scenes = sceneManager;
        manager = eventManager;
        accountMenu.setText(manager.getCurrentUser().getName() + "（學生）");
        eventsTableController.setUp("目前沒有符合的活動", this::showSelection);
        registrationsTableController.setUp("你還沒有報名任何活動", this::showSelection);
        sources.setUp(scenes.getFeed(), this::refresh);
        calendar.setUp(this::countEvents, this::hasMyEvent, this::hasSchedule);
        calendar.setOnSelect(this::showRangeOf);
        searchField.textProperty().addListener((observable, before, after) -> refresh());
        tabs.getSelectionModel().selectedIndexProperty()
                .addListener((observable, before, after) -> showSelection());
        refresh();
        // 等首頁畫好再跳出通知。
        Platform.runLater(() -> {
            showNotices();
            // 在瀏覽器停留太久而被登出時，重新登入後補問。
            resume();
        });
    }

    /** 從學校的報名頁回來時，詢問有沒有報名成功。 */
    @Override
    public void resume() {
        OfficialActivity activity = scenes.takePendingRegistration();
        if (activity == null || myResults().containsKey(activity.id())) {
            return;
        }
        if (scenes.confirm("「" + activity.title() + "」在學校官網報名成功了嗎？\n\n"
                + "請以學校網站顯示的結果為準。按「報名成功」後，活動會列入「我的報名」。", "報名成功", "還沒有")) {
            recordOfficial(activity);
        }
    }

    /** 顯示報名的活動有哪些變更，看過後清除。 */
    private void showNotices() {
        List<String> notices = manager.getCurrentUser() == null ? List.of() : manager.listMyNotices();
        if (notices.isEmpty()) {
            return;
        }
        boolean read = scenes.showNotices("你報名的活動有變更，共 " + notices.size() + " 則。", notices);
        if (read && manager.getCurrentUser() != null) {
            scenes.attempt(manager::clearMyNotices);
        }
    }

    @Override
    public void refresh() {
        if (manager.getCurrentUser() == null) {
            return; // 訊息視窗開著時閒置登出
        }
        sources.showStatus(scenes.getFeed());
        eventsTableController.show(findEvents());
        calendar.refresh();
        showSchedule();
        registrationsTableController.show(listRegistrations());
        showSelection();
    }

    /** 開放整學期的服務會讓每天都被標示，所以不計入長期的官方活動。 */
    private int countEvents(LocalDate day) {
        return sources.merge(manager.search("", day, day), scenes.getFeed().getActivities(),
                activity -> !activity.isLongRunning() && activity.occursBetween(day, day), Map.of()).size();
    }

    private boolean hasSchedule(LocalDate day) {
        // 月曆頭尾會露出前後月份的日期，不為了它們多讀取兩個月。
        return YearMonth.from(day).equals(calendar.getMonth()) && !listSchedule(day).isEmpty();
    }

    private List<CalendarEntry> listSchedule(LocalDate day) {
        List<CalendarEntry> entries = scenes.getFeed().getCalendar(YearMonth.from(day));
        return entries == null ? List.of() : entries.stream().filter(entry -> entry.date().equals(day)).toList();
    }

    /** 在月曆下方列出選取日期的校務日程，沒有選取時列出今天的。 */
    private void showSchedule() {
        LocalDate day = calendar.getSelected() == null ? LocalDate.now() : calendar.getSelected();
        boolean known = scenes.getFeed().getCalendar(YearMonth.from(day)) != null;
        String title = SHORT_DAY.format(day) + " 校務日程" + (known ? "" : "（尚未取得）");
        List<CalendarEntry> entries = listSchedule(day);
        // 內容沒變就不重畫，定時更新時才不會打斷捲動和鍵盤焦點。
        if (title.equals(scheduleTitle.getText()) && entries.equals(shownSchedule)) {
            return;
        }
        scheduleTitle.setText(title);
        shownSchedule = entries;
        scheduleList.getChildren().clear();
        if (known && entries.isEmpty()) {
            Label empty = new Label("這天沒有日程");
            empty.getStyleClass().add("hint");
            scheduleList.getChildren().add(empty);
        }
        for (CalendarEntry entry : entries) {
            Button link = new Button((entry.time() == null ? "" : entry.time() + "　") + entry.title() + " ↗");
            link.getStyleClass().add("schedule-item");
            link.setWrapText(true);
            link.setMaxWidth(Double.MAX_VALUE);
            link.setMinHeight(Region.USE_PREF_SIZE);
            link.setOnAction(event -> scenes.openPage(entry.link()));
            scheduleList.getChildren().add(link);
        }
    }

    private boolean hasMyEvent(LocalDate day) {
        return manager.listMyRegistrations().stream()
                .anyMatch(event -> !event.isCancelled() && event.occursBetween(day, day))
                || manager.listMyOfficialRegistrations().stream().map(OfficialRegistration::activity)
                .anyMatch(activity -> !activity.isLongRunning() && activity.occursBetween(day, day));
    }

    /** 在學校官網報名的活動編號和結果。 */
    private Map<Long, String> myResults() {
        return manager.listMyOfficialRegistrations().stream()
                .collect(Collectors.toMap(mine -> mine.activity().id(), OfficialRegistration::result));
    }

    /** 本系統和學校官網的報名；還沒結束的排前面，由近到遠，結束或取消的放後面。 */
    private List<EventItem> listRegistrations() {
        LocalDateTime now = LocalDateTime.now();
        Map<Long, OfficialActivity> latest = scenes.getFeed().getActivities().stream()
                .collect(Collectors.toMap(OfficialActivity::id, Function.identity(), (first, second) -> first));
        List<EventItem> active = new ArrayList<>();
        List<EventItem> past = new ArrayList<>();
        manager.listMyRegistrations().forEach(event ->
                (event.getStatus().isActive() ? active : past).add(new EventItem.Local(event)));
        // 學校網站上還看得到時用最新的內容，否則用回報當時記下的。
        for (OfficialRegistration mine : manager.listMyOfficialRegistrations()) {
            OfficialActivity activity = latest.getOrDefault(mine.activity().id(), mine.activity());
            (activity.hasEnded(now) ? past : active).add(new EventItem.Official(activity, mine.result()));
        }
        active.sort(Comparator.comparing(EventItem::startTime));
        past.sort(Comparator.comparing(EventItem::startTime).reversed());
        return Stream.concat(active.stream(), past.stream()).toList();
    }

    /** 依搜尋文字，加上月曆日期或「今日、本月、全部」篩選活動。 */
    private List<EventItem> findEvents() {
        String keyword = searchField.getText();
        LocalDate selected = calendar.getSelected();
        LocalDate today = LocalDate.now();
        LocalDate from;
        LocalDate to;
        String label;
        if (selected != null) {
            from = selected;
            to = selected;
            label = DAY.format(selected);
        } else if (todayButton.isSelected()) {
            from = today;
            to = today;
            label = DAY.format(today);
        } else if (monthButton.isSelected()) {
            YearMonth month = YearMonth.from(today);
            from = month.atDay(1);
            to = month.atEndOfMonth();
            label = MONTH.format(month);
        } else {
            from = LocalDate.MIN;
            to = LocalDate.MAX;
            label = "所有活動";
        }
        List<EventItem> items = sources.merge(manager.search(keyword, from, to), scenes.getFeed().getActivities(),
                activity -> activity.matches(keyword) && activity.occursBetween(from, to), myResults());
        rangeLabel.setText(label + "・" + items.size() + " 個活動");
        return items;
    }

    /** 點月曆的日期後，取消「今日、本月、全部」的選取；取消日期時回到全部。 */
    private void showRangeOf(LocalDate day) {
        range.selectToggle(day == null ? allButton : null);
        refresh();
    }

    @FXML
    private void changeRange() {
        calendar.clearSelection();
        if (!allButton.isSelected()) {
            calendar.showMonth(YearMonth.now());
        }
        refresh();
    }

    private boolean isBrowsing() {
        return tabs.getSelectionModel().getSelectedIndex() == 0;
    }

    private EventTableController currentTable() {
        return isBrowsing() ? eventsTableController : registrationsTableController;
    }

    /** 依目前分頁和選取的活動，更新詳情和按鈕。 */
    private void showSelection() {
        EventItem item = currentTable().getSelected();
        Event event = currentTable().getSelectedEvent();
        detailController.show(item);
        boolean official = item instanceof EventItem.Official;
        boolean reported = item instanceof EventItem.Official officialItem && officialItem.registered();
        setShown(officialButton, official);
        setShown(reportButton, official && !reported);
        officialButton.setText(canRegisterOfficially(item) ? "前往官方報名 ↗" : "查看官方頁面 ↗");
        setShown(registerButton, isBrowsing() && !official);
        setShown(cancelButton, !isBrowsing());
        boolean registered = event != null && event.getParticipants().contains(manager.getCurrentUser());
        setShown(registeredLabel, isBrowsing() && registered || reported);
        registeredLabel.setText(reported ? describeResult(item) : "你已報名這個活動");
        registerButton.setText(registered ? "已報名" : "報名");
        registerButton.setDisable(event == null || registered || event.getStatus() != EventStatus.OPEN);
        cancelButton.setText(official ? "移除紀錄" : "取消報名");
        cancelButton.setDisable(!official && (event == null || event.hasStarted() || event.isCancelled()));
    }

    private static String describeResult(EventItem item) {
        String result = ((EventItem.Official) item).result();
        return result.isEmpty() ? "✓ 報名成功（自己回報）" : "學校的報名結果：" + result;
    }

    private static boolean canRegisterOfficially(EventItem item) {
        return item instanceof EventItem.Official official && official.isOpen() && !official.registered();
    }

    private static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    @FXML
    private void openOfficial() {
        EventItem item = currentTable().getSelected();
        if (canRegisterOfficially(item)) {
            registerAtSchool(((EventItem.Official) item).activity());
        } else {
            scenes.openOfficialPage(item);
        }
    }

    /** 在程式內開啟學校的報名頁，並從學校的報名清單確認結果。 */
    private void registerAtSchool(OfficialActivity activity) {
        boolean[] read = {false};
        SchoolWindow[] window = new SchoolWindow[1];
        window[0] = scenes.createSchoolWindow(list -> {
            read[0] = syncSchool(list);
            String result = manager.getCurrentUser() == null ? null : myResults().get(activity.id());
            window[0].showStatus(result == null ? "已登入，還沒有報名「" + activity.title() + "」"
                    : "「" + activity.title() + "」的報名結果：" + (result.isEmpty() ? "自己回報" : result));
        }, () -> scenes.openRegistration(activity));
        window[0].showAndWait(activity.registrationLink());
        if (manager.getCurrentUser() == null) {
            return; // 視窗開著時閒置登出
        }
        refresh();
        String result = myResults().get(activity.id());
        if (read[0] && result != null && !result.isEmpty()) {
            scenes.showInfo("已從學校讀到「" + activity.title() + "」的報名，結果是「" + result + "」。活動已加入「我的報名」。");
        }
    }

    /** 登入學校後，更新所有官方活動的報名結果。 */
    @FXML
    private void syncOfficial() {
        boolean[] read = {false};
        SchoolWindow[] window = new SchoolWindow[1];
        window[0] = scenes.createSchoolWindow(list -> {
            read[0] = syncSchool(list);
            window[0].close();
        }, null);
        window[0].showListAndWait();
        if (read[0] && manager.getCurrentUser() != null) {
            refresh();
            long count = manager.listMyOfficialRegistrations().stream().filter(OfficialRegistration::isVerified).count();
            scenes.showInfo("已更新學校的報名結果，目前有 " + count + " 場官方活動。");
        }
    }

    /** @return 成功更新時是 true */
    private boolean syncSchool(List<SchoolRegistration> list) {
        if (manager.getCurrentUser() == null) {
            return false;
        }
        boolean[] done = {false};
        scenes.attempt(() -> {
            manager.syncOfficialRegistrations(scenes.getFeed().getActivities(), list);
            done[0] = true;
        });
        return done[0];
    }

    /** 不經過詢問，直接記下選取的官方活動已報名，例如之前就在官網報名過。 */
    @FXML
    private void reportOfficial() {
        if (currentTable().getSelected() instanceof EventItem.Official item
                && scenes.confirm("確定已經在學校官網報名「" + item.title() + "」了嗎？", "報名成功", "還沒有")) {
            recordOfficial(item.activity());
        }
    }

    private void recordOfficial(OfficialActivity activity) {
        if (manager.getCurrentUser() == null) {
            return; // 詢問視窗開著時閒置登出
        }
        scenes.attempt(() -> {
            manager.recordOfficialRegistration(activity);
            refresh();
            scenes.showInfo("報名成功！「" + activity.title() + "」已加入「我的報名」。");
        });
        refresh();
    }

    private void removeOfficial(OfficialActivity activity) {
        if (!scenes.confirmRisky("確定要移除「" + activity.title() + "」的報名紀錄嗎？\n\n"
                + "這只會移除本系統的紀錄，不會取消學校那邊的報名。要取消報名請到學校網站。", "移除紀錄", "保留紀錄")) {
            return;
        }
        scenes.attempt(() -> manager.removeOfficialRegistration(activity.id()));
        refresh();
    }

    @FXML
    private void register() {
        Event event = currentTable().getSelectedEvent();
        List<String> conflicts = Stream.concat(
                manager.listConflicts(event).stream().map(StudentController::describe),
                manager.listOfficialConflicts(event).stream().map(StudentController::describe)).toList();
        if (!conflicts.isEmpty() && !scenes.confirm("這個活動和你已報名的活動時間重疊，仍然要報名嗎？\n\n"
                + String.join("\n", conflicts),
                "仍要報名", "先不報名")) {
            return;
        }
        scenes.attempt(() -> {
            RegisterResult result = manager.register(event);
            refresh();
            if (result == RegisterResult.SUCCESS) {
                scenes.showInfo(result.getMessage());
            } else {
                scenes.showError(result.getMessage());
            }
        });
        refresh();
    }

    private static String describe(Event event) {
        return describe(event.getTitle(), event.getStartTime(), event.getEndTime());
    }

    private static String describe(OfficialActivity activity) {
        return describe(activity.title(), activity.startTime(), activity.endTime());
    }

    private static String describe(String title, LocalDateTime start, LocalDateTime end) {
        return title + "（" + EventFormat.DATE_TIME.format(start) + " 到 " + EventFormat.DATE_TIME.format(end) + "）";
    }

    @FXML
    private void changePassword() {
        scenes.showPasswordForm();
    }

    @FXML
    private void cancel() {
        if (currentTable().getSelected() instanceof EventItem.Official item) {
            removeOfficial(item.activity());
            return;
        }
        Event event = currentTable().getSelectedEvent();
        if (!scenes.confirmRisky("確定要取消報名「" + event.getTitle() + "」嗎？", "取消報名", "保留報名")) {
            return;
        }
        scenes.attempt(() -> {
            boolean cancelled = manager.cancel(event);
            refresh();
            if (cancelled) {
                scenes.showInfo("已取消報名");
            } else {
                scenes.showError("活動已開始或已取消，無法取消報名");
            }
        });
        refresh();
    }

    @FXML
    private void logout() {
        scenes.logout();
    }
}
