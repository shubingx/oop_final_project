package campus.service;

import campus.model.Admin;
import campus.model.Event;
import campus.model.Organizer;
import campus.model.RegisterResult;
import campus.model.Student;
import campus.model.User;
import campus.official.OfficialActivity;
import campus.official.OfficialRegistration;
import campus.official.SchoolRegistration;
import campus.storage.FileManager;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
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
public class EventManager {

    private static final int MAX_FAILURES = 5;
    private static final long LOCK_NANOS = Duration.ofSeconds(30).toNanos();
    private static final Pattern EVENT_ID = Pattern.compile("E(\\d{1,9})");
    private static final Comparator<Event> BY_START_TIME =
            Comparator.comparing(Event::getStartTime).thenComparing(Event::getId);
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
    /** 學生編號 → 官方活動編號 → 在學校官網的報名。 */
    private final Map<String, Map<Long, OfficialRegistration>> officialRegistrations = new LinkedHashMap<>();
    private User currentUser;

    /** 某個編號的登入失敗紀錄。 */
    private static final class FailedLogins {
        private int count;
        private long lockedAt;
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
    public LoginResult login(String id, String password) {
        String key = AccountRules.normalizeId(id);
        if (key.isEmpty()) {
            return LoginResult.BLANK_ID;
        }
        if (isLocked(key)) {
            return LoginResult.LOCKED;
        }
        User user = matchUser(id);
        if (!passwordMatches(user, password == null ? "" : password)) {
            return recordFailure(key);
        }
        failedLogins.remove(key);
        if (user.isDisabled()) {
            return LoginResult.DISABLED;
        }
        currentUser = user;
        return LoginResult.SUCCESS;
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
        if (nanoTime.getAsLong() - record.lockedAt < LOCK_NANOS) {
            return true;
        }
        failedLogins.remove(id);
        return false;
    }

