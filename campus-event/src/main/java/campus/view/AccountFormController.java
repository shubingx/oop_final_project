package campus.view;

import campus.service.EventManager;
import java.util.function.Consumer;
import javafx.fxml.FXML;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** 管理者新增帳號的表單。 */
public class AccountFormController {

    @FXML
    private VBox form;
    @FXML
    private ToggleGroup role;
    @FXML
    private TextField newIdField;
    @FXML
    private TextField newNameField;
    @FXML
    private PasswordField newPasswordField;
    @FXML
    private PasswordField confirmPasswordField;

    private SceneManager scenes;
    private EventManager manager;
    private Stage dialog;
    private Consumer<String> onCreated;

    /** @param created 帳號建立後，用新的編號呼叫 */
    void open(SceneManager sceneManager, EventManager eventManager, Stage window, Consumer<String> created) {
        scenes = sceneManager;
        manager = eventManager;
        dialog = window;
        onCreated = created;
        newIdField.requestFocus();
    }

    @FXML
    private void submit() {
        String roleCode = (String) role.getSelectedToggle().getUserData();
        String id = newIdField.getText();
        String name = newNameField.getText();
        String password = newPasswordField.getText();
        String confirmation = confirmPasswordField.getText();
        scenes.runInBackground(form, () -> manager.createAccount(roleCode, id, name, password, confirmation), user -> {
            onCreated.accept(user.getId());
            scenes.showInfo("已新增" + user.getRoleName() + "帳號 " + user.getId() + "，請通知本人登入後變更密碼");
            dialog.close();
        });
    }

    @FXML
    private void close() {
        dialog.close();
    }
}
