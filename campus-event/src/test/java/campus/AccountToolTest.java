package campus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import campus.service.EventManager;
import campus.service.LoginResult;
import campus.storage.FileManager;
import java.nio.file.Files;
import java.nio.file.Path;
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
    void 編號重複_密碼太短_角色錯誤都會拒絕_而且不改檔案() throws Exception {
        String before = Files.readString(dir.resolve("users.csv"));
        assertThrows(IllegalArgumentException.class, () -> add("S001", "冒名者", "1", "long-enough"));
        assertThrows(IllegalArgumentException.class, () -> add("S003", "林小美", "1", "short12"));
        assertThrows(IllegalArgumentException.class, () -> add("S003", "林小美", "3", "long-enough"));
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
}
