package campus.view;

import campus.model.Event;
import campus.model.EventStatus;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.fxml.FXML;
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

    @FXML
    private TableView<Event> table;
    @FXML
    private TableColumn<Event, String> titleColumn;
    @FXML
    private TableColumn<Event, LocalDateTime> startColumn;
    @FXML
    private TableColumn<Event, String> locationColumn;
    @FXML
    private TableColumn<Event, String> organizerColumn;
    @FXML
    private TableColumn<Event, Integer> capacityColumn;
    @FXML
    private TableColumn<Event, EventStatus> statusColumn;

    @FXML
    private void initialize() {
        bind(titleColumn, Event::getTitle);
        bind(startColumn, Event::getStartTime);
        bind(locationColumn, Event::getLocation);
        bind(organizerColumn, event -> event.getOrganizer().getName());
        bind(capacityColumn, event -> event.getParticipants().size());
        bind(statusColumn, Event::getStatus);

        titleColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String title, boolean empty) {
                super.updateItem(title, empty);
                setText(empty ? null : title);
                // 標題太長會被截斷，停留時顯示全文。
                setTooltip(empty ? null : new Tooltip(title));
            }
        });
        startColumn.setCellFactory(column -> new StartTimeCell());
        capacityColumn.setCellFactory(column -> new CapacityCell());
        statusColumn.setCellFactory(column -> new TableCell<>() {
            private final Label badge = new Label();

            {
                badge.getStyleClass().add("badge");
                badge.setMinWidth(Region.USE_PREF_SIZE);
            }

            @Override
            protected void updateItem(EventStatus status, boolean empty) {
                super.updateItem(status, empty);
                if (!empty) {
                    EventFormat.applyStatus(badge, status);
                }
                setGraphic(empty ? null : badge);
            }
        });
    }

    private static <T> void bind(TableColumn<Event, T> column, Function<Event, T> getter) {
        column.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(getter.apply(row.getValue())));
    }

    /** 設定沒有資料時的提示，以及選取改變時要做的事。 */
    void setUp(String emptyText, Runnable onSelect) {
        table.setPlaceholder(new Label(emptyText));
        table.getSelectionModel().selectedItemProperty()
                .addListener((observable, before, after) -> onSelect.run());
    }

    /** 換上新的資料，並保留原本的選取和排序。 */
    void show(List<Event> events) {
        Event selected = getSelected();
        table.getItems().setAll(events);
        table.sort();
        // 活動物件沒有換，但人數和狀態可能變了，要重畫儲存格。
        table.refresh();
        if (selected != null && events.contains(selected)) {
            table.getSelectionModel().select(selected);
        } else {
            table.getSelectionModel().clearSelection();
        }
    }

    /** 目前選取的活動；沒有選取時是 null。 */
    Event getSelected() {
        return table.getSelectionModel().getSelectedItem();
    }

    /** 放大日期，旁邊放年月、星期和時間。 */
    private static final class StartTimeCell extends TableCell<Event, LocalDateTime> {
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
    private static final class CapacityCell extends TableCell<Event, Integer> {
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
            Event event = empty ? null : getTableRow().getItem();
            if (event != null) {
                text.setText(EventFormat.capacity(event));
                EventFormat.applyCapacity(bar, event);
            }
            setGraphic(event == null ? null : content);
        }
    }
}
