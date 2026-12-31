package campus.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

/** 管理者的帳號管理畫面。 */
@Tag("ui")
class AdminUiTest extends UiTestBase {

    @Override
    void prepareWebsite() {
        super.prepareWebsite();
        admin = true;
    }

    private TableView<AdminController.Row> accounts() {
        return node("#accountTable");
    }

    private List<String> ids() {
        return accounts().getItems().stream().map(AdminController.Row::id).toList();
    }

    private void selectAccount(String id) {
        interact(() -> accounts().getSelectionModel().select(accounts().getItems().stream()
                .filter(row -> row.id().equals(id)).findFirst().orElseThrow()));
    }

    private void fill(String field, String text) {
        interact(() -> this.<TextField>node(field).setText(text));
    }

    private void waitForDialog() throws Exception {
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> lookup(".dialog-pane").tryQuery().isPresent());
    }

    private boolean shown(String query) {
        return lookup(query).tryQuery().filter(Node::isVisible).isPresent();
    }

    private String text(String label) {
        return this.<Label>node(label).getText();
    }

    @Test
    void 列出帳號_篩選角色並搜尋() throws Exception {
        loginAs("A001");
        assertEquals("系統管理員（管理者）", this.<MenuButton>node("#accountMenu").getText());
        assertEquals(List.of("A001", "S001", "S002", "T001", "T002"), ids());
        assertEquals("共 5 個帳號", text("#countLabel"));
        clickOn("#organizersButton");
        assertEquals(List.of("T001", "T002"), ids());
        clickOn("#allRolesButton");
        clickOn("#searchField").write("s002");
        assertEquals(List.of("S002"), ids());
        selectAccount("S002");
        assertEquals("報名 2 場", text("#eventsLabel"));
    }

    @Test
    void 新增主辦者後可以登入() throws Exception {
        loginAs("A001");
        clickOn("#studentsButton");
        clickOn("#createAccountButton");
        fill("#newIdField", "t003");
        fill("#newNameField", "吉他社");
        fill("#newPasswordField", "new-password");
        fill("#confirmPasswordField", "不一樣的密碼");
        clickOn("#submitButton");
        waitForDialog();
        answer("兩次輸入的密碼不同", ButtonType.OK);
        fill("#confirmPasswordField", "new-password");
        clickOn("#submitButton");
        waitForDialog();
        answer("已新增主辦者帳號 T003", ButtonType.OK);
        assertTrue(ids().contains("T003"));
        assertEquals("吉他社", text("#nameLabel"));

        chooseAccount("#logoutItem");
        login("T003", "new-password");
        assertEquals("吉他社（主辦者）", this.<MenuButton>node("#accountMenu").getText());
    }

    @Test
    void 重設別人的密碼() throws Exception {
        loginAs("A001");
        selectAccount("S001");
        clickOn("#resetButton");
        assertEquals("S001　王小明", text("#accountLabel"));
        assertFalse(shown("#currentPasswordField"));
        fill("#newPasswordField", "new-password");
        fill("#confirmPasswordField", "new-password");
        clickOn("#submitButton");
        waitForDialog();
        answer("已重設 王小明 的密碼", ButtonType.OK);
        chooseAccount("#logoutItem");
        login("S001", "new-password");
        assertEquals("王小明（學生）", this.<MenuButton>node("#accountMenu").getText());
    }

    @Test
    void 停用要確認_停用後不能登入_可以再啟用() throws Exception {
        loginAs("A001");
        selectAccount("S001");
        clickOn("#disableButton");
        push(KeyCode.ENTER);
        assertEquals("使用中", text("#statusLabel"));
        clickOn("#disableButton");
        choose("確定要停用 S001（王小明）", "停用帳號");
        assertEquals("已停用", text("#statusLabel"));
        assertEquals("共 5 個帳號，1 個已停用", text("#countLabel"));
        assertFalse(shown("#disableButton"));

        chooseAccount("#logoutItem");
        login("S001", Fixtures.PASSWORD);
        assertEquals("這個帳號已停用，請聯絡管理者", text("#errorLabel"));
        interact(() -> this.<TextField>node("#idField").clear());
        loginAs("A001");
        selectAccount("S001");
        clickOn("#enableButton");
        assertEquals("使用中", text("#statusLabel"));
        chooseAccount("#logoutItem");
        loginAs("S001");
    }

    @Test
    void 自己的帳號不能停用_但能變更密碼() throws Exception {
        loginAs("A001");
        selectAccount("A001");
        assertTrue(shown("#selfLabel"));
        assertFalse(shown("#disableButton"));
        assertFalse(shown("#resetButton"));
        chooseAccount("#passwordItem");
        assertTrue(shown("#currentPasswordField"));
        push(KeyCode.ESCAPE);
    }

    @Test
    void 存檔失敗時顯示原因_狀態不變() throws Exception {
        loginAs("A001");
        selectAccount("S001");
        Files.writeString(dir.resolve("users.csv"), "被別的程式改過");
        clickOn("#disableButton");
        choose("確定要停用", "停用帳號");
        answer("這次的操作沒有生效", ButtonType.OK);
        assertEquals("使用中", text("#statusLabel"));
    }
}
