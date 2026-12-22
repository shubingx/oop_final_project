package campus.storage;

import campus.model.Event;
import campus.model.Organizer;
import campus.model.Student;
import campus.model.User;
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

/** 讀寫 users、events、registrations 三個 UTF-8 CSV 檔。 */
public class FileManager implements AutoCloseable {

    private static final String BOM = "\uFEFF";
    private static final int EVENT_FIELDS = 8;
    private static final int REPLACE_ATTEMPTS = 5;
    private static final long REPLACE_RETRY_MILLIS = 100;

    private final Path directory;
    private final DataFile users;
    private final DataFile events;
    private final DataFile registrations;
    private FileChannel lockChannel;

    /** 一個 CSV 檔，以及判斷「要不要寫入」所需的紀錄。 */
    private static final class DataFile {
        private final Path path;
        private final String header;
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

    /** @param directory 存放三個 CSV 檔的資料夾，不存在時會自動建立 */
    public FileManager(Path directory) {
        this.directory = directory;
        users = new DataFile(directory.resolve("users.csv"), "id,name,role,salt,passwordHash");
        events = new DataFile(directory.resolve("events.csv"),
                "id,title,location,startTime,endTime,capacity,organizerId,description");
        registrations = new DataFile(directory.resolve("registrations.csv"), "eventId,studentId");
    }

    // ---- 避免兩個程式同時修改 ----

    /** 鎖定資料夾；已被另一個執行中的程式鎖定時回傳 false。 */
    public boolean tryLock() throws IOException {
        Files.createDirectories(directory);
        FileChannel channel = FileChannel.open(directory.resolve(".lock"),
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
     * 有問題的行會略過，並先把原檔備份成 .bak。
     *
     * @return 要提示使用者的訊息
     * @throws IOException 檔案無法讀取，此時不應繼續使用系統，以免蓋掉原本的資料
     */
    public List<String> load(EventManager manager) throws IOException {
        Files.createDirectories(directory);
        List<String> warnings = new ArrayList<>();
        loadFile(users, line -> manager.addUser(parseUser(line)), warnings);
        loadFile(events, line -> parseEvent(line, manager), warnings);
        loadFile(registrations, line -> parseRegistration(line, manager), warnings);
        rememberSaved(users, serializeUsers(manager));
        rememberSaved(events, serializeEvents(manager));
        rememberSaved(registrations, serializeRegistrations(manager));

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
        int skipped = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || (i == 0 && line.strip().equals(file.header))) {
                continue;
            }
            if (i == 0) {
                warnings.add(file.name() + " 第 1 行不是正確的標題列，已當成資料讀取");
            }
            try {
                parser.accept(line);
            } catch (IllegalArgumentException e) {
                skipped++;
                warnings.add(file.name() + " 第 " + (i + 1) + " 行已略過：" + e.getMessage());
            }
        }
        if (skipped > 0) {
            backUp(file);
            file.saved = null;
        }
    }

    /** 沒有略過任何一行時，記下目前內容，之後內容不變就不必重寫檔案。 */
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
        String hash = fields[4].strip();
        try {
            Base64.getDecoder().decode(salt);
            Base64.getDecoder().decode(hash);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("密碼欄位格式錯誤", e);
        }
        return switch (fields[2].strip()) {
            case Student.ROLE -> new Student(id, name, salt, hash);
            case Organizer.ROLE -> new Organizer(id, name, salt, hash);
            default -> throw new IllegalArgumentException("不認識的角色（" + fields[2] + "）");
        };
    }

    private static void parseEvent(String line, EventManager manager) {
        String[] fields = split(line, EVENT_FIELDS);
        if (manager.findEvent(fields[0].strip()) != null) {
            throw new IllegalArgumentException("編號重複（" + fields[0] + "）");
        }
        if (!(manager.findUser(fields[6].strip()) instanceof Organizer organizer)) {
            throw new IllegalArgumentException("找不到主辦者（" + fields[6] + "）");
        }
        manager.addEvent(organizer.restoreEvent(fields[0], fields[1], fields[2], fields[7],
                parseTime(fields[3]), parseTime(fields[4]), parseCapacity(fields[5])));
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
        student.restoreRegistration(event);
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
        // 系統不會修改帳號，所以 users.csv 若在執行期間被管理者改過，就保留管理者的版本。
        if (!isChangedOutside(users)) {
            saveFile(users, serializeUsers(manager));
        }
        saveFile(events, serializeEvents(manager));
        saveFile(registrations, serializeRegistrations(manager));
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
        return text.toString();
    }

    private static String toLine(User user) {
        return String.join(",", user.getId(), user.getName(), user.getRole(),
                user.getSalt(), user.getPasswordHash());
    }

    private String serializeEvents(EventManager manager) {
        StringBuilder text = new StringBuilder(events.header).append('\n');
        for (Event event : manager.getEvents()) {
            text.append(String.join(",", event.getId(), event.getTitle(), event.getLocation(),
                    event.getStartTime().toString(), event.getEndTime().toString(),
                    Integer.toString(event.getCapacity()), event.getOrganizer().getId(),
                    event.getDescription())).append('\n');
        }
        return text.toString();
    }

    private String serializeRegistrations(EventManager manager) {
        StringBuilder text = new StringBuilder(registrations.header).append('\n');
        for (Event event : manager.getEvents()) {
            for (Student student : event.getParticipants()) {
                text.append(event.getId()).append(',').append(student.getId()).append('\n');
            }
        }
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
}
