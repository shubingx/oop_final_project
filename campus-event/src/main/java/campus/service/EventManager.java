package campus.service;

import campus.model.Event;
import campus.model.Organizer;
import campus.model.RegisterResult;
import campus.model.Student;
import campus.model.User;
import campus.storage.FileManager;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 系統的唯一入口：處理登入、權限、活動和報名，並在每次變更後存檔。
 * 存檔失敗時會復原變更，所以記憶體和檔案的內容保持一致。
 */
public class EventManager extends CampusService {

    private static final int MAX_FAILURES = 5;
    private static final int MAX_FAILURE_RECORDS = 10_000;
    private static final long LOCK_NANOS = Duration.ofSeconds(30).toNanos();
    private static final Pattern EVENT_ID = Pattern.compile("E(\\d{1,9})");
    private static final DateTimeFormatter NOTICE_TIME = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm");

    /** 帳號不存在時拿來計算的假資料，讓回應時間和密碼錯誤時相同。 */
    private static final String DUMMY_SALT = "AAAAAAAAAAAAAAAAAAAAAA==";
    private static final String DUMMY_HASH = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private final FileManager storage;
    private final LongSupplier nanoTime;
    // LinkedHashMap 保留檔案裡的順序，存檔後每一行的位置才不會亂跳。
    private final Map<String, User> users = new LinkedHashMap<>();
    private final Map<String, Event> events = new LinkedHashMap<>();
    private final Map<String, FailedLogins> failedLogins = new HashMap<>();
    /** 檔案裡有問題而沒載入的編號，不可以分配給別人。 */
    private final Set<String> reservedUserIds = new HashSet<>();
    private final Set<String> reservedEventIds = new HashSet<>();
    /** 學生編號 → 活動編號 → 還沒看過的變更通知。 */
    private final Map<String, Map<String, String>> notices = new LinkedHashMap<>();
    private volatile User currentUser;
    /** 每次成功變更活動、報名或通知後加一，伺服器用來判斷要不要傳新資料。 */
    private volatile long revision;

    /** 某個編號的登入失敗紀錄。 */
    private static final class FailedLogins {
        private int count;
        /** 最近一次嘗試的時間；達到上限後從這時開始暫停。 */
        private long lastAt;
    }

    public EventManager(FileManager storage) {
        this(storage, System::nanoTime);
    }

    /** 測試時可以換掉時鐘，不必真的等 30 秒。 */
    EventManager(FileManager storage, LongSupplier nanoTime) {
        this.storage = storage;
        this.nanoTime = nanoTime;
    }

    // ---- 載入與存檔 ----

    /**
     * 讀取所有資料，啟動時呼叫一次。
     *
     * @return 要提示使用者的訊息；沒有問題時是空清單
     */
    public List<String> load() throws IOException {
        return storage.load(this);
    }

    /** 儲存所有資料。每次變更後會自動呼叫，關閉視窗前再呼叫一次。 */
    public void save() throws IOException {
        storage.save(this);
    }

    /** 加入一位使用者，編號不可重複。 */
    public void addUser(User user) {
        if (users.putIfAbsent(user.getId(), user) != null) {
            throw new IllegalArgumentException("編號重複（" + user.getId() + "）");
        }
    }

    /** 加入一個活動，編號不可重複。 */
    public void addEvent(Event event) {
        if (events.putIfAbsent(event.getId(), event) != null) {
            throw new IllegalArgumentException("編號重複（" + event.getId() + "）");
        }
    }

    /** 記下檔案裡有問題的帳號編號，避免被別人註冊走。 */
    public void reserveUserId(String id) {
        reservedUserIds.add(AccountRules.normalizeId(id));
    }

    /** 記下檔案裡有問題的活動編號，避免新活動用到相同編號。 */
    public void reserveEventId(String id) {
        reservedEventIds.add(id.strip());
    }

    // ---- 登入 ----

    /** 登入；成功後會記住目前使用者。同一編號連續錯 5 次會暫停 30 秒。 */
    @Override
    public LoginResult login(String id, String password) {
        Authentication authentication = authenticate(id, password);
        if (authentication.result() == LoginResult.SUCCESS) {
            currentUser = authentication.user();
        }
        return authentication.result();
    }

