package campus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import campus.model.Event;
import campus.model.Organizer;
import campus.model.RegisterResult;
import campus.model.Student;
import campus.official.OfficialActivity;
import campus.official.RegistrationState;
import campus.storage.FileManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class EventManagerTest {

    @TempDir
    Path dir;

    private long nanoTime = Long.MAX_VALUE - 5; // 刻意接近溢位，System.nanoTime() 允許溢位
    private EventManager manager;
    private Organizer host;
    private Organizer otherHost;

    @BeforeEach
    void setUp() throws Exception {
        Fixtures.writeUsers(dir);
        manager = new EventManager(new FileManager(dir), () -> nanoTime);
        assertEquals(List.of(), manager.load());
        host = (Organizer) manager.findUser("T001");
        otherHost = (Organizer) manager.findUser("T002");
    }

    private Event add(Event event) {
        manager.addEvent(event);
        return event;
    }

    private void login(String id) {
        manager.logout();
        assertEquals(LoginResult.SUCCESS, manager.login(id, Fixtures.PASSWORD));
    }

    // ---- 登入 ----

    @Test
    void 編號前後空白不影響登入_登出會清除身分() {
        assertNull(manager.getCurrentUser());
        assertEquals(LoginResult.SUCCESS, manager.login("  S001 \t", Fixtures.PASSWORD));
        assertEquals("S001", manager.getCurrentUser().getId());
        manager.logout();
        assertNull(manager.getCurrentUser());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void 空白編號會被擋下(String id) {
        assertEquals(LoginResult.BLANK_ID, manager.login(id, Fixtures.PASSWORD));
        assertNull(manager.getCurrentUser());
    }

    @Test
    void 錯誤帳號和錯誤密碼的結果與訊息相同() {
        LoginResult wrongId = manager.login("S999", Fixtures.PASSWORD);
        LoginResult wrongPassword = manager.login("S001", "wrong");
        assertEquals(LoginResult.INVALID, wrongId);
        assertEquals(LoginResult.INVALID, wrongPassword);
        assertEquals("帳號或密碼錯誤", wrongId.getMessage());
        assertNull(manager.getCurrentUser());
    }

    @Test
    void 密碼不去除空白_也不接受null() {
        assertEquals(LoginResult.INVALID, manager.login("S001", " " + Fixtures.PASSWORD));
        assertEquals(LoginResult.INVALID, manager.login("S001", null));
    }

    @Test
    void 沒有設定密碼的帳號不能登入() {
        manager.addUser(new Student("S003", "林小美", "", ""));
        assertEquals(LoginResult.INVALID, manager.login("S003", ""));
        assertNull(manager.getCurrentUser());
    }

    @Test
    void 連續錯五次會鎖三十秒_時間到可再登入() {
        for (int i = 0; i < 4; i++) {
            assertEquals(LoginResult.INVALID, manager.login("S001", "wrong"));
        }
        assertEquals(LoginResult.LOCKED, manager.login("S001", "wrong"));
        assertEquals(LoginResult.LOCKED, manager.login("S001", Fixtures.PASSWORD));
        assertEquals(LoginResult.SUCCESS, manager.login("S002", Fixtures.PASSWORD));
        manager.logout();

        nanoTime += Duration.ofSeconds(30).toNanos() - 1;
        assertEquals(LoginResult.LOCKED, manager.login("S001", Fixtures.PASSWORD));
        nanoTime += 1;
        assertEquals(LoginResult.INVALID, manager.login("S001", "wrong"));
        assertEquals(LoginResult.SUCCESS, manager.login("S001", Fixtures.PASSWORD));
    }

    @Test
    void 登入成功後錯誤次數歸零() {
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 4; i++) {
                assertEquals(LoginResult.INVALID, manager.login("S001", "wrong"));
            }
            assertEquals(LoginResult.SUCCESS, manager.login("S001", Fixtures.PASSWORD));
        }
    }

    @Test
    void 不存在的帳號也會鎖定_避免被用來分辨帳號是否存在() {
        for (int i = 0; i < 4; i++) {
            manager.login("S999", "wrong");
        }
        assertEquals(LoginResult.LOCKED, manager.login("S999", "wrong"));
    }

    // ---- 瀏覽與搜尋 ----

    @Test
    void 活動由近到遠排列_不含已結束但包含進行中() {
        LocalDateTime base = Fixtures.now();
        Event far = add(host.restoreEvent("E001", "遠", "A", "", base.plusDays(9), base.plusDays(10), 1));
        Event near = add(otherHost.restoreEvent("E002", "近", "A", "", base.plusDays(1), base.plusDays(2), 1));
        add(Fixtures.ended(host, "E003", 1));
        Event ongoing = add(Fixtures.ongoing(host, "E004", 1));
        assertEquals(List.of(ongoing, near, far), manager.listUpcoming());
    }

    @Test
    void 可用標題_地點_說明_主辦者搜尋_不分大小寫() {
        LocalDateTime start = Fixtures.now().plusDays(1);
        Event java = add(host.restoreEvent("E001", "Java 工作坊", "電腦教室", "請自備筆電",
                start, start.plusHours(1), 1));
        Event party = add(otherHost.restoreEvent("E002", "迎新", "禮堂", "", start, start.plusHours(1), 1));
        assertEquals(List.of(java), manager.search(" java "));
        assertEquals(List.of(java), manager.search("電腦"));
        assertEquals(List.of(java), manager.search("筆電"));
        assertEquals(List.of(party), manager.search("資工系"));
        assertEquals(List.of(), manager.search("找不到"));
        assertEquals(List.of(java, party), manager.search("  "));
        assertEquals(List.of(java, party), manager.search(null));
    }

    @Test
    void 搜尋可以再限制日期範圍() {
        LocalDateTime noon = Fixtures.now().toLocalDate().plusDays(3).atTime(12, 0);
        LocalDate day = noon.toLocalDate();
        Event java = add(host.restoreEvent("E001", "Java 工作坊", "A", "", noon, noon.plusHours(1), 1));
        Event party = add(host.restoreEvent("E002", "迎新", "B", "", noon.plusDays(1), noon.plusDays(2), 1));
        assertEquals(List.of(java), manager.search("", day, day));
        assertEquals(List.of(party), manager.search("", day.plusDays(2), day.plusDays(2)));
        assertEquals(List.of(java, party), manager.search("", day, day.plusDays(1)));
        assertEquals(List.of(party), manager.search("迎新", day, day.plusDays(1)));
        assertEquals(List.of(), manager.search("迎新", day, day));
    }

    // ---- 報名 ----

    @Test
    void 報名紀錄包含已結束的活動_取消後消失() throws Exception {
        Event ended = add(Fixtures.ended(host, "E001", 1));
        Event event = add(Fixtures.upcoming(host, "E002", 1));
        ((Student) manager.findUser("S001")).restoreRegistration(ended);
        login("S001");
        assertEquals(RegisterResult.SUCCESS, manager.register(event));
        assertEquals(List.of(event, ended), manager.listMyRegistrations());
        assertTrue(manager.cancel(event));
        assertFalse(manager.cancel(event));
        assertEquals(List.of(ended), manager.listMyRegistrations());
    }

    @Test
    void 換人登入看不到上一位的報名紀錄() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        login("S001");
        manager.register(event);
        login("S002");
        assertEquals(List.of(), manager.listMyRegistrations());
        assertFalse(manager.cancel(event));
        assertEquals(1, event.getParticipants().size());
    }

    @Test
    void 主辦者和未登入者不能報名或取消() {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        assertThrows(SecurityException.class, () -> manager.register(event));
        login("T001");
        assertThrows(SecurityException.class, () -> manager.register(event));
        assertThrows(SecurityException.class, () -> manager.cancel(event));
        assertThrows(SecurityException.class, () -> manager.listMyRegistrations());
        assertTrue(event.getParticipants().isEmpty());
    }

    // ---- 活動管理 ----

    @Test
    void 主辦者能建立並編輯自己的活動() throws Exception {
        login("T001");
        LocalDateTime start = Fixtures.now().plusDays(1);
        Event event = manager.createEvent("迎新", "禮堂", "", start, start.plusHours(1), 10);
        assertEquals("E001", event.getId());
        assertSame(host, event.getOrganizer());
        assertEquals(List.of(event), manager.listMyEvents());
        manager.editEvent(event, "迎新晚會", "禮堂", "", start, start.plusHours(1), 20);
        assertEquals("迎新晚會", manager.findEvent("E001").getTitle());
    }

    @Test
    void 新編號用最大編號加一_不是數量加一() throws Exception {
        add(Fixtures.upcoming(host, "E007", 1));
        add(Fixtures.upcoming(host, "自訂編號", 1));
        login("T001");
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertEquals("E008", manager.createEvent("迎新", "禮堂", "", start, start.plusHours(1), 1).getId());
    }

    @Test
    void 編號超過三位數仍持續遞增() throws Exception {
        add(Fixtures.upcoming(host, "E999", 1));
        login("T001");
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertEquals("E1000", manager.createEvent("迎新", "禮堂", "", start, start.plusHours(1), 1).getId());
        assertEquals("E1001", manager.createEvent("迎新", "禮堂", "", start, start.plusHours(1), 1).getId());
    }

    @Test
    void 學生和未登入者直接呼叫也不能建立活動() {
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertThrows(SecurityException.class, () ->
                manager.createEvent("迎新", "禮堂", "", start, start.plusHours(1), 1));
        login("S001");
        assertThrows(SecurityException.class, () ->
                manager.createEvent("迎新", "禮堂", "", start, start.plusHours(1), 1));
        assertThrows(SecurityException.class, () -> manager.listMyEvents());
        assertTrue(manager.getEvents().isEmpty());
    }

    @Test
    void 只有該活動的主辦者能編輯_看名單和匯出() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        ((Student) manager.findUser("S001")).restoreRegistration(event);
        for (String id : List.of("T002", "S001")) {
            login(id);
            assertThrows(SecurityException.class, () -> manager.listParticipants(event));
            assertThrows(SecurityException.class, () -> manager.exportParticipants(event, dir.resolve("x.csv")));
            assertThrows(SecurityException.class, () -> manager.editEvent(event, "x", "y", "",
                    event.getStartTime(), event.getEndTime(), 5));
        }
        assertFalse(Files.exists(dir.resolve("x.csv")));
        login("T001");
        assertEquals(1, manager.listParticipants(event).size());
    }

    @Test
    void 編號重複不能加入() {
        add(Fixtures.upcoming(host, "E001", 5));
        assertThrows(IllegalArgumentException.class, () -> manager.addEvent(Fixtures.upcoming(host, "E001", 5)));
        assertThrows(IllegalArgumentException.class, () -> manager.addUser(Fixtures.student("S001")));
    }

    // ---- 帳號 ----

    @ParameterizedTest
    @ValueSource(strings = {"s001", "Ｓ００１", " s001 "})
    void 登入編號不分大小寫和全形半形(String id) {
        assertEquals(LoginResult.SUCCESS, manager.login(id, Fixtures.PASSWORD));
        assertEquals("S001", manager.getCurrentUser().getId());
    }

    @Test
    void 換大小寫不能避開登入鎖定() {
        for (String id : List.of("S001", "s001", "Ｓ001", "S001")) {
            assertEquals(LoginResult.INVALID, manager.login(id, "wrong"));
        }
        assertEquals(LoginResult.LOCKED, manager.login("s001", "wrong"));
        assertEquals(LoginResult.LOCKED, manager.login("S001", Fixtures.PASSWORD));
    }

    @Test
    void 學生註冊後可以登入_學號統一成大寫() throws Exception {
        assertEquals("B11223344", manager.registerStudent(" b11223344 ", "林小美", "new-password", "new-password").getId());
        assertEquals(LoginResult.SUCCESS, manager.login("b11223344", "new-password"));
        assertEquals("STUDENT", manager.getCurrentUser().getRole());
        assertFalse(Files.readString(dir.resolve("users.csv")).contains("new-password"));
    }

    @Test
    void 註冊資料不合法時拒絕_而且不改檔案() throws Exception {
        String before = Files.readString(dir.resolve("users.csv"));
        for (String[] input : new String[][] {
                {"", "林小美", "new-password", "new-password"}, {null, "林小美", "new-password", "new-password"},
                {"A,1234", "林小美", "new-password", "new-password"}, {"S01", "林小美", "new-password", "new-password"},
                {"s001", "冒名者", "new-password", "new-password"}, {"S003", " ", "new-password", "new-password"},
                {"S003", "林,小美", "new-password", "new-password"}, {"S003", "名".repeat(31), "new-password", "new-password"},
                {"S003", "林小美", "short12", "short12"}, {"S003", "林小美", "new-password", "New-password"}}) {
            assertThrows(IllegalArgumentException.class, () ->
                    manager.registerStudent(input[0], input[1], input[2], input[3]), input[0] + "|" + input[1]);
        }
        assertEquals(4, manager.getUsers().size());
        assertEquals(before, Files.readString(dir.resolve("users.csv")));
    }

    @Test
    void 改密碼要先輸入目前的密碼_改完舊密碼失效() throws Exception {
        assertThrows(SecurityException.class, () -> manager.changePassword("x", "new-password", "new-password"));
        login("T001");
        assertThrows(IllegalArgumentException.class, () -> manager.changePassword("wrong", "new-password", "new-password"));
        assertThrows(IllegalArgumentException.class, () -> manager.changePassword(Fixtures.PASSWORD, "short12", "short12"));
        manager.changePassword(Fixtures.PASSWORD, "new-password", "new-password");
        manager.logout();
        assertEquals(LoginResult.INVALID, manager.login("T001", Fixtures.PASSWORD));

        EventManager reopened = new EventManager(new FileManager(dir));
        reopened.load();
        assertEquals(LoginResult.SUCCESS, reopened.login("T001", "new-password"));
        assertEquals(LoginResult.SUCCESS, reopened.login("T002", Fixtures.PASSWORD));
    }

    @Test
    void 註冊和改密碼存檔失敗時會復原() throws Exception {
        login("S001");
        Files.createDirectories(dir.resolve("users.csv.tmp/occupied"));
        assertThrows(IOException.class, () -> manager.changePassword(Fixtures.PASSWORD, "new-password", "new-password"));
        assertThrows(IOException.class, () -> manager.registerStudent("S003", "林小美", "new-password", "new-password"));
        assertNull(manager.findUser("S003"));
        login("S001");
    }

    // ---- 取消活動、重疊、通知與排序 ----

    @Test
    void 取消活動後不能報名和編輯_學生列表看不到_名單保留() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        ((Student) manager.findUser("S001")).restoreRegistration(event);
        login("T002");
        assertThrows(SecurityException.class, () -> manager.cancelEvent(event));
        login("S002");
        assertThrows(SecurityException.class, () -> manager.cancelEvent(event));
        login("T001");
        manager.cancelEvent(event);
        assertThrows(IllegalArgumentException.class, () -> manager.cancelEvent(event));
        assertThrows(IllegalArgumentException.class, () -> manager.editEvent(event, "x", "y", "",
                event.getStartTime(), event.getEndTime(), 5));
        assertEquals(List.of(event), manager.listMyEvents());
        assertEquals(1, manager.listParticipants(event).size());
        assertEquals(List.of(), manager.search(""));
        login("S002");
        assertEquals(RegisterResult.CANCELLED, manager.register(event));
        login("S001");
        assertEquals(List.of(event), manager.listMyRegistrations());
        assertEquals(1, manager.listMyNotices().size());
        assertFalse(manager.cancel(event));
        assertEquals(1, manager.listMyNotices().size());
        assertEquals(List.of(event), manager.listMyRegistrations());
        login("T001");
        assertEquals(1, manager.listParticipants(event).size());
    }

    @Test
    void 已開始或結束的活動不能取消() {
        login("T001");
        for (Event event : List.of(add(Fixtures.ongoing(host, "E001", 5)), add(Fixtures.ended(host, "E002", 5)))) {
            assertThrows(IllegalArgumentException.class, () -> manager.cancelEvent(event));
            assertFalse(event.isCancelled());
        }
    }

    @Test
    void 找出時間重疊的報名_首尾相接和已取消的不算() throws Exception {
        Event first = add(Fixtures.upcoming(host, "E001", 5));
        LocalDateTime start = first.getStartTime();
        Event overlapping = add(otherHost.restoreEvent("E002", "重疊", "禮堂", "", start.plusHours(1), start.plusHours(3), 5));
        Event following = add(otherHost.restoreEvent("E003", "接續", "禮堂", "", start.plusHours(2), start.plusHours(4), 5));
        login("S001");
        assertEquals(List.of(), manager.listConflicts(overlapping));
        manager.register(first);
        assertEquals(List.of(first), manager.listConflicts(overlapping));
        assertEquals(List.of(), manager.listConflicts(following));
        assertEquals(List.of(), manager.listConflicts(first));
        login("T001");
        manager.cancelEvent(first);
        login("S001");
        assertEquals(List.of(), manager.listConflicts(overlapping));
    }

    @Test
    void 改時間或地點會通知已報名的學生_只留最新一則() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        ((Student) manager.findUser("S001")).restoreRegistration(event);
        LocalDateTime start = event.getStartTime();
        login("T001");
        manager.editEvent(event, "新標題", event.getLocation(), "新說明", start, event.getEndTime(), 9);
        assertEquals(Map.of(), manager.getNotices());
        manager.editEvent(event, "新標題", "體育館", "", start, event.getEndTime(), 9);
        manager.editEvent(event, "新標題", "操場", "", start.plusHours(1), start.plusHours(5), 9);
        login("S002");
        assertEquals(List.of(), manager.listMyNotices());
        login("S001");
        assertEquals(1, manager.listMyNotices().size());
        assertTrue(manager.listMyNotices().get(0).contains("操場"));
        manager.clearMyNotices();
        assertEquals(List.of(), manager.listMyNotices());
    }

    @Test
    void 取消報名後不再收到那個活動的通知() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        ((Student) manager.findUser("S001")).restoreRegistration(event);
        login("T001");
        manager.editEvent(event, "x", "體育館", "", event.getStartTime(), event.getEndTime(), 5);
        login("S001");
        assertTrue(manager.cancel(event));
        assertEquals(List.of(), manager.listMyNotices());
    }

    @Test
    void 通知存檔失敗時_活動內容和檔案都復原() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        ((Student) manager.findUser("S001")).restoreRegistration(event);
        manager.save();
        String before = Files.readString(dir.resolve("events.csv"));
        login("T001");
        breakStorage("notices.csv");
        assertThrows(IOException.class, () -> manager.cancelEvent(event));
        assertFalse(event.isCancelled());
        assertEquals(Map.of(), manager.getNotices());
        assertEquals(before, Files.readString(dir.resolve("events.csv")));
    }

    @Test
    void 自己的列表把結束和取消的排後面_最近的在前() throws Exception {
        LocalDateTime now = Fixtures.now();
        Event old = add(host.restoreEvent("E001", "很久以前", "禮堂", "", now.minusDays(9), now.minusDays(8), 5));
        Event recent = add(Fixtures.ended(host, "E002", 5));
        Event later = add(host.restoreEvent("E003", "較晚", "禮堂", "", now.plusDays(5), now.plusDays(6), 5));
        Event next = add(Fixtures.upcoming(host, "E004", 5));
        Event cancelled = add(host.restoreCancelledEvent("E005", "取消", "禮堂", "", now.plusDays(2), now.plusDays(3), 5));
        for (Event event : List.of(old, recent, later, next, cancelled)) {
            ((Student) manager.findUser("S001")).restoreRegistration(event);
        }
        List<Event> expected = List.of(next, later, cancelled, recent, old);
        login("T001");
        assertEquals(expected, manager.listMyEvents());
        login("S001");
        assertEquals(expected, manager.listMyRegistrations());
    }

    @Test
    void 找出相同的活動_不含自己和已取消的() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        LocalDateTime start = event.getStartTime();
        login("T001");
        assertTrue(manager.hasSameEvent(" 活動E001 ", "活動中心", start, null));
        assertFalse(manager.hasSameEvent("活動E001", "活動中心", start, event));
        assertFalse(manager.hasSameEvent("活動E001", "活動中心", start.plusDays(7), null));
        assertFalse(manager.hasSameEvent("活動E001", "禮堂", start, null));
        manager.cancelEvent(event);
        assertFalse(manager.hasSameEvent("活動E001", "活動中心", start, null));
    }

    @Test
    void 標題_地點_說明太長時拒絕() throws Exception {
        login("T001");
        LocalDateTime start = Fixtures.now().plusDays(1);
        LocalDateTime end = start.plusHours(1);
        Event event = manager.createEvent("🎉".repeat(60), "地".repeat(60), "說".repeat(500), start, end, 1);
        for (String[] input : new String[][] {{"題".repeat(61), "地", ""}, {"題", "地".repeat(61), ""},
                {"題", "地", "說".repeat(501)}}) {
            assertThrows(IllegalArgumentException.class, () ->
                    manager.createEvent(input[0], input[1], input[2], start, end, 1));
            assertThrows(IllegalArgumentException.class, () ->
                    manager.editEvent(event, input[0], input[1], input[2], start, end, 1));
        }
        assertEquals(1, manager.getEvents().size());
    }

    // ---- 存檔失敗 ----

    /** 把存檔位置換成資料夾，讓取代檔案的步驟失敗。 */
    private void breakStorage(String file) throws IOException {
        Path target = dir.resolve(file);
        Files.deleteIfExists(target);
        Files.createDirectories(target.resolve("occupied"));
    }

    private static OfficialActivity official(RegistrationState state, LocalDateTime start, LocalDateTime end) {
        return new OfficialActivity(101, "官方講座", start, end, "禮堂", "學務處", "", state, -1, 0, "",
                OfficialActivity.detailsOf(101));
    }

    @Test
    void 官網報名存檔失敗時會復原_只有學生能記錄() throws Exception {
        LocalDateTime start = Fixtures.now().plusDays(1);
        OfficialActivity activity = official(RegistrationState.OPEN, start, start.plusHours(1));
        assertThrows(SecurityException.class, () -> manager.recordOfficialRegistration(activity));
        login("T001");
        assertThrows(SecurityException.class, () -> manager.recordOfficialRegistration(activity));
        login("S001");
        breakStorage("official.csv");
        assertThrows(IOException.class, () -> manager.recordOfficialRegistration(activity));
        assertEquals(List.of(), manager.listMyOfficialRegistrations());
    }

    @Test
    void 報名本系統活動時_會找出時間重疊的官網報名() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        login("S001");
        manager.recordOfficialRegistration(official(RegistrationState.OPEN,
                event.getStartTime().minusHours(1), event.getStartTime().plusMinutes(1)));
        assertEquals(1, manager.listOfficialConflicts(event).size());
        manager.removeOfficialRegistration(101);
        manager.recordOfficialRegistration(official(RegistrationState.OPEN,
                event.getStartTime().minusHours(1), event.getStartTime()));
        assertEquals(List.of(), manager.listOfficialConflicts(event));
    }

    @Test
    void 報名連結依狀態決定_需登入的先到學校登入頁() {
        LocalDateTime now = Fixtures.now();
        String site = "https://webapp.yuntech.edu.tw/Activities/";
        assertEquals(site + "ActivityUsers/Create?activityID=101#register",
                official(RegistrationState.OPEN, now, null).registrationLink().toString());
        assertEquals(site + "Home/Login?redirectUrl=%2FActivities%2FActivityUsers%2FCreate%3FactivityID%3D101%23register",
                official(RegistrationState.INTERNAL, now, null).registrationLink().toString());
        assertEquals(site + "Activities/Details?activityID=101",
                official(RegistrationState.FULL, now, null).registrationLink().toString());
    }

    @Test
    void 報名存檔失敗時會復原() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        login("S001");
        breakStorage("registrations.csv");
        assertThrows(IOException.class, () -> manager.register(event));
        assertTrue(event.getParticipants().isEmpty());
        assertTrue(manager.listMyRegistrations().isEmpty());
    }

    @Test
    void 取消存檔失敗時會復原到原本的順位() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        Student first = (Student) manager.findUser("S001");
        Student second = (Student) manager.findUser("S002");
        first.restoreRegistration(event);
        second.restoreRegistration(event);
        login("S001");
        breakStorage("registrations.csv");
        assertThrows(IOException.class, () -> manager.cancel(event));
        assertEquals(List.of(first, second), event.getParticipants());
        assertEquals(List.of(event), manager.listMyRegistrations());
    }

    @Test
    void 建立和編輯存檔失敗時會復原() throws Exception {
        Event event = add(Fixtures.upcoming(host, "E001", 5));
        login("T001");
        breakStorage("events.csv");
        LocalDateTime start = Fixtures.now().plusDays(3);
        assertThrows(IOException.class, () ->
                manager.createEvent("迎新", "禮堂", "", start, start.plusHours(1), 1));
        assertEquals(List.of(event), manager.listMyEvents());
        assertEquals(1, manager.getEvents().size());

        LocalDateTime originalStart = event.getStartTime();
        assertThrows(IOException.class, () ->
                manager.editEvent(event, "新標題", "新地點", "新說明", start, start.plusHours(1), 9));
        assertEquals("活動E001", event.getTitle());
        assertEquals("活動中心", event.getLocation());
        assertEquals("", event.getDescription());
        assertEquals(originalStart, event.getStartTime());
        assertEquals(originalStart.plusHours(2), event.getEndTime());
        assertEquals(5, event.getCapacity());
    }
}
