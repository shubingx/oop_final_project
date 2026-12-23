package campus.view;

import campus.model.Event;
import campus.service.CampusService;
import java.util.List;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

/** 主辦者首頁：瀏覽所有活動，管理自己的活動和名單。 */
public class OrganizerController implements ScreenController {

    @FXML
    private Label userLabel;
    @FXML
    private Label connectionLabel;
    @FXML
    private TabPane tabs;
    @FXML
    private TextField searchField;
    @FXML
    private SourceBar sources;
    @FXML
    private EventTableController allTableController;
    @FXML
    private EventTableController myTableController;
    @FXML
    private EventDetailController detailController;
    @FXML
    private Button officialButton;
    @FXML
    private VBox managePanel;
    @FXML
    private Button editButton;
    @FXML
    private Button cancelEventButton;
    @FXML
    private Button exportButton;
    @FXML
    private Label participantTitle;
    @FXML
    private ListView<String> participantList;

    private SceneManager scenes;
    private CampusService manager;

    @Override
    public void open(SceneManager sceneManager, CampusService service) {
        scenes = sceneManager;
        manager = service;
        userLabel.setText(manager.getCurrentUser().getName() + "（主辦者）");
        participantList.setPlaceholder(new Label("還沒有人報名"));
        allTableController.setUp("目前沒有符合的活動", this::showSelection);
        myTableController.setUp("你還沒有建立活動", this::showSelection);
        sources.setUp(scenes.getFeed(), this::refresh);
        searchField.textProperty().addListener((observable, before, after) -> refresh());
        tabs.getSelectionModel().selectedIndexProperty()
                .addListener((observable, before, after) -> showSelection());
        refresh();
    }

    @Override
    public void refresh() {
        if (manager.getCurrentUser() == null) {
            return; // 訊息視窗開著時閒置登出
        }
        scenes.showConnection(connectionLabel);
        String keyword = searchField.getText();
        OfficialFeed feed = scenes.getFeed();
        sources.showStatus(feed);
        allTableController.show(sources.merge(manager.search(keyword), feed.getActivities(),
                activity -> activity.matches(keyword)));
        myTableController.showEvents(manager.listMyEvents());
        showSelection();
    }

    /** 依目前分頁和選取的活動，更新詳情、名單和按鈕。 */
    private void showSelection() {
        boolean managing = tabs.getSelectionModel().getSelectedIndex() == 1;
        managePanel.setVisible(managing);
        managePanel.setManaged(managing);
        EventItem selected = (managing ? myTableController : allTableController).getSelected();
        detailController.show(selected);
        boolean official = selected != null && selected.isOfficial();
        officialButton.setVisible(official);
        officialButton.setManaged(official);

        Event mine = myTableController.getSelectedEvent();
        boolean changeable = mine != null && !mine.hasStarted() && !mine.isCancelled();
        editButton.setDisable(!changeable);
        cancelEventButton.setDisable(!changeable);
        exportButton.setDisable(mine == null);
        List<String> names = mine == null ? List.of() : manager.listParticipants(mine).stream()
                .map(student -> student.getId() + "　" + student.getName())
                .toList();
        participantTitle.setText(mine == null ? "報名名單" : "報名名單（" + names.size() + " 人）");
        // 內容沒變就不更新，定時重新整理時才不會打斷捲動。
        if (!participantList.getItems().equals(names)) {
            participantList.getItems().setAll(names);
        }
    }

    @FXML
    private void openOfficial() {
        scenes.openOfficialPage(allTableController.getSelected());
    }

    @FXML
    private void create() {
        scenes.showEventForm(null);
        refresh();
    }

    @FXML
    private void edit() {
        scenes.showEventForm(myTableController.getSelectedEvent());
        refresh();
    }

    @FXML
    private void cancelEvent() {
        Event event = myTableController.getSelectedEvent();
        int count = event.getParticipantCount();
        if (!scenes.confirm("確定要取消「" + event.getTitle() + "」嗎？取消後不能復原。"
                + (count == 0 ? "" : "\n\n已報名的 " + count + " 位學生會收到通知。"))) {
            return;
        }
        scenes.perform(tabs, () -> {
            manager.cancelEvent(event);
            return true;
        }, done -> {
            refresh();
            scenes.showInfo("活動已取消");
        });
    }

    @FXML
    private void changePassword() {
        scenes.showPasswordForm();
    }

    @FXML
    private void export() {
        Event event = myTableController.getSelectedEvent();
        scenes.chooseCsvTarget(exportFileName(event.getTitle())).ifPresent(target -> scenes.perform(tabs, () -> {
            manager.exportParticipants(event, target);
            return true;
        }, done -> scenes.showInfo("名單已匯出到\n" + target)));
    }

    /** 用活動標題產生檔名，並換掉 Windows 檔名不允許的字元。 */
    static String exportFileName(String title) {
        return title.replaceAll("[\\\\/:*?\"<>|]", "_") + "_報名名單.csv";
    }

    @FXML
    private void logout() {
        scenes.logout();
    }
}