    /** 驗證的結果；沒有成功時 user 是 null。 */
    public record Authentication(LoginResult result, User user) {
    }

    /**
     * 檢查帳號密碼，但不改變目前使用者。伺服器會從多個執行緒同時呼叫；
     * 雜湊很慢，所以計算時不鎖住其他人的操作。
     */
    public Authentication authenticate(String id, String password) {
        String key = AccountRules.normalizeId(id);
        if (key.isEmpty()) {
            return new Authentication(LoginResult.BLANK_ID, null);
        }
        User user;
        LoginResult failure;
        synchronized (this) {
            if (isLocked(key)) {
                return new Authentication(LoginResult.LOCKED, null);
            }
            // 先當成失敗計入，成功再清除；同時送出很多次嘗試也不能避開鎖定。
            failure = recordFailure(key);
            user = matchUser(id);
        }
        if (!passwordMatches(user, password == null ? "" : password)) {
            return new Authentication(failure, null);
        }
        synchronized (this) {
            failedLogins.remove(key);
        }
        return new Authentication(LoginResult.SUCCESS, user);
    }

    /** 先找完全相同的編號；找不到時忽略大小寫和全形半形。 */
    private User matchUser(String id) {
        User exact = users.get(id.strip());
        if (exact != null) {
            return exact;
        }
        String key = AccountRules.normalizeId(id);
        return users.values().stream().filter(user -> AccountRules.normalizeId(user.getId()).equals(key))
                .findFirst().orElse(null);
    }

    private boolean isLocked(String id) {
        FailedLogins record = failedLogins.get(id);
        if (record == null || record.count < MAX_FAILURES) {
            return false;
        }
        if (nanoTime.getAsLong() - record.lastAt < LOCK_NANOS) {
            return true;
        }
        failedLogins.remove(id);
        return false;
    }

    private LoginResult recordFailure(String id) {
        if (failedLogins.size() >= MAX_FAILURE_RECORDS) {
            // 有人用大量不同的編號嘗試時，清掉過期的紀錄，避免用光記憶體。
            failedLogins.values().removeIf(record -> nanoTime.getAsLong() - record.lastAt >= LOCK_NANOS);
        }
        FailedLogins record = failedLogins.computeIfAbsent(id, key -> new FailedLogins());
        record.count++;
        record.lastAt = nanoTime.getAsLong();
        if (record.count < MAX_FAILURES) {
            return LoginResult.INVALID;
        }
        return LoginResult.LOCKED;
    }

    private static boolean passwordMatches(User user, String password) {
        boolean canLogin = user != null && !user.getSalt().isEmpty() && !user.getPasswordHash().isEmpty();
        try {
            boolean matches = PasswordHasher.verify(password,
                    canLogin ? user.getSalt() : DUMMY_SALT,
                    canLogin ? user.getPasswordHash() : DUMMY_HASH);
            return canLogin && matches;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("這個 Java 環境不支援 PBKDF2", e);
        }
    }

    // ---- 帳號 ----

    /** 編號是否已有人使用，不分大小寫；檔案裡資料有問題的帳號也算。 */
    public synchronized boolean isIdTaken(String id) {
        return matchUser(id) != null || reservedUserIds.contains(AccountRules.normalizeId(id));
    }

    /**
     * 學生自行註冊。主辦者帳號只能由管理者建立。
     *
     * @throws IllegalArgumentException 資料不合法或學號已有人使用
     */
    @Override
    public Student registerStudent(String id, String name, String password, String confirmation) throws IOException {
        String studentId = AccountRules.requireStudentId(id);
        AccountRules.requireName(name);
        AccountRules.requirePassword(password, confirmation);
        requireUnusedId(studentId);
        String salt = PasswordHasher.newSalt();
        Student student = new Student(studentId, name, salt, hash(password, salt));
        synchronized (this) {
            // 計算雜湊時可能有人註冊了同一個學號，所以再檢查一次。
            requireUnusedId(studentId);
            addUser(student);
            saveUsersOrUndo(() -> users.remove(studentId));
        }
        return student;
    }

    private void requireUnusedId(String id) {
        if (isIdTaken(id)) {
            throw new IllegalArgumentException("這個學號已經註冊過，忘記密碼請聯絡管理者");
        }
    }

