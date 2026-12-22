package campus.view;

import campus.service.EventManager;
import campus.service.LoginResult;
import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

/** 登入畫面。 */
public class LoginController implements ScreenController {

    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");

    @FXML
    private VBox form;
    @FXML
    private VBox idBox;
    @FXML
    private VBox passwordBox;
    @FXML
    private TextField idField;
    @FXML
    private PasswordField passwordField;
    @FXML
    private Label errorLabel;

    private SceneManager scenes;
    private EventManager manager;

    @FXML
    private void initialize() {
        highlightOnFocus(idBox, idField);
        highlightOnFocus(passwordBox, passwordField);
    }

    /** 欄位名稱和輸入框畫在同一個外框裡，所以由外框顯示焦點；點外框任何位置都能輸入。 */
    private static void highlightOnFocus(VBox box, TextField field) {
        field.focusedProperty().addListener((observable, before, focused) ->
                box.pseudoClassStateChanged(ACTIVE, focused));
        box.setOnMouseClicked(event -> field.requestFocus());
    }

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
