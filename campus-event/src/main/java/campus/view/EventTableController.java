package campus.view;

import campus.model.Event;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** 活動表格，學生和主辦者的四個分頁共用。 */
public class EventTableController {

    private static final double TWO_LINES_HEIGHT = 42;
    /** 表格比這些寬度窄時，依序隱藏主辦者、地點和人數，讓時間、標題和狀態保持完整。 */
    private static final double ORGANIZER_MIN_WIDTH = 607;
    private static final double LOCATION_MIN_WIDTH = 535;
    private static final double CAPACITY_MIN_WIDTH = 463;

    @FXML
    private TableView<EventItem> table;
    @FXML
    private TableColumn<EventItem, String> titleColumn;
    @FXML
    private TableColumn<EventItem, LocalDateTime> startColumn;
    @FXML
    private TableColumn<EventItem, String> locationColumn;
    @FXML
    private TableColumn<EventItem, String> organizerColumn;
    @FXML
    private TableColumn<EventItem, Integer> capacityColumn;
    @FXML
    private TableColumn<EventItem, EventItem> statusColumn;

    @FXML
    private void initialize() {
        bind(titleColumn, EventItem::title);
        bind(startColumn, EventItem::startTime);
        bind(locationColumn, EventItem::location);
        bind(organizerColumn, EventItem::organizer);
        bind(capacityColumn, EventItem::participants);
        bind(statusColumn, Function.identity());
        // 正在排版時不能增減欄位，所以等這次排版結束。
        table.widthProperty().addListener((observable, before, width) ->
                Platform.runLater(() -> fitColumns(table.getWidth())));
        statusColumn.setComparator(Comparator.comparing(EventItem::status));

        titleColumn.setCellFactory(column -> new TitleCell());
        locationColumn.setCellFactory(column -> new WrappingCell());
        organizerColumn.setCellFactory(column -> new WrappingCell());
        startColumn.setCellFactory(column -> new StartTimeCell());
        capacityColumn.setCellFactory(column -> new CapacityCell());
        statusColumn.setCellFactory(column -> new TableCell<>() {
            private final Label badge = new Label();

            {
                badge.getStyleClass().add("badge");
                badge.setMinWidth(Region.USE_PREF_SIZE);
            }

            @Override
            protected void updateItem(EventItem item, boolean empty) {
                super.updateItem(item, empty);
                if (!empty) {
                    EventFormat.applyStatus(badge, item);
                }
                setGraphic(empty ? null : badge);
            }
        });
    }

    private void fitColumns(double width) {
        organizerColumn.setVisible(width >= ORGANIZER_MIN_WIDTH);
        locationColumn.setVisible(width >= LOCATION_MIN_WIDTH);
        capacityColumn.setVisible(width >= CAPACITY_MIN_WIDTH);
    }