    /** 目前使用者更換自己的密碼。 */
    @Override
    public void changePassword(String current, String password, String confirmation) throws IOException {
        if (currentUser == null) {
            throw new SecurityException("請先登入");
        }
        changePassword(currentUser, current, password, confirmation);
    }

    /** 更換指定使用者的密碼，仍然要通過目前密碼的檢查；供伺服器使用。 */
    public void changePassword(User user, String current, String password, String confirmation) throws IOException {
        AccountRules.requirePassword(password, confirmation);
        if (!passwordMatches(user, current == null ? "" : current)) {
            throw new IllegalArgumentException("目前的密碼錯誤");
        }
        String salt = PasswordHasher.newSalt();
        String hash = hash(password, salt);
        synchronized (this) {
            String oldSalt = user.getSalt();
            String oldHash = user.getPasswordHash();
            user.changePassword(salt, hash);
            saveUsersOrUndo(() -> user.changePassword(oldSalt, oldHash));
        }
    }

    private static String hash(String password, String salt) {
        try {
            return PasswordHasher.hash(password, salt);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("這個 Java 環境不支援 PBKDF2", e);
        }
    }

    private void saveUsersOrUndo(Runnable undo) throws IOException {
        try {
            storage.saveUsers(this);
        } catch (IOException | RuntimeException e) {
            undo.run();
            throw e;
        }
    }

    /** 登出並清除目前使用者。 */
    @Override
    public void logout() {
        currentUser = null;
    }

    /** 目前登入的使用者；未登入時是 null。 */
    @Override
    public User getCurrentUser() {
        return currentUser;
    }

    // ---- 學生 ----

    /** 目前學生還沒看過的活動變更通知。 */
    @Override
    public List<String> listMyNotices() {
        return List.copyOf(notices.getOrDefault(requireStudent().getId(), Map.of()).values());
    }

    /** {@inheritDoc} 只清除看過的，在這之後才產生的通知會留著。 */
    @Override
    public void clearMyNotices(List<String> seen) throws IOException {
        Map<String, String> mine = notices.get(requireStudent().getId());
        if (mine == null) {
            return;
        }
        Runnable undo = snapshotNotices();
        if (mine.values().removeIf(seen::contains)) {
            saveOrUndo(undo);
        }
    }

    /** 替目前學生報名。 */
    @Override
    public RegisterResult register(Event event) throws IOException {
        Student student = requireStudent();
        Runnable undo = undoAll(event.snapshot(), student.snapshot());
        RegisterResult result = student.registerEvent(event);
        if (result == RegisterResult.SUCCESS) {
            saveOrUndo(undo);
        }
        return result;
    }

    /** 取消目前學生的報名；沒有報名或活動已開始時回傳 false。 */
    @Override
    public boolean cancel(Event event) throws IOException {
        Student student = requireStudent();
        Runnable undo = undoAll(undoAll(event.snapshot(), student.snapshot()), snapshotNotices());
        boolean cancelled = student.cancelEvent(event);
        if (cancelled) {
            notices.getOrDefault(student.getId(), new HashMap<>()).remove(event.getId());
            saveOrUndo(undo);
        }
        return cancelled;
    }

    // ---- 主辦者 ----

    /** 由目前主辦者建立活動，編號自動產生。 */
    @Override
    public Event createEvent(String title, String location, String description,
                             LocalDateTime startTime, LocalDateTime endTime, int capacity) throws IOException {
        Organizer organizer = requireOrganizer();
        Runnable undoOrganizer = organizer.snapshot();
        Event event = organizer.createEvent(nextEventId(), title, location, description,
                startTime, endTime, capacity);
        addEvent(event);
        saveOrUndo(undoAll(undoOrganizer, () -> events.remove(event.getId())));
        return event;
    }

    /** 編輯目前主辦者自己的活動；時間或地點改變時，會通知已報名的學生。 */
    @Override
    public void editEvent(Event event, String title, String location, String description,
                          LocalDateTime startTime, LocalDateTime endTime, int capacity) throws IOException {
        Organizer organizer = requireOrganizer();
        Runnable undo = undoAll(event.snapshot(), snapshotNotices());
        String oldLocation = event.getLocation();
        LocalDateTime oldStart = event.getStartTime();
        LocalDateTime oldEnd = event.getEndTime();
        organizer.editEvent(event, title, location, description, startTime, endTime, capacity);
        if (!oldLocation.equals(event.getLocation()) || !oldStart.equals(event.getStartTime())
                || !oldEnd.equals(event.getEndTime())) {
            notifyParticipants(event, "「" + event.getTitle() + "」的時間或地點有變更：現在是 "
                    + NOTICE_TIME.format(event.getStartTime()) + " 到 " + NOTICE_TIME.format(event.getEndTime())
                    + "，地點 " + event.getLocation());
        }
        saveOrUndo(undo);
    }

