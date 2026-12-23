package campus.client;

import campus.protocol.Protocol;
import campus.protocol.Protocol.Failure;
import campus.protocol.Protocol.ServerInfo;
import java.io.IOException;
import java.net.ConnectException;
import java.net.Socket;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * 到一台伺服器的加密連線。公開網址要有正式機構發行、而且和網址相符的憑證；
 * 其他位址使用伺服器自己產生的憑證，只接受識別碼和第一次核對時相同的。
 */
public final class ServerConnection {

    /** 公開網址使用正式憑證，不必核對識別碼。 */
    public static final String PUBLIC_CERTIFICATE = "PUBLIC";
    private static final String USER_AGENT = "campus-event";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(45);
    /** 502 到 530 是反向代理和 Cloudflare 連不到伺服器時的狀態。 */
    private static final int FIRST_GATEWAY_ERROR = 502;
    private static final int LAST_GATEWAY_ERROR = 530;
    private static final Duration LOGOUT_TIMEOUT = Duration.ofSeconds(3);

    private final ServerAddress address;
    private final String fingerprint;
    private final PinnedTrust trust;
    private final boolean certified;
    private final HttpClient client;

    /** @param fingerprint 已核對過的完整識別碼 */
    public ServerConnection(ServerAddress address, String fingerprint) {
        this(address, fingerprint, address.isPublic());
    }

