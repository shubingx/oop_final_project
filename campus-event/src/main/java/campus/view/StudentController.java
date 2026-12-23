package campus.view;

import campus.model.Event;
import campus.model.EventStatus;
import campus.model.RegisterResult;
import campus.official.CalendarEntry;
import campus.official.OfficialActivity;
import campus.service.CampusService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.VBox;

/** 學生首頁：瀏覽、報名和取消活動。 */
public class StudentController implements ScreenController {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M 月 d 日 EEEE", Locale.TAIWAN);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy 年 M 月");
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("M/d");

    @FXML
    private Label userLabel;
    @FXML
    private Label connectionLabel;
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
    private Button cancelButton;

    private List<CalendarEntry> shownSchedule;
    /** 已經跳出過的通知；沒有按確定時不重複打擾。 */
    private List<String> shownNotices = List.of();
    private SceneManager scenes;
    private CampusService manager;

    @Override
    public void open(SceneManager sceneManager, CampusService service) {
        scenes = sceneManager;
        manager = service;
        userLabel.setText(manager.getCurrentUser().getName() + "（學生）");
        eventsTableController.setUp("目前沒有符合的活動", this::showSelection);
        registrationsTableController.setUp("你還沒有報名任何活動", this::showSelection);
        sources.setUp(scenes.getFeed(), this::refresh);
        calendar.setUp(this::countEvents, this::hasMyEvent, this::hasSchedule);
        calendar.setOnSelect(this::showRangeOf);
        searchField.textProperty().addListener((observable, before, after) -> refresh());
        tabs.getSelectionModel().selectedIndexProperty()
                .addListener((observable, before, after) -> showSelection());
        refresh();
    }

    /** 顯示報名的活動有哪些變更，看過後清除。連線時，登入期間發生的變更也會通知。 */
    private void showNotices() {
        // 等待期間可能已經登出，或正在回答另一個視窗。
        if (tabs.getScene() == null || manager.getCurrentUser() == null || scenes.isDialogOpen()) {
            return;
        }
        List<String> notices = manager.listMyNotices();
        if (notices.equals(shownNotices)) {
            return;
        }
        shownNotices = notices;
        if (notices.isEmpty()) {
            return;
        }
        boolean read = scenes.showNotices("你報名的活動有變更，共 " + notices.size() + " 則。", notices);
        if (read && manager.getCurrentUser() != null) {
            scenes.perform(tabs, () -> {
                manager.clearMyNotices(notices);
                return true;
            }, done -> refresh());
        }
    }

    @Override
    public void refresh() {
        if (manager.getCurrentUser() == null) {
            return; // 訊息視窗開著時閒置登出
        }
        scenes.showConnection(connectionLabel);
        sources.showStatus(scenes.getFeed());
        eventsTableController.show(findEvents());
        calendar.refresh();
        showSchedule();
        registrationsTableController.showEvents(manager.listMyRegistrations());
        showSelection();
        // 等畫面畫好再跳出通知。
        Platform.runLater(this::showNotices);
    }

    /** 開放整學期的服務會讓每天都被標示，所以不計入長期的官方活動。 */
    private int countEvents(LocalDate day) {
        return sources.merge(manager.search("", day, day), scenes.getFeed().getActivities(),
                activity -> !activity.isLongRunning() && activity.occursBetween(day, day)).size();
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
            Hyperlink link = new Hyperlink((entry.time() == null ? "" : entry.time() + "　") + entry.title());
            link.setWrapText(true);
            link.setOnAction(event -> scenes.openPage(entry.link()));
            scheduleList.getChildren().add(link);
        }
    }

    private boolean hasMyEvent(LocalDate day) {
        return manager.listMyRegistrations().stream().anyMatch(event -> !event.isCancelled() && event.occursBetween(day, day));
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
                activity -> activity.matches(keyword) && activity.occursBetween(from, to));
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
        setShown(officialButton, official);
        if (item instanceof EventItem.Official officialItem) {
            officialButton.setText(officialItem.isOpen() ? "前往官方報名 ↗" : "查看官方頁面 ↗");
        }
        setShown(registerButton, isBrowsing() && !official);
        setShown(cancelButton, !isBrowsing());
        boolean registered = event != null && isRegistered(event);
        setShown(registeredLabel, isBrowsing() && registered);
        registerButton.setText(registered ? "已報名" : "報名");
        registerButton.setDisable(event == null || registered || event.getStatus() != EventStatus.OPEN);
        cancelButton.setDisable(event == null || event.hasStarted());
    }

    private boolean isRegistered(Event event) {
        return manager.listMyRegistrations().stream().anyMatch(mine -> mine.getId().equals(event.getId()));
    }

    private static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    @FXML
    private void openOfficial() {
        scenes.openOfficialPage(eventsTableController.getSelected());
    }

    @FXML
    private void register() {
        Event event = currentTable().getSelectedEvent();
        List<Event> conflicts = manager.listConflicts(event);
        if (!conflicts.isEmpty() && !scenes.confirm("這個活動和你已報名的活動時間重疊，仍然要報名嗎？\n\n"
                + conflicts.stream().map(StudentController::describe).collect(Collectors.joining("\n")))) {
            return;
        }
        scenes.perform(tabs, () -> manager.register(event), result -> {
            refresh();
            if (result == RegisterResult.SUCCESS) {
                scenes.showInfo(result.getMessage());
            } else {
                scenes.showError(result.getMessage());
            }
        });
    }

    private static String describe(Event event) {
        return event.getTitle() + "（" + EventFormat.DATE_TIME.format(event.getStartTime()) + " 到 "
                + EventFormat.DATE_TIME.format(event.getEndTime()) + "）";
    }

    @FXML
    private void changePassword() {
        scenes.showPasswordForm();
    }

    @FXML
    private void cancel() {
        Event event = currentTable().getSelectedEvent();
        if (!scenes.confirm("確定要取消報名「" + event.getTitle() + "」嗎？")) {
            return;
        }
        scenes.perform(tabs, () -> manager.cancel(event), cancelled -> {
            refresh();
            if (cancelled) {
                scenes.showInfo("已取消報名");
            } else {
                scenes.showError("活動已開始，無法取消報名");
            }
        });
    }

    @FXML
    private void logout() {
        scenes.logout();
    }
}