    /** 取消目前主辦者自己的活動，並通知已報名的學生。 */
    @Override
    public void cancelEvent(Event event) throws IOException {
        Organizer organizer = requireOrganizer();
        Runnable undo = undoAll(event.snapshot(), snapshotNotices());
        organizer.cancelEvent(event);
        notifyParticipants(event, "「" + event.getTitle() + "」已取消，原訂 "
                + NOTICE_TIME.format(event.getStartTime()) + " 舉行");
        saveOrUndo(undo);
    }

    private void notifyParticipants(Event event, String message) {
        event.getParticipants().forEach(student -> addNotice(student.getId(), event.getId(), message));
    }

    /** 加入通知；同一活動只留最新的一則。讀檔時也會使用。 */
    public void addNotice(String studentId, String eventId, String message) {
        notices.computeIfAbsent(studentId, key -> new LinkedHashMap<>()).put(eventId, message);
    }

    /** 學生編號 → 活動編號 → 通知內容（唯讀），供存檔使用。 */
    public Map<String, Map<String, String>> getNotices() {
        return Collections.unmodifiableMap(notices);
    }

    private Runnable snapshotNotices() {
        Map<String, Map<String, String>> saved = new LinkedHashMap<>();
        notices.forEach((student, messages) -> saved.put(student, new LinkedHashMap<>(messages)));
        return () -> {
            notices.clear();
            notices.putAll(saved);
        };
    }

    /** 用「目前最大編號 + 1」，避免日後能刪除活動時編號重複。 */
    private String nextEventId() {
        int max = Stream.concat(events.keySet().stream(), reservedEventIds.stream())
                .map(EVENT_ID::matcher)
                .filter(Matcher::matches)
                .mapToInt(matcher -> Integer.parseInt(matcher.group(1)))
                .max().orElse(0);
        return String.format(Locale.ROOT, "E%03d", max + 1);
    }

    // ---- 伺服器：替不同的使用者執行 ----

    /** 可能因為權限、輸入或存檔而失敗的操作。 */
    @FunctionalInterface
    public interface Operation<T> {
        T run() throws IOException;
    }

    /**
     * 以指定使用者的身分執行操作。一次只執行一個，所以檢查名額和加入名單之間不會被別人插隊。
     */
    public synchronized <T> T runAs(User user, Operation<T> operation) throws IOException {
        User previous = currentUser;
        currentUser = user;
        try {
            return operation.run();
        } finally {
            currentUser = previous;
        }
    }

    /** 活動、報名和通知的版本；數字沒變就代表內容沒變。 */
    public long getRevision() {
        return revision;
    }

    // ---- 復原 ----

    private void saveOrUndo(Runnable undo) throws IOException {
        try {
            save();
            revision++;
        } catch (IOException | RuntimeException e) {
            undo.run();
            restoreFiles(e);
            throw e;
        }
    }

    /** 一次操作可能寫入多個檔案；有的已經寫好、有的失敗時，把寫好的也換回原本的內容。 */
    private void restoreFiles(Exception cause) {
        try {
            save();
        } catch (IOException | RuntimeException e) {
            cause.addSuppressed(e);
        }
    }

    private static Runnable undoAll(Runnable first, Runnable second) {
        return () -> {
            first.run();
            second.run();
        };
    }

    // ---- 供存檔使用的查詢 ----

    /** 用編號找使用者；不存在時是 null。 */
    public User findUser(String id) {
        return users.get(id);
    }

    /** 用編號找活動；不存在時是 null。 */
    public Event findEvent(String id) {
        return events.get(id);
    }

    public Collection<User> getUsers() {
        return Collections.unmodifiableCollection(users.values());
    }

    @Override
    public Collection<Event> getEvents() {
        return Collections.unmodifiableCollection(events.values());
    }
}
