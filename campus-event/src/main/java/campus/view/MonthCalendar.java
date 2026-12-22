package campus.view;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import javafx.geometry.HPos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** 月曆：標示有活動的日期，點日期可以選取，再點一次取消。 */
public class MonthCalendar extends VBox {

    private static final String[] WEEKDAYS = {"日", "一", "二", "三", "四", "五", "六"};
    private static final int DAYS_PER_WEEK = 7;
    private static final int WEEKS = 6;
    private static final DateTimeFormatter TITLE = DateTimeFormatter.ofPattern("yyyy 年 M 月");
    private static final DateTimeFormatter SPOKEN_DAY = DateTimeFormatter.ofPattern("M 月 d 日");

    private final Label title = new Label();
    private final List<Button> days = new ArrayList<>();
    private YearMonth month = YearMonth.now();
    private LocalDate selected;
    private ToIntFunction<LocalDate> eventCount = day -> 0;
    private Predicate<LocalDate> mine = day -> false;
    private Predicate<LocalDate> scheduled = day -> false;
    private Consumer<LocalDate> onSelect = day -> { };

    public MonthCalendar() {
        getStyleClass().add("calendar");
        title.getStyleClass().add("calendar-title");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox header = new HBox(title, space,
                createMonthButton("previousMonth", "‹", "上個月", -1),
                createMonthButton("nextMonth", "›", "下個月", 1));
        header.getStyleClass().add("calendar-header");
        getChildren().addAll(header, createGrid());
        refresh();
    }

    private Button createMonthButton(String id, String text, String description, int months) {
        Button button = new Button(text);
        button.setId(id);
        button.setAccessibleText(description);
        button.getStyleClass().add("month-button");
        button.setOnAction(event -> showMonth(month.plusMonths(months)));
        return button;
    }

    private GridPane createGrid() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("calendar-grid");
        for (int column = 0; column < DAYS_PER_WEEK; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(100.0 / DAYS_PER_WEEK);
            constraints.setHalignment(HPos.CENTER);
            grid.getColumnConstraints().add(constraints);
            Label weekday = new Label(WEEKDAYS[column]);
            weekday.getStyleClass().add("weekday");
            grid.add(weekday, column, 0);
        }
        for (int i = 0; i < WEEKS * DAYS_PER_WEEK; i++) {
            Button day = new Button();
            Region dot = new Region();
            dot.getStyleClass().add("schedule-dot");
            day.setGraphic(dot);
            day.setContentDisplay(ContentDisplay.BOTTOM);
            days.add(day);
            grid.add(day, i % DAYS_PER_WEEK, 1 + i / DAYS_PER_WEEK);
        }
        return grid;
    }

    /**
     * 設定日期的標示方式。
     *
     * @param counter     某一天有幾個活動
     * @param isMine      某一天是否有自己報名的活動
     * @param hasSchedule 某一天是否有校務日程
     */
    void setUp(ToIntFunction<LocalDate> counter, Predicate<LocalDate> isMine, Predicate<LocalDate> hasSchedule) {
        eventCount = counter;
        mine = isMine;
        scheduled = hasSchedule;
        refresh();
    }

    /** 設定選取改變時要做的事；取消選取時傳入 null。 */
    void setOnSelect(Consumer<LocalDate> action) {
        onSelect = action;
    }

    /** 目前顯示的月份。 */
    YearMonth getMonth() {
        return month;
    }

    /** 目前選取的日期；沒有選取時是 null。 */
    LocalDate getSelected() {
        return selected;
    }

    /** 清除選取，不會觸發 {@link #setOnSelect} 的動作。 */
    void clearSelection() {
        selected = null;
        refresh();
    }

    void showMonth(YearMonth target) {
        month = target;
        refresh();
    }

    private void select(LocalDate day) {
        selected = day.equals(selected) ? null : day;
        // 點到前後月份的日期時，跟著換到那個月。
        month = YearMonth.from(day);
        refresh();
        onSelect.accept(selected);
    }

    /** 更新標示。沿用同一批按鈕，定時更新時鍵盤焦點才不會跑掉。 */
    void refresh() {
        title.setText(TITLE.format(month));
        LocalDate first = month.atDay(1);
        LocalDate start = first.minusDays(first.getDayOfWeek().getValue() % DAYS_PER_WEEK);
        for (int i = 0; i < days.size(); i++) {
            update(days.get(i), start.plusDays(i));
        }
    }

    private void update(Button button, LocalDate day) {
        int count = eventCount.applyAsInt(day);
        boolean isMine = mine.test(day);
        boolean hasSchedule = scheduled.test(day);
        button.getGraphic().setVisible(hasSchedule);
        button.setId("day-" + day);
        button.setText(String.valueOf(day.getDayOfMonth()));
        button.setAccessibleText(SPOKEN_DAY.format(day) + "，" + count + " 個活動"
                + (isMine ? "，有已報名的活動" : "") + (hasSchedule ? "，有校務日程" : ""));
        button.setOnAction(event -> select(day));

        List<String> styles = new ArrayList<>(List.of("button", "day"));
        if (!YearMonth.from(day).equals(month)) {
            styles.add("other-month");
        }
        if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
            styles.add("weekend");
        }
        if (day.equals(LocalDate.now())) {
            styles.add("today");
        }
        if (count > 0) {
            styles.add("has-event");
        }
        if (isMine) {
            styles.add("mine");
        }
        if (day.equals(selected)) {
            styles.add("selected");
        }
        if (!button.getStyleClass().equals(styles)) {
            button.getStyleClass().setAll(styles);
        }
    }
}
