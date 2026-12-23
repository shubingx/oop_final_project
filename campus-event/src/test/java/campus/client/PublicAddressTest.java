package campus.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 公開網址只接受受信任、而且名稱相符的憑證。測試時把自己產生的憑證當成受信任的發行機構。 */
class PublicAddressTest {

    private static final char[] PASSWORD = "test-only".toCharArray();

    @TempDir
    Path dir;

    private final AtomicInteger requests = new AtomicInteger();
    private HttpsServer server;
    private int status = 200;
    private String body = "{\"application\":\"campus-event\",\"version\":1}";

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private ServerConnection connect(String certificateName, boolean trusted) throws Exception {
        Path file = dir.resolve("site.p12");
        Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "site", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=site",
                "-ext", "san=dns:" + certificateName, "-storetype", "PKCS12", "-keystore", file.toString(),
                "-storepass", new String(PASSWORD)).inheritIO().start();
        assertEquals(0, keytool.waitFor());
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(file)) {
            keys.load(in, PASSWORD);
        }
        KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagers.init(keys, PASSWORD);
        SSLContext site = SSLContext.getInstance("TLS");
        site.init(keyManagers.getKeyManagers(), null, null);
        server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(site));
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] reply = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        server.start();

        ServerAddress address = new ServerAddress("localhost", server.getAddress().getPort());
        if (!trusted) {
            return new ServerConnection(address, ServerConnection.PUBLIC_CERTIFICATE, true);
        }
        KeyStore authorities = KeyStore.getInstance("PKCS12");
        authorities.load(null, null);
        authorities.setCertificateEntry("site", keys.getCertificate("site"));
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(authorities);
        SSLContext computer = SSLContext.getInstance("TLS");
        computer.init(null, trust.getTrustManagers(), null);
        SSLContext original = SSLContext.getDefault();
        SSLContext.setDefault(computer);
        try {
            return new ServerConnection(address, ServerConnection.PUBLIC_CERTIFICATE, true);
        } finally {
            SSLContext.setDefault(original);
        }
    }

    @Test
    void 受信任而且名稱相符時可以連線() throws Exception {
        assertEquals(body, connect("localhost", true).send("GET", "/api/info", null, null));
    }

    @Test
    void 不受信任的憑證會拒絕_不送出任何內容() throws Exception {
        assertRejected(connect("localhost", false));
    }

    @Test
    void 名稱不符的憑證會拒絕_不送出任何內容() throws Exception {
        assertRejected(connect("other.example", true));
    }

    private void assertRejected(ServerConnection connection) {
        String message = assertThrows(ConnectionException.class,
                () -> connection.send("POST", "/api/login", null, "secret")).getMessage();
        assertTrue(message.contains("憑證無效"), message);
        assertEquals(0, requests.get());
    }

    @Test
    void 網址服務的錯誤頁會說明是伺服器沒有開() throws Exception {
        ServerConnection connection = connect("localhost", true);
        body = "<html>error</html>";
        for (int code : new int[] {502, 530}) {
            status = code;
            String message = assertThrows(ConnectionException.class,
                    () -> connection.send("GET", "/api/info", null, null)).getMessage();
            assertTrue(message.contains("伺服器沒有回應"), message);
        }
        status = 429;
        String busy = assertThrows(ConnectionException.class,
                () -> connection.send("GET", "/api/info", null, null)).getMessage();
        assertTrue(busy.contains("使用的人太多"), busy);
    }
}
