package campus.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.MainApp;
import campus.model.EventStatus;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testfx.api.FxToolkit;
import org.testfx.util.WaitForAsyncUtils;

/** 啟動真正的程式，用滑鼠和鍵盤操作每個畫面。 */
@Tag("ui")
class CampusUiTest extends UiTestBase {

    // ---- 登入 ----

    @Test
    void 學生和主辦者進入不同首頁_登出後畫面清空() throws Exception {
        loginAs(" S001 ");
        assertTrue(lookup("#registerButton").tryQuery().isPresent());
        assertFalse(lookup("#createButton").tryQuery().isPresent());
        openTab(1);
        assertEquals(List.of("進行中展覽", "結束的比賽"), titles());

        chooseAccount("#logoutItem");
        assertEquals("", this.<TextField>node("#idField").getText());
        assertEquals("", this.<TextField>node("#passwordField").getText());

        loginAs("S002");
        openTab(1);
        assertEquals(List.of("小型講座", "迎新晚會"), titles());
        chooseAccount("#logoutItem");

        loginAs("T001");
        assertTrue(lookup("#createButton").tryQuery().isPresent());
        assertFalse(lookup("#registerButton").tryQuery().isPresent());
    }

    @Test
    void 登入失敗的訊息() throws Exception {
        clickOn("#loginButton");
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals("請輸入學號或員工編號", this.<Label>node("#errorLabel").getText());
        login("S999", "wrong");
        assertEquals("帳號或密碼錯誤", this.<Label>node("#errorLabel").getText());
        assertEquals("", this.<TextField>node("#passwordField").getText());
    }

    // ---- 學生 ----

    @Test
    void 學生瀏覽_查看詳情並搜尋() throws Exception {
        loginAs("S001");
        assertEquals(List.of("進行中展覽", "小型講座", "Java 工作坊", "迎新晚會"), titles());
        assertTrue(disabled("#registerButton"));

        select("迎新晚會");
        assertEquals("有表演,也有抽獎", this.<Label>node("#descriptionLabel").getText());
        assertEquals("學生會", this.<Label>node("#organizerLabel").getText());
        assertFalse(disabled("#registerButton"));

        select("進行中展覽");
        assertEquals("進行中", this.<Label>node("#statusLabel").getText());
        assertTrue(disabled("#registerButton"));
        select("小型講座");
        assertEquals("額滿", this.<Label>node("#statusLabel").getText());
        assertTrue(disabled("#registerButton"));

        clickOn("#searchField").write("java");
        assertEquals(List.of("Java 工作坊"), titles());
        assertTrue(disabled("#registerButton"));
    }

    @Test
    void 月曆標示活動日期_點日期會篩選_再點一次恢復() throws Exception {
        loginAs("S002");
        LocalDate day = LocalDate.now().plusDays(9);
        MonthCalendar calendar = node("#calendar");
        interact(() -> calendar.showMonth(YearMonth.from(day)));
        Button cell = node("#day-" + day);
        assertTrue(cell.getStyleClass().contains("has-event"));
        assertTrue(cell.getStyleClass().contains("mine"));

        clickOn(cell);
        // 電腦忙碌時，滑鼠事件可能晚一點才送到。
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> cell.getStyleClass().contains("selected"));
        assertEquals(List.of("迎新晚會"), titles());
        clickOn(cell);
        assertEquals(4, titles().size());

