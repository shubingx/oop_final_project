package campus.view;

import campus.model.Organizer;
import campus.model.Student;
import campus.model.User;
import campus.service.EventManager;
import java.util.List;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.VBox;

/** 管理者首頁：查看所有帳號、新增帳號、重設密碼、停用和啟用。 */
public class AdminController implements ScreenController {

    private static final String ACTIVE = "使用中";
    private static final String DISABLED = "已停用";

    @FXML
    private MenuButton accountMenu;
    @FXML
    private TextField searchField;
    @FXML
    private ToggleGroup role;
    @FXML
    private Label countLabel;
    @FXML
    private TableView<Row> accountTable;
    @FXML
    private TableColumn<Row, String> idColumn;
    @FXML
    private TableColumn<Row, String> nameColumn;
    @FXML
    private TableColumn<Row, String> roleColumn;
    @FXML
    private TableColumn<Row, String> eventsColumn;
    @FXML
    private TableColumn<Row, String> statusColumn;
    @FXML
    private Label emptyLabel;
    @FXML
    private VBox detailPanel;
    @FXML
    private Label nameLabel;
    @FXML
    private Label idLabel;
    @FXML
    private Label roleLabel;
    @FXML
    private Label eventsLabel;
    @FXML
    private Label statusLabel;
    @FXML
    private Label selfLabel;
    @FXML
    private Button resetButton;
    @FXML
    private Button disableButton;
    @FXML
    private Button enableButton;

    private SceneManager scenes;
    private EventManager manager;

    /** 表格的一列；內容相同就視為沒有變更。 */
    record Row(String id, String name, String role, String events, String status) {
        private static Row of(User user) {
            return new Row(user.getId(), user.getName(), user.getRoleName(), describeEvents(user),
                    user.isDisabled() ? DISABLED : ACTIVE);
        }

        private static String describeEvents(User user) {
            if (user instanceof Student student) {
                return "報名 " + student.getRegisteredEvents().size() + " 場";
            }
            if (user instanceof Organizer organizer) {
                return "主辦 " + organizer.getHostedEvents().size() + " 場";
            }
            return "－";
        }
    }

    @Override
    public void open(SceneManager sceneManager, EventManager eventManager) {
        scenes = sceneManager;
        manager = eventManager;
        User user = manager.getCurrentUser();
        accountMenu.setText(user.getName() + "（" + user.getRoleName() + "）");
        showText(idColumn, Row::id);
        showText(nameColumn, Row::name);
        showText(roleColumn, Row::role);
        showText(eventsColumn, Row::events);
        showText(statusColumn, Row::status);
        statusColumn.setCellFactory(column -> new StatusCell());
        accountTable.setPlaceholder(new Label("沒有符合的帳號"));
        accountTable.getSelectionModel().selectedItemProperty()
                .addListener((observable, before, after) -> showSelection());
        searchField.textProperty().addListener((observable, before, after) -> refresh());
        role.selectedToggleProperty().addListener((observable, before, after) -> refresh());
        refresh();
    }

    private static void showText(TableColumn<Row, String> column, Function<Row, String> text) {
        column.setCellValueFactory(row -> new ReadOnlyStringWrapper(text.apply(row.getValue())));
    }

    private static final class StatusCell extends TableCell<Row, String> {
        private final Label badge = new Label();

        @Override
        protected void updateItem(String status, boolean empty) {
            super.updateItem(status, empty);
            if (!empty) {
                showBadge(badge, status);
            }
            setGraphic(empty ? null : badge);
        }
    }

    private static void showBadge(Label badge, String status) {
        badge.setText(status);
        badge.getStyleClass().setAll("label", "badge", status.equals(DISABLED) ? "status-cancelled" : "status-open");
    }

    @Override
    public void refresh() {
        if (manager.getCurrentUser() == null) {
            return; // 訊息視窗開著時閒置登出
        }
        String wanted = (String) role.getSelectedToggle().getUserData();
        List<Row> rows = manager.listAccounts(searchField.getText()).stream()
                .filter(user -> wanted.isEmpty() || user.getRole().equals(wanted))
                .map(Row::of).toList();
        long disabled = rows.stream().filter(row -> row.status().equals(DISABLED)).count();
        countLabel.setText("共 " + rows.size() + " 個帳號" + (disabled == 0 ? "" : "，" + disabled + " 個已停用"));
        // 內容沒變就不更新，定時重新整理時才不會打斷捲動。
        if (!accountTable.getItems().equals(rows)) {
            Row selected = accountTable.getSelectionModel().getSelectedItem();
            accountTable.getItems().setAll(rows);
            accountTable.getSelectionModel().clearSelection();
            if (selected != null) {
                select(selected.id());
            }
        }
        showSelection();
    }

    private void select(String id) {
        accountTable.getItems().stream().filter(row -> row.id().equals(id)).findFirst()
                .ifPresent(accountTable.getSelectionModel()::select);
    }

    private void showSelection() {
        Row row = accountTable.getSelectionModel().getSelectedItem();
        show(emptyLabel, row == null);
        show(detailPanel, row != null);
        if (row == null) {
            return;
        }
        nameLabel.setText(row.name());
        idLabel.setText(row.id());
        roleLabel.setText(row.role());
        eventsLabel.setText(row.events());
        showBadge(statusLabel, row.status());
        boolean self = selectedUser() == manager.getCurrentUser();
        boolean disabled = row.status().equals(DISABLED);
        show(selfLabel, self);
        show(resetButton, !self);
        show(disableButton, !self && !disabled);
        show(enableButton, !self && disabled);
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private User selectedUser() {
        return manager.findUser(accountTable.getSelectionModel().getSelectedItem().id());
    }

    @FXML
    private void create() {
        scenes.showAccountForm(id -> {
            // 清除篩選，才看得到剛建立的帳號。
            searchField.clear();
            role.selectToggle(role.getToggles().get(0));
            refresh();
            select(id);
            accountTable.scrollTo(accountTable.getSelectionModel().getSelectedIndex());
        });
    }

    @FXML
    private void resetPassword() {
        scenes.showResetPasswordForm(selectedUser());
    }

    @FXML
    private void disable() {
        User user = selectedUser();
        if (scenes.confirmRisky("確定要停用 " + user.getId() + "（" + user.getName() + "）嗎？\n\n"
                + "停用後不能登入，之後可以再啟用。活動和報名紀錄都會保留，主辦的活動仍然開放報名。",
                "停用帳號", "返回")) {
            setDisabled(user, true);
        }
    }

    @FXML
    private void enable() {
        setDisabled(selectedUser(), false);
    }

    private void setDisabled(User user, boolean disabled) {
        scenes.attempt(() -> manager.setAccountDisabled(user, disabled));
        refresh();
    }

    @FXML
    private void changePassword() {
        scenes.showPasswordForm();
    }

    @FXML
    private void logout() {
        scenes.logout();
    }
}
