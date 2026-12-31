package campus.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testfx.api.FxToolkit;
import org.testfx.util.WaitForAsyncUtils;

/** 註冊、密碼、自動登出，以及換新版本時帶入資料。 */
@Tag("ui")
class AccountUiTest extends UiTestBase {

    @AfterEach
    void clearIdleSetting() {
        System.clearProperty("campus.idle.seconds");
    }

    private void waitForDialog() throws Exception {
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> lookup(".dialog-pane").tryQuery().isPresent());
    }

    private void fill(String field, String text) {
        interact(() -> this.<TextField>node(field).setText(text));
    }

    @Test
    void 學生註冊後直接登入() throws Exception {
        clickOn("#signUpButton");
        fill("#newIdField", "b11223344");
        fill("#newNameField", "林小美");
        fill("#newPasswordField", "new-password");
        fill("#confirmPasswordField", "不一樣的密碼");
        clickOn("#submitButton");
        waitForDialog();
        answer("兩次輸入的密碼不同", ButtonType.OK);
        assertEquals("b11223344", this.<TextField>node("#newIdField").getText());

        fill("#confirmPasswordField", "new-password");
        clickOn("#submitButton");
        waitForDialog();
        answer("請用 B11223344 登入", ButtonType.OK);
        assertFalse(lookup("#newIdField").tryQuery().isPresent());
        assertEquals("B11223344", this.<TextField>node("#idField").getText());
        write("new-password").clickOn("#loginButton");
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> lookup("#accountMenu").tryQuery().isPresent());
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals("林小美（學生）", this.<MenuButton>node("#accountMenu").getText());
    }

    @Test
    void 忘記密碼會說明要找管理者() {
        clickOn("#forgotButton");
        answer("聯絡管理者", ButtonType.OK);
    }

    @Test
    void 學生和主辦者都能變更密碼() throws Exception {
        for (String id : List.of("S001", "T001")) {
            loginAs(id);
            chooseAccount("#passwordItem");
            fill("#currentPasswordField", "wrong");
            fill("#newPasswordField", "new-password");
            fill("#confirmPasswordField", "new-password");
            clickOn("#submitButton");
            waitForDialog();
            answer("目前的密碼錯誤", ButtonType.OK);
            fill("#currentPasswordField", Fixtures.PASSWORD);
            clickOn("#submitButton");
            waitForDialog();
            answer("密碼已變更", ButtonType.OK);
            chooseAccount("#logoutItem");
            login(id, Fixtures.PASSWORD);
            assertEquals("帳號或密碼錯誤", this.<Label>node("#errorLabel").getText());
            interact(() -> this.<TextField>node("#idField").clear());
            login(id, "new-password");
            chooseAccount("#logoutItem");
        }
    }

    @Test
    void 閒置過久會關閉表單並登出_有操作就不會() throws Exception {
        stop();
        System.setProperty("campus.idle.seconds", "4");
        start();
        loginAs("T001");
        openTab(1);
        clickOn("#createButton");
        clickOn("#titleField");
        for (int i = 0; i < 12; i++) {
            write("a");
            sleep(500);
        }
        assertTrue(lookup("#titleField").tryQuery().isPresent());
        push(KeyCode.ESCAPE);
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> lookup("#idField").tryQuery().isPresent());
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals("閒置過久，已自動登出", this.<Label>node("#errorLabel").getText());
        assertEquals(1, Window.getWindows().stream().filter(Stage.class::isInstance).count());
        loginAs("S001");
    }

    @Test
    void 右上角只有帳號選單_閒置登出時選單也會關閉() throws Exception {
        stop();
        System.setProperty("campus.idle.seconds", "4");
        start();
        for (String id : List.of("S001", "T001")) {
            loginAs(id);
            Set<Node> buttons = from(this.<Node>node(".header"))
                    .lookup((Node node) -> node instanceof ButtonBase).queryAll();
            assertEquals(Set.of(this.<Node>node("#accountMenu")), buttons);
            clickOn("#accountMenu");
            assertTrue(lookup("#passwordItem").tryQuery().isPresent());
            assertTrue(lookup("#logoutItem").tryQuery().isPresent());
            WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> lookup("#idField").tryQuery().isPresent());
            WaitForAsyncUtils.waitForFxEvents();
            assertEquals(1, Window.getWindows().size(), "上一位使用者的選單沒有關閉");
        }
    }

    @Test
    void 第一次開啟新版本會詢問並帶入舊資料() throws Exception {
        stop();
        Path old = dir.resolve("campus-event-1.2.0/data");
        Fixtures.writeUsers(old);
        List<String> lines = new ArrayList<>(Fixtures.USERS);
        lines.set(1, lines.get(1).replace("王小明", "舊版的王小明"));
        Files.write(old.resolve("users.csv"), lines);
        Files.createFile(old.resolve(".lock"));
        Path fresh = dir.resolve("campus-event-1.3.0/data");
        Fixtures.writeUsers(fresh);

        System.setProperty("campus.data.dir", fresh.toString());
        FxToolkit.registerPrimaryStage();
        new Thread(() -> {
            try {
                application = FxToolkit.setupApplication(TestApp.class);
            } catch (TimeoutException e) {
                throw new IllegalStateException(e);
            }
        }).start();
        waitForDialog();
        choose("要帶入這個版本嗎", "帶入舊資料");
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> lookup("#idField").tryQuery().isPresent());
        loginAs("S001");
        assertEquals("舊版的王小明（學生）", this.<MenuButton>node("#accountMenu").getText());
    }
}
