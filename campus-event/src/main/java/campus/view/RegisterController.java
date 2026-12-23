package campus.view;

import campus.service.EventManager;
import java.util.function.Consumer;
import javafx.fxml.FXML;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** 學生註冊表單。 */
public class RegisterController {

    @FXML
    private VBox form;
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
    private Consumer<String> onRegistered;

    /** @param registered 註冊成功後，用新的學號呼叫 */
    void open(SceneManager sceneManager, EventManager eventManager, Stage window, Consumer<String> registered) {
        scenes = sceneManager;
        manager = eventManager;
        dialog = window;
        onRegistered = registered;
    }

    @FXML
    private void submit() {
        String id = newIdField.getText();
        String name = newNameField.getText();
        String password = newPasswordField.getText();
        String confirmation = confirmPasswordField.getText();
        scenes.runInBackground(form, () -> manager.registerStudent(id, name, password, confirmation), student -> {
            onRegistered.accept(student.getId());
            scenes.showInfo("註冊完成，請用 " + student.getId() + " 登入");
            dialog.close();
        });
    }

    @FXML
    private void close() {
        dialog.close();
    }
}
