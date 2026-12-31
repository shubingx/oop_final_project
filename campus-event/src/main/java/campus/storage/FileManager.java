package campus.storage;

import campus.model.Admin;
import campus.model.Event;
import campus.model.Organizer;
import campus.model.Student;
import campus.model.User;
import campus.official.OfficialActivity;
import campus.official.OfficialRegistration;
import campus.official.RegistrationState;
import campus.service.AccountRules;
import campus.service.EventManager;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;

/** 讀寫 users、events、registrations、notices、official 五個 UTF-8 CSV 檔。 */
public class FileManager implements AutoCloseable {

    /** 執行中會鎖定的檔案；只要開啟過就會留下。 */
    static final String LOCK_FILE = ".lock";
    private static final String BOM = "\uFEFF";
    /** 活動說明的換行在檔案裡改用這個字元，一個活動才會維持一行。讀取時由 {@link Event} 換回來。 */
    private static final char STORED_LINE_BREAK = '\u2028';
    /** 停用的帳號在行尾多這一欄；沒有停用的行和舊版格式相同，舊檔案不必轉換。 */
    private static final String DISABLED = "disabled";
    private static final int EVENT_FIELDS = 9;
    private static final int OFFICIAL_FIELDS = 8;
    /** 1.5 以前沒有 result 欄位的官網報名檔標題。 */
    private static final String OLD_OFFICIAL_HEADER =
            "studentId,activityId,startTime,endTime,location,organizer,title";
    /** 1.2 以前沒有 cancelled 欄位的活動檔標題。 */
    private static final String OLD_EVENTS_HEADER =
            "id,title,location,startTime,endTime,capacity,organizerId,description";
    private static final int REPLACE_ATTEMPTS = 5;
    private static final long REPLACE_RETRY_MILLIS = 100;

    private final Path directory;
    private final DataFile users;
    private final DataFile events;
    private final DataFile registrations;
    private final DataFile notices;
    private final DataFile official;
    private FileChannel lockChannel;

    /** 一個 CSV 檔，以及判斷「要不要寫入」所需的紀錄。 */
    private static final class DataFile {
        private final Path path;
        private final String header;
        /** 有問題的資料行。系統不使用，但存檔時原樣寫回，修正後就能恢復。 */
        private final List<String> rejected = new ArrayList<>();
        /** 上次讀寫後，磁碟上的內容；用來發現檔案被其他程式改過。 */
        private String onDisk;
        /** 上次讀寫後，系統會寫出的內容；null 代表下次一定要寫入。 */
        private String saved;

        private DataFile(Path path, String header) {
            this.path = path;
            this.header = header;
        }

        private String name() {
            return path.getFileName().toString();
        }
    }

    /** @param directory 存放 CSV 檔的資料夾，不存在時會自動建立 */
    public FileManager(Path directory) {
        this.directory = directory;
        users = new DataFile(directory.resolve("users.csv"), "id,name,role,salt,passwordHash");
        events = new DataFile(directory.resolve("events.csv"),
                "id,title,location,startTime,endTime,capacity,organizerId,cancelled,description");
        registrations = new DataFile(directory.resolve("registrations.csv"), "eventId,studentId");
        notices = new DataFile(directory.resolve("notices.csv"), "studentId,eventId,message");
        official = new DataFile(directory.resolve("official.csv"),
                "studentId,activityId,startTime,endTime,location,organizer,result,title");
    }

    // ---- 避免兩個程式同時修改 ----

    /** 鎖定資料夾；已被另一個執行中的程式鎖定時回傳 false。 */
    public boolean tryLock() throws IOException {
        Files.createDirectories(directory);
        FileChannel channel = FileChannel.open(directory.resolve(LOCK_FILE),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = null;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException e) {
            // 同一個 Java 程式裡已經鎖定，視為鎖定失敗。
        } finally {
            if (lock == null) {
                channel.close();
            }
        }
        if (lock == null) {
            return false;
        }
        lockChannel = channel;
        return true;
    }

    /** 解除鎖定。 */
    @Override
    public void close() throws IOException {
        if (lockChannel != null) {
            lockChannel.close();
            lockChannel = null;
        }
    }

    // ---- 讀取 ----

