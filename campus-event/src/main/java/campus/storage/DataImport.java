package campus.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 換新版本時，從旁邊的舊版資料夾帶入資料。 */
public final class DataImport {

    private static final String DATA = "data";
    private static final String PROGRAM = "campus-event";
    private static final String USERS_FILE = "users.csv";
    private static final List<String> FILES = List.of(USERS_FILE, "events.csv", "registrations.csv", "notices.csv",
            "official.csv");

    private DataImport() {
    }

    /**
     * 第一次使用這個資料夾時，找出最近用過的舊版資料。
     *
     * <p>會找和程式並排的資料夾，以及解壓縮時多包一層的情況。
     *
     * @return 找不到、已經用過這個資料夾，或內容和目前相同時是空的
     */
    public static Optional<Path> findPrevious(Path directory) throws IOException {
        Path program = directory.toAbsolutePath().normalize().getParent();
        if (!directory.endsWith(DATA) || isUsed(directory) || program == null || program.getParent() == null) {
            return Optional.empty();
        }
        List<Path> candidates = new ArrayList<>();
        for (Path sibling : listFolders(program.getParent())) {
            candidates.add(sibling.resolve(DATA));
            candidates.add(sibling.resolve(PROGRAM).resolve(DATA));
        }
        if (program.endsWith(PROGRAM) && program.getParent().getParent() != null) {
            for (Path outer : listFolders(program.getParent().getParent())) {
                candidates.add(outer.resolve(PROGRAM).resolve(DATA));
                candidates.add(outer.resolve(DATA));
            }
        }
        Path latest = null;
        for (Path candidate : candidates) {
            if (isUsed(candidate) && isCampusData(candidate) && !hasSameContent(candidate, directory)
                    && (latest == null || lastUsed(candidate).compareTo(lastUsed(latest)) > 0)) {
                latest = candidate;
            }
        }
        return Optional.ofNullable(latest);
    }

    /** 沒有權限讀取的位置直接當成沒有資料夾。 */
    private static List<Path> listFolders(Path parent) {
        List<Path> folders = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(parent, Files::isDirectory)) {
            entries.forEach(folders::add);
        } catch (IOException | DirectoryIteratorException e) {
            return List.of();
        }
        return folders;
    }

    /** 程式開啟過的資料夾都會留下鎖定檔。 */
    private static boolean isUsed(Path directory) {
        return Files.exists(directory.resolve(FileManager.LOCK_FILE));
    }

    private static boolean isCampusData(Path directory) throws IOException {
        Path users = directory.resolve(USERS_FILE);
        return Files.isReadable(users) && new String(Files.readAllBytes(users), StandardCharsets.UTF_8)
                .replace("\uFEFF", "").startsWith("id,name,role,");
    }

    private static boolean hasSameContent(Path first, Path second) throws IOException {
        for (String name : FILES) {
            if (!Objects.equals(readData(first.resolve(name)), readData(second.resolve(name)))) {
                return false;
            }
        }
        return true;
    }

    /** 資料行的內容；沒有檔案和只有標題列視為相同。 */
    private static List<String> readData(Path file) throws IOException {
        if (Files.notExists(file)) {
            return List.of();
        }
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).lines().skip(1).toList();
    }

    /** 最後一次修改資料的時間。 */
    public static FileTime lastUsed(Path directory) throws IOException {
        List<FileTime> times = new ArrayList<>();
        for (String name : FILES) {
            if (Files.exists(directory.resolve(name))) {
                times.add(Files.getLastModifiedTime(directory.resolve(name)));
            }
        }
        return times.stream().max(Comparator.naturalOrder()).orElse(FileTime.fromMillis(0));
    }

    /**
     * 把舊版資料複製過來。舊版的檔案不會改變；這裡原有的檔案備份成 .bak。
     *
     * @throws IllegalStateException 舊版還開著
     */
    public static void copy(Path from, Path to) throws IOException {
        try (FileManager previous = new FileManager(from)) {
            if (!previous.tryLock()) {
                throw new IllegalStateException("舊版的系統還開著，請先關閉它，再重新開啟這一版。");
            }
            Files.createDirectories(to);
            for (String name : FILES) {
                if (Files.exists(from.resolve(name))) {
                    Files.copy(from.resolve(name), to.resolve(name + ".tmp"), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            // 全部複製成功後才開始取代。
            for (String name : FILES) {
                Path target = to.resolve(name);
                if (Files.exists(to.resolve(name + ".tmp"))) {
                    if (Files.exists(target)) {
                        Files.copy(target, to.resolve(name + ".bak"), StandardCopyOption.REPLACE_EXISTING);
                    }
                    Files.move(to.resolve(name + ".tmp"), target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }
}