    private LoginResult recordFailure(String id) {
        FailedLogins record = failedLogins.computeIfAbsent(id, key -> new FailedLogins());
        record.count++;
        if (record.count < MAX_FAILURES) {
            return LoginResult.INVALID;
        }
        record.lockedAt = nanoTime.getAsLong();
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
    public boolean isIdTaken(String id) {
        return matchUser(id) != null || reservedUserIds.contains(AccountRules.normalizeId(id));
    }

    /**
     * 學生自行註冊。主辦者帳號只能由管理者建立。
     *
     * @throws IllegalArgumentException 資料不合法或學號已有人使用
     */
    public Student registerStudent(String id, String name, String password, String confirmation) throws IOException {
        String studentId = AccountRules.requireId(id, "學號");
        AccountRules.requireName(name);
        AccountRules.requirePassword(password, confirmation);
        if (isIdTaken(studentId)) {
            throw new IllegalArgumentException("這個學號已經註冊過，忘記密碼請聯絡管理者");
        }
        String salt = PasswordHasher.newSalt();
        Student student = new Student(studentId, name, salt, hash(password, salt));
        addUser(student);
        saveUsersOrUndo(() -> users.remove(studentId));
        return student;
    }

    /** 目前使用者更換自己的密碼。 */
    public void changePassword(String current, String password, String confirmation) throws IOException {
        User user = currentUser;
        if (user == null) {
            throw new SecurityException("請先登入");
        }
        AccountRules.requirePassword(password, confirmation);
        if (!passwordMatches(user, current == null ? "" : current)) {
            throw new IllegalArgumentException("目前的密碼錯誤");
        }
        replacePassword(user, password);
    }

    private void replacePassword(User user, String password) throws IOException {
        String oldSalt = user.getSalt();
        String oldHash = user.getPasswordHash();
        String salt = PasswordHasher.newSalt();
        user.changePassword(salt, hash(password, salt));
        saveUsersOrUndo(() -> user.changePassword(oldSalt, oldHash));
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
    public void logout() {
        currentUser = null;
    }

    /** 目前登入的使用者；未登入時是 null。 */
    public User getCurrentUser() {
        return currentUser;
    }

    // ---- 瀏覽 ----

    /** 尚未結束、也沒有取消的活動，依開始時間由近到遠排列。 */
    public List<Event> listUpcoming() {
        return events.values().stream()
                .filter(event -> event.getStatus().isActive())
                .sorted(BY_START_TIME)
                .toList();
    }

    /** 還沒結束的排前面，由近到遠；結束或取消的放後面，最近的在前。 */
    private static List<Event> sortActiveFirst(List<Event> source) {
        List<Event> sorted = new ArrayList<>();
        source.stream().filter(event -> event.getStatus().isActive()).sorted(BY_START_TIME).forEach(sorted::add);
        source.stream().filter(event -> !event.getStatus().isActive()).sorted(BY_START_TIME.reversed())
                .forEach(sorted::add);
        return List.copyOf(sorted);
    }

    /** 在尚未結束的活動中，搜尋標題、地點、說明和主辦者；不分大小寫。 */
    public List<Event> search(String keyword) {
        String target = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        return listUpcoming().stream()
                .filter(event -> String.join("\n", event.getTitle(), event.getLocation(),
                                event.getDescription(), event.getOrganizer().getName())
                        .toLowerCase(Locale.ROOT).contains(target))
                .toList();
    }

    /** 搜尋在這段日期內（包含頭尾兩天）舉行的活動。 */
    public List<Event> search(String keyword, LocalDate from, LocalDate to) {
        return search(keyword).stream().filter(event -> event.occursBetween(from, to)).toList();
    }

    // ---- 學生 ----

    /** 目前學生的報名紀錄；已結束或取消的排在後面。 */
    public List<Event> listMyRegistrations() {
        return sortActiveFirst(requireStudent().getRegisteredEvents());
    }

    /** 目前學生已報名、而且時間和這個活動重疊的活動。 */
    public List<Event> listConflicts(Event event) {
        return requireStudent().getRegisteredEvents().stream()
                .filter(other -> other != event && other.getStatus().isActive() && other.overlaps(event))
                .sorted(BY_START_TIME).toList();
    }

    /** 目前學生還沒看過的活動變更通知。 */
    public List<String> listMyNotices() {
        return List.copyOf(notices.getOrDefault(requireStudent().getId(), Map.of()).values());
    }

    /** 目前學生看過通知後清除。 */
    public void clearMyNotices() throws IOException {
        String id = requireStudent().getId();
        Map<String, String> removed = notices.remove(id);
        if (removed != null) {
            saveOrUndo(() -> notices.put(id, removed));
        }
    }

    /** 替目前學生報名。 */
    public RegisterResult register(Event event) throws IOException {
        Student student = requireStudent();
        Runnable undo = undoAll(event.snapshot(), student.snapshot());
        RegisterResult result = student.registerEvent(event);
        if (result == RegisterResult.SUCCESS) {
            saveOrUndo(undo);
        }
        return result;
    }

    /** 取消目前學生的報名；沒有報名、活動已開始或已取消時回傳 false。 */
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

    // ---- 學生在學校官網的報名 ----

    /** 目前學生在學校官網的報名，依開始時間排列。活動內容是記下當時的。 */
    public List<OfficialRegistration> listMyOfficialRegistrations() {
        return officialRegistrations.getOrDefault(requireStudent().getId(), Map.of()).values().stream()
                .sorted(Comparator.comparing((OfficialRegistration mine) -> mine.activity().startTime())
                        .thenComparing(mine -> mine.activity().id()))
                .toList();
    }

    /** 目前學生在學校官網報名、而且時間和這個活動重疊的活動。 */
    public List<OfficialActivity> listOfficialConflicts(Event event) {
        return listMyOfficialRegistrations().stream().map(OfficialRegistration::activity)
                .filter(activity -> activity.overlaps(event.getStartTime(), event.getEndTime())).toList();
    }

    /** 記下目前學生自己回報的官網報名；已經記過時回傳 false。 */
    public boolean recordOfficialRegistration(OfficialActivity activity) throws IOException {
        String id = requireStudent().getId();
        if (!addOfficialRegistration(id, new OfficialRegistration(activity, ""))) {
            return false;
        }
        saveOrUndo(() -> officialRegistrations.get(id).remove(activity.id()));
        return true;
    }

    /** 移除目前學生的官網報名紀錄；不會取消學校那邊的報名。沒有紀錄時回傳 false。 */
    public boolean removeOfficialRegistration(long activityId) throws IOException {
        Map<Long, OfficialRegistration> mine = copyMyOfficialRegistrations();
        if (mine.remove(activityId) == null) {
            return false;
        }
        replaceMyOfficialRegistrations(mine);
        return true;
    }

    /**
     * 依學校的報名清單更新目前學生的紀錄。
     *
     * <p>清單上有的活動記下學校顯示的結果。之前從學校讀到、還沒結束而清單上已經沒有的，代表已取消，會移除；
     * 學生自己回報的不會移除。
     *
     * @param activities 目前公開的官方活動
     * @param school     學校「個人報名管理」的內容
     * @return 有變更的活動數
     */
    public int syncOfficialRegistrations(List<OfficialActivity> activities, List<SchoolRegistration> school)
            throws IOException {
        Map<Long, OfficialRegistration> before = copyMyOfficialRegistrations();
        Map<Long, OfficialActivity> known = new LinkedHashMap<>();
        before.values().forEach(mine -> known.put(mine.activity().id(), mine.activity()));
        activities.forEach(activity -> known.put(activity.id(), activity));

        Map<Long, OfficialRegistration> after = new LinkedHashMap<>(before);
        LocalDateTime now = LocalDateTime.now();
        int changes = 0;
        for (OfficialActivity activity : known.values()) {
            OfficialRegistration old = before.get(activity.id());
            SchoolRegistration found = school.stream().filter(entry -> entry.matches(activity)).findFirst().orElse(null);
            if (found != null) {
                String result = found.result(activity);
                if (old == null || !old.result().equals(result)) {
                    after.put(activity.id(), new OfficialRegistration(activity, result));
                    changes++;
                }
            } else if (old != null && old.isVerified() && !activity.hasEnded(now)) {
                after.remove(activity.id());
                changes++;
            }
        }
        if (changes > 0) {
            replaceMyOfficialRegistrations(after);
        }
        return changes;
    }

    private Map<Long, OfficialRegistration> copyMyOfficialRegistrations() {
        return new LinkedHashMap<>(officialRegistrations.getOrDefault(requireStudent().getId(), Map.of()));
    }

    private void replaceMyOfficialRegistrations(Map<Long, OfficialRegistration> registrations) throws IOException {
        String id = requireStudent().getId();
        Map<Long, OfficialRegistration> before = copyMyOfficialRegistrations();
        officialRegistrations.put(id, registrations);
        saveOrUndo(() -> officialRegistrations.put(id, before));
    }

    /** 加入官網報名紀錄，讀檔時也會使用；已經有時回傳 false。 */
    public boolean addOfficialRegistration(String studentId, OfficialRegistration registration) {
        return officialRegistrations.computeIfAbsent(studentId, key -> new LinkedHashMap<>())
                .putIfAbsent(registration.activity().id(), registration) == null;
    }

    /** 學生編號 → 官方活動編號 → 報名（唯讀），供存檔使用。 */
    public Map<String, Map<Long, OfficialRegistration>> getOfficialRegistrations() {
        return Collections.unmodifiableMap(officialRegistrations);
    }

    // ---- 主辦者 ----

    /** 目前主辦者的所有活動；已結束或取消的排在後面。 */
    public List<Event> listMyEvents() {
        return sortActiveFirst(requireOrganizer().getHostedEvents());
    }

    /**
     * 目前主辦者是否已有標題、地點和開始時間都相同的活動。
     *
     * @param except 正在編輯的活動，不和自己比較；null 代表建立新活動
     */
    public boolean hasSameEvent(String title, String location, LocalDateTime startTime, Event except) {
        return requireOrganizer().getHostedEvents().stream()
                .anyMatch(event -> event != except && event.getStatus().isActive()
                        && event.getTitle().equals(title.strip()) && event.getLocation().equals(location.strip())
                        && event.getStartTime().equals(startTime));
    }

    /** 由目前主辦者建立活動，編號自動產生。 */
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

    /** 查看報名名單，只有該活動的主辦者可以呼叫。 */
    public List<Student> listParticipants(Event event) {
        requireOwner(event);
        return event.getParticipants();
    }

    /** 把報名名單匯出成 Excel 能開啟的 CSV，只有該活動的主辦者可以呼叫。 */
    public void exportParticipants(Event event, Path target) throws IOException {
        requireOwner(event);
        storage.exportParticipants(event, target);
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

    // ---- 管理者 ----

    /** 編號或姓名包含關鍵字的所有帳號，依編號排列；只有管理者可以呼叫。 */
    public List<User> listAccounts(String keyword) {
        requireAdmin();
        String name = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        String id = AccountRules.normalizeId(keyword);
        return users.values().stream()
                .filter(user -> AccountRules.normalizeId(user.getId()).contains(id)
                        || user.getName().toLowerCase(Locale.ROOT).contains(name))
                .sorted(Comparator.comparing(User::getId))
                .toList();
    }

    /**
     * 由管理者建立帳號。
     *
     * @param role 角色代號，例如 {@link Organizer#ROLE}
     * @throws IllegalArgumentException 資料不合法或編號已有人使用
     */
    public User createAccount(String role, String id, String name, String password, String confirmation)
            throws IOException {
        requireAdmin();
        String accountId = AccountRules.requireId(id, "編號");
        AccountRules.requireName(name);
        AccountRules.requirePassword(password, confirmation);
        if (isIdTaken(accountId)) {
            throw new IllegalArgumentException("編號已有人使用（" + accountId + "）");
        }
        String salt = PasswordHasher.newSalt();
        User user = AccountRules.createUser(role, accountId, name, salt, hash(password, salt));
        addUser(user);
        saveUsersOrUndo(() -> users.remove(accountId));
        return user;
    }

    /** 由管理者替別人重設密碼，並解除登入錯誤造成的暫停。自己的密碼要用 {@link #changePassword}。 */
    public void resetPassword(User user, String password, String confirmation) throws IOException {
        requireOtherAccount(user, "自己的密碼請用「變更密碼」修改");
        AccountRules.requirePassword(password, confirmation);
        replacePassword(user, password);
        failedLogins.remove(AccountRules.normalizeId(user.getId()));
    }

    /** 由管理者停用或啟用帳號。不能停用自己，所以一定還有一個管理者能登入。 */
    public void setAccountDisabled(User user, boolean disabled) throws IOException {
        requireOtherAccount(user, "不能停用自己的帳號");
        boolean before = user.isDisabled();
        user.setDisabled(disabled);
        saveUsersOrUndo(() -> user.setDisabled(before));
    }

    // ---- 權限與復原 ----

    private Admin requireAdmin() {
        if (currentUser instanceof Admin admin) {
            return admin;
        }
        throw new SecurityException("只有管理者能執行這個操作");
    }

    private void requireOtherAccount(User user, String message) {
        if (user == requireAdmin()) {
            throw new IllegalArgumentException(message);
        }
    }

    private Student requireStudent() {
        if (currentUser instanceof Student student) {
            return student;
        }
        throw new SecurityException("只有學生能執行這個操作");
    }

    private Organizer requireOrganizer() {
        if (currentUser instanceof Organizer organizer) {
            return organizer;
        }
        throw new SecurityException("只有主辦者能執行這個操作");
    }

    private void requireOwner(Event event) {
        if (event.getOrganizer() != requireOrganizer()) {
            throw new SecurityException("只有這個活動的主辦者能執行這個操作");
        }
    }

    private void saveOrUndo(Runnable undo) throws IOException {
        try {
            save();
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

    public Collection<Event> getEvents() {
        return Collections.unmodifiableCollection(events.values());
    }
}