    /**
     * 依序讀取使用者、活動、報名紀錄，後面的資料要靠前面的編號找物件。
     * 有問題的行不會載入，但會留在檔案裡，不影響其他資料。
     *
     * @return 要提示使用者的訊息
     * @throws IOException 檔案無法讀取，此時不應繼續使用系統，以免蓋掉原本的資料
     */
    public List<String> load(EventManager manager) throws IOException {
        Files.createDirectories(directory);
        List<String> warnings = new ArrayList<>();
        loadFile(users, line -> manager.addUser(parseUser(line)), warnings);
        users.rejected.forEach(line -> manager.reserveUserId(firstField(line)));
        loadFile(events, line -> parseEvent(line, manager), warnings);
        events.rejected.forEach(line -> manager.reserveEventId(firstField(line)));
        loadFile(registrations, line -> parseRegistration(line, manager), warnings);
        loadFile(notices, line -> parseNotice(line, manager), warnings);
        loadFile(official, line -> parseOfficial(line, manager), warnings);
        rememberSaved(users, serializeUsers(manager));
        rememberSaved(events, serializeEvents(manager));
        rememberSaved(registrations, serializeRegistrations(manager));
        rememberSaved(notices, serializeNotices(manager));
        rememberSaved(official, serializeOfficial(manager));

        for (Event event : manager.getEvents()) {
            if (event.getParticipants().size() > event.getCapacity()) {
                warnings.add("活動 " + event.getId() + "「" + event.getTitle() + "」的報名人數超過名額，請確認名單");
            }
        }
        return warnings;
    }

