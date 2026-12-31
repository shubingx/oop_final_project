package campus;

import campus.model.Event;
import campus.model.Organizer;
import campus.model.Student;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** 測試共用的資料。 */
public final class Fixtures {

    /** 設計文檔提供的測試帳號，密碼都是 test1234。 */
    public static final List<String> USERS = List.of(
            "id,name,role,salt,passwordHash",
            "S001,王小明,STUDENT,9I+p/wBWHasH7FZ8zqT4cw==,75cHQQq8/P7gjHJ3LvUHPyD6R/EmQzr4omqcesovz6w=",
            "S002,陳小華,STUDENT,t48xrf+MupR2v64W5ubxQg==,QS+Flz1Fg2QAKSHSuR9wKqh+2506DHU8i8KeRHr9X3A=",
            "T001,學生會,ORGANIZER,f+KJZxvTcUKsvv+tbCNuvg==,+xGDezhCVImsq/85NdHqhmb3LoY7/Zigd48anW/7LOc=",
            // T002 沿用 T001 的鹽值和雜湊，密碼同樣是 test1234
            "T002,資工系學會,ORGANIZER,f+KJZxvTcUKsvv+tbCNuvg==,+xGDezhCVImsq/85NdHqhmb3LoY7/Zigd48anW/7LOc=");

    /** 管理者，密碼同樣是 test1234；要用到的測試才加入。 */
    public static final String ADMIN = "A001,系統管理員,ADMIN,"
            + "f+KJZxvTcUKsvv+tbCNuvg==,+xGDezhCVImsq/85NdHqhmb3LoY7/Zigd48anW/7LOc=";

    public static final String PASSWORD = "test1234";

    private Fixtures() {
    }

    public static LocalDateTime now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES);
    }

    public static Student student(String id) {
        return new Student(id, "學生" + id, "", "");
    }

    public static Organizer organizer(String id) {
        return new Organizer(id, "主辦" + id, "", "");
    }

    /** 明天開始、為期兩小時的活動。 */
    public static Event upcoming(Organizer organizer, String id, int capacity) {
        LocalDateTime start = now().plusDays(1);
        return organizer.restoreEvent(id, "活動" + id, "活動中心", "", start, start.plusHours(2), capacity);
    }

    public static Event ongoing(Organizer organizer, String id, int capacity) {
        return organizer.restoreEvent(id, "活動" + id, "活動中心", "",
                now().minusHours(1), now().plusHours(1), capacity);
    }

    public static Event ended(Organizer organizer, String id, int capacity) {
        return organizer.restoreEvent(id, "活動" + id, "活動中心", "",
                now().minusHours(3), now().minusHours(1), capacity);
    }

    public static void writeUsers(Path dir) throws Exception {
        Files.createDirectories(dir);
        Files.write(dir.resolve("users.csv"), USERS);
    }

    public static void writeUsersWithAdmin(Path dir) throws Exception {
        Files.createDirectories(dir);
        List<String> lines = new ArrayList<>(USERS);
        lines.add(ADMIN);
        Files.write(dir.resolve("users.csv"), lines);
    }
}
