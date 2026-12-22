package campus.view;

import campus.model.Event;
import campus.model.EventStatus;
import campus.model.RegisterResult;
import campus.service.EventManager;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;

/** 學生首頁：瀏覽、報名和取消活動。 */
public class StudentController implements Screen {

    @FXML
    private Label userLabel;
    @FXML
    private TabPane tabs;
    @FXML
    private TextField searchField;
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
        searchField.textProperty().addListener((observable, before, after) -> refresh());
        tabs.getSelectionModel().selectedIndexProperty()
                .addListener((observable, before, after) -> showSelection());
        refresh();
    }

    @Override
    public void refresh() {
        eventsTableController.show(manager.search(searchField.getText()));
        registrationsTableController.show(manager.listMyRegistrations());
        showSelection();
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
        setShown(registeredLabel, isBrowsing() && event != null
                && event.getParticipants().contains(manager.getCurrentUser()));
        registerButton.setDisable(event == null || event.getStatus() != EventStatus.OPEN);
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
