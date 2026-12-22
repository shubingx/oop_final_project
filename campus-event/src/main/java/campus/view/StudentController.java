package campus.view;

import campus.model.Event;
import campus.model.EventStatus;
import campus.model.RegisterResult;
import campus.service.EventManager;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;

/** 學生首頁：瀏覽、報名和取消活動。 */
public class StudentController implements ScreenController {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M 月 d 日 EEEE", Locale.TAIWAN);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy 年 M 月");

    @FXML
    private Label userLabel;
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
    private Button cancelButton;

    private SceneManager scenes;
    private EventManager manager;

    @Override
    public void open(SceneManager sceneManager, EventManager eventManager) {
        scenes = sceneManager;
        manager = eventManager;
        userLabel.setText(manager.getCurrentUser().getName() + "（學生）");
        eventsTableController.setUp("目前沒有符合的活動", this::showSelection);
        registrationsTableController.setUp("你還沒有報名任何活動", this::showSelection);
        calendar.setUp(this::countEvents, this::hasMyEvent);
        calendar.setOnSelect(this::showRangeOf);
        searchField.textProperty().addListener((observable, before, after) -> refresh());
        tabs.getSelectionModel().selectedIndexProperty()
                .addListener((observable, before, after) -> showSelection());
        refresh();
    }

    @Override
    public void refresh() {
        eventsTableController.show(findEvents());
        calendar.refresh();
        registrationsTableController.show(manager.listMyRegistrations());
        showSelection();
    }

    private int countEvents(LocalDate day) {
        return manager.search("", day, day).size();
    }

    private boolean hasMyEvent(LocalDate day) {
        return manager.listMyRegistrations().stream().anyMatch(event -> event.occursBetween(day, day));
    }

    /** 依搜尋文字，加上月曆日期或「今日、本月、全部」篩選活動。 */
    private List<Event> findEvents() {
        String keyword = searchField.getText();
        LocalDate selected = calendar.getSelected();
        LocalDate today = LocalDate.now();
        List<Event> events;
        String label;
        if (selected != null) {
            events = manager.search(keyword, selected, selected);
            label = DAY.format(selected);
        } else if (todayButton.isSelected()) {
            events = manager.search(keyword, today, today);
            label = DAY.format(today);
        } else if (monthButton.isSelected()) {
            YearMonth month = YearMonth.from(today);
            events = manager.search(keyword, month.atDay(1), month.atEndOfMonth());
            label = MONTH.format(month);
        } else {
            events = manager.search(keyword);
            label = "所有活動";
        }
        rangeLabel.setText(label + "・" + events.size() + " 個活動");
        return events;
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

    private Event getSelected() {
        return (isBrowsing() ? eventsTableController : registrationsTableController).getSelected();
    }

    /** 依目前分頁和選取的活動，更新詳情和按鈕。 */
    private void showSelection() {
        Event event = getSelected();
        detailController.show(event);
        setShown(registerButton, isBrowsing());
        setShown(cancelButton, !isBrowsing());
        boolean registered = event != null && event.getParticipants().contains(manager.getCurrentUser());
        setShown(registeredLabel, isBrowsing() && registered);
        registerButton.setText(registered ? "已報名" : "報名");
        registerButton.setDisable(event == null || registered || event.getStatus() != EventStatus.OPEN);
        cancelButton.setDisable(event == null || event.hasStarted());
    }

    private static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    @FXML
    private void register() {
        Event event = getSelected();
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

    @FXML
    private void cancel() {
        Event event = getSelected();
        if (!scenes.confirm("確定要取消報名「" + event.getTitle() + "」嗎？")) {
            return;
        }
        scenes.attempt(() -> {
            boolean cancelled = manager.cancel(event);
            refresh();
            if (cancelled) {
                scenes.showInfo("已取消報名");
            } else {
                scenes.showError("活動已開始，無法取消報名");
            }
        });
        refresh();
    }

    @FXML
    private void logout() {
        scenes.logout();
    }
}
