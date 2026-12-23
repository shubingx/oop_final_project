package campus.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import campus.Fixtures;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataImportTest {

    @TempDir
    Path root;

    private Path current;

    @BeforeEach
    void setUp() throws Exception {
        current = root.resolve("campus-event-1.3.0/data");
        Fixtures.writeUsers(current);
    }

    /** 用過的舊版：多一個帳號，並留下鎖定檔。 */
    private Path previous(String folder, String extraId, long modified) throws Exception {
        Path data = root.resolve(folder).resolve("data");
        Fixtures.writeUsers(data);
        List<String> lines = new ArrayList<>(Fixtures.USERS);
        lines.add(extraId + ",林小美,STUDENT,,");
        Files.write(data.resolve("users.csv"), lines);
        Files.createFile(data.resolve(".lock"));
        Files.setLastModifiedTime(data.resolve("users.csv"), FileTime.fromMillis(modified));
        return data;
    }

    @Test
    void 找出最近用過的舊版_包含多包一層的資料夾() throws Exception {
        assertEquals(Optional.empty(), DataImport.findPrevious(current));
        previous("campus-event-1.1.0", "S003", 1000);
        Path latest = previous("campus-event-windows/campus-event", "S004", 3000);
        previous("campus-event-1.2.0", "S005", 2000);
        assertEquals(Optional.of(latest), DataImport.findPrevious(current));

        Path nested = root.resolve("campus-event-windows-1.3.0/campus-event/data");
        Fixtures.writeUsers(nested);
        assertEquals(Optional.of(latest), DataImport.findPrevious(nested));
    }

    @Test
    void 已經用過這個版本_沒用過的舊版_內容相同或不是本系統的資料都不詢問() throws Exception {
        Path other = previous("other", "S003", 1000);
        Files.write(other.resolve("users.csv"), List.of("帳號,金額", "a,1"));
        Path unused = previous("unused", "S003", 1000);
        Files.delete(unused.resolve(".lock"));
        Path same = previous("same", "S003", 1000);
        Files.write(same.resolve("users.csv"), Fixtures.USERS);
        Files.write(same.resolve("events.csv"), List.of("只有標題列"));
        assertEquals(Optional.empty(), DataImport.findPrevious(current));

        previous("campus-event-1.2.0", "S003", 1000);
        Files.createFile(current.resolve(".lock"));
        assertEquals(Optional.empty(), DataImport.findPrevious(current));
        assertEquals(Optional.empty(), DataImport.findPrevious(root.resolve("自訂位置")));
    }

    @Test
    void 帶入後舊版不變_原有檔案有備份() throws Exception {
        Path old = previous("campus-event-1.2.0", "S003", 1000);
        Files.write(old.resolve("events.csv"), List.of("標題", "內容"));
        List<String> users = Files.readAllLines(old.resolve("users.csv"));
        DataImport.copy(old, current);
        assertEquals(users, Files.readAllLines(current.resolve("users.csv")));
        assertEquals(List.of("標題", "內容"), Files.readAllLines(current.resolve("events.csv")));
        assertEquals(Fixtures.USERS, Files.readAllLines(current.resolve("users.csv.bak")));
        assertEquals(users, Files.readAllLines(old.resolve("users.csv")));
        assertFalse(Files.exists(current.resolve("users.csv.tmp")));
    }

    @Test
    void 舊版還開著時不帶入() throws Exception {
        Path old = previous("campus-event-1.2.0", "S003", 1000);
        try (FileManager running = new FileManager(old)) {
            running.tryLock();
            assertThrows(IllegalStateException.class, () -> DataImport.copy(old, current));
        }
        assertEquals(Fixtures.USERS, Files.readAllLines(current.resolve("users.csv")));
    }
}
