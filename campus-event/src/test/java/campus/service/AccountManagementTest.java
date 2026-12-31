package campus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import campus.model.Admin;
import campus.model.Event;
import campus.model.Organizer;
import campus.model.Student;
import campus.model.User;
import campus.storage.FileManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 管理者的帳號管理。 */
class AccountManagementTest {

    private static final String NEW_PASSWORD = "new-password";

    @TempDir
    Path dir;

    private EventManager manager;

    @BeforeEach
    void setUp() throws Exception {
        Fixtures.writeUsersWithAdmin(dir);
        manager = reload();
        login("A001");
    }

    private EventManager reload() throws IOException {
        EventManager fresh = new EventManager(new FileManager(dir), () -> 0);
        assertEquals(List.of(), fresh.load());
        return fresh;
    }

    private void login(String id) {
        manager.logout();
        assertEquals(LoginResult.SUCCESS, manager.login(id, Fixtures.PASSWORD));
    }

    private String usersFile() throws IOException {
        return Files.readString(dir.resolve("users.csv"));
    }

    private List<String> search(String keyword) {
        return manager.listAccounts(keyword).stream().map(User::getId).toList();
    }

    /** 讓下一次存檔失敗：暫存檔的位置被資料夾占住。 */
    private void breakSaving() throws IOException {
        Files.createDirectory(dir.resolve("users.csv.tmp"));
    }

