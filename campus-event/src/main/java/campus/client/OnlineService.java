package campus.client;

import campus.model.Event;
import campus.model.Organizer;
import campus.model.RegisterResult;
import campus.model.Student;
import campus.model.User;
import campus.protocol.Protocol;
import campus.protocol.Protocol.Credentials;
import campus.protocol.Protocol.EventDetails;
import campus.protocol.Protocol.EventEdit;
import campus.protocol.Protocol.EventView;
import campus.protocol.Protocol.LoginReply;
import campus.protocol.Protocol.NewStudent;
import campus.protocol.Protocol.PasswordChange;
import campus.protocol.Protocol.Person;
import campus.protocol.Protocol.Reply;
import campus.protocol.Protocol.SeenNotices;
import campus.protocol.Protocol.Snapshot;
import campus.service.CampusService;
import campus.service.LoginResult;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 資料在伺服器上的實作。瀏覽時使用最近一次收到的資料，變更則送到伺服器執行，
 * 權限和名額都以伺服器的檢查為準。會等待網路的方法要在背景執行緒呼叫。
 */
public final class OnlineService extends CampusService implements AutoCloseable {

    /** 不把主辦者的登入編號傳給其他人，所以用這個代替。 */
    private static final String HIDDEN_ID = "-";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final int CLOSE_SECONDS = 2;

    private final ServerConnection connection;
    /** null 代表沒有登入。 */
    private volatile Session session;
    /** 最近一次成功連線的時間。 */
    private volatile LocalDateTime lastContact;
    private volatile boolean connected = true;
    private CompletableFuture<Void> loggingOut = CompletableFuture.completedFuture(null);

    /** 一次登入，以及它最近收到的資料。更新中途登出時，結果只會寫進舊的 Session，不影響下一位使用者。 */
    private static final class Session {
        private final String token;
        private volatile View view;

        private Session(String token, View view) {
            this.token = token;
            this.view = view;
        }

        /** 定時更新可能比後送出的操作還晚回來，所以只接受較新的資料。 */
        private synchronized void accept(Snapshot snapshot) {
            if (snapshot.revision() >= view.revision) {
                view = View.of(snapshot);
            }
        }
    }

    /** 某一刻的完整資料，建立後不再修改，畫面可以隨時讀取。 */
    private record View(long revision, User user, List<Event> events, List<String> notices) {

        private static View of(Snapshot snapshot) {
            Person person = snapshot.user();
            User user = Student.ROLE.equals(snapshot.role()) ? new Student(person.id(), person.name(), "", "")
                    : new Organizer(person.id(), person.name(), "", "");
            List<Event> events = new ArrayList<>();
            for (EventView item : snapshot.events()) {
                events.add(createEvent(item, user));
            }
            return new View(snapshot.revision(), user, List.copyOf(events), List.copyOf(snapshot.notices()));
        }

        private static Event createEvent(EventView item, User user) {
            Organizer organizer = item.mine() ? (Organizer) user
                    : new Organizer(HIDDEN_ID, item.organizerName(), "", "");
            EventDetails details = item.details();
            Event event = item.cancelled()
                    ? organizer.restoreCancelledEvent(item.id(), details.title(), details.location(),
                            details.description(), details.startTime(), details.endTime(), details.capacity())
                    : organizer.restoreEvent(item.id(), details.title(), details.location(),
                            details.description(), details.startTime(), details.endTime(), details.capacity());
            if (item.registered()) {
                ((Student) user).restoreRegistration(event);
            }
            if (item.participants() != null) {
                item.participants().forEach(person ->
                        new Student(person.id(), person.name(), "", "").restoreRegistration(event));
            }
            event.hideParticipants(item.participantCount() - event.getParticipants().size());
            return event;
        }
    }

    public OnlineService(ServerConnection connection) {
        this.connection = connection;
    }

    public ServerConnection getConnection() {
        return connection;
    }

    // ---- 連線狀態 ----

    @Override
    public boolean isOnline() {
        return true;
    }

    public boolean isConnected() {
        return connected;
    }

    /** 顯示在畫面上方的連線狀態。 */
    public String getStatus() {
        return connected ? "已連線 " + connection.getAddress()
                : "連線中斷，顯示 " + TIME.format(lastContact) + " 的資料";
    }

    private String send(String method, String path, Object body) throws IOException {
        Session current = session;
        return send(method, path, current == null ? null : current.token, body);
    }

    private String send(String method, String path, String token, Object body) throws IOException {
        try {
            String reply = connection.send(method, path, token, body);
            markConnected();
            return reply;
        } catch (IllegalArgumentException | SecurityException | SessionExpiredException e) {
            markConnected(); // 伺服器有回覆，只是拒絕了操作
            throw e;
        } catch (IOException e) {
            connected = false;
            throw e;
        }
    }

