package campus.view;

import campus.model.Event;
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
    void show(Event event) {
        content.setVisible(event != null);
        emptyLabel.setVisible(event == null);
        if (event == null) {
            return;
        }
        titleLabel.setText(event.getTitle());
        EventFormat.applyStatus(statusLabel, event.getStatus());
        startLabel.setText(EventFormat.DATE_TIME.format(event.getStartTime()));
        endLabel.setText(EventFormat.DATE_TIME.format(event.getEndTime()));
        locationLabel.setText(event.getLocation());
        organizerLabel.setText(event.getOrganizer().getName());
        capacityLabel.setText(EventFormat.capacity(event));
        EventFormat.applyCapacity(capacityBar, event);
        descriptionLabel.setText(event.getDescription().isEmpty() ? "（沒有說明）" : event.getDescription());
    }
}
