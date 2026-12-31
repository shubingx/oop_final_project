package campus;

import campus.official.YuntechService;
import campus.service.EventManager;
import campus.storage.DataImport;
import campus.storage.FileManager;
import campus.view.SceneManager;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.stage.Stage;

/** 程式進入點：建立共用的 EventManager，載入資料後開啟登入畫面。 */
public class MainApp extends Application {

    /** 可用 -Dcampus.data.dir=路徑 指定資料夾，預設是執行位置下的 data。 */
    private static final String DATA_DIR_PROPERTY = "campus.data.dir";
    private static final int LOG_LIMIT_BYTES = 1_000_000;
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm");
    private static final Logger LOGGER = Logger.getLogger("campus");

    private FileManager storage;
    private FileHandler logFile;

    @Override
    public void start(Stage stage) {
        // 按鈕和日期選擇器固定用繁體中文，不受作業系統語言影響。
        Locale.setDefault(Locale.TAIWAN);
        Path directory = Path.of(System.getProperty(DATA_DIR_PROPERTY, "data")).toAbsolutePath();
        storage = new FileManager(directory);
        EventManager manager = new EventManager(storage);
        SceneManager scenes = new SceneManager(stage, manager,
                createYuntechService(directory.resolve("cache")), this::browse, getSchoolSite());
        stage.getIcons().add(new Image(MainApp.class.getResource("view/icon.png").toExternalForm()));
        scenes.showLogin();

        List<String> warnings;
        try {
            offerPreviousData(directory, scenes);
            if (!storage.tryLock()) {
                scenes.showError("校園活動管理系統已經開啟，請先關閉另一個視窗。");
                Platform.exit();
                return;
            }
            openLog(directory, scenes);
            warnings = new ArrayList<>(manager.load());
        } catch (IllegalStateException e) {
            scenes.showError(e.getMessage());
            Platform.exit();
            return;
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "無法讀取資料", e);
            scenes.showError("無法讀取資料，系統不會修改任何檔案。\n\n" + e.getMessage());
            Platform.exit();
            return;
        }
        stage.setOnCloseRequest(event -> {
            if (!saveBeforeClose(manager, scenes)) {
                event.consume();
            }
        });
        stage.show();
        if (!warnings.isEmpty()) {
            warnings.forEach(LOGGER::warning);
            // 等登入視窗畫好再跳出提示。
            Platform.runLater(() -> scenes.showLoadWarnings(warnings));
        }
    }

    /** 第一次開啟新版本時，詢問要不要帶入舊版的資料。 */
    private static void offerPreviousData(Path directory, SceneManager scenes) throws IOException {
        Path previous = DataImport.findPrevious(directory).orElse(null);
        if (previous != null && scenes.confirm("找到之前使用的資料，要帶入這個版本嗎？\n\n" + previous + "\n最後修改："
                + DATE_TIME.format(DataImport.lastUsed(previous).toInstant().atZone(ZoneId.systemDefault()))
                + "\n\n舊版的資料會保留。選擇不帶入會使用這個資料夾裡的資料，以後不再詢問。",
                "帶入舊資料", "不帶入")) {
            DataImport.copy(previous, directory);
        }
    }

    /** 測試時會換成假的來源。 */
    protected YuntechService createYuntechService(Path cache) {
        return new YuntechService(cache);
    }

    /** 學校活動系統的網站；測試時會換成本機的假網站。 */
    protected URI getSchoolSite() {
        return URI.create("https://webapp.yuntech.edu.tw");
    }

    /** 用系統預設的瀏覽器開啟網頁。 */
    protected void browse(URI address) {
        getHostServices().showDocument(address.toString());
    }

    /** 把錯誤記錄到 data/campus.log；沒預料到的錯誤也要告訴使用者，不能默默失敗。 */
    private void openLog(Path directory, SceneManager scenes) throws IOException {
        logFile = new FileHandler(directory.resolve("campus.log").toString().replace("%", "%%"),
                LOG_LIMIT_BYTES, 1, true);
        logFile.setEncoding("UTF-8");
        logFile.setFormatter(new SimpleFormatter());
        LOGGER.addHandler(logFile);
        Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> {
            LOGGER.log(Level.SEVERE, "未預期的錯誤", error);
            // 錯誤可能發生在畫面排版途中，這時不能直接開視窗。
            Platform.runLater(() -> scenes.showError("發生未預期的錯誤，詳細內容已記錄在 data/campus.log。"));
        });
    }

    /** 關閉前再存一次；存檔失敗時由使用者決定要不要離開。 */
    private static boolean saveBeforeClose(EventManager manager, SceneManager scenes) {
        try {
            manager.save();
            return true;
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "關閉前存檔失敗", e);
            return scenes.confirmRisky("關閉前存檔失敗，仍然要離開嗎？\n\n" + e.getMessage(), "不存檔離開", "返回");
        }
    }

    @Override
    public void stop() throws IOException {
        if (logFile != null) {
            LOGGER.removeHandler(logFile);
            logFile.close();
        }
        storage.close();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
