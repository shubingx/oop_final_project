package campus.official;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HttpPageLoaderTest {

    private final HttpPageLoader loader = new HttpPageLoader(Duration.ofSeconds(1));
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private HttpServer server;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(threads);
        serve("/ok", 200, "雲科".getBytes(StandardCharsets.UTF_8));
        serve("/error", 503, new byte[1]);
        serve("/large", 200, new byte[HttpPageLoader.MAX_BYTES + 1]);
        server.createContext("/moved", exchange -> {
            exchange.getResponseHeaders().add("Location", "/ok");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        // 先送標頭，內容一直不送完。
        server.createContext("/slow", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write('a');
            exchange.getResponseBody().flush();
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                exchange.close();
            }
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        threads.shutdownNow();
    }

    private void serve(String path, int status, byte[] body) {
        server.createContext(path, exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
        });
    }

    private String load(String path) throws IOException {
        return loader.load(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path));
    }

    @Test
    void 讀取網頁() throws Exception {
        assertEquals("雲科", load("/ok"));
    }

    @Test
    void 錯誤狀態_轉址和過大的內容都不接受() {
        assertTrue(assertThrows(IOException.class, () -> load("/error")).getMessage().contains("503"));
        assertTrue(assertThrows(IOException.class, () -> load("/moved")).getMessage().contains("302"));
        assertTrue(assertThrows(IOException.class, () -> load("/large")).getMessage().contains("內容過大"));
    }

    @Test
    void 內容送不完時會逾時() {
        long start = System.nanoTime();
        assertThrows(IOException.class, () -> load("/slow"));
        assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() < 4000);
    }

    @Test
    void 無法連線() {
        server.stop(0);
        assertThrows(IOException.class, () -> load("/ok"));
    }
}
