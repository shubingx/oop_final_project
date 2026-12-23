package campus.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.client.ConnectionSettings;
import campus.client.OnlineService;
import campus.model.Event;
import campus.model.RegisterResult;
import campus.protocol.Protocol;
import campus.server.TestServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.util.WaitForAsyncUtils;

/** 用真正的畫面連到真正的伺服器；另一台電腦上的使用者由 OnlineService 代替。 */
@Tag("ui")
class OnlineUiTest extends UiTestBase {

    @TempDir
    Path serverDir;

    private TestServer server;

    @BeforeEach
    void startServer() throws Exception {
        TestServer.writeSampleData(serverDir);
        server = new TestServer(serverDir);
    }

    @AfterEach
    void stopServer() {
        server.close();
    }

    private void waitUntil(Callable<Boolean> condition) throws Exception {
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, condition);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void waitForDialog() throws Exception {
        waitUntil(() -> lookup(".dialog-pane").tryQuery().isPresent());
    }

    /** 直接寫好設定再開啟，略過第一次的核對。 */
    private void openOnline() throws Exception {
        stop();
        new ConnectionSettings(true, server.address().toString(), server.fingerprint()).save(dir);
        start();
    }

    private static Event find(OnlineService service, String title) {
        return service.getEvents().stream().filter(event -> event.getTitle().equals(title)).findFirst().orElseThrow();
    }

    private String text(String query) {
        return this.<Label>node(query).getText();
    }

    @Test
    void 第一次連線要核對識別碼_之後會記住_也能切回單機() throws Exception {
        assertEquals("單機使用，資料在這台電腦", text("#sourceLabel"));
        clickOn("#sourceLink");
        clickOn("#serverButton");
        clickOn("#addressField").write("a b");
        clickOn("#submitButton");
        answer("位址格式不正確", ButtonType.OK);
        interact(() -> this.<TextField>node("#addressField").setText(server.address().toString()));
        clickOn("#submitButton");
        waitForDialog();
        answer(Protocol.shortCode(server.fingerprint()), ButtonType.CANCEL);
        assertFalse(ConnectionSettings.load(dir).online());
        clickOn("#submitButton");
        waitForDialog();
        answer("第一次連線", ButtonType.OK);
        assertEquals("伺服器：" + server.address(), text("#sourceLabel"));

        stop();
        start();
        assertEquals("伺服器：" + server.address(), text("#sourceLabel"));
        loginAs("S001");
        assertEquals("已連線 " + server.address(), text("#connectionLabel"));
        assertEquals(List.of("進行中展覽", "小型講座", "迎新晚會"), titles());
        clickOn("#logoutButton");

        clickOn("#sourceLink");
        clickOn("#localButton");
        clickOn("#submitButton");
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals("單機使用，資料在這台電腦", text("#sourceLabel"));
        loginAs("S001");
        assertTrue(titles().contains("Java 工作坊"));
        assertFalse(node("#connectionLabel").isVisible());
    }

    @Test
    void 學生從畫面報名和取消_伺服器上的名單同步_本機檔案不變() throws Exception {
        byte[] before = Files.readAllBytes(dir.resolve("registrations.csv"));
        OnlineService organizer = server.login("T001");
        openOnline();
        loginAs("S001");
        select("迎新晚會");
        assertEquals("1／100", text("#capacityLabel"));
        clickOn("#registerButton");
        waitForDialog();
        answer("報名成功", ButtonType.OK);
        assertEquals("2／100", text("#capacityLabel"));
        assertTrue(disabled("#registerButton"));
        organizer.sync();
        assertEquals(2, find(organizer, "迎新晚會").getParticipantCount());

        openTab(1);
        select("迎新晚會");
        clickOn("#cancelButton");
        answer("確定要取消報名", ButtonType.OK);
        waitForDialog();
        answer("已取消報名", ButtonType.OK);
        organizer.sync();
        assertEquals(1, find(organizer, "迎新晚會").getParticipantCount());
        assertEquals(new String(before), Files.readString(dir.resolve("registrations.csv")));
    }

    @Test
    void 主辦者從畫面建立活動_別人報名後名單自動更新_選取不會跳掉() throws Exception {
        openOnline();
        loginAs("T001");
        openTab(1);
        clickOn("#createButton");
        LocalDate day = LocalDate.now().plusDays(3);
        fillForm("連線活動", day, LocalTime.of(18, 0), day, LocalTime.of(20, 0), "5");
        clickOn("#saveButton");
        waitForDialog();
        answer("活動已建立", ButtonType.OK);
        select("連線活動");
        OnlineService student = server.login("S002");
        assertEquals(RegisterResult.SUCCESS, student.register(find(student, "連線活動")));
        waitUntil(() -> this.<ListView<String>>node("#participantList").getItems().contains("S002　陳小華"));
        assertEquals("報名名單（1 人）", text("#participantTitle"));
        assertEquals("連線活動", table().getSelectionModel().getSelectedItem().title());
    }

    @Test
    void 編輯時活動已在別處改過_提示後表單保持開啟() throws Exception {
        openOnline();
        loginAs("T001");
        openTab(1);
        select("迎新晚會");
        clickOn("#editButton");
        OnlineService other = server.login("T001");
        Event event = find(other, "迎新晚會");
        other.editEvent(event, "迎新晚會", "體育館", "", event.getStartTime(), event.getEndTime(), 100);
        interact(() -> this.<TextField>node("#titleField").setText("舊內容"));
        clickOn("#saveButton");
        waitForDialog();
        answer("另一台電腦", ButtonType.OK);
        assertTrue(lookup("#titleField").tryQuery().isPresent());
        other.sync();
        assertEquals("體育館", find(other, "迎新晚會").getLocation());
    }

    @Test
    void 登入期間活動被取消_學生會收到通知_只跳一次() throws Exception {
        openOnline();
        loginAs("S002");
        OnlineService organizer = server.login("T001");
        organizer.cancelEvent(find(organizer, "小型講座"));
        waitForDialog();
        assertTrue(this.<TextArea>node(".dialog-pane .text-area").getText().contains("小型講座"));
        answer("共 1 則", ButtonType.OK);
        assertFalse(titles().contains("小型講座"));
        Thread.sleep(6000);
        assertFalse(lookup(".dialog-pane").tryQuery().isPresent());
    }

    @Test
    void 伺服器中斷時標示並提示_重新啟動後回到登入畫面() throws Exception {
        openOnline();
        loginAs("S001");
        int port = server.address().port();
        server.stop();
        waitUntil(() -> text("#connectionLabel").startsWith("連線中斷"));
        assertEquals(3, titles().size());
        select("迎新晚會");
        clickOn("#registerButton");
        waitForDialog();
        answer("連不到伺服器", ButtonType.OK);
        assertFalse(node("#tabs").isDisabled());
        server.startAgain(port);
        waitUntil(() -> lookup("#idField").tryQuery().isPresent());
        assertEquals("登入已失效，請重新登入", text("#errorLabel"));
        loginAs("S001");
        assertEquals("1／100", table().getItems().get(2).capacity());
    }
}
