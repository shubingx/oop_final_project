package campus.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import campus.model.Event;
import campus.model.EventStatus;
import campus.model.RegisterResult;
import campus.server.TestServer;
import campus.service.LoginResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 多個桌面程式連到同一台伺服器時的行為。 */
class OnlineServiceTest {

    @TempDir
    Path dir;

    private TestServer server;

    @BeforeEach
    void setUp() throws Exception {
        TestServer.writeSampleData(dir);
        server = new TestServer(dir);
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private static Event find(OnlineService service, String title) {
        return service.getEvents().stream().filter(event -> event.getTitle().equals(title)).findFirst().orElseThrow();
    }

    @Test
    void 主辦者建立活動_學生更新後看得到並報名_名單同步() throws Exception {
        OnlineService organizer = server.login("T001");
        OnlineService student = server.login("S001");
        LocalDateTime start = Fixtures.now().plusDays(4);
        Event created = organizer.createEvent("吉他之夜", "禮堂", "自由點歌,不限曲風", start, start.plusHours(2), 20);
        assertEquals("E005", created.getId());

        student.sync();
        Event seen = find(student, "吉他之夜");
        assertEquals("學生會", seen.getOrganizer().getName());
        assertEquals("自由點歌,不限曲風", seen.getDescription());
        assertEquals(RegisterResult.SUCCESS, student.register(seen));
        assertEquals(RegisterResult.ALREADY_REGISTERED, student.register(seen));
        assertTrue(student.listMyRegistrations().stream().anyMatch(event -> event.getId().equals("E005")));

        organizer.sync();
        assertEquals(List.of("王小明"), organizer.listParticipants(find(organizer, "吉他之夜")).stream()
                .map(person -> person.getName()).toList());
        assertTrue(student.cancel(seen));
        assertFalse(student.cancel(seen));
        organizer.sync();
        assertEquals(0, find(organizer, "吉他之夜").getParticipantCount());
    }

    @Test
    void 學生看得到人數和額滿_但看不到是誰() throws Exception {
        OnlineService student = server.login("S001");
        Event full = find(student, "小型講座");
        assertEquals(1, full.getParticipantCount());
        assertEquals(List.of(), full.getParticipants());
        assertEquals(EventStatus.FULL, full.getStatus());
        assertEquals(RegisterResult.FULL, student.register(full));
        assertThrows(SecurityException.class, () -> student.listParticipants(full));
        assertEquals(List.of("進行中展覽", "結束的比賽"),
                student.listMyRegistrations().stream().map(Event::getTitle).toList());
    }

    @Test
    void 登入失敗_鎖定和空白編號的結果和單機相同() throws Exception {
        OnlineService service = server.service();
        assertEquals(LoginResult.BLANK_ID, service.login(" ", "x"));
        for (int i = 0; i < 4; i++) {
            assertEquals(LoginResult.INVALID, service.login("S001", "wrong"));
        }
        assertEquals(LoginResult.LOCKED, service.login("S001", "wrong"));
        assertEquals(LoginResult.LOCKED, service.login("S001", Fixtures.PASSWORD));
        assertNull(service.getCurrentUser());
        assertEquals(LoginResult.SUCCESS, service.login(" ｓ002 ", Fixtures.PASSWORD));
        assertEquals("陳小華", service.getCurrentUser().getName());
    }

    @Test
    void 註冊後在另一台電腦登入_重複的學號會被拒絕() throws Exception {
        assertEquals("B999", server.service().registerStudent("b999", "新同學", "password1", "password1").getId());
        assertEquals(LoginResult.SUCCESS, server.service().login("B999", "password1"));
        String message = assertThrows(IllegalArgumentException.class,
                () -> server.service().registerStudent("B999", "別人", "password2", "password2")).getMessage();
        assertTrue(message.contains("已經註冊過"), message);
    }

    @Test
    void 兩台電腦編輯同一個活動_後送出的不會蓋掉前面的() throws Exception {
        OnlineService first = server.login("T001");
        OnlineService second = server.login("T001");
        Event a = find(first, "迎新晚會");
        Event b = find(second, "迎新晚會");
        first.editEvent(a, "迎新晚會", "體育館", "改地點", a.getStartTime(), a.getEndTime(), 100);
        String message = assertThrows(IllegalArgumentException.class, () -> second.editEvent(b, "迎新舞會",
                b.getLocation(), b.getDescription(), b.getStartTime(), b.getEndTime(), 100)).getMessage();
        assertTrue(message.contains("另一台電腦"), message);
        second.sync();
        Event latest = find(second, "迎新晚會");
        assertEquals("體育館", latest.getLocation());
        second.editEvent(latest, "迎新舞會", latest.getLocation(), latest.getDescription(),
                latest.getStartTime(), latest.getEndTime(), 100);
        assertEquals("體育館", find(second, "迎新舞會").getLocation());
    }

    @Test
    void 活動變更會通知登入中的學生_看過才清除_之後的新通知留著() throws Exception {
        OnlineService student = server.login("S002");
        OnlineService organizer = server.login("T001");
        organizer.cancelEvent(find(organizer, "小型講座"));
        student.sync();
        List<String> seen = student.listMyNotices();
        assertEquals(1, seen.size());
        organizer.cancelEvent(find(organizer, "迎新晚會"));
        student.clearMyNotices(seen);
        assertEquals(1, student.listMyNotices().size());
        assertTrue(student.listMyNotices().get(0).contains("迎新晚會"));
    }

    @Test
    void 伺服器中斷時保留畫面資料_恢復後要重新登入_資料都在() throws Exception {
        OnlineService student = server.login("S001");
        int port = server.address().port();
        assertEquals(RegisterResult.SUCCESS, student.register(find(student, "迎新晚會")));
        server.stop();
        ConnectionException error = assertThrows(ConnectionException.class, student::sync);
        assertTrue(error.getMessage().contains("連不到伺服器"), error.getMessage());
        assertFalse(student.isConnected());
        assertTrue(student.getStatus().startsWith("連線中斷"), student.getStatus());
        assertEquals(3, student.listMyRegistrations().size());
        assertThrows(ConnectionException.class, () -> student.cancel(find(student, "迎新晚會")));

        server.startAgain(port);
        assertThrows(SessionExpiredException.class, student::sync);
        assertTrue(student.isConnected());
        student.logout();
        assertEquals(LoginResult.SUCCESS, student.login("S001", Fixtures.PASSWORD));
        assertEquals(3, student.listMyRegistrations().size());
    }

    @Test
    void 換了憑證的伺服器會被拒絕_不送出密碼() throws Exception {
        ServerConnection wrong = new ServerConnection(server.address(), "0".repeat(64));
        ConnectionException error = assertThrows(ConnectionException.class,
                () -> new OnlineService(wrong).login("S001", Fixtures.PASSWORD));
        assertTrue(error.getMessage().contains("識別碼"), error.getMessage());
        assertFalse(Files.readString(dir.resolve("server.log.0")).contains("登入：S001"));
        assertEquals(server.fingerprint(), ServerConnection.fetchFingerprint(server.address()));
    }

    @Test
    void 匯出時先取得最新名單() throws Exception {
        OnlineService organizer = server.login("T001");
        Event event = find(organizer, "迎新晚會");
        OnlineService student = server.login("S001");
        student.register(find(student, "迎新晚會"));
        Path target = dir.resolve("out.csv");
        organizer.exportParticipants(event, target);
        assertTrue(Files.readString(target).contains("S001,王小明"));
        assertThrows(SecurityException.class,
                () -> organizer.exportParticipants(find(organizer, "進行中展覽"), target));
    }

    @Test
    void 登出後看不到資料_也不能操作() throws Exception {
        OnlineService student = server.login("S001");
        Event event = find(student, "迎新晚會");
        student.logout();
        assertNull(student.getCurrentUser());
        assertTrue(student.getEvents().isEmpty());
        assertThrows(SecurityException.class, () -> student.register(event));
        student.sync();
        student.close();
    }

    @Test
    void 位址的寫法() {
        assertEquals("192.168.1.5", ServerAddress.parse(" 192.168.1.5 ").toString());
        assertEquals(8443, ServerAddress.parse("https://my-pc/").port());
        assertEquals("192.168.1.5:9000", ServerAddress.parse("１９２.168.1.5：9000").toString());
        ServerAddress online = ServerAddress.parse("https://Blue-Sky.trycloudflare.com/");
        assertEquals(443, online.port());
        assertTrue(online.isPublic());
        assertEquals(online, ServerAddress.parse(online.toString()));
        assertEquals("example.com:8443", ServerAddress.parse("example.com:8443").toString());
        for (String pinned : new String[] {"203.0.113.5", "203.0.113.5:443", "my-pc", "my-pc.local", "[::1]", "example.com:8443"}) {
            assertFalse(ServerAddress.parse(pinned).isPublic(), pinned);
        }
        assertEquals(8443, ServerAddress.parse("my-pc.local").port());
        for (String wrong : new String[] {"", null, "a b", "http://x", "host:abc", "host:0", "host:70000", "a/b", "u@h"}) {
            assertThrows(IllegalArgumentException.class, () -> ServerAddress.parse(wrong), wrong);
        }
    }

    @Test
    void 設定會記住_損壞時改用單機() throws Exception {
        Path folder = dir.resolve("settings");
        assertEquals(ConnectionSettings.LOCAL, ConnectionSettings.load(folder));
        ConnectionSettings saved = new ConnectionSettings(true, "192.168.1.5:9000", "AB".repeat(32));
        saved.save(folder);
        assertEquals(saved, ConnectionSettings.load(folder));
        ConnectionSettings online = new ConnectionSettings(true, "example.com", ServerConnection.PUBLIC_CERTIFICATE);
        online.save(folder);
        assertEquals(online, ConnectionSettings.load(folder));
        Files.writeString(folder.resolve("connection.properties"), "mode=online\naddress=a b\nfingerprint=" + "AB".repeat(32));
        assertEquals(ConnectionSettings.LOCAL, ConnectionSettings.load(folder));
        Files.writeString(folder.resolve("connection.properties"), "mode=online\naddress=ok\nfingerprint=1");
        assertEquals(ConnectionSettings.LOCAL, ConnectionSettings.load(folder));
    }

    @Test
    void 切換資料來源_單機的資料夾會讓出來() throws Exception {
        Path mine = dir.resolve("mine");
        Fixtures.writeUsers(mine);
        try (DataSource source = new DataSource(mine)) {
            source.open();
            assertFalse(source.getService().isOnline());
            assertThrows(DataSource.InUseException.class, () -> new DataSource(mine).open());
            source.useServer(server.address(), server.fingerprint());
            assertEquals(LoginResult.SUCCESS, source.getService().login("S001", Fixtures.PASSWORD));
            try (DataSource other = new DataSource(mine)) {
                other.open();
                assertThrows(DataSource.InUseException.class, source::useLocal);
                assertTrue(source.getService().isOnline());
            }
            source.useLocal();
            assertFalse(source.getService().isOnline());
            assertEquals(server.address().toString(), source.getSettings().address());
        }
        try (DataSource again = new DataSource(mine)) {
            again.loadSettings();
            assertFalse(again.getSettings().online());
        }
    }
}
