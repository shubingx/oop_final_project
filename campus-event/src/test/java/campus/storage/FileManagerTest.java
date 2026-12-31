package campus.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import campus.model.Event;
import campus.model.EventStatus;
import campus.model.Organizer;
import campus.model.Student;
import campus.official.OfficialActivity;
import campus.official.RegistrationState;
import campus.service.EventManager;
import campus.service.LoginResult;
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
            "id,title,location,startTime,endTime,capacity,organizerId,cancelled,description";
    private static final String OLD_EVENTS_HEADER =
            "id,title,location,startTime,endTime,capacity,organizerId,description";
    private static final String REGISTRATIONS_HEADER = "eventId,studentId";
    private static final String PARTY =
            "E001,迎新晚會,活動中心,2099-03-05T18:00,2099-03-05T21:00,100,T001,false,有表演,也有抽獎";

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

    private static void login(EventManager manager, String id) {
        assertEquals(LoginResult.SUCCESS, manager.login(id, Fixtures.PASSWORD));
    }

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
    void 多行說明存成一行_重新開啟後換行和反斜線都不變() throws Exception {
        EventManager manager = open();
        manager.login("T001", Fixtures.PASSWORD);
        LocalDateTime start = Fixtures.now().plusDays(1);
        String description = "第一行,有逗號\n\n路徑 C:\\new\\n";
        manager.createEvent("迎新", "禮堂", description, start, start.plusHours(1), 1);
        assertEquals(2, Files.readString(dir.resolve("events.csv")).lines().count());

        EventManager reopened = open();
        assertEquals(List.of(), warnings);
        assertEquals(description, reopened.findEvent("E001").getDescription());
    }

    @Test
    void 已開始活動的報名紀錄也能還原() throws Exception {
        write("events.csv", EVENTS_HEADER, "E001,舊活動,禮堂,2020-01-01T10:00,2020-01-01T12:00,1,T001,false,");
        write("registrations.csv", REGISTRATIONS_HEADER, "E001,S001");
        assertEquals(1, open().findEvent("E001").getParticipants().size());
        assertEquals(List.of(), warnings);
    }

    @Test
    void 錯誤的活動不會載入_但會提示並留在檔案裡() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY,
                "E001,重複編號,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,T001,false,",
                "E002,主辦者不存在,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,T999,false,",
                "E003,主辦者是學生,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,S001,false,",
                "E004,日期錯誤,禮堂,2099/01/01 10:00,2099-01-01T12:00,1,T001,false,",
                "E005,名額錯誤,禮堂,2099-01-01T10:00,2099-01-01T12:00,很多,T001,false,",
                "E006,欄位不足",
                "E007,結束早於開始,禮堂,2099-01-01T10:00,2099-01-01T09:00,1,T001,false,",
                "",
                "E008,正常,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,T001,false,");
        List<String> original = read("events.csv");
        EventManager manager = open();
        assertEquals(2, manager.getEvents().size());
        assertEquals("迎新晚會", manager.findEvent("E001").getTitle());
        assertEquals(2, ((Organizer) manager.findUser("T001")).getHostedEvents().size());
        assertEquals(7, warnings.size());
        assertTrue(warnings.get(0).contains("events.csv") && warnings.get(0).contains("第 3 行"), warnings.get(0));

        login(manager, "T001");
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertEquals("E009", manager.createEvent("新活動", "禮堂", "", start, start.plusHours(1), 1).getId());
        List<String> saved = read("events.csv");
        assertEquals(11, saved.size());
        assertTrue(saved.containsAll(original.stream().filter(line -> !line.isEmpty()).toList()));
        assertFalse(Files.exists(dir.resolve("events.csv.bak")));
        open();
        assertEquals(7, warnings.size());
    }

    @Test
    void 錯誤的使用者不會載入_但會提示並留在檔案裡() throws Exception {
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
        manager.registerStudent("S006", "新同學", "new-password", "new-password");
        assertEquals(11, read("users.csv").size());
        assertTrue(read("users.csv").containsAll(lines));
        assertThrows(IllegalArgumentException.class, () ->
                manager.registerStudent("s003", "搶編號", "new-password", "new-password"));
    }

    @Test
    void 錯誤的報名紀錄會保留_重複的會備份後移除() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY);
        write("registrations.csv", REGISTRATIONS_HEADER,
                "E001,S001", "E001,S001", "E999,S001", "E001,S999", "E001,T001", "E001", "E001,S002");
        EventManager manager = open();
        assertEquals(2, manager.findEvent("E001").getParticipants().size());
        assertEquals(5, warnings.size());
        assertTrue(Files.exists(dir.resolve("registrations.csv.bak")));
        manager.save();
        assertEquals(List.of(REGISTRATIONS_HEADER, "E001,S001", "E001,S002",
                "E999,S001", "E001,S999", "E001,T001", "E001"), read("registrations.csv"));
    }

    @Test
    void 報名人數超過名額時保留資料但提示() throws Exception {
        write("events.csv", EVENTS_HEADER, "E001,小活動,禮堂,2099-01-01T10:00,2099-01-01T12:00,1,T001,false,");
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
        write("events.csv", EVENTS_HEADER, PARTY);
        write("registrations.csv", REGISTRATIONS_HEADER, "E001,S001", "E001,S001");
        open().save();
        write("registrations.csv", REGISTRATIONS_HEADER, "E001,S002", "E001,S002");
        open();
        open();
        assertEquals("E001,S001", read("registrations.csv.bak").get(1));
        assertEquals("E001,S002", read("registrations.csv.bak1").get(1));
        assertFalse(Files.exists(dir.resolve("registrations.csv.bak2")));
    }

    @Test
    void 主辦者那一行壞掉時_活動和報名都保留_修好後恢復() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY);
        write("registrations.csv", REGISTRATIONS_HEADER, "E001,S001");
        List<String> broken = new ArrayList<>(Fixtures.USERS);
        broken.set(3, "T001,學生會,ORGANIZER,%%%,%%%");
        Files.write(dir.resolve("users.csv"), broken);
        EventManager manager = open();
        assertEquals(3, warnings.size());
        login(manager, "T002");
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertEquals("E002", manager.createEvent("新活動", "禮堂", "", start, start.plusHours(1), 1).getId());

        Files.write(dir.resolve("users.csv"), Fixtures.USERS);
        EventManager repaired = open();
        assertEquals(List.of(), warnings);
        assertEquals(List.of(repaired.findUser("S001")), repaired.findEvent("E001").getParticipants());
        assertEquals(2, repaired.getEvents().size());
    }

    @Test
    void 舊版沒有取消欄位的活動檔仍可讀取_存檔時換成新格式() throws Exception {
        String old = PARTY.replace(",false,", ",");
        for (List<String> lines : List.of(List.of(OLD_EVENTS_HEADER, old, "E002,壞掉,禮堂,x,y,1,T001,說明,逗號"),
                List.of(old, "E002,壞掉,禮堂,x,y,1,T001,說明,逗號"))) {
            Files.write(dir.resolve("events.csv"), lines);
            EventManager manager = open();
            assertEquals("有表演,也有抽獎", manager.findEvent("E001").getDescription());
            assertFalse(manager.findEvent("E001").isCancelled());
            login(manager, "T001");
            LocalDateTime start = Fixtures.now().plusDays(1);
            manager.createEvent("新活動", "禮堂", "", start, start.plusHours(1), 1);
            List<String> saved = read("events.csv");
            assertEquals(List.of(EVENTS_HEADER, PARTY), saved.subList(0, 2));
            assertEquals("E002,壞掉,禮堂,x,y,1,T001,false,說明,逗號", saved.get(3));
        }
    }

    @Test
    void 取消的活動和變更通知重新開啟後都還在() throws Exception {
        write("events.csv", EVENTS_HEADER, PARTY);
        write("registrations.csv", REGISTRATIONS_HEADER, "E001,S001");
        EventManager manager = open();
        login(manager, "T001");
        manager.cancelEvent(manager.findEvent("E001"));

        EventManager reopened = open();
        assertEquals(List.of(), warnings);
        assertEquals(EventStatus.CANCELLED, reopened.findEvent("E001").getStatus());
        assertEquals(1, reopened.findEvent("E001").getParticipants().size());
        login(reopened, "S001");
        assertTrue(reopened.listMyNotices().get(0).contains("已取消"));
        reopened.clearMyNotices();
        assertEquals(List.of("studentId,eventId,message"), read("notices.csv"));
    }

    private static OfficialActivity official(long id, String title, LocalDateTime start, LocalDateTime end) {
        return new OfficialActivity(id, title, start, end, "活動中心, 2F", "學務處", "講座", RegistrationState.OPEN,
                3, 30, "", OfficialActivity.detailsOf(id));
    }

    @Test
    void 官網報名紀錄重新開啟後還在_標題的逗號不變_每位學生分開() throws Exception {
        LocalDateTime start = Fixtures.now().plusDays(2);
        EventManager manager = open();
        login(manager, "S001");
        assertTrue(manager.recordOfficialRegistration(official(101, "講座,第二場", start, start.plusHours(2))));
        assertFalse(manager.recordOfficialRegistration(official(101, "講座,第二場", start, start.plusHours(2))));
        assertTrue(manager.recordOfficialRegistration(official(102, "不知道何時結束", start.plusDays(1), null)));

        EventManager reopened = open();
        assertEquals(List.of(), warnings);
        login(reopened, "S001");
        List<OfficialActivity> mine = reopened.listMyOfficialRegistrations();
        assertEquals(List.of("講座,第二場", "不知道何時結束"), mine.stream().map(OfficialActivity::title).toList());
        assertEquals("活動中心， 2F", mine.get(0).location());
        assertEquals(start.plusHours(2), mine.get(0).endTime());
        assertNull(mine.get(1).endTime());
        assertTrue(reopened.removeOfficialRegistration(102));
        assertFalse(reopened.removeOfficialRegistration(102));
        login(reopened, "S002");
        assertEquals(List.of(), reopened.listMyOfficialRegistrations());
    }

    @Test
    void 錯誤的官網報名紀錄不載入_但會提示並保留() throws Exception {
        String header = "studentId,activityId,startTime,endTime,location,organizer,title";
        String good = "S001,101,2030-01-01T10:00,2030-01-01T12:00,禮堂,學務處,講座";
        write("official.csv", header, "S999,101,2030-01-01T10:00,,禮堂,學務處,講座",
                "S001,abc,2030-01-01T10:00,,禮堂,學務處,講座", good, good);
        EventManager manager = open();
        assertEquals(3, warnings.size());
        manager.save();
        assertEquals(List.of(header, good, "S999,101,2030-01-01T10:00,,禮堂,學務處,講座",
                "S001,abc,2030-01-01T10:00,,禮堂,學務處,講座"), read("official.csv"));
    }

    @Test
    void 帳號檔被外部修改後_註冊會拒絕而且不蓋掉() throws Exception {
        EventManager manager = open();
        List<String> lines = new ArrayList<>(Fixtures.USERS);
        lines.add("S003,新同學,STUDENT,,");
        Files.write(dir.resolve("users.csv"), lines);
        assertThrows(IOException.class, () ->
                manager.registerStudent("S004", "林小美", "new-password", "new-password"));
        assertNull(manager.findUser("S004"));
        assertEquals(lines, read("users.csv"));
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
