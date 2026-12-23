package campus.server;

import campus.model.Event;
import campus.model.Organizer;
import campus.model.Student;
import campus.model.User;
import campus.protocol.Protocol;
import campus.protocol.Protocol.Credentials;
import campus.protocol.Protocol.EventDetails;
import campus.protocol.Protocol.EventEdit;
import campus.protocol.Protocol.EventView;
import campus.protocol.Protocol.Failure;
import campus.protocol.Protocol.LoginReply;
import campus.protocol.Protocol.NewStudent;
import campus.protocol.Protocol.PasswordChange;
import campus.protocol.Protocol.Person;
import campus.protocol.Protocol.Reply;
import campus.protocol.Protocol.SeenNotices;
import campus.protocol.Protocol.ServerInfo;
import campus.protocol.Protocol.Snapshot;
import campus.service.EventManager;
import campus.service.EventManager.Authentication;
import campus.service.EventManager.Operation;
import campus.service.LoginResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * 讓多台電腦共用同一個 {@link EventManager} 的 HTTPS 伺服器。
 * 每個請求都依登入憑證判斷身分，權限和名額由 EventManager 檢查，不相信用戶端送來的身分。
 */
public final class CampusServer implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger("campus.server");
    private static final String API = "/api/";
    private static final String BEARER = "Bearer ";
    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int THREADS = 64;
    private static final int BACKLOG = 200;
    private static final long PASSWORD_WAIT_SECONDS = 30;
    private static final int STOP_SECONDS = 1;

    static {
        // 送得太慢的連線最多占用 15 秒，避免有人用很多慢連線讓其他人連不進來。
        System.setProperty("sun.net.httpserver.maxReqTime", "15");
        System.setProperty("sun.net.httpserver.maxRspTime", "30");
    }

    /** 整間教室可能共用同一個對外 IP，所以上限要容得下幾十個人。 */
    private static final int MAX_FAILED_LOGINS = 60;
    private static final int MAX_REGISTRATIONS = 100;

    private final EventManager manager;
    private final Sessions sessions;
    private final RateLimiter failedLogins;
    private final RateLimiter registrations;
    private final HttpsServer server;
    private final String fingerprint;
    private final ExecutorService workers = Executors.newFixedThreadPool(THREADS);
    /** 密碼雜湊很耗 CPU；限制同時計算的數量，大家一起登入時其他操作才不會跟著變慢。 */
    private final Semaphore passwordWork =
            new Semaphore(Math.max(1, Runtime.getRuntime().availableProcessors() - 1), true);

    /** 沒有登入，或登入已失效。 */
    private static final class NotLoggedInException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    /** 要用指定的 HTTP 狀態回覆的失敗。 */
    private static final class RequestException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final int status;

        private RequestException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /**
     * @param port 0 代表自動選擇沒有使用的連接埠
     * @throws java.net.BindException 連接埠已被使用
     */
    public CampusServer(EventManager manager, ServerIdentity identity, int port) throws IOException {
        this(manager, identity, port, System::nanoTime);
    }

    CampusServer(EventManager manager, ServerIdentity identity, int port, LongSupplier nanoTime)
            throws IOException {
        this.manager = manager;
        sessions = new Sessions(nanoTime);
        failedLogins = new RateLimiter(MAX_FAILED_LOGINS, nanoTime);
        registrations = new RateLimiter(MAX_REGISTRATIONS, nanoTime);
        fingerprint = identity.fingerprint();
        server = HttpsServer.create(new InetSocketAddress(port), BACKLOG);
        server.setHttpsConfigurator(new HttpsConfigurator(identity.createContext()));
        server.setExecutor(workers);
        server.createContext("/", this::handle);
    }

    public void start() {
        server.start();
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    public String getFingerprint() {
        return fingerprint;
    }

    /** 停止接受連線；進行中的操作有 1 秒可以完成。 */
    @Override
    public void close() {
        server.stop(STOP_SECONDS);
        workers.shutdown();
    }

    // ---- 接收與回覆 ----

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            int status = 200;
            Object reply;
            try {
                reply = route(exchange);
            } catch (NotLoggedInException e) {
                status = 401;
                reply = new Failure("登入已失效，請重新登入");
            } catch (SecurityException e) {
                status = 403;
                reply = new Failure(e.getMessage());
            } catch (IllegalArgumentException e) {
                status = 400;
                reply = new Failure(e.getMessage());
            } catch (RequestException e) {
                status = e.status;
                reply = new Failure(e.getMessage());
            } catch (IOException | RuntimeException e) {
                LOGGER.log(Level.SEVERE, "無法完成 " + exchange.getRequestMethod(), e);
                status = 500;
                reply = new Failure("伺服器無法完成，這次的操作沒有生效。請通知伺服器管理者");
            }
            send(exchange, status, reply);
        }
    }

    private static void send(HttpExchange exchange, int status, Object reply) throws IOException {
        if (reply == null) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }
        byte[] body = Protocol.toJson(reply).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    private static <T> T read(HttpExchange exchange, Class<T> type) throws IOException {
        byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw new RequestException(413, "送出的內容太長");
        }
        return Protocol.fromJson(new String(body, StandardCharsets.UTF_8), type);
    }

    /** @return 要回覆的內容；null 代表沒有新內容 */
    private Object route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String request = exchange.getRequestMethod() + " " + path;
        switch (request) {
            case "GET /api/info":
                return new ServerInfo(Protocol.APPLICATION, Protocol.VERSION);
            case "POST /api/login":
                return login(exchange);
            case "POST /api/students":
                return registerStudent(exchange);
            default:
                break;
        }
        if (!path.startsWith(API)) {
            throw new RequestException(404, "這是校園活動管理系統的伺服器，請用桌面程式連線");
        }
        String token = readToken(exchange);
        User user = sessions.find(token);
        if (user == null) {
            throw new NotLoggedInException();
        }
        return switch (request) {
            case "GET /api/snapshot" -> snapshotSince(user, exchange.getRequestURI().getQuery());
            case "POST /api/logout" -> {
                sessions.close(token);
                yield null;
            }
            case "POST /api/password" -> changePassword(user, token, read(exchange, PasswordChange.class));
            case "POST /api/notices/seen" -> {
                List<String> seen = read(exchange, SeenNotices.class).messages();
                yield perform(user, () -> {
                    manager.clearMyNotices(seen == null ? List.of() : seen);
                    return "";
                });
            }
            case "POST /api/events" -> {
                EventDetails details = read(exchange, EventDetails.class);
                yield perform(user, () -> manager.createEvent(details.title(), details.location(),
                        details.description(), details.startTime(), details.endTime(), details.capacity()).getId());
            }
            default -> routeEvent(exchange, user, path);
        };
    }

    /** 處理 /api/events/活動編號，以及 /api/events/活動編號/動作。 */
    private Object routeEvent(HttpExchange exchange, User user, String path) throws IOException {
        String[] parts = path.substring(API.length()).split("/");
        if (parts.length < 2 || parts.length > 3 || !parts[0].equals("events")) {
            throw new RequestException(404, "伺服器沒有這個功能，請確認程式和伺服器是同一版");
        }
        String id = parts[1];
        String action = exchange.getRequestMethod() + (parts.length == 3 ? " " + parts[2] : "");
        return switch (action) {
            case "PUT" -> {
                EventEdit edit = read(exchange, EventEdit.class);
                yield perform(user, () -> edit(id, edit));
            }
            case "POST cancel" -> perform(user, () -> {
                manager.cancelEvent(find(id));
                return "";
            });
            case "POST registration" -> perform(user, () -> manager.register(find(id)).name());
            case "DELETE registration" -> perform(user, () -> String.valueOf(manager.cancel(find(id))));
            default -> throw new RequestException(404, "伺服器沒有這個功能，請確認程式和伺服器是同一版");
        };
    }

    private static String readToken(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        return header != null && header.startsWith(BEARER) ? header.substring(BEARER.length()) : "";
    }

    // ---- 帳號 ----

    /** 使用者的 IP。從本機的 cloudflared 轉進來時，用它標示的來源；其他來源自己填的標示不採用。 */
    private static InetAddress sourceOf(HttpExchange exchange) {
        InetAddress direct = exchange.getRemoteAddress().getAddress();
        String forwarded = exchange.getRequestHeaders().getFirst("CF-Connecting-IP");
        // 只接受數字格式，否則 getByName 會去查詢網域名稱。
        if (direct.isLoopbackAddress() && forwarded != null
                && forwarded.matches("[0-9.]{7,15}|[0-9A-Fa-f.:]*:[0-9A-Fa-f.:]*")) {
            try {
                return InetAddress.getByName(forwarded);
            } catch (UnknownHostException e) {
                return direct;
            }
        }
        return direct;
    }

    private Object login(HttpExchange exchange) throws IOException {
        Credentials credentials = read(exchange, Credentials.class);
        InetAddress source = sourceOf(exchange);
        String client = source.getHostAddress();
        // 先計入再驗證，同時送出很多次也不能避開；成功時退回。
        if (!failedLogins.tryUse(source)) {
            throw new RequestException(429, "這個網路登入失敗太多次，請 10 分鐘後再試");
        }
        Authentication authentication =
                hashing(() -> manager.authenticate(credentials.id(), credentials.password()));
        if (authentication.result() != LoginResult.SUCCESS) {
            // 不記錄輸入的編號，因為有人會誤把密碼打在那一欄。
            LOGGER.info("登入失敗（" + authentication.result() + "）：" + client);
            return new LoginReply(authentication.result(), null, null);
        }
        failedLogins.giveBack(source);
        User user = authentication.user();
        LOGGER.info("登入：" + user.getId() + "，" + client);
        return new LoginReply(LoginResult.SUCCESS, sessions.open(user), manager.runAs(user, () -> view(user)));
    }

    private Object registerStudent(HttpExchange exchange) throws IOException {
        NewStudent form = read(exchange, NewStudent.class);
        InetAddress source = sourceOf(exchange);
        if (!registrations.tryUse(source)) {
            throw new RequestException(429, "這個網路註冊太多次，請 10 分鐘後再試");
        }
        Student student = hashing(() ->
                manager.registerStudent(form.id(), form.name(), form.password(), form.confirmation()));
        LOGGER.info("註冊：" + student.getId() + "，" + source.getHostAddress());
        return new Person(student.getId(), student.getName());
    }

    private Object changePassword(User user, String token, PasswordChange form) throws IOException {
        hashing(() -> {
            manager.changePassword(user, form.current(), form.password(), form.confirmation());
            return null;
        });
        sessions.closeOthers(user, token);
        LOGGER.info("變更密碼：" + user.getId());
        return new Reply("", manager.runAs(user, () -> view(user)));
    }

    private <T> T hashing(Operation<T> operation) throws IOException {
        try {
            if (!passwordWork.tryAcquire(PASSWORD_WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new RequestException(503, "同時登入的人太多，請稍後再試");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RequestException(503, "伺服器正在關閉");
        }
        try {
            return operation.run();
        } finally {
            passwordWork.release();
        }
    }

    // ---- 活動 ----

    /** 執行操作，並在別人的操作插進來之前取得最新資料。 */
    private Reply perform(User user, Operation<String> operation) throws IOException {
        return manager.runAs(user, () -> {
            String value = operation.run();
            return new Reply(value, view(user));
        });
    }

    private Event find(String id) {
        Event event = manager.findEvent(id);
        if (event == null) {
            throw new IllegalArgumentException("找不到這個活動");
        }
        return event;
    }

    private String edit(String id, EventEdit edit) throws IOException {
        Event event = find(id);
        EventDetails after = edit.after();
        if (after == null) {
            throw new IllegalArgumentException("沒有活動內容");
        }
        // 先確認身分，別人的活動只會得到「沒有權限」。
        manager.listParticipants(event);
        if (!EventDetails.of(event).equals(edit.before())) {
            throw new IllegalArgumentException("這個活動剛才在另一台電腦上改過。請關閉表單，確認最新內容後再編輯");
        }
        manager.editEvent(event, after.title(), after.location(), after.description(),
                after.startTime(), after.endTime(), after.capacity());
        return "";
    }

    private Snapshot snapshotSince(User user, String query) throws IOException {
        if (("since=" + manager.getRevision()).equals(query)) {
            return null;
        }
        return manager.runAs(user, () -> view(user));
    }

    /** 整理出這位使用者看得到的資料；學生不會收到別人的學號，也不會收到主辦者的登入編號。 */
    private Snapshot view(User user) {
        Set<Event> related = new HashSet<>(user instanceof Student student ? student.getRegisteredEvents()
                : ((Organizer) user).getHostedEvents());
        List<EventView> events = Stream.concat(manager.listUpcoming().stream(),
                        related.stream().filter(event -> !event.getStatus().isActive()))
                .map(event -> view(event, user, related.contains(event))).toList();
        return new Snapshot(manager.getRevision(), user.getRole(), new Person(user.getId(), user.getName()),
                events, user instanceof Student ? manager.listMyNotices() : List.of());
    }

    private static EventView view(Event event, User user, boolean related) {
        boolean mine = event.getOrganizer() == user;
        List<Person> participants = mine ? event.getParticipants().stream()
                .map(student -> new Person(student.getId(), student.getName())).toList() : null;
        return new EventView(event.getId(), EventDetails.of(event), event.isCancelled(),
                event.getOrganizer().getName(), mine, related && !mine, event.getParticipantCount(), participants);
    }
}
