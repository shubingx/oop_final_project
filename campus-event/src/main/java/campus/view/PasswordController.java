package campus.view;

import campus.service.EventManager;
import javafx.fxml.FXML;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** 變更自己的密碼。 */
public class PasswordController {

    @FXML
    private VBox form;
    @FXML
    private PasswordField currentPasswordField;
    @FXML
    private PasswordField newPasswordField;
    @FXML
    private PasswordField confirmPasswordField;

    private SceneManager scenes;
    private EventManager manager;
    private Stage dialog;

    void open(SceneManager sceneManager, EventManager eventManager, Stage window) {
        scenes = sceneManager;
        manager = eventManager;
        dialog = window;
    }

    @FXML
    private void submit() {
        String current = currentPasswordField.getText();
        String password = newPasswordField.getText();
        String confirmation = confirmPasswordField.getText();
        scenes.runInBackground(form, () -> {
            manager.changePassword(current, password, confirmation);
            return true;
        }, changed -> {
            scenes.showInfo("密碼已變更，下次登入請用新密碼");
            dialog.close();
        });
    }

    @FXML
    private void close() {
        dialog.close();
    }
}
