package campus.official;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** 用 HTTP 讀取網頁。不跟隨轉址、不保留 Cookie，並限制時間和大小。 */
public class HttpPageLoader implements PageLoader {

    static final int MAX_BYTES = 2_000_000;
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final Duration timeout;
    private HttpClient client;

    public HttpPageLoader() {
        this(TIMEOUT);
    }

    HttpPageLoader(Duration timeout) {
        this.timeout = timeout;
    }

    @Override
    public String load(URI address) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(address).timeout(timeout)
                .header("User-Agent", "campus-event").header("Accept", "text/html").build();
        CompletableFuture<String> page = client().sendAsync(request, BodyHandlers.ofInputStream())
                .thenApplyAsync(HttpPageLoader::read);
        try {
            // request 的 timeout 只管到收到標頭；這裡限制連同內容在內的總時間。
            return page.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            page.cancel(true);
            throw new IOException("學校網站沒有回應", e);
        } catch (ExecutionException e) {
            throw new IOException("無法讀取學校網站：" + e.getCause().getMessage(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("讀取已中斷");
        }
    }

    private synchronized HttpClient client() {
        if (client == null) {
            client = HttpClient.newBuilder().connectTimeout(timeout)
                    .followRedirects(HttpClient.Redirect.NEVER).build();
        }
        return client;
    }

    private static String read(HttpResponse<InputStream> response) {
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw new IllegalStateException("HTTP " + response.statusCode());
            }
            byte[] bytes = body.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new IllegalStateException("內容過大");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
