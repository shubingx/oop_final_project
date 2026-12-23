package campus.view;

import campus.client.ConnectionSettings;
import campus.client.DataSource;
import campus.client.ServerAddress;
import campus.client.ServerConnection;
import campus.protocol.Protocol;
import java.io.IOException;
import java.util.List;
import javafx.fxml.FXML;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** 選擇單機使用，或連線到伺服器。 */
public class ConnectionController {

    @FXML
    private VBox form;
    @FXML
    private RadioButton localButton;
    @FXML
    private RadioButton serverButton;
    @FXML
    private TextField addressField;

    private SceneManager scenes;
    private DataSource source;
    private Stage dialog;

    void open(SceneManager sceneManager, DataSource dataSource, Stage window) {
        scenes = sceneManager;
        source = dataSource;
        dialog = window;
        ConnectionSettings settings = source.getSettings();
        (settings.online() ? serverButton : localButton).setSelected(true);
        addressField.setText(settings.address());
        addressField.disableProperty().bind(serverButton.selectedProperty().not());
    }

    @FXML
    private void submit() {
        scenes.attempt(() -> {
            if (serverButton.isSelected()) {
                ServerAddress address = ServerAddress.parse(addressField.getText());
                scenes.runInBackground(form, () -> ServerConnection.fetchFingerprint(address),
                        fingerprint -> connect(address, fingerprint));
                return;
            }
            useLocal();
        });
    }

    private void useLocal() {
        List<String> warnings;
        try {
            warnings = source.useLocal();
        } catch (DataSource.InUseException e) {
            scenes.showError("這台電腦的資料正由伺服器或另一個視窗使用。請先關閉它，或選擇連線到伺服器。");
            return;
        } catch (IOException e) {
            scenes.showError("無法使用這台電腦的資料。\n\n" + e.getMessage());
            return;
        }
        dialog.close();
        if (!warnings.isEmpty()) {
            scenes.showLoadWarnings(warnings);
        }
    }

    /** 和核對過的識別碼不同時，要由使用者確認才會繼續。 */
    private void connect(ServerAddress address, String fingerprint) {
        ConnectionSettings known = source.getSettings();
        // 公開網址的正式憑證已經檢查過，不必由人核對。
        if (!fingerprint.equals(known.fingerprint()) && !fingerprint.equals(ServerConnection.PUBLIC_CERTIFICATE)) {
            boolean changed = address.toString().equals(known.address());
            String message = (changed ? "注意：這台伺服器的識別碼和上次不同。可能是伺服器重新安裝過，也可能是有人冒充。\n\n"
                    : "第一次連線到這台伺服器。\n\n")
                    + "請核對伺服器視窗上的識別碼，完全相同才按確定：\n\n" + Protocol.shortCode(fingerprint);
            if (!scenes.confirm(message)) {
                return;
            }
        }
        scenes.attempt(() -> {
            source.useServer(address, fingerprint);
            dialog.close();
        });
    }

    @FXML
    private void close() {
        dialog.close();
    }
}
