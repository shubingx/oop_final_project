package campus.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.AccountTool;
import campus.Fixtures;
import campus.client.RawClient;
import campus.client.ServerAddress;
import campus.protocol.Protocol.Credentials;
import campus.server.ServerMain.Options;
import campus.server.ServerMain.RunningServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** 伺服器對網際網路開放時的保護，以及對外網址。cloudflared 由會印出相同內容的腳本代替。 */
class PublicServerTest {

    @TempDir
    Path dir;

    @Test
    void 啟動選項() {
        assertEquals(new Options(Path.of("data").toAbsolutePath(), 8443, false, false), Options.parse());
        assertEquals(new Options(Path.of("x").toAbsolutePath(), 9000, true, false), Options.parse("x", "9000", "--public"));
        assertTrue(Options.parse("--tunnel").isPublic());
        assertThrows(IllegalArgumentException.class, () -> Options.parse("data", "--pubilc"));
        assertThrows(IllegalArgumentException.class, () -> Options.parse("data", "99999"));
    }

    @Test
    void 找得出仍使用公開密碼的帳號_改掉後就沒有() throws Exception {
        TestServer.writeSampleData(dir);
        List<String> ids = List.of("S001", "T001", "NOBODY");
        assertEquals(List.of("S001", "T001"), AccountTool.findAccountsWithPassword(dir, ids, Fixtures.PASSWORD));
        AccountTool.resetPassword(dir, "S001", "another-password");
        assertEquals(List.of("T001"), AccountTool.findAccountsWithPassword(dir, ids, Fixtures.PASSWORD));
    }

    @Test
    void 同一來源次數有上限_十分鐘後恢復_不影響別人() throws Exception {
        AtomicLong now = new AtomicLong();
        RateLimiter limiter = new RateLimiter(2, now::get);
        InetAddress one = InetAddress.getByName("203.0.113.1");
        assertTrue(limiter.tryUse(one));
        limiter.giveBack(one);
        assertTrue(limiter.tryUse(one) && limiter.tryUse(one));
        assertFalse(limiter.tryUse(one));
        assertTrue(limiter.tryUse(InetAddress.getByName("203.0.113.2")));
        now.set(RateLimiter.WINDOW_NANOS);
        assertTrue(limiter.tryUse(one));

        assertTrue(limiter.tryUse(InetAddress.getByName("2001:db8::1")));
        assertTrue(limiter.tryUse(InetAddress.getByName("2001:db8::2")));
        assertFalse(limiter.tryUse(InetAddress.getByName("2001:db8::3")));
        assertTrue(limiter.tryUse(InetAddress.getByName("2001:db8:0:1::1")));
    }

    @Test
    void 大量猜密碼會被擋下_換帳號也沒用_不影響別的來源() throws Exception {
        TestServer.writeSampleData(dir);
        try (TestServer server = new TestServer(dir)) {
            RawClient client = new RawClient(server.address());
            client.setVisitor("203.0.113.1");
            for (int i = 0; i < 60; i++) {
                assertEquals(200, client.send("POST", "/api/login", null, new Credentials("X" + i, "guess")).statusCode());
            }
            assertEquals(429, client.send("POST", "/api/login", null, new Credentials("S001", "guess")).statusCode());
            client.setVisitor("203.0.113.2");
            assertEquals(200, client.send("POST", "/api/login", null, new Credentials("S001", Fixtures.PASSWORD)).statusCode());
        }
    }

    private Path script(String... lines) throws IOException {
        Path file = dir.resolve("cloudflared");
        Files.writeString(file, "#!/bin/sh\necho \"$@\" > \"" + dir.resolve("args") + "\"\n" + String.join("\n", lines) + "\n");
        assertTrue(file.toFile().setExecutable(true));
        return file;
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void 開啟對外網址並顯示_關閉伺服器時一起結束() throws Exception {
        Path data = Files.createDirectory(dir.resolve("data"));
        TestServer.writeSampleData(data);
        Path program = script("echo 'INF Requesting https://api.trycloudflare.com/tunnel' >&2",
                "echo 'INF |  https://blue-sky-one.trycloudflare.com  |' >&2",
                "echo 'INF Registered tunnel connection connIndex=0' >&2", "echo $$ > '" + dir.resolve("pid") + "'",
                "exec sleep 60");
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        RunningServer running = ServerMain.open(new Options(data, 0, true, true), program.toString(),
                new PrintStream(text, true, StandardCharsets.UTF_8));
        ProcessHandle process;
        try (running) {
            String output = text.toString(StandardCharsets.UTF_8);
            assertTrue(output.contains("    blue-sky-one.trycloudflare.com"), output);
            assertFalse(output.contains("7844"), output);
            assertEquals("tunnel --no-autoupdate --url https://localhost:" + running.server().getPort()
                    + " --no-tls-verify", Files.readString(dir.resolve("args")).strip());
            Path pid = dir.resolve("pid");
            for (int i = 0; i < 50 && (Files.notExists(pid) || Files.size(pid) == 0); i++) {
                Thread.sleep(100);
            }
            process = ProcessHandle.of(Long.parseLong(Files.readString(pid).strip())).orElseThrow();
        }
        process.onExit().get(10, TimeUnit.SECONDS);
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void 對外網址中斷時會提醒() throws Exception {
        Path data = Files.createDirectory(dir.resolve("data"));
        TestServer.writeSampleData(data);
        Path program = script("echo 'https://blue-sky-one.trycloudflare.com'",
                "echo 'Registered tunnel connection'", "sleep 1");
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        try (RunningServer running = ServerMain.open(new Options(data, 0, true, true), program.toString(),
                new PrintStream(text, true, StandardCharsets.UTF_8))) {
            for (int i = 0; i < 50 && !text.toString(StandardCharsets.UTF_8).contains("已中斷"); i++) {
                Thread.sleep(100);
            }
            assertTrue(text.toString(StandardCharsets.UTF_8).contains("對外網址已中斷"));
            RawClient client = new RawClient(new ServerAddress("localhost", running.server().getPort()));
            assertEquals(200, client.send("GET", "/api/info", null, null).statusCode());
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void 開不了對外網址時不留下執行中的伺服器() throws Exception {
        Path data = Files.createDirectory(dir.resolve("data"));
        TestServer.writeSampleData(data);
        Path program = script("echo 'failed to request quick Tunnel' >&2", "exit 1");
        IOException error = assertThrows(IOException.class, () -> ServerMain.open(new Options(data, 0, true, true),
                program.toString(), new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)));
        assertTrue(error.getMessage().contains("無法開啟對外網址"), error.getMessage());
        new TestServer(data).close();
    }
}
