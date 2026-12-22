package campus.view;

import campus.model.Event;
import campus.model.Navigator;
import campus.model.Organizer;
import campus.model.Student;
import campus.official.YuntechService;
import campus.service.EventManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.ButtonType;
import javafx.scene.control.TextArea;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;

/** 切換畫面，並統一顯示訊息視窗。 */
public class SceneManager implements Navigator {

    private static final String TITLE = "校園活動管理系統";
    private static final Duration REFRESH_INTERVAL = Duration.seconds(10);

    private final Stage stage;
    private final EventManager manager;
    private final OfficialFeed feed;
    private final Consumer<URI> browser;
    private ScreenController current;

    /** 可能因為權限、輸入或存檔而失敗的操作。 */
    interface Action {
        void run() throws IOException;
    }

    /**
     * @param browser 用瀏覽器開啟網址
     */
    public SceneManager(Stage stage, EventManager manager, YuntechService yuntech, Consumer<URI> browser) {
        this.stage = stage;
        this.manager = manager;
        this.browser = browser;
        feed = new OfficialFeed(yuntech, this::refresh);
        stage.setTitle(TITLE);
        // 螢幕比預設大小還小時，視窗不可超出畫面。
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        stage.setMinWidth(Math.min(1160, screen.getWidth()));
        stage.setMinHeight(Math.min(640, screen.getHeight()));
        stage.setWidth(Math.min(1260, screen.getWidth()));
        stage.setHeight(Math.min(760, screen.getHeight()));

        Timeline timer = new Timeline(new KeyFrame(REFRESH_INTERVAL, event -> refresh()));
        timer.setCycleCount(Animation.INDEFINITE);
        timer.play();
        stage.setOnHidden(event -> {
            timer.stop();
            feed.close();
        });
    }

    /** 更新畫面；登入後才讀取雲科的活動。 */
    private void refresh() {
        if (manager.getCurrentUser() != null) {
            feed.update(false);
        }
        current.refresh();
    }

    OfficialFeed getFeed() {
        return feed;
    }

    /** 用瀏覽器開啟官方活動的頁面。 */
    void openOfficialPage(EventItem item) {
        if (item instanceof EventItem.Official official) {
            openPage(official.activity().link());
        }
    }

    void openPage(URI address) {
        browser.accept(address);
    }

    // ---- 切換畫面 ----

    @Override
    public void showLogin() {
        show("login.fxml");
    }

    @Override
    public void showStudentHome(Student student) {
        show("student.fxml");
    }

    @Override
    public void showOrganizerHome(Organizer organizer) {
        show("organizer.fxml");
    }

    /** 登出並回到全新的登入畫面，不保留上一位使用者的內容。 */
    void logout() {
        manager.logout();
        showLogin();
    }

    private void show(String fxml) {
        FXMLLoader loader = load(fxml);
        Parent root = loader.getRoot();
        if (stage.getScene() == null) {
            stage.setScene(new Scene(root));
        } else {
            stage.getScene().setRoot(root);
        }
        if (manager.getCurrentUser() != null) {
            feed.update(false);
        }
        current = loader.getController();
        current.open(this, manager);
    }

    /**
     * 開啟活動表單，直到使用者儲存或取消。
     *
     * @param event 要編輯的活動；null 代表建立新活動
     */
    void showEventForm(Event event) {
        FXMLLoader loader = load("event-form.fxml");
        Stage dialog = new Stage();
        dialog.initOwner(stage);
        dialog.getIcons().setAll(stage.getIcons());
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(event == null ? "建立活動" : "編輯活動");
        dialog.setResizable(false);
        dialog.setScene(new Scene(loader.getRoot()));
        loader.<EventFormController>getController().open(this, manager, dialog, event);
        dialog.showAndWait();
    }

    private static FXMLLoader load(String fxml) {
        FXMLLoader loader = new FXMLLoader(SceneManager.class.getResource(fxml));
        try {
            loader.load();
        } catch (IOException e) {
            throw new UncheckedIOException("無法載入畫面 " + fxml, e);
        }
        return loader;
    }

    // ---- 執行操作與顯示訊息 ----

    /** 執行操作，失敗時把原因顯示給使用者。 */
    void attempt(Action action) {
        try {
            action.run();
        } catch (SecurityException e) {
            showError("你沒有權限執行這個操作");
        } catch (IllegalArgumentException e) {
            showError(e.getMessage());
        } catch (IOException e) {
            showError("無法儲存檔案，這次的操作沒有生效。請確認檔案沒有被其他程式開啟，再試一次。\n\n"
                    + e.getMessage());
        }
    }

    void showInfo(String message) {
        alert(AlertType.INFORMATION, message).showAndWait();
    }

    /** 顯示錯誤訊息。 */
    public void showError(String message) {
        alert(AlertType.ERROR, message).showAndWait();
    }

    /** 詢問使用者，按下確定時回傳 true。 */
    public boolean confirm(String message) {
        Optional<ButtonType> answer = alert(AlertType.CONFIRMATION, message).showAndWait();
        return answer.isPresent() && answer.get() == ButtonType.OK;
    }

    /** 提示啟動時發現的資料問題，明細放在可以捲動的區域。 */
    public void showLoadWarnings(List<String> warnings) {
        Alert alert = alert(AlertType.WARNING, "部分資料有問題，共 " + warnings.size()
                + " 則。略過的行會在下次存檔時移除，原檔已備份成 .bak。");
        TextArea details = new TextArea(String.join("\n", warnings));
        details.setEditable(false);
        details.setWrapText(true);
        details.setPrefRowCount(8);
        alert.getDialogPane().setExpandableContent(details);
        alert.getDialogPane().setExpanded(true);
        alert.showAndWait();
    }

    private Alert alert(AlertType type, String message) {
        Alert alert = new Alert(type, message);
        alert.setTitle(TITLE);
        alert.setHeaderText(null);
        // 從表單跳出的訊息要蓋在表單上，所以用目前有焦點的視窗當擁有者。
        alert.initOwner(Stage.getWindows().stream()
                .filter(window -> window.isFocused() && window instanceof Stage)
                .findFirst().orElse(stage));
        ((Stage) alert.getDialogPane().getScene().getWindow()).getIcons().setAll(stage.getIcons());
        alert.getDialogPane().getStylesheets()
                .add(SceneManager.class.getResource("campus.css").toExternalForm());
        return alert;
    }

    /** 選擇 CSV 的儲存位置；使用者取消時是空的。 */
    Optional<Path> chooseCsvTarget(String suggestedName) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("匯出名單");
        chooser.setInitialFileName(suggestedName);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV 檔案", "*.csv"));
        return Optional.ofNullable(chooser.showSaveDialog(stage)).map(file -> file.toPath());
    }
}
