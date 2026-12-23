package campus;

import campus.model.Organizer;
import campus.model.Student;
import campus.model.User;
import campus.service.AccountRules;
import campus.service.EventManager;
import campus.service.LoginResult;
import campus.service.PasswordHasher;
import campus.storage.FileManager;
import java.io.Console;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.List;

/** 給管理者用的命令列工具：新增學生或主辦者帳號，以及替忘記密碼的人重設密碼。 */
public final class AccountTool {

    private AccountTool() {
    }

    /** @param args 可以傳入資料夾路徑，預設是 data */
    public static void main(String[] args) {
        Console console = System.console();
        if (console == null) {
            System.err.println("請在命令提示字元或終端機執行，輸入密碼時才不會顯示出來。");
            System.exit(1);
        }
        Path directory = Path.of(args.length > 0 ? args[0] : "data");
        try {
            String choice = console.readLine("要做什麼？（1 新增帳號，2 重設密碼）：");
            switch (choice == null ? "" : choice.strip()) {
                case "1" -> askNewAccount(console, directory);
                case "2" -> askNewPassword(console, directory);
                default -> throw new IllegalArgumentException("只能輸入 1 或 2");
            }
        } catch (IllegalArgumentException | IllegalStateException | IOException e) {
            console.printf("沒有修改任何帳號：%s%n", e.getMessage());
            System.exit(1);
        }
    }

    private static void askNewAccount(Console console, Path directory) throws IOException {
        String id = console.readLine("學號或員工編號：");
        String name = console.readLine("姓名或單位名稱：");
        String role = console.readLine("角色（1 學生，2 主辦者）：");
        User user = addAccount(directory, id, name, role, askPassword(console));
        console.printf("已新增帳號 %s（%s）%n", user.getId(), user.getName());
    }

    private static void askNewPassword(Console console, Path directory) throws IOException {
        String id = console.readLine("學號或員工編號：");
        String name = resetPassword(directory, id, askPassword(console));
        console.printf("已重設 %s 的密碼%n", name);
    }

    private static String askPassword(Console console) {
        String password = readText(console,
                "密碼（至少 " + AccountRules.MIN_PASSWORD_LENGTH + " 個字元，輸入時不會顯示）：");
        AccountRules.requirePassword(password, readText(console, "再輸入一次密碼："));
        return password;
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
        AccountRules.requirePassword(password, password);
        try (FileManager storage = open(directory)) {
            EventManager manager = new EventManager(storage);
            manager.load();
            User user = createUser(id, name, role, password);
            if (manager.isIdTaken(user.getId())) {
                throw new IllegalArgumentException("編號已有人使用（" + user.getId() + "）");
            }
            storage.appendUser(user);
            return user;
        }
    }

    /**
     * 重設密碼，其他資料都不變。
     *
     * @return 帳號的姓名
     * @throws IllegalArgumentException 密碼太短或找不到帳號
     * @throws IllegalStateException    系統正在執行
     */
    public static String resetPassword(Path directory, String id, String password) throws IOException {
        AccountRules.requirePassword(password, password);
        try (FileManager storage = open(directory)) {
            String salt = PasswordHasher.newSalt();
            return storage.replacePassword(id, salt, hash(password, salt));
        }
    }

    /** 找出仍在使用指定密碼的帳號，供伺服器對外開放前檢查。 */
    public static List<String> findAccountsWithPassword(Path directory, List<String> ids, String password)
            throws IOException {
        try (FileManager storage = open(directory)) {
            EventManager manager = new EventManager(storage);
            manager.load();
            return ids.stream().filter(id -> manager.authenticate(id, password).result() == LoginResult.SUCCESS)
                    .toList();
        }
    }

    private static FileManager open(Path directory) throws IOException {
        FileManager storage = new FileManager(directory);
        if (!storage.tryLock()) {
            storage.close();
            throw new IllegalStateException("請先關閉校園活動管理系統和伺服器");
        }
        return storage;
    }

    private static User createUser(String id, String name, String role, String password) {
        String salt = PasswordHasher.newSalt();
        String hash = hash(password, salt);
        return switch (role == null ? "" : role.strip()) {
            case "1" -> new Student(id, name, salt, hash);
            case "2" -> new Organizer(id, name, salt, hash);
            default -> throw new IllegalArgumentException("角色只能輸入 1 或 2");
        };
    }

    private static String hash(String password, String salt) {
        try {
            return PasswordHasher.hash(password, salt);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("這個 Java 環境不支援 PBKDF2", e);
        }
    }
}