        interact(() -> calendar.showMonth(YearMonth.of(2099, 1)));
        clickOn("#day-2099-01-15");
        assertEquals(List.of(), titles());
        clickOn("#allButton");
        assertEquals(4, titles().size());
        clickOn("#nextMonth");
        assertTrue(lookup("#day-2099-02-28").tryQuery().isPresent());
        clickOn("#previousMonth").clickOn("#previousMonth");
        assertTrue(lookup("#day-2098-12-31").tryQuery().isPresent());
    }

    @Test
    void 視窗縮到最小時表格欄位仍完整顯示() throws Exception {
        loginAs("S001");
        Stage stage = (Stage) node("#calendar").getScene().getWindow();
        interact(() -> {
            stage.setWidth(stage.getMinWidth());
            stage.setHeight(stage.getMinHeight());
        });
        WaitForAsyncUtils.waitForFxEvents();
        double columns = table().getColumns().stream().mapToDouble(TableColumn::getWidth).sum();
        assertTrue(columns <= table().getWidth(), columns + " > " + table().getWidth());
    }

    @Test
    void 表單和訊息視窗都使用系統圖示() throws Exception {
        loginAs("T001");
        openTab(1);
        clickOn("#createButton");
        clickOn("#saveButton");
        WaitForAsyncUtils.waitForFxEvents();
        List<Window> windows = Window.getWindows().stream().filter(Stage.class::isInstance).toList();
        assertEquals(3, windows.size());
        for (Window window : windows) {
            assertFalse(((Stage) window).getIcons().isEmpty(), ((Stage) window).getTitle());
        }
        answer("標題不可空白", ButtonType.OK);
    }

    @Test
    void 詳情欄出現捲軸時時間仍完整顯示() throws Exception {
        loginAs("T001");
        openTab(1);
        select("迎新晚會");
        Stage stage = (Stage) node("#startLabel").getScene().getWindow();
        interact(() -> stage.setHeight(stage.getMinHeight()));
        WaitForAsyncUtils.waitForFxEvents();
        Label start = node("#startLabel");
        assertTrue(start.getWidth() >= start.prefWidth(-1), start.getWidth() + " < " + start.prefWidth(-1));
    }

    @Test
    void 今日和本月會篩選活動_並可搭配搜尋() throws Exception {
        loginAs("S001");
        clickOn("#todayButton");
        assertEquals(List.of("進行中展覽"), titles());
        clickOn("#searchField").write("java");
        assertEquals(List.of(), titles());
        clickOn("#allButton");
        assertEquals(List.of("Java 工作坊"), titles());
        clickOn("#searchField").push(KeyCode.CONTROL, KeyCode.A).push(KeyCode.DELETE);
        YearMonth month = YearMonth.now();
        assertEquals(4, titles().size());
        List<String> expected = table().getItems().stream()
                .filter(event -> YearMonth.from(event.startTime()).equals(month)).map(EventItem::title).toList();
        clickOn("#monthButton");
        assertEquals(expected, titles());
        assertTrue(titles().contains("進行中展覽"));
    }

    @Test
    void 學生報名_重複報名_取消_並立即更新畫面和檔案() throws Exception {
        loginAs("S001");
        select("Java 工作坊");
        clickOn("#registerButton");
        answer("報名成功", ButtonType.OK);
        assertEquals("1／30", this.<Label>node("#capacityLabel").getText());
        assertTrue(Files.readAllLines(dir.resolve("registrations.csv")).contains("E005,S001"));

        assertTrue(disabled("#registerButton"));
        assertEquals("已報名", this.<Button>node("#registerButton").getText());
        select("迎新晚會");
        assertFalse(disabled("#registerButton"));
        assertEquals("報名", this.<Button>node("#registerButton").getText());

        openTab(1);
        assertEquals(List.of("進行中展覽", "Java 工作坊", "結束的比賽"), titles());
        assertTrue(disabled("#cancelButton"));
        select("進行中展覽");
        assertTrue(disabled("#cancelButton"));

        select("Java 工作坊");
        clickOn("#cancelButton");
        choose("確定要取消", "保留報名");
        assertEquals(3, titles().size());
        clickOn("#cancelButton");
        choose("確定要取消", "取消報名");
        answer("已取消報名", ButtonType.OK);
        assertEquals(List.of("進行中展覽", "結束的比賽"), titles());
        assertFalse(Files.readAllLines(dir.resolve("registrations.csv")).contains("E005,S001"));
    }

    @Test
    void 存檔失敗時顯示訊息_畫面維持原狀() throws Exception {
        loginAs("S001");
        select("Java 工作坊");
        Files.delete(dir.resolve("registrations.csv"));
        Files.createDirectories(dir.resolve("registrations.csv/occupied"));
        clickOn("#registerButton");
        answer("無法儲存", ButtonType.OK);
        assertEquals("0／30", this.<Label>node("#capacityLabel").getText());
        openTab(1);
        assertEquals(2, titles().size());
    }

    // ---- 主辦者 ----

    @Test
    void 主辦者瀏覽所有活動_只管理自己的活動和名單() throws Exception {
        loginAs("T001");
        assertEquals(List.of("進行中展覽", "小型講座", "Java 工作坊", "迎新晚會"), titles());
        openTab(1);
        assertEquals(List.of("小型講座", "迎新晚會", "結束的比賽"), titles());
        assertTrue(disabled("#editButton"));
        assertTrue(disabled("#exportButton"));

        select("小型講座");
        assertEquals(List.of("S002　陳小華"), this.<ListView<String>>node("#participantList").getItems());
        assertFalse(disabled("#editButton"));
        assertFalse(disabled("#exportButton"));
        select("結束的比賽");
        assertTrue(disabled("#editButton"));
        assertFalse(disabled("#exportButton"));
    }

    @Test
    void 建立活動_輸入錯誤時表單保持開啟() throws Exception {
        loginAs("T001");
        openTab(1);
        clickOn("#createButton");
        clickOn("#saveButton");
        answer("標題不可空白", ButtonType.OK);

        LocalDate day = LocalDate.now().plusDays(3);
        fillForm("新,活動", day, LocalTime.of(18, 0), day, LocalTime.of(20, 0), "20");
        clickOn("#saveButton");
        answer("標題不可包含半形逗號", ButtonType.OK);
        fillForm("新活動", day, LocalTime.of(18, 0), day, LocalTime.of(17, 0), "20");
        clickOn("#saveButton");
        answer("結束時間必須晚於開始時間", ButtonType.OK);
        LocalDate past = LocalDate.now().minusDays(1);
        fillForm("新活動", past, LocalTime.of(18, 0), day, LocalTime.of(20, 0), "20");
        clickOn("#saveButton");
        answer("開始時間必須晚於現在", ButtonType.OK);
        for (String bad : List.of("", "abc", "0", "99999999999")) {
            fillForm("新活動", day, LocalTime.of(18, 0), day, LocalTime.of(20, 0), bad);
            clickOn("#saveButton");
            answer("名額", ButtonType.OK);
        }
        assertNotNull(lookup("#titleField").query());

        fillForm("新活動", day, LocalTime.of(18, 0), day, LocalTime.of(20, 0), "25");
        clickOn("#saveButton");
        answer("活動已建立", ButtonType.OK);
        assertFalse(lookup("#titleField").tryQuery().isPresent());
        assertTrue(titles().contains("新活動"));
        assertEquals("E006,新活動,禮堂," + day + "T18:00," + day + "T20:00,25,T001,false,",
                Files.readAllLines(dir.resolve("events.csv")).get(6));
    }

    @Test
    void 編輯活動會帶入原資料_名額不可少於報名人數() throws Exception {
        loginAs("T001");
        openTab(1);
        select("迎新晚會");
        clickOn("#editButton");
        assertEquals("迎新晚會", this.<TextField>node("#titleField").getText());
        assertEquals("有表演,也有抽獎", this.<TextArea>node("#descriptionField").getText());
        assertEquals("100", this.<Spinner<Integer>>node("#capacitySpinner").getEditor().getText());
        interact(() -> this.<TextField>node("#titleField").setText("迎新之夜"));
        clickOn("#saveButton");
        answer("活動已更新", ButtonType.OK);
        assertTrue(titles().contains("迎新之夜"));
        assertEquals("迎新之夜", this.<Label>node("#titleLabel").getText());
    }

    // ---- 啟動、重啟與自動更新 ----

    @Test
    void 重新啟動後資料還在() throws Exception {
        loginAs("S001");
        select("Java 工作坊");
        clickOn("#registerButton");
        answer("報名成功", ButtonType.OK);
        stop();
        start();
        loginAs("S001");
        openTab(1);
        assertTrue(titles().contains("Java 工作坊"));
    }

    @Test
    void 啟動時提示有問題的資料() throws Exception {
        stop();
        Files.write(dir.resolve("registrations.csv"), List.of("eventId,studentId", "E001,S999"));
        // 提示視窗會等待使用者回應，所以不能等 start() 結束。
        System.setProperty("campus.data.dir", dir.toString());
        FxToolkit.registerPrimaryStage();
        application = FxToolkit.setupApplication(MainApp.class);
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> lookup(".dialog-pane").tryQuery().isPresent());
        answer("部分資料有問題", ButtonType.OK);
        loginAs("S001");
    }

    @Test
    void 活動開始後畫面會自動更新狀態() throws Exception {
        stop();
        LocalDateTime soon = LocalDateTime.now().plusSeconds(9);
        Files.write(dir.resolve("events.csv"), List.of(
                "id,title,location,startTime,endTime,capacity,organizerId,description",
                "E001,快開始了,活動中心," + soon + "," + soon.plusHours(1) + ",100,T001,"));
        Files.write(dir.resolve("registrations.csv"), List.of("eventId,studentId"));
        start();
        loginAs("S001");
        select("快開始了");
        assertFalse(disabled("#registerButton"));
        WaitForAsyncUtils.waitFor(25, TimeUnit.SECONDS, () -> disabled("#registerButton"));
        // 更新列表時按鈕會先短暫停用，等整次更新完成再看狀態。
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(EventStatus.ONGOING.getLabel(), this.<Label>node("#statusLabel").getText());
    }
}