    @Test
    void 列出所有帳號_可用編號或姓名搜尋() {
        assertEquals(List.of("A001", "S001", "S002", "T001", "T002"), search(null));
        assertEquals(List.of("S001", "S002"), search("ｓ00"));
        assertEquals(List.of("T001", "T002"), search(" 學"));
        assertEquals(List.of("S001"), search("小明"));
        assertEquals(List.of(), search("沒有這個人"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "S001", "T001"})
    void 學生_主辦者和未登入者都不能管理帳號_檔案不變(String id) throws Exception {
        manager.logout();
        if (!id.isEmpty()) {
            login(id);
        }
        String before = usersFile();
        User target = manager.findUser("S002");
        assertThrows(SecurityException.class, () -> manager.listAccounts(""));
        assertThrows(SecurityException.class, () -> manager.createAccount(
                Admin.ROLE, "A002", "冒名者", NEW_PASSWORD, NEW_PASSWORD));
        assertThrows(SecurityException.class, () -> manager.resetPassword(target, NEW_PASSWORD, NEW_PASSWORD));
        assertThrows(SecurityException.class, () -> manager.setAccountDisabled(target, true));
        assertEquals(before, usersFile());
        assertFalse(target.isDisabled());
    }

    @Test
    void 管理者不能報名或主辦活動() {
        assertThrows(SecurityException.class, manager::listMyRegistrations);
        assertThrows(SecurityException.class, manager::listMyEvents);
    }

    @Test
    void 自行註冊只會是學生() throws Exception {
        manager.logout();
        assertEquals(Student.ROLE, manager.registerStudent("A002", "想當管理者", NEW_PASSWORD, NEW_PASSWORD).getRole());
    }

    @ParameterizedTest
    @ValueSource(strings = {Student.ROLE, Organizer.ROLE, Admin.ROLE})
    void 新增的帳號重新開啟後可以登入_檔案沒有明文(String role) throws Exception {
        manager.createAccount(role, " x100 ", "新帳號", NEW_PASSWORD, NEW_PASSWORD);
        assertFalse(usersFile().contains(NEW_PASSWORD));
        manager = reload();
        assertEquals(LoginResult.SUCCESS, manager.login("X100", NEW_PASSWORD));
        assertEquals(role, manager.getCurrentUser().getRole());
    }

    @Test
    void 新增的資料不合法時拒絕_而且不改檔案() throws Exception {
        String before = usersFile();
        String[][] invalid = {
                {Organizer.ROLE, "t001", "編號重複"},
                {Organizer.ROLE, "T1", "編號太短"},
                {Organizer.ROLE, "T-003", "編號有符號"},
                {Organizer.ROLE, "T003", " "},
                {Organizer.ROLE, "T003", "有,逗號"},
                {Organizer.ROLE, "T003", "長".repeat(31)},
                {"BOSS", "T003", "角色錯誤"}};
        for (String[] fields : invalid) {
            assertThrows(IllegalArgumentException.class, () -> manager.createAccount(
                    fields[0], fields[1], fields[2], NEW_PASSWORD, NEW_PASSWORD), String.join(" ", fields));
        }
        assertThrows(IllegalArgumentException.class, () -> manager.createAccount(
                Organizer.ROLE, "T003", "吉他社", "short12", "short12"));
        assertThrows(IllegalArgumentException.class, () -> manager.createAccount(
                Organizer.ROLE, "T003", "吉他社", NEW_PASSWORD, "不同的密碼"));
        assertEquals(before, usersFile());
        assertNull(manager.findUser("T003"));
    }

    @Test
    void 重設密碼後舊密碼失效_並解除登入暫停() throws Exception {
        manager.logout();
        for (int i = 0; i < 5; i++) {
            manager.login("S001", "wrong");
        }
        assertEquals(LoginResult.LOCKED, manager.login("S001", Fixtures.PASSWORD));
        login("A001");
        manager.resetPassword(manager.findUser("S001"), NEW_PASSWORD, NEW_PASSWORD);
        manager.logout();
        assertEquals(LoginResult.INVALID, manager.login("S001", Fixtures.PASSWORD));
        assertEquals(LoginResult.SUCCESS, manager.login("S001", NEW_PASSWORD));
        assertEquals(LoginResult.SUCCESS, reload().login("S001", NEW_PASSWORD));
    }

    @Test
    void 重設密碼_太短或兩次不同時拒絕() {
        User user = manager.findUser("S001");
        assertThrows(IllegalArgumentException.class, () -> manager.resetPassword(user, "short12", "short12"));
        assertThrows(IllegalArgumentException.class, () -> manager.resetPassword(user, NEW_PASSWORD, "不同的密碼"));
        login("S001");
    }

    @Test
    void 停用後不能登入_密碼錯誤時不透露_啟用後恢復() throws Exception {
        manager.setAccountDisabled(manager.findUser("S001"), true);
        manager = reload();
        assertEquals(LoginResult.INVALID, manager.login("S001", "wrong"));
        assertEquals(LoginResult.DISABLED, manager.login("S001", Fixtures.PASSWORD));
        assertNull(manager.getCurrentUser());

        login("A001");
        manager.setAccountDisabled(manager.findUser("S001"), false);
        manager = reload();
        login("S001");
    }

    @Test
    void 停用的帳號重設密碼後仍是停用() throws Exception {
        User user = manager.findUser("S001");
        manager.setAccountDisabled(user, true);
        manager.resetPassword(user, NEW_PASSWORD, NEW_PASSWORD);
        assertEquals(LoginResult.DISABLED, reload().login("S001", NEW_PASSWORD));
    }

    @Test
    void 不能停用自己或重設自己的密碼() throws Exception {
        String before = usersFile();
        User self = manager.getCurrentUser();
        assertThrows(IllegalArgumentException.class, () -> manager.setAccountDisabled(self, true));
        assertThrows(IllegalArgumentException.class, () -> manager.resetPassword(self, NEW_PASSWORD, NEW_PASSWORD));
        assertEquals(before, usersFile());
        assertFalse(self.isDisabled());
    }

    @Test
    void 停用主辦者和學生_活動與報名都保留() throws Exception {
        login("T001");
        LocalDateTime start = Fixtures.now().plusDays(1);
        Event event = manager.createEvent("迎新", "禮堂", "", start, start.plusHours(1), 10);
        login("S001");
        manager.register(event);
        login("A001");
        manager.setAccountDisabled(manager.findUser("T001"), true);
        manager.setAccountDisabled(manager.findUser("S001"), true);

        manager = reload();
        login("S002");
        Event kept = manager.listUpcoming().get(0);
        assertEquals("S001", kept.getParticipants().get(0).getId());
        manager.register(kept);
        assertEquals(2, kept.getParticipants().size());
    }

    @Test
    void 存檔失敗時_新增_重設和停用都復原() throws Exception {
        String before = usersFile();
        User user = manager.findUser("S001");
        breakSaving();
        assertThrows(IOException.class, () -> manager.createAccount(
                Organizer.ROLE, "T003", "吉他社", NEW_PASSWORD, NEW_PASSWORD));
        assertThrows(IOException.class, () -> manager.resetPassword(user, NEW_PASSWORD, NEW_PASSWORD));
        assertThrows(IOException.class, () -> manager.setAccountDisabled(user, true));
        assertEquals(before, usersFile());
        assertNull(manager.findUser("T003"));
        assertFalse(user.isDisabled());
        login("S001");
    }

    @Test
    void 沒有停用的帳號時_檔案格式和舊版相同_Excel補的逗號也能讀() throws Exception {
        User user = manager.findUser("S001");
        String before = usersFile();
        manager.setAccountDisabled(user, true);
        assertTrue(usersFile().lines().toList().get(1).endsWith("=,disabled"));
        List<String> excel = usersFile().lines().map(line -> line.endsWith("disabled") ? line : line + ",").toList();
        manager.setAccountDisabled(user, false);
        assertEquals(before, usersFile());

        Files.write(dir.resolve("users.csv"), excel);
        manager = reload();
        assertEquals(LoginResult.DISABLED, manager.login("S001", Fixtures.PASSWORD));
        login("S002");
    }

    @Test
    void 停用欄位寫錯的行不載入_但會保留() throws Exception {
        Files.writeString(dir.resolve("users.csv"), usersFile().replace("LOc=\nA001", "LOc=,停用\nA001"));
        manager = new EventManager(new FileManager(dir));
        assertEquals(1, manager.load().size());
        assertNull(manager.findUser("T002"));
        assertTrue(manager.isIdTaken("T002"));
    }
}
