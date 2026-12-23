package campus.server;

import campus.Fixtures;
import campus.client.OnlineService;
import campus.client.ServerAddress;
import campus.client.ServerConnection;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

/** 在這台電腦啟動真正的伺服器，供測試連線。 */
public final class TestServer implements AutoCloseable {

    private final Path directory;
    private ServerMain.RunningServer running;
    private String output;

    /** @param directory 已放好 CSV 的資料夾 */
    public TestServer(Path directory) throws IOException {
        this.directory = directory;
        start(0);
    }

    private void start(int port) throws IOException {
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        running = ServerMain.open(new ServerMain.Options(directory, port, false, false), null,
                new PrintStream(text, true, StandardCharsets.UTF_8));
        output = text.toString(StandardCharsets.UTF_8);
    }

    /** 帳號沿用 Fixtures；E001 有 S002 報名，E002 名額一人而且已滿，E003 進行中，E004 已結束。 */
    public static void writeSampleData(Path directory) throws Exception {
        Fixtures.writeUsers(directory);
        LocalDateTime now = Fixtures.now();
        Files.write(directory.resolve("events.csv"), List.of(
                "id,title,location,startTime,endTime,capacity,organizerId,cancelled,description",
                "E001,迎新晚會,活動中心," + now.plusDays(9) + "," + now.plusDays(9).plusHours(3) + ",100,T001,false,有表演,也有抽獎",
                "E002,小型講座,會議室," + now.plusDays(2) + "," + now.plusDays(2).plusHours(1) + ",1,T001,false,",
                "E003,進行中展覽,藝廊," + now.minusHours(1) + "," + now.plusHours(5) + ",50,T002,false,",
                "E004,結束的比賽,操場," + now.minusDays(2) + "," + now.minusDays(1) + ",50,T001,false,"));
        Files.write(directory.resolve("registrations.csv"), List.of("eventId,studentId",
                "E001,S002", "E002,S002", "E003,S001", "E004,S001"));
    }

    public ServerAddress address() {
        return new ServerAddress("localhost", running.server().getPort());
    }

    public String fingerprint() {
        return running.server().getFingerprint();
    }

    /** 啟動時印在視窗上的內容。 */
    public String output() {
        return output;
    }

    public ServerConnection connect() {
        return new ServerConnection(address(), fingerprint());
    }

    public OnlineService service() {
        return new OnlineService(connect());
    }

    public OnlineService login(String id) throws IOException {
        OnlineService service = service();
        service.login(id, Fixtures.PASSWORD);
        return service;
    }

    /** 關掉再用同一個連接埠啟動，像管理者重新開啟伺服器。 */
    public void restart() throws IOException {
        int port = running.server().getPort();
        running.close();
        start(port);
    }

    public void stop() {
        running.close();
    }

    public void startAgain(int port) throws IOException {
        start(port);
    }

    @Override
    public void close() {
        running.close();
    }
}
