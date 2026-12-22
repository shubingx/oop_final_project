package campus.view;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;

/** 活動詳情，學生和主辦者的首頁共用。 */
public class EventDetailController {

    @FXML
    private Label emptyLabel;
    @FXML
    private ScrollPane content;
    @FXML
    private Label titleLabel;
    @FXML
    private Label sourceLabel;
    @FXML
    private Label statusLabel;
    @FXML
    private Label startLabel;
    @FXML
    private Label endLabel;
    @FXML
    private Label locationLabel;
    @FXML
    private Label organizerLabel;
    @FXML
    private Label capacityLabel;
    @FXML
    private ProgressBar capacityBar;
    @FXML
    private Label descriptionLabel;

    /** 顯示活動；傳入 null 時顯示提示文字。 */
    void show(EventItem item) {
        content.setVisible(item != null);
        emptyLabel.setVisible(item == null);
        if (item == null) {
            return;
        }
        titleLabel.setText(item.title());
        EventFormat.applySource(sourceLabel, item);
        EventFormat.applyStatus(statusLabel, item);
        startLabel.setText(EventFormat.DATE_TIME.format(item.startTime()));
        endLabel.setText(item.endTime() == null ? "請見官方頁面" : EventFormat.DATE_TIME.format(item.endTime()));
        locationLabel.setText(item.location());
        organizerLabel.setText(item.organizer());
        capacityLabel.setText(item.capacity());
        EventFormat.applyCapacity(capacityBar, item);
        descriptionLabel.setText(item.description());
    }
}