    /**
     * @param fingerprint null 代表第一次連線，接受並記下伺服器的識別碼
     * @param certified   是否改用系統的正式憑證檢查，這時不看識別碼
     */
    ServerConnection(ServerAddress address, String fingerprint, boolean certified) {
        this.address = address;
        this.fingerprint = fingerprint;
        trust = new PinnedTrust(fingerprint);
        this.certified = certified;
        HttpClient.Builder builder = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT);
        if (!certified) {
            // 直接連到伺服器，不經過學校或公司設定的代理伺服器。
            builder.proxy(HttpClient.Builder.NO_PROXY).sslContext(createContext(trust));
        }
        client = builder.build();
    }

    /**
     * 第一次連線時取得伺服器的識別碼，由使用者核對後才能使用。這時只讀取伺服器資訊，不送出任何帳號資料。
     *
     * @return 完整的識別碼；公開網址的憑證通過檢查時是 {@link #PUBLIC_CERTIFICATE}
     */
    public static String fetchFingerprint(ServerAddress address) throws IOException {
        ServerConnection connection = new ServerConnection(address, null);
        ServerInfo info;
        try {
            info = Protocol.fromJson(connection.send("GET", "/api/info", null, null), ServerInfo.class);
        } catch (IllegalArgumentException e) {
            throw new ConnectionException("這個位址不是校園活動管理系統的伺服器", e);
        }
        if (!Protocol.APPLICATION.equals(info.application())) {
            throw new ConnectionException("這個位址不是校園活動管理系統的伺服器");
        }
        if (info.version() != Protocol.VERSION) {
            throw new ConnectionException("程式和伺服器的版本不同，請改用和伺服器相同的版本");
        }
        return connection.certified ? PUBLIC_CERTIFICATE : connection.trust.seen;
    }

    public ServerAddress getAddress() {
        return address;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    /**
     * 送出請求並等待回覆。
     *
     * @param token 登入憑證；null 代表不需要登入
     * @param body  要送出的內容；null 代表沒有
     * @return JSON 內容；伺服器沒有新內容時是 null
     * @throws IllegalArgumentException 伺服器不接受輸入的內容
     * @throws SecurityException        沒有權限
     */
    String send(String method, String path, String token, Object body) throws IOException {
        HttpResponse<String> response;
        trust.rejected = false;
        try {
            response = client.send(build(method, path, token, body, REQUEST_TIMEOUT),
                    BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConnectionException("連線被中斷", e);
        } catch (IOException e) {
            if (trust.rejected) {
                throw new ConnectionException("伺服器的識別碼和上次不同，為了保護密碼已停止連線。\n\n"
                        + "請向伺服器管理者確認後，回到登入畫面按「變更連線」重新核對。", e);
            }
            if (certified && e instanceof SSLHandshakeException) {
                throw new ConnectionException("這個網址的憑證無效，為了保護密碼已停止連線。"
                        + "請確認網址沒有打錯，以及電腦的日期正確。", e);
            }
            boolean mayHaveArrived = !method.equals("GET") && !path.equals("/api/login")
                    && !(e instanceof ConnectException) && !(e instanceof HttpConnectTimeoutException);
            throw new ConnectionException("連不到伺服器（" + address + "）。"
                    + (certified ? "請確認電腦能上網，而且網址還有效；臨時網址在伺服器每次重新開啟後都會改變。"
                    : "請確認伺服器開著，而且這台電腦連得到它的網路。")
                    + (mayHaveArrived ? "\n\n這次的操作不一定有完成，恢復連線後請先確認結果。" : ""), e);
        }
        int status = response.statusCode();
        if (status == 200) {
            return response.body();
        }
        if (status == 204) {
            return null;
        }
        if (status >= FIRST_GATEWAY_ERROR && status <= LAST_GATEWAY_ERROR && !isFailure(response.body())) {
            // 對外網址還在，但後面的伺服器沒有回應；這是網址服務自己的錯誤頁。
            throw new ConnectionException("網址連得到，但伺服器沒有回應。請通知伺服器管理者確認伺服器開著。");
        }
        String message = readMessage(response.body());
        switch (status) {
            case 400:
                throw new IllegalArgumentException(message);
            case 401:
                throw new SessionExpiredException(message);
            case 429:
                throw new ConnectionException(isFailure(response.body()) ? message : "使用的人太多，請稍後再試");
            case 403:
                throw new SecurityException(message);
            default:
                throw new ConnectionException(message);
        }
    }

    /** 通知伺服器登出，不等待結果；送不到時，伺服器會在 30 分鐘後讓登入失效。 */
    CompletableFuture<Void> sendLogout(String token) {
        return client.sendAsync(build("POST", "/api/logout", token, null, LOGOUT_TIMEOUT), BodyHandlers.discarding())
                .handle((response, error) -> null);
    }

    private HttpRequest build(String method, String path, String token, Object body, Duration timeout) {
        HttpRequest.Builder request = HttpRequest.newBuilder(address.resolve(path)).timeout(timeout)
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/json; charset=utf-8")
                .method(method, body == null ? BodyPublishers.noBody()
                        : BodyPublishers.ofString(Protocol.toJson(body), StandardCharsets.UTF_8));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.build();
    }

    private static boolean isFailure(String body) {
        try {
            return Protocol.fromJson(body, Failure.class).message() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String readMessage(String body) {
        try {
            String message = Protocol.fromJson(body, Failure.class).message();
            return message == null ? "伺服器拒絕了這個操作" : message;
        } catch (IllegalArgumentException e) {
            return "這個位址不是校園活動管理系統的伺服器";
        }
    }

    private static SSLContext createContext(TrustManager trust) {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[] {trust}, null);
            return context;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("這個 Java 環境不支援 TLS", e);
        }
    }

    /** 只接受指定識別碼的憑證；識別碼是 null 時接受並記下，供第一次核對使用。 */
    private static final class PinnedTrust extends X509ExtendedTrustManager {
        private final String expected;
        private volatile String seen;
        private volatile boolean rejected;

        private PinnedTrust(String expected) {
            this.expected = expected;
        }

        private void check(X509Certificate[] chain) throws CertificateException {
            seen = Protocol.fingerprint(chain[0].getEncoded());
            rejected = expected != null && !expected.equals(seen);
            if (rejected) {
                throw new CertificateException("伺服器的識別碼不同");
            }
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
            check(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type, Socket socket)
                throws CertificateException {
            check(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type, SSLEngine engine)
                throws CertificateException {
            check(chain);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
            throw new CertificateException("不接受用戶端憑證");
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type, Socket socket)
                throws CertificateException {
            throw new CertificateException("不接受用戶端憑證");
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type, SSLEngine engine)
                throws CertificateException {
            throw new CertificateException("不接受用戶端憑證");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
