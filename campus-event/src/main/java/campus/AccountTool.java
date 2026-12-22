package campus;

import campus.model.Organizer;
import campus.model.Student;
import campus.model.User;
import campus.service.EventManager;
import campus.service.PasswordHasher;
import campus.storage.FileManager;
import java.io.Console;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

/** 新增帳號的命令列工具。系統沒有註冊畫面，帳號由管理者用這個程式建立。 */
public final class AccountTool {

    private static final int MIN_PASSWORD_LENGTH = 8;

    private AccountTool() {
    }

    /** @param args 可以傳入資料夾路徑，預設是 data */
    public static void main(String[] args) {
        Console console = System.console();
        if (console == null) {
            System.err.println("請在命令提示字元或終端機執行，輸入密碼時才不會顯示出來。");
            System.exit(1);
        }
        try {
            String id = console.readLine("學號或員工編號：");
            String name = console.readLine("姓名或單位名稱：");
            String role = console.readLine("角色（1 學生，2 主辦者）：");
            String password = readText(console, "密碼（至少 " + MIN_PASSWORD_LENGTH + " 個字元，輸入時不會顯示）：");
            if (!password.equals(readText(console, "再輸入一次密碼："))) {
                throw new IllegalArgumentException("兩次輸入的密碼不同");
            }
            User user = addAccount(Path.of(args.length > 0 ? args[0] : "data"), id, name, role, password);
            console.printf("已新增帳號 %s（%s）%n", user.getId(), user.getName());
        } catch (IllegalArgumentException | IllegalStateException | IOException e) {
            console.printf("沒有新增帳號：%s%n", e.getMessage());
            System.exit(1);
        }
    }

    private static String readText(Console console, String prompt) {
        char[] password = console.readPassword("%s", prompt);
        return password == null ? "" : new String(password);
    }

    /**
     * 檢查資料並寫入 users.csv。
     *
     * @param role "1" 代表學生，"2" 代表主辦者
     * @throws IllegalArgumentException 資料不合法或編號已存在
     * @throws IllegalStateException    系統正在執行
     */
    static User addAccount(Path directory, String id, String name, String role, String password)
            throws IOException {
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("密碼至少要 " + MIN_PASSWORD_LENGTH + " 個字元");
        }
        try (FileManager storage = new FileManager(directory)) {
            if (!storage.tryLock()) {
                throw new IllegalStateException("請先關閉校園活動管理系統");
            }
            EventManager manager = new EventManager(storage);
            manager.load();
            User user = createUser(id, name, role, password);
            manager.addUser(user);
            storage.appendUser(user);
            return user;
        }
    }

    private static User createUser(String id, String name, String role, String password) {
        String salt = PasswordHasher.newSalt();
        String hash;
        try {
            hash = PasswordHasher.hash(password, salt);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("這個 Java 環境不支援 PBKDF2", e);
        }
        return switch (role == null ? "" : role.strip()) {
            case "1" -> new Student(id, name, salt, hash);
            case "2" -> new Organizer(id, name, salt, hash);
            default -> throw new IllegalArgumentException("角色只能輸入 1 或 2");
        };
    }
}
