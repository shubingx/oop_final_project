package campus.view;

import campus.model.Event;
import campus.service.CampusService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import javafx.fxml.FXML;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory.IntegerSpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.util.StringConverter;

/** 活動表單，建立和編輯共用。 */
public class EventFormController {

    private static final int MINUTES_STEP = 15;
    private static final int DEFAULT_CAPACITY = 30;

    @FXML
    private TextField titleField;
    @FXML
    private TextField locationField;
    @FXML
    private DatePicker startDate;
    @FXML
    private ComboBox<LocalTime> startTime;
    @FXML
    private DatePicker endDate;
    @FXML
    private ComboBox<LocalTime> endTime;
    @FXML
    private Spinner<Integer> capacitySpinner;
    @FXML
    private TextField descriptionField;

    private SceneManager scenes;
    private CampusService manager;
    private Stage dialog;
    private Event event;
    private List<Object> original;

    @FXML
    private void initialize() {
        for (int minute = 0; minute < 24 * 60; minute += MINUTES_STEP) {
            LocalTime time = LocalTime.of(minute / 60, minute % 60);
            startTime.getItems().add(time);
            endTime.getItems().add(time);
        }
        IntegerSpinnerValueFactory values =
                new IntegerSpinnerValueFactory(1, Integer.MAX_VALUE, DEFAULT_CAPACITY);
        // 輸入的不是有效名額時保留原值，不丟例外；文字會留在框內，按儲存時再提示。
        values.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer value) {
                return String.valueOf(value);
            }

            @Override
            public Integer fromString(String text) {
                try {
                    int capacity = parseCapacity(text);
                    return capacity < 1 ? values.getValue() : capacity;
                } catch (IllegalArgumentException e) {
                    return values.getValue();
                }
            }
        });
        capacitySpinner.setValueFactory(values);

        // 多數活動當天結束，先選開始日期時順便帶入結束日期。
        startDate.valueProperty().addListener((observable, before, after) -> {
            if (endDate.getValue() == null) {
                endDate.setValue(after);
            }
        });
    }

    /** @param target 要編輯的活動；null 代表建立新活動 */
    void open(SceneManager sceneManager, CampusService service, Stage window, Event target) {
        scenes = sceneManager;
        manager = service;
        dialog = window;
        event = target;
        if (event != null) {
            titleField.setText(event.getTitle());
            locationField.setText(event.getLocation());
            descriptionField.setText(event.getDescription());
            startDate.setValue(event.getStartTime().toLocalDate());
            startTime.setValue(event.getStartTime().toLocalTime());
            endDate.setValue(event.getEndTime().toLocalDate());
            endTime.setValue(event.getEndTime().toLocalTime());
            capacitySpinner.getValueFactory().setValue(event.getCapacity());
        }
        original = readFields();
        window.setOnCloseRequest(request -> {
            request.consume();
            close();
        });
    }

    private List<Object> readFields() {
        return Arrays.asList(titleField.getText(), locationField.getText(), descriptionField.getText(),
                startDate.getValue(), startTime.getValue(), endDate.getValue(), endTime.getValue(),
                capacitySpinner.getEditor().getText());
    }

    @FXML
    private void save() {
        scenes.attempt(() -> {
            String title = titleField.getText();
            String location = locationField.getText();
            String description = descriptionField.getText();
            LocalDateTime start = combine(startDate.getValue(), startTime.getValue());
            LocalDateTime end = combine(endDate.getValue(), endTime.getValue());
            int capacity = parseCapacity(capacitySpinner.getEditor().getText());
            if (manager.hasSameEvent(title, location, start, event)
                    && !scenes.confirm("你已經有標題、地點和開始時間都相同的活動，仍然要儲存嗎？")) {
                return;
            }
            scenes.perform(titleField.getScene().getRoot(), () -> {
                if (event == null) {
                    manager.createEvent(title, location, description, start, end, capacity);
                } else {
                    manager.editEvent(event, title, location, description, start, end, capacity);
                }
                return true;
            }, done -> {
                scenes.showInfo(event == null ? "活動已建立" : "活動已更新");
                dialog.close();
            });
        });
    }

    /** 日期或時間沒選時回傳 null，由活動的檢查統一提示。 */
    private static LocalDateTime combine(LocalDate date, LocalTime time) {
        return date == null || time == null ? null : LocalDateTime.of(date, time);
    }

    private static int parseCapacity(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("名額必須是整數，而且不可超過 " + Integer.MAX_VALUE, e);
        }
    }

    /** 內容有修改時，先確認再放棄。 */
    @FXML
    private void close() {
        if (readFields().equals(original) || scenes.confirm("內容還沒有儲存，確定要放棄嗎？")) {
            dialog.close();
        }
    }
}
