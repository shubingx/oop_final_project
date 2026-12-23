package campus.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import campus.client.RawClient;
import campus.model.Student;
import campus.protocol.Protocol;
import campus.protocol.Protocol.Credentials;
import campus.protocol.Protocol.EventDetails;
import campus.protocol.Protocol.EventEdit;
import campus.protocol.Protocol.LoginReply;
import campus.protocol.Protocol.NewStudent;
import campus.protocol.Protocol.Reply;
import campus.protocol.Protocol.Snapshot;
import campus.service.EventManager;
import campus.service.LoginResult;
import campus.storage.FileManager;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 直接送出 HTTPS 請求，確認伺服器自己會擋下不該做的事，不依賴桌面程式的檢查。 */
class CampusServerTest {

    @TempDir
    Path dir;

    private TestServer server;
    private RawClient client;

    @BeforeEach
    void setUp() throws Exception {
        TestServer.writeSampleData(dir);
        server = new TestServer(dir);
        client = new RawClient(server.address());
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private LoginReply login(String id) throws Exception {
        HttpResponse<String> response = client.send("POST", "/api/login", null, new Credentials(id, Fixtures.PASSWORD));
        return Protocol.fromJson(response.body(), LoginReply.class);
    }

    private static EventDetails details(String title, int capacity) {
        LocalDateTime start = Fixtures.now().plusDays(3);
        return new EventDetails(title, "禮堂", "", start, start.plusHours(1), capacity);
    }

    @Test
    void 學生收不到別人的學號_姓名和主辦者編號() throws Exception {
        LoginReply reply = login("S001");
        String json = Protocol.toJson(reply.snapshot());
        assertFalse(json.contains("S002") || json.contains("陳小華") || json.contains("T001"), json);
        assertFalse(json.contains("salt") || json.contains("passwordHash"), json);
        assertEquals(1, reply.snapshot().events().stream()
                .filter(event -> event.id().equals("E001")).findFirst().orElseThrow().participantCount());
    }

    @Test
    void 主辦者只收到自己活動的名單() throws Exception {
        for (Protocol.EventView event : login("T001").snapshot().events()) {
            assertEquals(!event.id().equals("E003"), event.mine());
            assertEquals(event.mine(), event.participants() != null, event.id());
        }
    }

    @Test
    void 沒有登入或憑證錯誤時全部拒絕() throws Exception {
        for (String token : new String[] {null, "", "abc", "S001"}) {
            assertEquals(401, client.send("GET", "/api/snapshot", token, null).statusCode());
            assertEquals(401, client.send("POST", "/api/events", token, details("假活動", 5)).statusCode());
            assertEquals(401, client.send("POST", "/api/events/E001/registration", token, null).statusCode());
        }
    }

    @Test
    void 學生不能建立_編輯或取消活動() throws Exception {
        String token = login("S001").token();
        assertEquals(403, client.send("POST", "/api/events", token, details("假活動", 5)).statusCode());
        assertEquals(403, client.send("PUT", "/api/events/E001", token,
                new EventEdit(details("a", 1), details("b", 1))).statusCode());
        assertEquals(403, client.send("POST", "/api/events/E001/cancel", token, null).statusCode());
    }

    @Test
    void 主辦者不能報名_也不能改別人的活動() throws Exception {
        String token = login("T001").token();
        assertEquals(403, client.send("POST", "/api/events/E001/registration", token, null).statusCode());
        assertEquals(403, client.send("POST", "/api/events/E003/cancel", token, null).statusCode());
        assertEquals(403, client.send("PUT", "/api/events/E003", token,
                new EventEdit(details("a", 1), details("b", 1))).statusCode());
        assertEquals(403, client.send("POST", "/api/notices/seen", token,
                new Protocol.SeenNotices(List.of())).statusCode());
    }

    @Test
    void 格式錯誤_太長或不存在的請求不會影響伺服器() throws Exception {
        String token = login("T001").token();
        assertEquals(400, client.sendText("POST", "/api/events", token, "{壞掉").statusCode());
        assertEquals(400, client.sendText("POST", "/api/events", token, "").statusCode());
        assertEquals(400, client.sendText("POST", "/api/events", token, "{}").statusCode());
        assertEquals(400, client.sendText("POST", "/api/events", token, "{\"startTime\":\"明天\"}").statusCode());
        assertEquals(400, client.sendText("PUT", "/api/events/E001", token, "{}").statusCode());
        assertEquals(400, client.send("POST", "/api/events/E999/cancel", token, null).statusCode());
        assertEquals(413, client.sendText("POST", "/api/events", token, "x".repeat(70_000)).statusCode());
        assertEquals(404, client.send("GET", "/api/none", token, null).statusCode());
        assertEquals(404, client.send("DELETE", "/api/events/E001", token, null).statusCode());
        assertEquals(404, client.send("GET", "/", null, null).statusCode());
        assertEquals(400, client.send("POST", "/api/events", token, details("含,逗號", 5)).statusCode());
        assertEquals(400, client.send("POST", "/api/events", token, details("換\n行", 5)).statusCode());
        assertEquals(400, client.sendText("POST", "/api/login", null, "[]").statusCode());
        assertEquals(200, client.send("GET", "/api/snapshot", token, null).statusCode());
        assertEquals(5, Files.readAllLines(dir.resolve("events.csv")).size());
    }

    @Test
    void 資料沒變時不重傳_變更後才傳新的() throws Exception {
        LoginReply student = login("S001");
        String path = "/api/snapshot?since=";
        assertEquals(204, client.send("GET", path + student.snapshot().revision(), student.token(), null).statusCode());
        client.send("POST", "/api/events", login("T001").token(), details("新活動", 5));
        HttpResponse<String> changed =
                client.send("GET", path + student.snapshot().revision(), student.token(), null);
        assertEquals(200, changed.statusCode());
        Snapshot snapshot = Protocol.fromJson(changed.body(), Snapshot.class);
        assertTrue(snapshot.events().stream().anyMatch(event -> event.details().title().equals("新活動")));
    }

    @Test
    void 登出後憑證立刻失效() throws Exception {
        String token = login("S001").token();
        assertEquals(204, client.send("POST", "/api/logout", token, null).statusCode());
        assertEquals(401, client.send("GET", "/api/snapshot", token, null).statusCode());
    }

    @Test
    void 改密碼後其他電腦要重新登入_自己不用() throws Exception {
        String here = login("S001").token();
        String elsewhere = login("S001").token();
        assertEquals(200, client.send("POST", "/api/password", here,
                new Protocol.PasswordChange(Fixtures.PASSWORD, "newpass88", "newpass88")).statusCode());
        assertEquals(200, client.send("GET", "/api/snapshot", here, null).statusCode());
        assertEquals(401, client.send("GET", "/api/snapshot", elsewhere, null).statusCode());
        assertEquals(LoginResult.INVALID, login("S001").result());
    }

    @Test
    void 四十人同時搶十個名額_剛好十人成功_重新載入後一致() throws Exception {
        String organizer = login("T001").token();
        String id = Protocol.fromJson(client.send("POST", "/api/events", organizer, details("搶票", 10)).body(),
                Reply.class).value();
        int people = 40;
        ExecutorService pool = Executors.newFixedThreadPool(people);
        try {
            List<Future<String>> logins = new ArrayList<>();
            for (int i = 0; i < people; i++) {
                String student = "U%03d".formatted(i);
                logins.add(pool.submit(() -> {
                    assertEquals(200, client.send("POST", "/api/students", null,
                            new NewStudent(student, "同學" + student, Fixtures.PASSWORD, Fixtures.PASSWORD)).statusCode());
                    return login(student).token();
                }));
            }
            List<String> tokens = new ArrayList<>();
            for (Future<String> login : logins) {
                tokens.add(login.get());
            }
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> results = new ArrayList<>();
            for (String token : tokens) {
                results.add(pool.submit(() -> {
                    go.await();
                    return Protocol.fromJson(client.send("POST", "/api/events/" + id + "/registration", token, null)
                            .body(), Reply.class).value();
                }));
            }
            go.countDown();
            int success = 0;
            for (Future<String> result : results) {
                String value = result.get();
                assertTrue(List.of("SUCCESS", "FULL").contains(value), value);
                success += value.equals("SUCCESS") ? 1 : 0;
            }
            assertEquals(10, success);
        } finally {
            pool.shutdownNow();
        }
        server.stop();
        EventManager reopened = new EventManager(new FileManager(dir));
        assertEquals(List.of(), reopened.load());
        assertEquals(10, reopened.findEvent(id).getParticipants().size());
        assertEquals(44, reopened.getUsers().size());
        server.startAgain(0);
    }

    @Test
    void 同一個學號同時註冊_只有一人成功() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                results.add(pool.submit(() -> client.send("POST", "/api/students", null,
                        new NewStudent("B1234", "同學", Fixtures.PASSWORD, Fixtures.PASSWORD)).statusCode()));
            }
            int success = 0;
            for (Future<Integer> result : results) {
                success += result.get() == 200 ? 1 : 0;
            }
            assertEquals(1, success);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 同時送出很多次錯誤密碼_也會被鎖定() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(12);
        try {
            List<Future<LoginResult>> results = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                results.add(pool.submit(() -> Protocol.fromJson(client.send("POST", "/api/login", null,
                        new Credentials("S001", "wrong")).body(), LoginReply.class).result()));
            }
            int invalid = 0;
            for (Future<LoginResult> result : results) {
                invalid += result.get() == LoginResult.INVALID ? 1 : 0;
            }
            assertEquals(4, invalid);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(LoginResult.LOCKED, login("S001").result());
        assertEquals(LoginResult.SUCCESS, login("S002").result());
    }

    @Test
    void 存檔失敗時告訴使用者沒有生效_資料不變() throws Exception {
        LoginReply student = login("S001");
        // 暫存檔的位置變成資料夾，存檔就會失敗。
        Path blocked = Files.createDirectory(dir.resolve("registrations.csv.tmp"));
        HttpResponse<String> response =
                client.send("POST", "/api/events/E001/registration", student.token(), null);
        assertEquals(500, response.statusCode());
        assertTrue(response.body().contains("沒有生效"), response.body());
        Files.delete(blocked);
        assertEquals("SUCCESS", Protocol.fromJson(client.send("POST", "/api/events/E001/registration",
                student.token(), null).body(), Reply.class).value());
    }

    @Test
    void 紀錄檔沒有密碼_也沒有登入失敗的編號() throws Exception {
        login("S001");
        client.send("POST", "/api/login", null, new Credentials("my-secret-password", "x"));
        String log = Files.readString(dir.resolve("server.log.0"));
        assertTrue(log.contains("登入：S001"), log);
        assertFalse(log.contains(Fixtures.PASSWORD) || log.contains("my-secret-password"), log);
    }

    @Test
    void 閒置三十分鐘失效_有使用就重新計時() {
        long[] now = {0};
        Sessions sessions = new Sessions(() -> now[0]);
        Student student = Fixtures.student("S001");
        String token = sessions.open(student);
        now[0] += Sessions.IDLE_NANOS - 1;
        assertEquals(student, sessions.find(token));
        now[0] += Sessions.IDLE_NANOS - 1;
        assertEquals(student, sessions.find(token));
        now[0] += Sessions.IDLE_NANOS;
        assertNull(sessions.find(token));
    }

    @Test
    void 啟動時顯示識別碼_並提醒公開的測試密碼() throws Exception {
        assertTrue(server.output().contains(Protocol.shortCode(server.fingerprint())), server.output());
        assertTrue(server.output().contains("測試帳號"), server.output());
        Path clean = dir.resolve("clean");
        try (TestServer empty = new TestServer(clean)) {
            assertFalse(empty.output().contains("測試帳號"), empty.output());
        }
    }

    @Test
    void 資料夾使用中時不能再開一個_重新啟動後識別碼不變() throws Exception {
        assertThrows(IllegalStateException.class, () -> new TestServer(dir));
        String before = server.fingerprint();
        server.restart();
        assertEquals(before, server.fingerprint());
    }
}
