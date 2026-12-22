package campus.view;

import campus.model.Event;
import campus.model.EventStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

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

        startColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(LocalDateTime time, boolean empty) {
                super.updateItem(time, empty);
                setText(empty ? null : EventFormat.DATE_TIME.format(time));
            }
        });
        // 儲存格的值是人數，點欄位標題時才會依數字大小排序。
        capacityColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(Integer count, boolean empty) {
                super.updateItem(count, empty);
                Event event = empty ? null : getTableRow().getItem();
                setText(event == null ? null : EventFormat.capacity(event));
            }
        });
        statusColumn.setCellFactory(column -> new TableCell<>() {
            private final Label badge = new Label();

            {
                badge.getStyleClass().add("badge");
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
}