    private void markConnected() {
        lastContact = LocalDateTime.now();
        connected = true;
    }

    private static <T> T parse(String json, Class<T> type) throws ConnectionException {
        try {
            return Protocol.fromJson(json, type);
        } catch (IllegalArgumentException e) {
            throw new ConnectionException("看不懂伺服器的回覆，請確認程式和伺服器是同一版", e);
        }
    }

    @Override
    public boolean sync() throws IOException {
        Session current = session;
        if (current == null) {
            return false;
        }
        String reply = send("GET", "/api/snapshot?since=" + current.view.revision, current.token, null);
        if (reply != null) {
            current.accept(parse(reply, Snapshot.class));
        }
        return reply != null;
    }

    /** 送出變更，並換上伺服器一起傳回的最新資料。 */
    private String change(String method, String path, Object body) throws IOException {
        Session current = session;
        if (current == null) {
            throw new SecurityException("請先登入");
        }
        Reply reply = parse(send(method, path, current.token, body), Reply.class);
        current.accept(reply.snapshot());
        return reply.value();
    }

    // ---- 帳號 ----

    @Override
    public LoginResult login(String id, String password) throws IOException {
        LoginReply reply = parse(send("POST", "/api/login", new Credentials(id, password)), LoginReply.class);
        if (reply.result() == LoginResult.SUCCESS) {
            session = new Session(reply.token(), View.of(reply.snapshot()));
        }
        return reply.result();
    }

    @Override
    public void logout() {
        Session current = session;
        session = null;
        if (current != null) {
            loggingOut = connection.sendLogout(current.token);
        }
    }

    /** 登出，並稍等通知送達。 */
    @Override
    public void close() {
        logout();
        try {
            loggingOut.get(CLOSE_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            // 送不到也沒關係，伺服器會讓閒置的登入失效。
        }
    }

    @Override
    public User getCurrentUser() {
        Session current = session;
        return current == null ? null : current.view.user();
    }

    @Override
    public Student registerStudent(String id, String name, String password, String confirmation) throws IOException {
        Person person = parse(send("POST", "/api/students", new NewStudent(id, name, password, confirmation)),
                Person.class);
        return new Student(person.id(), person.name(), "", "");
    }

    @Override
    public void changePassword(String current, String password, String confirmation) throws IOException {
        change("POST", "/api/password", new PasswordChange(current, password, confirmation));
    }

    // ---- 活動 ----

    @Override
    public Collection<Event> getEvents() {
        Session current = session;
        return current == null ? List.of() : current.view.events();
    }

    @Override
    public List<String> listMyNotices() {
        requireStudent();
        Session current = session;
        return current == null ? List.of() : current.view.notices();
    }

    @Override
    public void clearMyNotices(List<String> seen) throws IOException {
        change("POST", "/api/notices/seen", new SeenNotices(seen));
    }

    private static String pathOf(Event event) {
        return "/api/events/" + URLEncoder.encode(event.getId(), StandardCharsets.UTF_8).replace("+", "%20");
    }

    @Override
    public RegisterResult register(Event event) throws IOException {
        String value = change("POST", pathOf(event) + "/registration", null);
        try {
            return RegisterResult.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new ConnectionException("看不懂伺服器的回覆，請確認程式和伺服器是同一版", e);
        }
    }

    @Override
    public boolean cancel(Event event) throws IOException {
        return Boolean.parseBoolean(change("DELETE", pathOf(event) + "/registration", null));
    }

    @Override
    public Event createEvent(String title, String location, String description,
                             LocalDateTime startTime, LocalDateTime endTime, int capacity) throws IOException {
        String id = change("POST", "/api/events",
                new EventDetails(title, location, description, startTime, endTime, capacity));
        return find(id);
    }

    @Override
    public void editEvent(Event event, String title, String location, String description,
                          LocalDateTime startTime, LocalDateTime endTime, int capacity) throws IOException {
        change("PUT", pathOf(event), new EventEdit(EventDetails.of(event),
                new EventDetails(title, location, description, startTime, endTime, capacity)));
    }

    @Override
    public void cancelEvent(Event event) throws IOException {
        change("POST", pathOf(event) + "/cancel", null);
    }

    /** {@inheritDoc} 先取得最新的名單再匯出。 */
    @Override
    public void exportParticipants(Event event, Path target) throws IOException {
        sync();
        super.exportParticipants(find(event.getId()), target);
    }

    private Event find(String id) {
        return getEvents().stream().filter(event -> event.getId().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("找不到這個活動"));
    }
}
