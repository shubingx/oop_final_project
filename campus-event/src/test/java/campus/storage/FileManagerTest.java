package campus.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import campus.model.Event;
import campus.model.Organizer;
import campus.model.Student;
import campus.service.EventManager;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileManagerTest {

    private static final String EVENTS_HEADER =
            "id,title,location,startTime,endTime,capacity,organizerId,description";
    private static final String REGISTRATIONS_HEADER = "eventId,studentId";
    private static final String PARTY =
            "E001,迎新晚會,活動中心,2099-03-05T18:00,2099-03-05T21:00,100,T001,有表演,也有抽獎";

    @TempDir
    Path dir;

    @BeforeEach
    void setUp() throws Exception {
        Fixtures.writeUsers(dir);
    }

    private void write(String file, String... lines) throws IOException {
        Files.write(dir.resolve(file), List.of(lines));
    }

    private List<String> read(String file) throws IOException {
        return Files.readAllLines(dir.resolve(file));
    }

    private List<String> warnings;

    private EventManager open() throws IOException {
        EventManager manager = new EventManager(new FileManager(dir));
        warnings = manager.load();
        return manager;
    }

    @Test
    void 檔案不存在時建立只有標題列的新檔() throws Exception {
        Path empty = dir.resolve("新資料夾/data");
        EventManager manager = new EventManager(new FileManager(empty));
        manager.load();
        assertEquals("id,name,role,salt,passwordHash\n", Files.readString(empty.resolve("users.csv")));
        assertEquals(EVENTS_HEADER + "\n", Files.readString(empty.resolve("events.csv")));
        assertEquals(REGISTRATIONS_HEADER + "\n", Files.readString(empty.resolve("registrations.csv")));
        assertTrue(manager.getUsers().isEmpty());
    }

    @Test
    void 重新開啟後活動與報名都還在_中文與說明的逗號不變() throws Exception {
        EventManager manager = open();
        manager.login("T001", Fixtures.PASSWORD);
        LocalDateTime start = Fixtures.now().plusDays(1);
        Event created = manager.createEvent("迎新晚會🎉", "活動中心", "有表演,也有抽獎,\"引號\",",
                start, start.plusHours(3), 100);
        manager.createEvent("無說明", "禮堂", "", start, start.plusHours(1), 1);
        manager.logout();
        manager.login("S001", Fixtures.PASSWORD);
        manager.register(created);

        EventManager reopened = open();
        assertEquals(List.of(), warnings);
        Event event = reopened.findEvent("E001");
        assertEquals("迎新晚會🎉", event.getTitle());
        assertEquals("活動中心", event.getLocation());
        assertEquals("有表演,也有抽獎,\"引號\",", event.getDescription());
        assertEquals(start, event.getStartTime());
        assertEquals(start.plusHours(3), event.getEndTime());
        assertEquals(100, event.getCapacity());
        assertEquals("T001", event.getOrganizer().getId());
        assertEquals(List.of(reopened.findUser("S001")), event.getParticipants());
        assertEquals(List.of(event), ((Student) reopened.findUser("S001")).getRegisteredEvents());
        assertEquals(2, ((Organizer) reopened.findUser("T001")).getHostedEvents().size());
        assertEquals("", reopened.findEvent("E002").getDescription());
    }

    @Test
    void 已開始活動的報名紀錄也能還原() throws Exception {
        write("events.csv", EVENTS_HEADER, "E001,舊活動,禮堂,2020-01-01T10:00,2020-01-01T12:00,1,T001,");
        write("registrations.csv", REGISTRATIONS_HEADER, "E001,S001");
        assertEquals(1, open().findEvent("E001").getParticipants().size());
        assertEquals(List.of(), warnings);
    }

    @Test
    void 錯誤的活動會略過_提示並備份() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY,
                "E001,重複編號,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,T001,",
                "E002,主辦者不存在,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,T999,",
                "E003,主辦者是學生,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,S001,",
                "E004,日期錯誤,禮堂,2099/01/01 10:00,2099-01-01T12:00,1,T001,",
                "E005,名額錯誤,禮堂,2099-01-01T10:00,2099-01-01T12:00,很多,T001,",
                "E006,欄位不足",
                "E007,結束早於開始,禮堂,2099-01-01T10:00,2099-01-01T09:00,1,T001,",
                "",
                "E008,正常,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,T001,");
        byte[] original = Files.readAllBytes(dir.resolve("events.csv"));
        EventManager manager = open();
        assertEquals(2, manager.getEvents().size());
        assertEquals("迎新晚會", manager.findEvent("E001").getTitle());
        assertEquals(2, ((Organizer) manager.findUser("T001")).getHostedEvents().size());
        assertEquals(7, warnings.size());
        assertTrue(warnings.get(0).contains("events.csv") && warnings.get(0).contains("第 3 行"), warnings.get(0));
        assertArrayEquals(original, Files.readAllBytes(dir.resolve("events.csv.bak")));

        manager.save();
        assertEquals(3, read("events.csv").size());
        assertArrayEquals(original, Files.readAllBytes(dir.resolve("events.csv.bak")));
        open();
        assertEquals(List.of(), warnings);
    }

    @Test
    void 錯誤的使用者會略過並提示() throws Exception {
        List<String> lines = new ArrayList<>(Fixtures.USERS);
        lines.add("S001,冒名者,ORGANIZER,,");
        lines.add("S003,角色錯誤,ADMIN,,");
        lines.add("S004,欄位不足,STUDENT");
        lines.add("S005,雜湊不是 Base64,STUDENT,%%%,%%%");
        lines.add(",沒有編號,STUDENT,,");
        Files.write(dir.resolve("users.csv"), lines);
        EventManager manager = open();
        assertEquals(4, manager.getUsers().size());
        assertEquals("王小明", manager.findUser("S001").getName());
        assertEquals(5, warnings.size());
        assertTrue(Files.exists(dir.resolve("users.csv.bak")));
        manager.save();
        assertEquals(Fixtures.USERS, read("users.csv"));
    }

    @Test
    void 錯誤的報名紀錄會略過並提示() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY);
        write("registrations.csv", REGISTRATIONS_HEADER,
                "E001,S001", "E001,S001", "E999,S001", "E001,S999", "E001,T001", "E001", "E001,S002");
        EventManager manager = open();
        assertEquals(2, manager.findEvent("E001").getParticipants().size());
        assertEquals(5, warnings.size());
        assertTrue(Files.exists(dir.resolve("registrations.csv.bak")));
        manager.save();
        assertEquals(List.of(REGISTRATIONS_HEADER, "E001,S001", "E001,S002"), read("registrations.csv"));
    }

    @Test
    void 報名人數超過名額時保留資料但提示() throws Exception {
        write("events.csv", EVENTS_HEADER, "E001,小活動,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,T001,");
        write("registrations.csv", REGISTRATIONS_HEADER, "E001,S001", "E001,S002");
        assertEquals(2, open().findEvent("E001").getParticipants().size());
        assertEquals(1, warnings.size());
    }

    @Test
    void 標題列遺失時第一筆資料仍會讀取() throws Exception {
        write("events.csv", PARTY);
        assertEquals(1, open().getEvents().size());
        assertEquals(1, warnings.size());
    }

    @Test
    void 新的備份不會蓋掉舊的備份() throws Exception {
        write("events.csv", EVENTS_HEADER, "第一次壞掉");
        open().save();
        write("events.csv", EVENTS_HEADER, "第二次壞掉");
        open();
        open();
        assertEquals("第一次壞掉", read("events.csv.bak").get(1));
        assertEquals("第二次壞掉", read("events.csv.bak1").get(1));
        assertFalse(Files.exists(dir.resolve("events.csv.bak2")));
    }

    @Test
    void 能讀取Excel存檔的BOM和CRLF() throws Exception {
        Files.writeString(dir.resolve("events.csv"), "\uFEFF" + EVENTS_HEADER + "\r\n" + PARTY + "\r\n");
        Event event = open().findEvent("E001");
        assertEquals("有表演,也有抽獎", event.getDescription());
        assertEquals(List.of(), warnings);
    }

    @Test
    void 編碼不是UTF8時拒絕載入_而且不動原檔() throws Exception {
        byte[] big5 = (EVENTS_HEADER + "\n" + PARTY).getBytes(Charset.forName("Big5"));
        Files.write(dir.resolve("events.csv"), big5);
        IOException error = assertThrows(IOException.class, this::open);
        assertTrue(error.getMessage().contains("UTF-8"), error.getMessage());
        assertArrayEquals(big5, Files.readAllBytes(dir.resolve("events.csv")));
    }

    @Test
    void 存檔失敗時原檔不變_也不留暫存檔() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY);
        EventManager manager = open();
        manager.login("T001", Fixtures.PASSWORD);
        Files.createDirectories(dir.resolve("events.csv.tmp/occupied"));
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertThrows(IOException.class, () ->
                manager.createEvent("新活動", "禮堂", "", start, start.plusHours(1), 1));
        assertEquals(List.of(EVENTS_HEADER, PARTY), read("events.csv"));
    }

    @Test
    void 無法取代目標檔時會重試後回報_並清除暫存檔() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY);
        Event event = open().findEvent("E001");
        Path target = dir.resolve("名單.csv");
        Files.createDirectories(target.resolve("occupied"));
        assertThrows(IOException.class, () -> new FileManager(dir).exportParticipants(event, target));
        assertFalse(Files.exists(dir.resolve("名單.csv.tmp")));
    }

    @Test
    void 內容沒有變更時不重寫檔案() throws Exception {
        String content = "\uFEFF" + EVENTS_HEADER + "\r\n" + PARTY + "\r\n";
        Files.writeString(dir.resolve("events.csv"), content);
        open().save();
        assertEquals(content, Files.readString(dir.resolve("events.csv")));
    }

    @Test
    void 成功存檔後不留暫存檔() throws Exception {
        open().save();
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(path -> path.toString().endsWith(".tmp")));
        }
    }

    @Test
    void 程式開啟期間新增的帳號不會被存檔蓋掉() throws Exception {
        EventManager manager = open();
        List<String> lines = new ArrayList<>(Fixtures.USERS);
        lines.add("S003,新同學,STUDENT,,");
        Files.write(dir.resolve("users.csv"), lines);
        manager.save();
        assertEquals(lines, read("users.csv"));
    }

    @Test
    void 活動檔在程式開啟期間被改過時_存檔前先備份() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY);
        EventManager manager = open();
        write("events.csv", EVENTS_HEADER, PARTY, "外部加入的一行");
        manager.login("T001", Fixtures.PASSWORD);
        LocalDateTime start = Fixtures.now().plusDays(1);
        manager.createEvent("新活動", "禮堂", "", start, start.plusHours(1), 1);
        assertEquals(3, read("events.csv").size());
        assertTrue(read("events.csv.bak").contains("外部加入的一行"));
    }

    @Test
    void 匯出名單含BOM_可用Excel開啟_並避開公式() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY);
        EventManager manager = open();
        manager.addUser(new Student("S003", "=1+1", "", ""));
        for (String id : List.of("S001", "S003")) {
            ((Student) manager.findUser(id)).restoreRegistration(manager.findEvent("E001"));
        }
        manager.login("T001", Fixtures.PASSWORD);
        Path target = dir.resolve("名單.csv");
        manager.exportParticipants(manager.findEvent("E001"), target);
        assertEquals("\uFEFF學號,姓名\r\nS001,王小明\r\nS003,'=1+1\r\n",
                Files.readString(target, StandardCharsets.UTF_8));
    }

    @Test
    void 同一份資料不能被兩個程式同時開啟() throws Exception {
        try (FileManager second = new FileManager(dir)) {
            try (FileManager first = new FileManager(dir)) {
                assertTrue(first.tryLock());
                assertFalse(second.tryLock());
            }
            assertTrue(second.tryLock());
        }
    }

    @Test
    void 新增帳號會接在檔尾_即使原檔最後沒有換行() throws Exception {
        Files.writeString(dir.resolve("users.csv"), String.join("\n", Fixtures.USERS));
        new FileManager(dir).appendUser(new Student("S003", "林小美", "c2FsdA==", "aGFzaA=="));
        assertEquals("S003,林小美,STUDENT,c2FsdA==,aGFzaA==", read("users.csv").get(5));
        assertEquals("林小美", open().findUser("S003").getName());
    }
}
