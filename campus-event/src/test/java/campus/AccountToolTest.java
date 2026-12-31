package campus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import campus.service.EventManager;
import campus.service.LoginResult;
import campus.storage.FileManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AccountToolTest {

    @TempDir
    Path dir;

    @BeforeEach
    void setUp() throws Exception {
        Fixtures.writeUsers(dir);
    }

    private void add(String id, String name, String role, String password) throws Exception {
        AccountTool.addAccount(dir, id, name, role, password);
    }

    @Test
    void 新增的學生和主辦者都能登入_檔案沒有明文密碼() throws Exception {
        add(" S003 ", "林小美", "1", "p@ssword-S003");
        add("T003", "吉他社", "2", "p@ssword-T003");
        assertFalse(Files.readString(dir.resolve("users.csv")).contains("p@ssword"));

        EventManager manager = new EventManager(new FileManager(dir));
        manager.load();
        assertEquals(LoginResult.SUCCESS, manager.login("S003", "p@ssword-S003"));
        assertEquals("STUDENT", manager.getCurrentUser().getRole());
        assertEquals(LoginResult.SUCCESS, manager.login("T003", "p@ssword-T003"));
        assertEquals("ORGANIZER", manager.getCurrentUser().getRole());
    }

    @Test
    void 可以建立第一個管理者() throws Exception {
        add("A001", "系統管理員", "3", "p@ssword-A001");
        EventManager manager = new EventManager(new FileManager(dir));
        manager.load();
        assertEquals(LoginResult.SUCCESS, manager.login("A001", "p@ssword-A001"));
        assertEquals("ADMIN", manager.getCurrentUser().getRole());
    }

    @Test
    void 工具重設管理者密碼_停用的帳號仍是停用() throws Exception {
        List<String> lines = new ArrayList<>(Fixtures.USERS);
        lines.set(1, lines.get(1) + ",disabled");
        lines.add(Fixtures.ADMIN);
        Files.write(dir.resolve("users.csv"), lines);
        AccountTool.resetPassword(dir, "A001", "new-password");
        AccountTool.resetPassword(dir, "S001", "new-password");
        EventManager manager = new EventManager(new FileManager(dir));
        assertEquals(List.of(), manager.load());
        assertEquals(LoginResult.SUCCESS, manager.login("A001", "new-password"));
        assertEquals(LoginResult.DISABLED, manager.login("S001", "new-password"));
    }

    @Test
    void 編號重複_密碼太短_角色錯誤都會拒絕_而且不改檔案() throws Exception {
        String before = Files.readString(dir.resolve("users.csv"));
        assertThrows(IllegalArgumentException.class, () -> add("S001", "冒名者", "1", "long-enough"));
        assertThrows(IllegalArgumentException.class, () -> add("ｓ001", "冒名者", "1", "long-enough"));
        assertThrows(IllegalArgumentException.class, () -> add("S003", "林小美", "1", "short12"));
        assertThrows(IllegalArgumentException.class, () -> add("S003", "林小美", "4", "long-enough"));
        assertThrows(IllegalArgumentException.class, () -> add("S003", "林,小美", "1", "long-enough"));
        assertEquals(before, Files.readString(dir.resolve("users.csv")));
    }

    @Test
    void 系統開啟時不能新增帳號() throws Exception {
        try (FileManager running = new FileManager(dir)) {
            running.tryLock();
            assertThrows(IllegalStateException.class, () -> add("S003", "林小美", "1", "long-enough"));
        }
    }

    @Test
    void 重設密碼只換掉那一行的密碼_編號不分大小寫() throws Exception {
        assertEquals("王小明", AccountTool.resetPassword(dir, "s001", "new-password"));
        List<String> lines = Files.readAllLines(dir.resolve("users.csv"));
        assertEquals(Fixtures.USERS.size(), lines.size());
        assertEquals(Fixtures.USERS.subList(2, 5), lines.subList(2, 5));
        EventManager manager = new EventManager(new FileManager(dir));
        manager.load();
        assertEquals(LoginResult.INVALID, manager.login("S001", Fixtures.PASSWORD));
        assertEquals(LoginResult.SUCCESS, manager.login("S001", "new-password"));
    }

    @Test
    void 重設密碼可以修復密碼欄位損壞的帳號() throws Exception {
        List<String> lines = new ArrayList<>(Fixtures.USERS);
        lines.set(3, "T001,學生會,ORGANIZER,#NAME?,#NAME?");
        Files.write(dir.resolve("users.csv"), lines);
        AccountTool.resetPassword(dir, "T001", "new-password");
        EventManager manager = new EventManager(new FileManager(dir));
        assertEquals(List.of(), manager.load());
        assertEquals(LoginResult.SUCCESS, manager.login("T001", "new-password"));
    }

    @Test
    void 重設密碼_找不到帳號_太短或系統開啟時都拒絕() throws Exception {
        for (String id : List.of("S999", "", " ")) {
            assertThrows(IllegalArgumentException.class, () -> AccountTool.resetPassword(dir, id, "new-password"));
        }
        assertThrows(IllegalArgumentException.class, () -> AccountTool.resetPassword(dir, "S001", "short12"));
        try (FileManager running = new FileManager(dir)) {
            running.tryLock();
            assertThrows(IllegalStateException.class, () -> AccountTool.resetPassword(dir, "S001", "new-password"));
        }
        assertEquals(Fixtures.USERS, Files.readAllLines(dir.resolve("users.csv")));
    }
}