    private void loadFile(DataFile file, Consumer<String> parser, List<String> warnings) throws IOException {
        if (Files.notExists(file.path)) {
            replace(file.path, file.header + "\n");
        }
        file.onDisk = readUtf8(file.path);
        file.saved = "";
        String text = file.onDisk.startsWith(BOM) ? file.onDisk.substring(1) : file.onDisk;
        List<String> lines = text.lines().toList();
        file.rejected.clear();
        String first = lines.isEmpty() ? "" : lines.get(0).strip();
        // 有停用的帳號時，Excel 存檔會在標題列尾端補逗號。
        boolean hasHeader = first.replaceAll(",+$", "").equals(file.header);
        boolean oldHeader = file == events && first.equals(OLD_EVENTS_HEADER);
        boolean oldOfficial = file == official && first.equals(OLD_OFFICIAL_HEADER);
        boolean oldEvents = oldHeader || (file == events && !first.equals(file.header) && !hasCancelledField(first));
        boolean dropped = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || (i == 0 && (oldHeader || oldOfficial || hasHeader))) {
                continue;
            }
            if (i == 0) {
                warnings.add(file.name() + " 第 1 行不是正確的標題列，已當成資料讀取");
            }
            try {
                parser.accept(upgrade(line, oldEvents, oldOfficial));
            } catch (RedundantLineException e) {
                dropped = true;
                warnings.add(file.name() + " 第 " + (i + 1) + " 行是多餘的，會在下次存檔時移除：" + e.getMessage());
            } catch (IllegalArgumentException e) {
                file.rejected.add(upgrade(line, oldEvents, oldOfficial));
                warnings.add(file.name() + " 第 " + (i + 1) + " 行有問題，暫不使用：" + e.getMessage());
            }
        }
        if (dropped) {
            backUp(file);
            file.saved = null;
        }
    }

    /** 內容重複、刪掉也不會遺失資料的行。 */
    private static final class RedundantLineException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        private RedundantLineException(String message) {
            super(message);
        }
    }

    private static String firstField(String line) {
        return line.split(",", 2)[0];
    }

    private static boolean hasCancelledField(String line) {
        String[] fields = line.split(",", EVENT_FIELDS);
        return fields.length == EVENT_FIELDS && fields[7].strip().matches("true|false");
    }

    private static String upgrade(String line, boolean oldEvents, boolean oldOfficial) {
        return oldEvents ? addCancelledField(line) : oldOfficial ? addResultField(line) : line;
    }

    /** 把舊格式的官網報名行換成新格式；欄位不足的行維持原樣。 */
    private static String addResultField(String line) {
        String[] fields = line.split(",", OFFICIAL_FIELDS - 1);
        if (fields.length < OFFICIAL_FIELDS - 1) {
            return line;
        }
        String title = fields[OFFICIAL_FIELDS - 2];
        return line.substring(0, line.length() - title.length()) + "," + title;
    }

    /** 把舊格式的活動行換成新格式；欄位不足的行維持原樣。 */
    private static String addCancelledField(String line) {
        String[] fields = line.split(",", EVENT_FIELDS - 1);
        if (fields.length < EVENT_FIELDS - 1) {
            return line;
        }
        String description = fields[EVENT_FIELDS - 2];
        return line.substring(0, line.length() - description.length()) + "false," + description;
    }

    /** 沒有移除任何一行時，記下目前內容，之後內容不變就不必重寫檔案。 */
    private static void rememberSaved(DataFile file, String content) {
        if (file.saved != null) {
            file.saved = content;
        }
    }

    private static User parseUser(String line) {
        String[] fields = split(line, 5);
        String id = fields[0];
        String name = fields[1];
        String salt = fields[3].strip();
        String[] rest = fields[4].split(",", 2);
        String hash = rest[0].strip();
        String state = rest.length < 2 ? "" : rest[1].strip();
        if (!state.isEmpty() && !state.equals(DISABLED)) {
            throw new IllegalArgumentException("密碼後面的欄位只能是 " + DISABLED + " 或空白");
        }
        try {
            Base64.getDecoder().decode(salt);
            Base64.getDecoder().decode(hash);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("密碼欄位格式錯誤", e);
        }
        User user = AccountRules.createUser(fields[2].strip(), id, name, salt, hash);
        user.setDisabled(!state.isEmpty());
        return user;
    }

    private static void parseEvent(String line, EventManager manager) {
        String[] fields = split(line, EVENT_FIELDS);
        if (manager.findEvent(fields[0].strip()) != null) {
            throw new IllegalArgumentException("編號重複（" + fields[0] + "）");
        }
        if (!(manager.findUser(fields[6].strip()) instanceof Organizer organizer)) {
            throw new IllegalArgumentException("找不到主辦者（" + fields[6] + "）");
        }
        LocalDateTime start = parseTime(fields[3]);
        LocalDateTime end = parseTime(fields[4]);
        int capacity = parseCapacity(fields[5]);
        manager.addEvent(switch (fields[7].strip()) {
            case "false" -> organizer.restoreEvent(fields[0], fields[1], fields[2], fields[8], start, end, capacity);
            case "true" ->
                    organizer.restoreCancelledEvent(fields[0], fields[1], fields[2], fields[8], start, end, capacity);
            default -> throw new IllegalArgumentException("cancelled 只能是 true 或 false（" + fields[7] + "）");
        });
    }

    private static void parseRegistration(String line, EventManager manager) {
        String[] fields = split(line, 2);
        Event event = manager.findEvent(fields[0].strip());
        if (event == null) {
            throw new IllegalArgumentException("找不到活動（" + fields[0] + "）");
        }
        if (!(manager.findUser(fields[1].strip()) instanceof Student student)) {
            throw new IllegalArgumentException("找不到學生（" + fields[1] + "）");
        }
        if (event.getParticipants().contains(student)) {
            throw new RedundantLineException("重複報名");
        }
        student.restoreRegistration(event);
    }

    private static void parseNotice(String line, EventManager manager) {
        String[] fields = split(line, 3);
        if (!(manager.findUser(fields[0].strip()) instanceof Student student)) {
            throw new IllegalArgumentException("找不到學生（" + fields[0] + "）");
        }
        Event event = manager.findEvent(fields[1].strip());
        if (event == null) {
            throw new IllegalArgumentException("找不到活動（" + fields[1] + "）");
        }
        manager.addNotice(student.getId(), event.getId(), fields[2]);
    }

    /** 學校官網的報名。只存顯示需要的內容，名額和狀態以學校網站當時的為準。 */
    private static void parseOfficial(String line, EventManager manager) {
        String[] fields = split(line, OFFICIAL_FIELDS);
        if (!(manager.findUser(fields[0].strip()) instanceof Student student)) {
            throw new IllegalArgumentException("找不到學生（" + fields[0] + "）");
        }
        long id = parseActivityId(fields[1]);
        LocalDateTime end = fields[3].isBlank() ? null : parseTime(fields[3]);
        OfficialActivity activity = new OfficialActivity(id, fields[7], parseTime(fields[2]), end, fields[4], fields[5],
                "", RegistrationState.UNKNOWN, -1, 0, "", OfficialActivity.detailsOf(id));
        if (!manager.addOfficialRegistration(student.getId(),
                new OfficialRegistration(activity, fields[6].strip()))) {
            throw new RedundantLineException("重複的官網報名");
        }
    }

    private static long parseActivityId(String text) {
        if (!text.strip().matches("[1-9]\\d{0,17}")) {
            throw new IllegalArgumentException("官方活動編號錯誤（" + text + "）");
        }
        return Long.parseLong(text.strip());
    }

    /** 切成固定的欄位數；最後一欄可以含有逗號，讓活動說明不會被拆錯。 */
    private static String[] split(String line, int count) {
        String[] fields = line.split(",", count);
        if (fields.length != count) {
            throw new IllegalArgumentException("欄位數量不足");
        }
        return fields;
    }

    private static LocalDateTime parseTime(String text) {
        try {
            return LocalDateTime.parse(text.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("時間格式錯誤（" + text + "）", e);
        }
    }

    private static int parseCapacity(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("名額不是整數（" + text + "）", e);
        }
    }

    private static String readUtf8(Path path) throws IOException {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (CharacterCodingException e) {
            throw new IOException(path.getFileName() + " 不是 UTF-8 編碼，請用原本的編碼開啟後另存成 UTF-8", e);
        }
    }

    // ---- 寫入 ----

    /** 儲存所有資料，只寫入內容有變更的檔案。 */
    public void save(EventManager manager) throws IOException {
        // 註冊和改密碼會用 saveUsers 另外存檔；users.csv 若在執行期間被管理者改過，就保留管理者的版本。
        if (!isChangedOutside(users)) {
            saveFile(users, serializeUsers(manager));
        }
        saveFile(events, serializeEvents(manager));
        saveFile(registrations, serializeRegistrations(manager));
        saveFile(notices, serializeNotices(manager));
        saveFile(official, serializeOfficial(manager));
    }

    /**
     * 註冊或改密碼後儲存帳號。
     *
     * @throws IOException 無法寫入，或帳號檔在執行期間被其他程式改過；此時不會蓋掉對方的修改
     */
    public void saveUsers(EventManager manager) throws IOException {
        if (isChangedOutside(users)) {
            throw new IOException("users.csv 已被其他程式修改，請重新啟動系統後再試一次");
        }
        saveFile(users, serializeUsers(manager));
    }

    private static boolean isChangedOutside(DataFile file) throws IOException {
        return Files.exists(file.path) && !Files.readString(file.path).equals(file.onDisk);
    }

    private void saveFile(DataFile file, String content) throws IOException {
        if (content.equals(file.saved) && Files.exists(file.path)) {
            return;
        }
        if (isChangedOutside(file)) {
            backUp(file);
        }
        replace(file.path, content);
        file.onDisk = content;
        file.saved = content;
    }

    private String serializeUsers(EventManager manager) {
        StringBuilder text = new StringBuilder(users.header).append('\n');
        for (User user : manager.getUsers()) {
            text.append(toLine(user)).append('\n');
        }
        return finish(text, users);
    }

    private static String toLine(User user) {
        return String.join(",", user.getId(), user.getName(), user.getRole(),
                user.getSalt(), user.getPasswordHash()) + (user.isDisabled() ? "," + DISABLED : "");
    }

    private String serializeEvents(EventManager manager) {
        StringBuilder text = new StringBuilder(events.header).append('\n');
        for (Event event : manager.getEvents()) {
            text.append(String.join(",", event.getId(), event.getTitle(), event.getLocation(),
                    event.getStartTime().toString(), event.getEndTime().toString(),
                    Integer.toString(event.getCapacity()), event.getOrganizer().getId(),
                    Boolean.toString(event.isCancelled()),
                    event.getDescription().replace('\n', STORED_LINE_BREAK))).append('\n');
        }
        return finish(text, events);
    }

    private String serializeRegistrations(EventManager manager) {
        StringBuilder text = new StringBuilder(registrations.header).append('\n');
        for (Event event : manager.getEvents()) {
            for (Student student : event.getParticipants()) {
                text.append(event.getId()).append(',').append(student.getId()).append('\n');
            }
        }
        return finish(text, registrations);
    }

    private String serializeNotices(EventManager manager) {
        StringBuilder text = new StringBuilder(notices.header).append('\n');
        manager.getNotices().forEach((student, messages) -> messages.forEach((event, message) ->
                text.append(String.join(",", student, event, message)).append('\n')));
        return finish(text, notices);
    }

    private String serializeOfficial(EventManager manager) {
        StringBuilder text = new StringBuilder(official.header).append('\n');
        manager.getOfficialRegistrations().forEach((student, activities) -> activities.forEach((id, mine) -> {
            OfficialActivity activity = mine.activity();
            text.append(String.join(",", student, id.toString(), activity.startTime().toString(),
                    activity.endTime() == null ? "" : activity.endTime().toString(),
                    withoutComma(activity.location()), withoutComma(activity.organizer()), mine.result(),
                    activity.title())).append('\n');
        }));
        return finish(text, official);
    }

    /** 學校網站的地點和單位可能含有半形逗號，換成全形才不會拆錯欄位。 */
    private static String withoutComma(String text) {
        return text.replace(',', '，');
    }

    /** 把有問題的行原樣接在最後。 */
    private static String finish(StringBuilder text, DataFile file) {
        file.rejected.forEach(line -> text.append(line).append('\n'));
        return text.toString();
    }

    /** 先寫暫存檔，確認完整後才取代原檔，避免寫到一半當掉而毀掉資料。 */
    private static void replace(Path target, String content) throws IOException {
        Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            writeFully(temporary, content);
            moveWithRetry(temporary, target);
        } finally {
            // 成功時暫存檔已經改名，這裡只會清掉失敗時留下的檔案。
            if (Files.isRegularFile(temporary)) {
                Files.delete(temporary);
            }
        }
    }

    private static void writeFully(Path path, String content) throws IOException {
        try (PrintWriter writer = new PrintWriter(path.toFile(), StandardCharsets.UTF_8)) {
            writer.print(content);
            // PrintWriter 寫入失敗不會丟出例外，要主動檢查。
            if (writer.checkError()) {
                throw new IOException("無法寫入 " + path.getFileName() + "，請確認磁碟空間");
            }
        }
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE)) {
            channel.force(true); // 確定寫進磁碟，斷電也不會留下空檔
        }
    }

    /** Windows 的防毒或同步軟體可能短暫占用檔案，所以稍等後再試幾次。 */
    private static void moveWithRetry(Path source, Path target) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (FileSystemException e) {
                if (attempt == REPLACE_ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(REPLACE_RETRY_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /** 備份成 .bak；已有內容不同的備份時改用 .bak1、.bak2……，不蓋掉舊的。 */
    private static void backUp(DataFile file) throws IOException {
        Path backup = file.path.resolveSibling(file.name() + ".bak");
        for (int i = 1; Files.exists(backup); i++) {
            if (Files.mismatch(file.path, backup) == -1) {
                return;
            }
            backup = file.path.resolveSibling(file.name() + ".bak" + i);
        }
        Files.copy(file.path, backup);
    }

    // ---- 匯出與新增帳號 ----

    /** 匯出報名名單。加上 BOM 並使用 CRLF，Excel 開啟時中文才不會變成亂碼。 */
    public void exportParticipants(Event event, Path target) throws IOException {
        StringBuilder text = new StringBuilder(BOM).append("學號,姓名\r\n");
        for (Student student : event.getParticipants()) {
            text.append(toCell(student.getId())).append(',').append(toCell(student.getName())).append("\r\n");
        }
        replace(target, text.toString());
    }

    /** 開頭像公式的內容加上單引號，避免試算表把它當成公式執行。 */
    private static String toCell(String value) {
        return "=+-@".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
    }

    /** 在 users.csv 最後加上一個帳號，供新增帳號工具使用。 */
    public void appendUser(User user) throws IOException {
        String current = readUtf8(users.path);
        String separator = current.isEmpty() || current.endsWith("\n") ? "" : "\n";
        replace(users.path, current + separator + toLine(user) + "\n");
    }

    /**
     * 換掉 users.csv 裡某個帳號的密碼，供帳號管理工具使用。密碼欄位損壞的帳號也能用這個方法修復。
     *
     * @param id 不分大小寫
     * @return 帳號的姓名
     * @throws IllegalArgumentException 找不到帳號，或那一行缺少姓名、角色
     */
    public String replacePassword(String id, String salt, String hash) throws IOException {
        List<String> lines = new ArrayList<>(readUtf8(users.path).lines().toList());
        List<String> ids = lines.stream().map(line -> firstField(line).replace(BOM, "").strip()).toList();
        int index = ids.indexOf(id.strip());
        if (index < 0) {
            index = ids.stream().map(AccountRules::normalizeId).toList().indexOf(AccountRules.normalizeId(id));
        }
        if (id.isBlank() || index < 0) {
            throw new IllegalArgumentException("找不到帳號（" + id + "）");
        }
        String[] fields = lines.get(index).split(",");
        if (fields.length < 3 || !List.of(Student.ROLE, Organizer.ROLE, Admin.ROLE).contains(fields[2].strip())) {
            throw new IllegalArgumentException("這個帳號缺少姓名或角色，請先修正 users.csv");
        }
        boolean disabled = fields.length > 5 && fields[5].strip().equals(DISABLED);
        lines.set(index, String.join(",", fields[0], fields[1], fields[2], salt, hash)
                + (disabled ? "," + DISABLED : ""));
        replace(users.path, String.join("\n", lines) + "\n");
        return fields[1].strip();
    }
}
