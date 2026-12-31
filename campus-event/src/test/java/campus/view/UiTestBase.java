package campus.view;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import campus.MainApp;
import campus.official.PageLoader;
import campus.official.YuntechService;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import javafx.application.Application;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Spinner;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.api.FxRobot;
import org.testfx.api.FxToolkit;
import org.testfx.util.WaitForAsyncUtils;

/** 啟動真正的程式，並提供畫面測試共用的操作。 */
abstract class UiTestBase extends FxRobot {

    /** 假的學校網站；null 代表斷線。 */
    static volatile PageLoader website;
    static final List<URI> OPENED = new CopyOnWriteArrayList<>();

    @TempDir
    Path dir;

    Application application;

    /** 測試資料要不要包含管理者。 */
    boolean admin;

    /** 真正的程式，只換掉對外連線和瀏覽器。 */
    public static class TestApp extends MainApp {
        @Override
        protected YuntechService createYuntechService(Path cache) {
            return new YuntechService(cache, address -> {
                if (website == null) {
                    throw new IOException("斷線");
                }
                return website.load(address);
            }, Clock.systemUTC());
        }

        @Override
        protected void browse(URI address) {
            OPENED.add(address);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        OPENED.clear();
        prepareWebsite();
        if (admin) {
            Fixtures.writeUsersWithAdmin(dir);
        } else {
            Fixtures.writeUsers(dir);
        }
        LocalDateTime now = Fixtures.now();
        Files.write(dir.resolve("events.csv"), List.of(
                "id,title,location,startTime,endTime,capacity,organizerId,description",
                "E001,迎新晚會,活動中心," + now.plusDays(9) + "," + now.plusDays(9).plusHours(3) + ",100,T001,有表演,也有抽獎",
                "E002,小型講座,會議室," + now.plusDays(2) + "," + now.plusDays(2).plusHours(1) + ",1,T001,",
                "E003,進行中展覽,藝廊," + now.minusHours(1) + "," + now.plusHours(5) + ",50,T002,",
                "E004,結束的比賽,操場," + now.minusDays(2) + "," + now.minusDays(1) + ",50,T001,",
                "E005,Java 工作坊,電腦教室," + now.plusDays(5) + "," + now.plusDays(5).plusHours(3) + ",30,T002,請自備筆電"));
        Files.write(dir.resolve("registrations.csv"), List.of("eventId,studentId",
                "E002,S002", "E003,S001", "E004,S001", "E001,S002"));
        start();
    }

    @AfterEach
    void tearDown() throws Exception {
        stop();
    }

    void start() throws Exception {
        System.setProperty("campus.data.dir", dir.toString());
        FxToolkit.registerPrimaryStage();
        application = FxToolkit.setupApplication(TestApp.class);
        WaitForAsyncUtils.waitForFxEvents();
    }

    void stop() throws Exception {
        release(new KeyCode[0]);
        FxToolkit.cleanupStages();
        FxToolkit.cleanupApplication(application);
    }

    // ---- 操作輔助 ----

    void login(String id, String password) throws Exception {
        focus("#idField");
        write(id);
        focus("#passwordField");
        write(password);
        clickOn("#loginButton");
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> {
            // 查詢途中畫面可能剛好切換，所以找不到訊息標籤也代表已經離開登入畫面。
            Label error = (Label) lookup("#errorLabel").tryQuery().orElse(null);
            return error == null || !error.getText().isEmpty();
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    /** 虛擬螢幕偶爾會漏掉視窗剛出現時的點擊，所以確認欄位取得焦點後才輸入。 */
    private void focus(String field) {
        for (int i = 0; i < 20; i++) {
            clickOn(field);
            WaitForAsyncUtils.waitForFxEvents();
            if (lookup(field).query().isFocused()) {
                return;
            }
            sleep(200);
        }
        throw new AssertionError("點擊沒有作用：" + field);
    }

    void loginAs(String id) throws Exception {
        login(id, Fixtures.PASSWORD);
        assertNull(lookup("#idField").tryQuery().orElse(null), "應該已離開登入畫面");
    }

    /** 打開右上角的帳號選單，選擇其中一項。 */
    void chooseAccount(String item) {
        clickOn("#accountMenu");
        clickOn(item);
        WaitForAsyncUtils.waitForFxEvents();
    }

    void openTab(int index) {
        interact(() -> ((TabPane) lookup("#tabs").query()).getSelectionModel().select(index));
    }

    TableView<EventItem> table() {
        TabPane tabs = lookup("#tabs").queryAs(TabPane.class);
        return from(tabs.getSelectionModel().getSelectedItem().getContent()).lookup(".table-view").queryTableView();
    }

    List<String> titles() {
        return table().getItems().stream().map(EventItem::title).toList();
    }

    void select(String title) {
        Predicate<Node> isTitleCell = node -> node instanceof Labeled cell
                && title.equals(cell.getText()) && cell.isVisible();
        clickOn(from(table()).lookup(isTitleCell).<Node>query());
    }

    boolean disabled(String button) {
        return lookup(button).query().isDisabled();
    }

    /** 確認目前跳出的訊息，並按下指定按鈕。 */
    void answer(String expected, ButtonType button) {
        WaitForAsyncUtils.waitForFxEvents();
        DialogPane pane = lookup(".dialog-pane").queryAs(DialogPane.class);
        assertTrue(pane.getContentText().contains(expected), pane.getContentText());
        for (Node node : pane.lookupAll(".label").stream().filter(Node::isVisible).toList()) {
            Label label = (Label) node;
            assertTrue(label.getHeight() >= label.prefHeight(label.getWidth()) - 1, "訊息被截斷：" + label.getText());
        }
        clickOn(pane.lookupButton(button));
        WaitForAsyncUtils.waitForFxEvents();
    }

    /** 確認詢問視窗的內容，並按下指定文字的按鈕。 */
    void choose(String expected, String button) {
        WaitForAsyncUtils.waitForFxEvents();
        ButtonType type = lookup(".dialog-pane").queryAs(DialogPane.class).getButtonTypes().stream()
                .filter(candidate -> candidate.getText().equals(button)).findFirst()
                .orElseThrow(() -> new AssertionError("找不到按鈕：" + button));
        answer(expected, type);
    }

    void fillForm(String title, LocalDate startDate, LocalTime startTime,
                          LocalDate endDate, LocalTime endTime, String capacity) {
        interact(() -> {
            ((TextField) lookup("#titleField").query()).setText(title);
            ((TextField) lookup("#locationField").query()).setText("禮堂");
            ((DatePicker) lookup("#startDate").query()).setValue(startDate);
            this.<ComboBox<LocalTime>>node("#startTime").setValue(startTime);
            ((DatePicker) lookup("#endDate").query()).setValue(endDate);
            this.<ComboBox<LocalTime>>node("#endTime").setValue(endTime);
        });
        clickOn(this.<Spinner<Integer>>node("#capacitySpinner").getEditor());
        push(KeyCode.CONTROL, KeyCode.A);
        push(KeyCode.DELETE);
        write(capacity);
    }

    @SuppressWarnings("unchecked")
    <T extends Node> T node(String query) {
        return (T) lookup(query).query();
    }

    /** 預設斷線；要測試官方活動的類別再換掉。 */
    void prepareWebsite() {
        website = null;
    }
}
