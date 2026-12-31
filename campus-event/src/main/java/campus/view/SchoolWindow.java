package campus.view;

import campus.official.SchoolRegistration;
import campus.official.YuntechParser;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.URI;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;

/**
 * 程式內的學校網站視窗。學生在學校自己的頁面登入和報名，程式只讀取「個人報名管理」的報名清單，
 * 不接觸也不儲存學校的帳號密碼。
 */
final class SchoolWindow {

    private static final String LIST_PATH = "/Activities/ActivityUsers";
    private static final CookieManager COOKIES = new CookieManager();
    private static final Duration POLL_INTERVAL = Duration.millis(200);
    private static final int MAX_POLLS = 40;
    private static final String REQUEST_LIST = "window.campusList = null;"
            + "(function () { var request = new XMLHttpRequest();"
            + "request.open('GET', '" + LIST_PATH + "');"
            + "request.onload = function () { window.campusList = request.responseText; };"
            + "request.onerror = function () { window.campusList = ''; };"
            + "request.send(); })();";

    private final SceneManager scenes;
    private final URI school;
    private final Stage stage = new Stage();
    private final WebEngine engine;
    private final Label address = new Label();
    private final Label status = new Label("請在下方登入學校帳號");
    private final Button read = new Button("讀取報名狀態");
    private final Consumer<List<SchoolRegistration>> onRead;
    private Timeline polling;

    /**
     * @param school  學校網站，例如 https://webapp.yuntech.edu.tw
     * @param onRead  每次讀到報名清單時呼叫，用 {@link #showStatus} 顯示結果
     * @param browser 改用一般瀏覽器；null 代表不提供
     */
    SchoolWindow(SceneManager scenes, Stage owner, URI school, Consumer<List<SchoolRegistration>> onRead,
                 Runnable browser) {
        this.scenes = scenes;
        this.school = school;
        this.onRead = onRead;
        WebView view = new WebView();
        view.setId("schoolPage");
        engine = view.getEngine();
        engine.setOnAlert(event -> scenes.showInfo(event.getData()));
        // 沒有設定時，網頁的確認視窗一律當成「取消」，會報不了名。
        engine.setConfirmHandler(message -> scenes.confirm(message, "確定", "取消"));
        engine.setCreatePopupHandler(features -> engine);
        engine.locationProperty().addListener((observable, before, location) -> checkLocation(location));
        engine.getLoadWorker().stateProperty().addListener((observable, before, state) -> loaded(state));

        address.setId("schoolAddress");
        address.getStyleClass().add("school-address");
        address.setMinWidth(Region.USE_PREF_SIZE);
        status.setId("schoolStatus");
        read.setId("readSchool");
        read.getStyleClass().add("small");
        read.setMinWidth(Region.USE_PREF_SIZE);
        read.setOnAction(event -> readList(() -> { }));
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox bar = new HBox(address, status, space, read);
        bar.getStyleClass().add("school-bar");
        if (browser != null) {
            Button external = new Button("改用瀏覽器 ↗");
            external.setId("useBrowser");
            external.getStyleClass().add("small");
            external.setMinWidth(Region.USE_PREF_SIZE);
            external.setOnAction(event -> {
                close();
                browser.run();
            });
            bar.getChildren().add(external);
        }

        BorderPane root = new BorderPane(view);
        root.setTop(bar);
        root.getStylesheets().add(SchoolWindow.class.getResource("campus.css").toExternalForm());
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        stage.setScene(new Scene(root));
        // 網頁沒有固定大小，視窗的寬高要直接指定。
        stage.setWidth(Math.min(1080, screen.getWidth() * 0.9));
        stage.setHeight(Math.min(740, screen.getHeight() * 0.9));
        stage.setX(screen.getMinX() + (screen.getWidth() - stage.getWidth()) / 2);
        stage.setY(screen.getMinY() + (screen.getHeight() - stage.getHeight()) / 2);
        stage.setTitle("雲科大校園活動系統");
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.getIcons().setAll(owner.getIcons());
        // 關閉前再讀一次，才不會漏掉剛完成的報名。
        stage.setOnCloseRequest(event -> {
            event.consume();
            read.setDisable(true);
            readList(this::close);
        });
        stage.setOnHidden(event -> {
            stopPolling();
            engine.load(null);
        });
    }

