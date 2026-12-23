package campus.view;

import campus.client.ConnectionException;
import campus.client.DataSource;
import campus.client.OnlineService;
import campus.client.SessionExpiredException;
import campus.model.Event;
import campus.model.Navigator;
import campus.model.Organizer;
import campus.model.Student;
import campus.official.YuntechService;
import campus.service.CampusService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.InputEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

/** 切換畫面，並統一顯示訊息視窗。 */
public class SceneManager implements Navigator {

    private static final Logger LOGGER = Logger.getLogger("campus");
    private static final PseudoClass OFFLINE = PseudoClass.getPseudoClass("offline");
    private static final String TITLE = "校園活動管理系統";
    private static final double LIST_WIDTH = 460;
    private static final Duration REFRESH_INTERVAL = Duration.seconds(10);
    private static final Duration SYNC_INTERVAL = Duration.seconds(5);
    private static final Duration IDLE_CHECK_INTERVAL = Duration.seconds(1);
    /** 閒置多久自動登出，可用 -Dcampus.idle.seconds=秒數 調整。 */
    private static final int IDLE_SECONDS = 600;

    private final Stage stage;
    private final DataSource source;
    private final OfficialFeed feed;
    private final Consumer<URI> browser;
    private final int idleSeconds = Integer.getInteger("campus.idle.seconds", IDLE_SECONDS);
    private ScreenController current;
    private long lastInput = System.nanoTime();
    /** 作業系統的存檔視窗開著時收不到操作，不計算閒置。 */
    private boolean choosingFile;
    /** 正在背景向伺服器詢問；還沒回來就不再問一次。 */
    private boolean syncing;

    /** 可能因為權限、輸入或存檔而失敗的操作。 */
    interface Action {
        void run() throws IOException;
    }

    /**
     * @param source  目前使用的資料，可以在登入畫面切換
     * @param browser 用瀏覽器開啟網址
     */
    public SceneManager(Stage stage, DataSource source, YuntechService yuntech, Consumer<URI> browser) {
        this.stage = stage;
        this.source = source;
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
        Timeline syncTimer = new Timeline(new KeyFrame(SYNC_INTERVAL, event -> sync()));
        syncTimer.setCycleCount(Animation.INDEFINITE);
        syncTimer.play();
        Timeline idleTimer = new Timeline(new KeyFrame(IDLE_CHECK_INTERVAL, event -> logoutWhenIdle()));
        idleTimer.setCycleCount(Animation.INDEFINITE);
        idleTimer.play();
        watchInput(stage);
        stage.setOnHidden(event -> {
            timer.stop();
            syncTimer.stop();
            idleTimer.stop();
            feed.close();
        });
    }

    private CampusService manager() {
        return source.getService();
    }

    /** 連線時，在背景取得伺服器的最新資料；有變化才重畫，避免打斷正在進行的點擊。 */
    private void sync() {
        if (syncing || !(manager() instanceof OnlineService service) || service.getCurrentUser() == null) {
            return;
        }
        boolean connectedBefore = service.isConnected();
        syncing = true;
        startThread("sync", () -> {
            boolean expired = false;
            boolean received = false;
            try {
                received = service.sync();
            } catch (SessionExpiredException e) {
                expired = true;
            } catch (IOException | RuntimeException e) {
                // 連線狀態會顯示在畫面上方，下次再試。
                LOGGER.log(Level.FINE, "無法更新", e);
            }
            boolean ended = expired;
            boolean changed = received || service.isConnected() != connectedBefore;
            Platform.runLater(() -> {
                syncing = false;
                if (ended && service == manager() && service.getCurrentUser() != null) {
                    endSession("登入已失效，請重新登入");
                } else if (changed) {
                    refresh();
                }
            });
        });
    }

    /** 更新畫面；登入後才讀取雲科的活動。 */
    private void refresh() {
        if (manager().getCurrentUser() != null) {
            feed.update(false);
        }
        current.refresh();
    }

    private void watchInput(Window window) {
        window.addEventFilter(InputEvent.ANY, event -> lastInput = System.nanoTime());
    }

    private void logoutWhenIdle() {
        if (manager().getCurrentUser() == null || choosingFile
                || System.nanoTime() - lastInput < TimeUnit.SECONDS.toNanos(idleSeconds)) {
            return;
        }
        endSession("閒置過久，已自動登出");
    }

