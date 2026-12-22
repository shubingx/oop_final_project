package campus.view;

import campus.service.EventManager;
import campus.service.LoginResult;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

/** 登入畫面。 */
public class LoginController implements Screen {

    @FXML
    private VBox form;
    @FXML
    private TextField idField;
    @FXML
    private PasswordField passwordField;
    @FXML
    private Label errorLabel;

    private SceneManager scenes;
    private EventManager manager;

    @Override
    public void open(SceneManager sceneManager, EventManager eventManager) {
        scenes = sceneManager;
        manager = eventManager;
        idField.requestFocus();
    }

    /** 密碼雜湊刻意設計得很慢，所以放到背景執行，計算時視窗才不會停住。 */
    @FXML
    private void login() {
        String id = idField.getText();
        String password = passwordField.getText();
        Task<LoginResult> task = new Task<>() {
            @Override
            protected LoginResult call() {
                return manager.login(id, password);
            }
        };
        task.setOnSucceeded(event -> showResult(task.getValue()));
        task.setOnFailed(event -> {
            form.setDisable(false);
            scenes.showError("登入時發生錯誤：" + task.getException().getMessage());
        });
        errorLabel.setText("");
        form.setDisable(true);
        Thread thread = new Thread(task, "login");
        thread.setDaemon(true);
        thread.start();
    }

    private void showResult(LoginResult result) {
        if (result == LoginResult.SUCCESS) {
            manager.getCurrentUser().displayMenu(scenes);
            return;
        }
        form.setDisable(false);
        errorLabel.setText(result.getMessage());
        passwordField.clear();
        (result == LoginResult.BLANK_ID ? idField : passwordField).requestFocus();
    }
}