    private static <T> void bind(TableColumn<EventItem, T> column, Function<EventItem, T> getter) {
        column.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(getter.apply(row.getValue())));
    }

    /** 設定沒有資料時的提示，以及選取改變時要做的事。 */
    void setUp(String emptyText, Runnable onSelect) {
        table.setPlaceholder(new Label(emptyText));
        table.getSelectionModel().selectedItemProperty()
                .addListener((observable, before, after) -> onSelect.run());
    }

    /** 換上新的資料，並保留原本的選取和排序。 */
    void show(List<EventItem> items) {
        EventItem selected = getSelected();
        table.getItems().setAll(items);
        table.sort();
        // 活動物件沒有換，但人數和狀態可能變了，要重畫儲存格。
        table.refresh();
        // 官方活動每次讀取都是新的物件，所以用編號找回原本選取的那一場。
        items.stream().filter(item -> selected != null && item.key().equals(selected.key())).findFirst()
                .ifPresentOrElse(table.getSelectionModel()::select, table.getSelectionModel()::clearSelection);
    }

    /** 換上本系統的活動。 */
    void showEvents(List<Event> events) {
        show(events.stream().<EventItem>map(EventItem.Local::new).toList());
    }

    /** 目前選取的活動；沒有選取時是 null。 */
    EventItem getSelected() {
        return table.getSelectionModel().getSelectedItem();
    }

    /** 目前選取的本系統活動；沒有選取，或選取的是官方活動時是 null。 */
    Event getSelectedEvent() {
        return getSelected() instanceof EventItem.Local item ? item.event() : null;
    }

    private static Label createTwoLineLabel() {
        Label label = new Label();
        label.setWrapText(true);
        label.setMaxHeight(TWO_LINES_HEIGHT);
        return label;
    }

    /** 最多兩行的文字；放不下時用「…」，停留可看全文。 */
    private static final class WrappingCell extends TableCell<EventItem, String> {
        private final Label content = createTwoLineLabel();

        private WrappingCell() {
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            setText(empty ? null : text);
            content.setText(text);
            setGraphic(empty ? null : content);
            setTooltip(empty || text.isEmpty() ? null : new Tooltip(text));
        }
    }

    /** 標題，下面標示活動來源。 */
    private static final class TitleCell extends TableCell<EventItem, String> {
        private final Label title = createTwoLineLabel();
        private final Label source = new Label();
        private final VBox content = new VBox(title, source);

        private TitleCell() {
            content.getStyleClass().add("card-title");
            source.getStyleClass().add("source");
            source.setMinWidth(Region.USE_PREF_SIZE);
            source.setMinHeight(Region.USE_PREF_SIZE);
            // 內容由 content 顯示；仍然設定文字，讓螢幕報讀軟體讀得到標題。
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override
        protected void updateItem(String text, boolean empty) {
            super.updateItem(text, empty);
            EventItem item = empty ? null : getTableRow().getItem();
            setText(empty ? null : text);
            // 標題太長會被截斷，停留時顯示全文。
            setTooltip(empty ? null : new Tooltip(text));
            title.setText(text);
            if (item != null) {
                EventFormat.applySource(source, item);
            }
            setGraphic(item == null ? null : content);
        }
    }

    /** 放大日期，旁邊放年月、星期和時間。 */
    private static final class StartTimeCell extends TableCell<EventItem, LocalDateTime> {
        private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy/MM");
        private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("E HH:mm", Locale.TAIWAN);

        private final Label day = new Label();
        private final Label month = new Label();
        private final Label time = new Label();
        private final HBox content = new HBox(day, new VBox(month, time));

        private StartTimeCell() {
            // 欄位太窄時不要把日期縮成「…」。
            day.setMinWidth(Region.USE_PREF_SIZE);
            time.setMinWidth(Region.USE_PREF_SIZE);
            day.getStyleClass().add("card-day");
            month.getStyleClass().add("card-month");
            time.getStyleClass().add("card-time");
            content.getStyleClass().add("card-date");
        }

        @Override
        protected void updateItem(LocalDateTime start, boolean empty) {
            super.updateItem(start, empty);
            if (!empty) {
                day.setText(String.format("%02d", start.getDayOfMonth()));
                month.setText(MONTH.format(start));
                time.setText(TIME.format(start));
            }
            setGraphic(empty ? null : content);
        }
    }

    /** 人數和進度條。儲存格的值是人數，點欄位標題時才會依數字大小排序。 */
    private static final class CapacityCell extends TableCell<EventItem, Integer> {
        private final Label text = new Label();
        private final ProgressBar bar = new ProgressBar();
        private final VBox content = new VBox(text, bar);

        private CapacityCell() {
            content.getStyleClass().add("card-capacity");
            bar.setMaxWidth(Double.MAX_VALUE);
        }

        @Override
        protected void updateItem(Integer count, boolean empty) {
            super.updateItem(count, empty);
            EventItem item = empty ? null : getTableRow().getItem();
            if (item != null) {
                text.setText(item.capacity());
                EventFormat.applyCapacity(bar, item);
            }
            setGraphic(item == null ? null : content);
        }
    }
}
