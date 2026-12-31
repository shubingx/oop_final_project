package campus.view;

import campus.model.User;
import campus.service.EventManager;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** 變更自己的密碼，或由管理者替別人重設。 */
public class PasswordController {

    @FXML
    private VBox form;
    @FXML
    private Label currentPasswordLabel;
    @FXML
    private Label accountLabel;
    @FXML
    private Button submitButton;
    @FXML
    private PasswordField currentPasswordField;
    @FXML
    private PasswordField newPasswordField;
    @FXML
    private PasswordField confirmPasswordField;

    private SceneManager scenes;
    private EventManager manager;
    private Stage dialog;
    /** 要重設密碼的帳號；null 代表變更自己的密碼。 */
    private User target;

    void open(SceneManager sceneManager, EventManager eventManager, Stage window) {
        scenes = sceneManager;
        manager = eventManager;
        dialog = window;
    }

    /** 重設時不用輸入目前的密碼，原本的位置改成顯示是誰的帳號。 */
    void openReset(SceneManager sceneManager, EventManager eventManager, Stage window, User user) {
        open(sceneManager, eventManager, window);
        target = user;
        currentPasswordLabel.setText("帳號");
        currentPasswordField.setVisible(false);
        accountLabel.setText(user.getId() + "　" + user.getName());
        accountLabel.setVisible(true);
        submitButton.setText("重設密碼");
        newPasswordField.requestFocus();
    }

    @FXML
    private void submit() {
        String current = currentPasswordField.getText();
        String password = newPasswordField.getText();
        String confirmation = confirmPasswordField.getText();
        scenes.runInBackground(form, () -> {
            if (target == null) {
                manager.changePassword(current, password, confirmation);
            } else {
                manager.resetPassword(target, password, confirmation);
            }
            return true;
        }, changed -> {
            scenes.showInfo(target == null ? "密碼已變更，下次登入請用新密碼"
                    : "已重設 " + target.getName() + " 的密碼，請通知本人用新密碼登入");
            dialog.close();
        });
    }

    @FXML
    private void close() {
        dialog.close();
    }
}
