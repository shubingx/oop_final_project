package campus.view;

import campus.service.CampusService;
import campus.service.LoginResult;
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
    @FXML
    private Label sourceLabel;

    private SceneManager scenes;
    private CampusService manager;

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
    public void open(SceneManager sceneManager, CampusService service) {
        scenes = sceneManager;
        manager = service;
        sourceLabel.setText(scenes.describeSource());
        idField.requestFocus();
    }

    /** 選擇使用這台電腦的資料，或連線到伺服器。 */
    @FXML
    private void changeSource() {
        scenes.showConnectionForm();
    }

    @FXML
    private void login() {
        String id = idField.getText();
        String password = passwordField.getText();
        errorLabel.setText("");
        scenes.runInBackground(form, () -> manager.login(id, password), this::showResult);
    }

    /** 在登入按鈕上方顯示訊息，例如自動登出的原因。 */
    void showMessage(String message) {
        errorLabel.setText(message);
    }

    /** 註冊成功後填好學號，只要再輸入密碼。 */
    @FXML
    private void register() {
        scenes.showRegisterForm(id -> {
            errorLabel.setText("");
            idField.setText(id);
            passwordField.clear();
            passwordField.requestFocus();
        });
    }

    @FXML
    private void explainReset() {
        scenes.showInfo("請聯絡管理者重設密碼。\n\n管理者請先關閉" + (manager.isOnline() ? "伺服器" : "系統")
                + "，執行程式資料夾裡的 manage-accounts.bat，選擇「2 重設密碼」。活動和報名紀錄都不受影響。");
    }

    private void showResult(LoginResult result) {
        if (result == LoginResult.SUCCESS) {
            manager.getCurrentUser().displayMenu(scenes);
            return;
        }
        errorLabel.setText(result.getMessage());
        passwordField.clear();
        (result == LoginResult.BLANK_ID ? idField : passwordField).requestFocus();
    }
}