    /** 清除學校的登入，換人使用時才不會沿用上一位的身分。 */
    static void forgetLogin() {
        // 網頁元件會一直沿用第一次看到的 CookieHandler，換一個新的沒有用，要清空同一個。
        CookieHandler.setDefault(COOKIES);
        COOKIES.getCookieStore().removeAll();
    }

    Stage getStage() {
        return stage;
    }

    /** 開啟學校網站上的頁面，直到視窗關閉。 */
    void showAndWait(URI page) {
        engine.load(school.resolve(page.getRawPath()
                + (page.getRawQuery() == null ? "" : "?" + page.getRawQuery())
                + (page.getRawFragment() == null ? "" : "#" + page.getRawFragment())).toString());
        stage.showAndWait();
    }

    /** 開啟學校的報名清單。 */
    void showListAndWait() {
        showAndWait(school.resolve(LIST_PATH));
    }

    void showStatus(String text) {
        status.setText(text);
    }

    void close() {
        stage.hide();
    }

    /** 離開學校的網站時改用一般瀏覽器，這個視窗只顯示學校的頁面。 */
    private void checkLocation(String location) {
        URI target = parse(location);
        if (target == null || target.getHost() == null) {
            return;
        }
        if (isSchool(target)) {
            address.setText((target.getScheme().equals("https") ? "🔒 " : "") + target.getHost());
        } else {
            Platform.runLater(() -> {
                engine.getLoadWorker().cancel();
                scenes.openPage(target);
            });
        }
    }

    private boolean isSchool(URI target) {
        return target.getHost().equals(school.getHost())
                || "https".equals(target.getScheme()) && target.getHost().endsWith(".yuntech.edu.tw");
    }

    private static URI parse(String location) {
        try {
            return location == null || location.isBlank() ? null : URI.create(location);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void loaded(Worker.State state) {
        if (state == Worker.State.FAILED) {
            Logger.getLogger("campus").log(Level.WARNING, "無法開啟學校網站", engine.getLoadWorker().getException());
            status.setText("無法開啟學校網站，請確認網路");
        } else if (state == Worker.State.SUCCEEDED) {
            readList(() -> { });
        }
    }

    /** 只有登入後的活動系統頁面才讀得到清單；登入頁不讀。 */
    private boolean canRead() {
        URI current = parse(engine.getLocation());
        return current != null && school.getHost().equals(current.getHost()) && current.getPath() != null
                && current.getPath().startsWith("/Activities")
                && engine.getLoadWorker().getState() == Worker.State.SUCCEEDED;
    }

    /** 請網頁用目前的登入身分取得報名清單，拿到後交給 onRead。不論結果如何，最後都會執行 then。 */
    private void readList(Runnable then) {
        stopPolling();
        if (!canRead()) {
            then.run();
            return;
        }
        status.setText("正在讀取報名狀態…");
        engine.executeScript(REQUEST_LIST);
        int[] polls = {0};
        polling = new Timeline();
        polling.getKeyFrames().add(new KeyFrame(POLL_INTERVAL, event -> {
            Object html = canRead() ? engine.executeScript("window.campusList") : "";
            if (html instanceof String text) {
                stopPolling();
                finish(text, then);
            } else if (++polls[0] >= MAX_POLLS) {
                stopPolling();
                finish("", then);
            }
        }));
        polling.setCycleCount(Timeline.INDEFINITE);
        polling.play();
    }

    private void finish(String html, Runnable then) {
        List<SchoolRegistration> list = YuntechParser.parseRegistrations(html);
        if (list == null && canRead()) {
            // 清單可能由網頁的程式產生，這時改讀畫面上的內容。
            list = YuntechParser.parseRegistrations(
                    (String) engine.executeScript("document.documentElement.outerHTML"));
        }
        if (list == null) {
            status.setText("還沒讀到報名清單，請先登入學校帳號");
            then.run();
            return;
        }
        List<SchoolRegistration> found = list;
        // onRead 可能會開啟訊息視窗，動畫執行中不能直接開。
        Platform.runLater(() -> {
            onRead.accept(found);
            then.run();
        });
    }

    private void stopPolling() {
        if (polling != null) {
            polling.stop();
            polling = null;
        }
    }
}
