package campus.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

/** 雲科官方活動和本系統活動並列時的操作。 */
@Tag("ui")
class OfficialUiTest extends UiTestBase {

    private static final List<String> LOCAL = List.of("進行中展覽", "小型講座", "Java 工作坊", "迎新晚會");

    @Override
    void prepareWebsite() {
        website = address -> address.getHost().startsWith("webapp") ? activities() : schedule(address);
    }

    private static String activities() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES);
        return row(101, "open", now.plusDays(3), "官方講座", "6 / 30", "– 23:59")
                + row(102, "full", now.plusDays(6), "官方演唱會", "50 / 50", "– 23:59")
                + row(103, "internal", now.minusDays(60), "長期諮詢", "2 人",
                        "至 " + now.plusDays(60).toLocalDate().toString().replace('-', '/') + " 12:00")
                + row(104, "closed", now.minusDays(9), "已經結束", "1 / 2", "– 23:59");
    }

    private static String row(int id, String state, LocalDateTime start, String title, String count, String when) {
        return "<article data-ya-row data-id='" + id + "' data-state='" + state + "'><time class='ya-dateblock' datetime='"
                + start + "'></time><p class='ya-when'>" + when + "</p><h3>" + title + "</h3>"
                + "<span class='ya-meta-loc'>國際會議廳</span><span class='ya-meta-org'>學務處</span>"
                + "<span class='ya-meta-cls'>講座</span><div class='ya-meter-t'>已報名 " + count + "</div>"
                + "<span class='ya-dl-long'>報名截止 今天 08:00</span></article>";
    }

    private static String schedule(URI address) {
        LocalDate today = LocalDate.now();
        return "<div id='calendar'><ul class='days'><li class='event-desc'><a href='?y=" + today.getYear() + "&m="
                + today.getMonthValue() + "&d=" + today.getDayOfMonth()
                + "&eventdatetime_id=9'>10:10 校務會議</a></li></ul></div>";
    }

    private String text(String query) {
        return this.<Labeled>node(query).getText();
    }

    private void awaitStatus(String expected) throws Exception {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> text("#officialStatus").startsWith(expected));
        WaitForAsyncUtils.waitForFxEvents();
    }

    private boolean visible(String query) {
        return lookup(query).query().isVisible();
    }

    @Test
    void 學生看到兩種活動_可依來源篩選_並搭配搜尋和日期() throws Exception {
        loginAs("S001");
        awaitStatus("雲科活動更新於");
        assertEquals(List.of("進行中展覽", "小型講座", "官方講座", "Java 工作坊", "官方演唱會", "迎新晚會", "長期諮詢"), titles());
        clickOn("#officialSource");
        assertEquals(List.of("官方講座", "官方演唱會", "長期諮詢"), titles());
        clickOn("#searchField").write("講座");
        assertEquals(3, titles().size());
        write("x");
        assertEquals(List.of(), titles());
        interact(() -> this.<TextField>node("#searchField").clear());
        clickOn("#todayButton");
        assertEquals(List.of("長期諮詢"), titles());
        clickOn("#localSource").clickOn("#allButton");
        assertEquals(LOCAL, titles());
        clickOn("#allSources");
        assertEquals(7, titles().size());
        List<String> sources = lookup(".card-title > .source").<Label>queryAll().stream()
                .map(Label::getText).distinct().sorted().toList();
        assertEquals(List.of("本系統", "雲科官方"), sources);
    }

    @Test
    void 官方活動只能前往官方頁面_沒有回報就不會進我的報名() throws Exception {
        loginAs("S001");
        awaitStatus("雲科活動更新於");
        select("官方講座");
        assertEquals("雲科官方", text("#sourceLabel"));
        assertEquals("6／30", text("#capacityLabel"));
        assertTrue(text("#descriptionLabel").contains("報名在學校網站完成"));
        assertFalse(visible("#registerButton"));
        assertEquals("前往官方報名 ↗", text("#officialButton"));
        clickOn("#officialButton");
        assertEquals(List.of(URI.create("https://webapp.yuntech.edu.tw/Activities/ActivityUsers/Create?activityID=101#register")),
                OPENED);
        select("官方演唱會");
        assertEquals("查看官方頁面 ↗", text("#officialButton"));

        select("Java 工作坊");
        assertEquals("本系統", text("#sourceLabel"));
        assertFalse(visible("#officialButton"));
        assertTrue(visible("#registerButton"));
        openTab(1);
        assertEquals(List.of("進行中展覽", "結束的比賽"), titles());
        assertFalse(Files.readString(dir.resolve("events.csv")).contains("官方"));
        assertFalse(Files.readString(dir.resolve("registrations.csv")).contains("101"));
    }

    /** 切到另一個視窗再切回來，模擬使用者去瀏覽器報名。 */
    private void visitBrowser() {
        Stage[] browser = new Stage[1];
        interact(() -> {
            browser[0] = new Stage();
            browser[0].setWidth(200);
            browser[0].setHeight(200);
            browser[0].show();
            browser[0].requestFocus();
        });
        interact(() -> browser[0].hide());
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void 官網報名後切回來_確認後顯示報名成功_重新啟動後還在() throws Exception {
        loginAs("S001");
        awaitStatus("雲科活動更新於");
        select("官方講座");
        clickOn("#officialButton");
        visitBrowser();
        choose("「官方講座」在學校官網報名成功了嗎", "報名成功");
        answer("報名成功！「官方講座」已加入", ButtonType.OK);
        assertEquals("報名成功", text("#statusLabel"));
        assertEquals("✓ 報名成功（學校官網）", text("#registeredLabel"));
        assertTrue(visible("#registeredLabel"));
        assertFalse(visible("#reportButton"));
        LocalDate day = LocalDate.now().plusDays(3);
        interact(() -> this.<MonthCalendar>node("#calendar").showMonth(YearMonth.from(day)));
        assertTrue(node("#day-" + day).getAccessibleText().contains("已報名"), node("#day-" + day).getAccessibleText());
        openTab(1);
        assertEquals(List.of("進行中展覽", "官方講座", "結束的比賽"), titles());
        visitBrowser();
        assertTrue(lookup(".dialog-pane").tryQuery().isEmpty(), "問過就不再問");

        stop();
        website = null;
        Files.deleteIfExists(dir.resolve("cache/activities.html"));
        start();
        loginAs("S001");
        openTab(1);
        assertEquals(List.of("進行中展覽", "官方講座", "結束的比賽"), titles());
        select("官方講座");
        assertEquals("國際會議廳", text("#locationLabel"));
        clickOn("#officialButton");
        assertEquals("activityID=101", OPENED.get(OPENED.size() - 1).getQuery());
        chooseAccount("#logoutItem");
        loginAs("S002");
        openTab(1);
        assertFalse(titles().contains("官方講座"));
    }

    @Test
    void 還沒報名成功時不留紀錄_之後可以自己回報_也可以移除() throws Exception {
        loginAs("S001");
        awaitStatus("雲科活動更新於");
        select("官方講座");
        clickOn("#officialButton");
        visitBrowser();
        choose("報名成功了嗎", "還沒有");
        assertEquals("開放中", text("#statusLabel"));
        clickOn("#reportButton");
        choose("確定已經在學校官網報名", "報名成功");
        answer("報名成功！", ButtonType.OK);
        openTab(1);
        select("官方講座");
        assertEquals("移除紀錄", text("#cancelButton"));
        clickOn("#cancelButton");
        choose("不會取消學校那邊的報名", "移除紀錄");
        assertFalse(titles().contains("官方講座"));
        assertFalse(Files.readString(dir.resolve("official.csv")).contains("官方講座"));
    }

    @Test
    void 在瀏覽器時被登出_同一位學生重新登入後補問_別人不會被問() throws Exception {
        loginAs("S001");
        awaitStatus("雲科活動更新於");
        select("官方講座");
        clickOn("#officialButton");
        chooseAccount("#logoutItem");
        loginAs("S002");
        assertTrue(lookup(".dialog-pane").tryQuery().isEmpty());
        chooseAccount("#logoutItem");
        loginAs("S001");
        choose("「官方講座」在學校官網報名成功了嗎", "還沒有");
    }

    @Test
    void 更新後保留選取_長期活動不標示在月曆() throws Exception {
        loginAs("S001");
        awaitStatus("雲科活動更新於");
        select("官方講座");
        clickOn("#updateOfficial");
        awaitStatus("雲科活動更新於");
        assertEquals("官方講座", text("#titleLabel"));

        LocalDate marked = LocalDate.now().plusDays(3);
        interact(() -> this.<MonthCalendar>node("#calendar").showMonth(YearMonth.from(marked)));
        assertTrue(node("#day-" + marked).getStyleClass().contains("has-event"));
        LocalDate idle = LocalDate.now().plusDays(4);
        interact(() -> this.<MonthCalendar>node("#calendar").showMonth(YearMonth.from(idle)));
        assertFalse(node("#day-" + idle).getStyleClass().contains("has-event"));
    }

    @Test
    void 校務日程標在月曆_點選開啟官方頁面() throws Exception {
        loginAs("S001");
        LocalDate today = LocalDate.now();
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> !this.<VBox>node("#scheduleList").getChildren().isEmpty());
        WaitForAsyncUtils.waitForFxEvents();
        Button day = node("#day-" + today);
        assertTrue(day.getGraphic().isVisible());
        assertTrue(day.getAccessibleText().contains("有校務日程"));
        assertFalse(titles().contains("校務會議"));
        Hyperlink link = (Hyperlink) this.<VBox>node("#scheduleList").getChildren().get(0);
        assertEquals("10:10　校務會議", link.getText());
        clickOn(link);
        assertEquals("events.yuntech.edu.tw", OPENED.get(0).getHost());
    }

    @Test
    void 斷線時不影響本系統活動() throws Exception {
        website = null;
        loginAs("S001");
        awaitStatus("無法讀取雲科活動");
        assertEquals(LOCAL, titles());
        assertTrue(node("#officialStatus").getStyleClass().contains("problem"));
        select("Java 工作坊");
        clickOn("#registerButton");
        answer("報名成功", ButtonType.OK);
    }

    @Test
    void 斷線時顯示上次的內容() throws Exception {
        website = null;
        Path cache = Files.createDirectories(dir.resolve("cache")).resolve("activities.html");
        Files.writeString(cache, activities());
        Files.setLastModifiedTime(cache, FileTime.from(Instant.now().minus(2, ChronoUnit.HOURS)));
        loginAs("S001");
        awaitStatus("無法更新，顯示");
        assertTrue(titles().contains("官方講座"));
    }

    @Test
    void 主辦者可瀏覽和篩選_但不能管理官方活動() throws Exception {
        loginAs("T001");
        awaitStatus("雲科活動更新於");
        assertEquals(7, titles().size());
        clickOn("#officialSource");
        select("官方講座");
        assertFalse(visible("#managePanel"));
        clickOn("#officialButton");
        assertEquals(1, OPENED.size());
        openTab(1);
        assertFalse(titles().contains("官方講座"));
        assertTrue(disabled("#editButton"));
        assertFalse(visible("#officialButton"));
    }

    @Test
    void 視窗最小時篩選列和表格都放得下() throws Exception {
        loginAs("S001");
        awaitStatus("雲科活動更新於");
        Stage stage = (Stage) node("#calendar").getScene().getWindow();
        interact(() -> {
            stage.setWidth(stage.getMinWidth());
            stage.setHeight(stage.getMinHeight());
        });
        WaitForAsyncUtils.waitForFxEvents();
        double columns = table().getColumns().stream().mapToDouble(TableColumn::getWidth).sum();
        assertTrue(columns <= table().getWidth());
        Node status = node("#officialStatus");
        assertTrue(status.prefWidth(-1) <= status.getLayoutBounds().getWidth() + 1, "更新時間被截斷");
    }
}