    /** 登出，並在登入畫面說明原因。 */
    private void endSession(String reason) {
        logout();
        ((LoginController) current).showMessage(reason);
        // 表單和訊息視窗屬於上一位使用者，一併關閉；未儲存的內容不保留。
        List.copyOf(Window.getWindows()).stream()
                .filter(window -> window instanceof Stage && window != stage).forEach(Window::hide);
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

    boolean isDialogOpen() {
        return Window.getWindows().stream().anyMatch(window -> window instanceof Stage && window != stage);
    }

    // ---- 資料來源 ----

    /** 登入畫面上的說明。 */
    String describeSource() {
        return manager() instanceof OnlineService online ? "伺服器：" + online.getConnection().getAddress()
                : "單機使用，資料在這台電腦";
    }

    /** 在首頁上方顯示連線狀態；單機時不顯示。 */
    void showConnection(Label label) {
        if (manager() instanceof OnlineService online) {
            label.setText(online.getStatus());
            label.pseudoClassStateChanged(OFFLINE, !online.isConnected());
            label.setVisible(true);
            label.setManaged(true);
        }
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
        manager().logout();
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
        if (manager().getCurrentUser() != null) {
            feed.update(false);
        }
        current = loader.getController();
        current.open(this, manager());
    }

    /**
     * 開啟活動表單，直到使用者儲存或取消。
     *
     * @param event 要編輯的活動；null 代表建立新活動
     */
    void showEventForm(Event event) {
        this.<EventFormController>showDialog("event-form.fxml", event == null ? "建立活動" : "編輯活動",
                (form, dialog) -> form.open(this, manager(), dialog, event));
    }

    /** @param registered 註冊成功後，用新的學號呼叫 */
    void showRegisterForm(Consumer<String> registered) {
        this.<RegisterController>showDialog("register.fxml", "註冊學生帳號",
                (form, dialog) -> form.open(this, manager(), dialog, registered));
    }

    /** 選擇單機或伺服器；換了之後重新開啟登入畫面。 */
    void showConnectionForm() {
        CampusService before = manager();
        this.<ConnectionController>showDialog("connection.fxml", "變更連線",
                (form, dialog) -> form.open(this, source, dialog));
        if (manager() != before) {
            showLogin();
        }
    }

    void showPasswordForm() {
        this.<PasswordController>showDialog("password.fxml", "變更密碼",
                (form, dialog) -> form.open(this, manager(), dialog));
    }

    /** 開啟表單視窗，直到它關閉。 */
    private <T> void showDialog(String fxml, String title, BiConsumer<T, Stage> open) {
        FXMLLoader loader = load(fxml);
        Stage dialog = new Stage();
        dialog.initOwner(stage);
        dialog.getIcons().setAll(stage.getIcons());
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(title);
        dialog.setResizable(false);
        dialog.setScene(new Scene(loader.getRoot()));
        watchInput(dialog);
        open.accept(loader.getController(), dialog);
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
        } catch (SecurityException | IllegalArgumentException | IOException e) {
            showFailure(e);
        }
    }

    private void showFailure(Throwable error) {
        if (error instanceof SessionExpiredException) {
            endSession(error.getMessage());
        } else if (error instanceof ConnectionException) {
            showError(error.getMessage());
        } else if (error instanceof SecurityException) {
            showError("你沒有權限執行這個操作");
        } else if (error instanceof IllegalArgumentException) {
            showError(error.getMessage());
        } else if (error instanceof IOException) {
            showError("無法儲存檔案，這次的操作沒有生效。請確認檔案沒有被其他程式開啟，再試一次。\n\n"
                    + error.getMessage());
        } else {
            LOGGER.log(Level.SEVERE, "未預期的錯誤", error);
            showError("發生未預期的錯誤，詳細內容已記錄在 data/campus.log。");
        }
    }

    /**
     * 在背景執行要計算密碼雜湊或等待網路的操作，放在畫面執行緒會讓視窗停住。
     *
     * @param form 執行期間停用的表單
     */
    <T> void runInBackground(Node form, Callable<T> action, Consumer<T> onSuccess) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return action.call();
            }
        };
        task.setOnSucceeded(event -> {
            form.setDisable(false);
            onSuccess.accept(task.getValue());
        });
        task.setOnFailed(event -> {
            form.setDisable(false);
            showFailure(task.getException());
            refresh();
        });
        form.setDisable(true);
        startThread("operation", task);
    }

    private static void startThread(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * 執行變更資料的操作。單機時立刻完成；連線時要等伺服器回覆，所以在背景執行。
     *
     * @param form 等待期間停用的畫面
     */
    <T> void perform(Node form, Callable<T> action, Consumer<T> onSuccess) {
        if (manager().isOnline()) {
            runInBackground(form, action, onSuccess);
            return;
        }
        T result;
        try {
            result = action.call();
        } catch (Exception e) {
            showFailure(e);
            refresh();
            return;
        }
        onSuccess.accept(result);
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
        showList(AlertType.WARNING, "部分資料有問題，共 " + warnings.size()
                + " 則。有問題的行會留在檔案裡，不影響其他資料；關閉系統並修正後，重新啟動就會恢復。", warnings);
    }

    /** 顯示活動變更通知；使用者按下確定時回傳 true。 */
    boolean showNotices(String message, List<String> notices) {
        return showList(AlertType.INFORMATION, message, notices);
    }

    private boolean showList(AlertType type, String message, List<String> lines) {
        Alert alert = alert(type, message);
        TextArea details = new TextArea(String.join("\n", lines));
        details.setEditable(false);
        details.setWrapText(true);
        details.setPrefRowCount(6);
        details.setPrefWidth(LIST_WIDTH);
        Label summary = new Label(message);
        summary.setWrapText(true);
        summary.setMinHeight(Region.USE_PREF_SIZE);
        summary.setMaxWidth(LIST_WIDTH);
        VBox content = new VBox(summary, details);
        content.getStyleClass().add("message-list");
        alert.getDialogPane().setContent(content);
        return alert.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }

    private Alert alert(AlertType type, String message) {
        Alert alert = new Alert(type, message);
        alert.setTitle(TITLE);
        alert.setHeaderText(null);
        // 預設高度只夠一段文字，較長的訊息會被截斷。
        alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        // 從表單跳出的訊息要蓋在表單上，所以用目前有焦點的視窗當擁有者。
        alert.initOwner(Stage.getWindows().stream()
                .filter(owner -> owner.isFocused() && owner instanceof Stage)
                .findFirst().orElse(stage));
        Stage window = (Stage) alert.getDialogPane().getScene().getWindow();
        window.getIcons().setAll(stage.getIcons());
        watchInput(window);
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
        choosingFile = true;
        try {
            return Optional.ofNullable(chooser.showSaveDialog(stage)).map(file -> file.toPath());
        } finally {
            choosingFile = false;
            lastInput = System.nanoTime();
        }
    }
}
