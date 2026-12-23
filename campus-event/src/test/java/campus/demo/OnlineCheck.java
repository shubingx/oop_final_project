package campus.demo;

import campus.client.OnlineService;
import campus.client.ServerAddress;
import campus.client.ServerConnection;
import campus.model.Event;
import campus.model.RegisterResult;
import campus.service.LoginResult;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 連到執行中的伺服器，走一遍註冊、登入、建立活動、多人搶名額和通知。
 * 會新增帳號和活動，所以只能對測試用的資料執行。參數：伺服器位址、同時報名的人數。
 */
public final class OnlineCheck {

    private static final String PASSWORD = "check-12345";
    private static final int PLACES = 5;

    private OnlineCheck() {
    }

    public static void main(String[] args) throws Exception {
        ServerAddress address = ServerAddress.parse(args[0]);
        int people = Integer.parseInt(args[1]);
        String fingerprint = ServerConnection.fetchFingerprint(address);
        String run = Long.toString(System.currentTimeMillis() % 100_000_000, 36).toUpperCase();

        OnlineService organizer = connect(address, fingerprint);
        check(organizer.login("T001", args.length > 2 ? args[2] : "test1234") == LoginResult.SUCCESS, "主辦者登入");
        LocalDateTime start = LocalDateTime.now().plusDays(3).withSecond(0).withNano(0);
        Event event = organizer.createEvent("連線檢查 " + run, "禮堂", "", start, start.plusHours(1), PLACES);

        ExecutorService pool = Executors.newFixedThreadPool(people, task -> {
            Thread thread = new Thread(task);
            thread.setDaemon(true); // 檢查失敗時程式才會立刻結束
            return thread;
        });
        long began = System.nanoTime();
        List<OnlineService> students = runAll(pool, people, number -> {
            OnlineService student = connect(address, fingerprint);
            String id = "C" + run + number;
            student.registerStudent(id, "檢查" + number, PASSWORD, PASSWORD);
            check(student.login(id, PASSWORD) == LoginResult.SUCCESS, "登入 " + id);
            return student;
        });
        System.out.printf("OK  %d 人同時註冊並登入：%.1f 秒%n", people, seconds(began));

        long registering = System.nanoTime();
        List<RegisterResult> results = runAll(pool, people, number -> students.get(number).register(event));
        System.out.printf("OK  %d 人同時報名：%.2f 秒%n", people, seconds(registering));
        long success = results.stream().filter(RegisterResult.SUCCESS::equals).count();
        check(success == Math.min(PLACES, people), "名額 " + PLACES + " 人，成功 " + success + " 人");

        organizer.sync();
        Event latest = organizer.listMyEvents().stream()
                .filter(mine -> mine.getId().equals(event.getId())).findFirst().orElseThrow();
        check(organizer.listParticipants(latest).size() == success, "主辦者看到相同的名單");
        organizer.cancelEvent(latest);
        OnlineService lucky = students.get(results.indexOf(RegisterResult.SUCCESS));
        lucky.sync();
        check(lucky.listMyNotices().size() == 1, "報名成功的學生收到取消通知");
        students.forEach(OnlineService::close);
        organizer.close();
        System.out.println("PASS");
    }

    /** 每個人各自執行的動作。 */
    private interface Step<T> {
        T run(int number) throws IOException;
    }

    private static <T> List<T> runAll(ExecutorService pool, int people, Step<T> step) throws Exception {
        List<Callable<T>> tasks = new ArrayList<>();
        for (int i = 0; i < people; i++) {
            int number = i;
            tasks.add(() -> step.run(number));
        }
        List<T> results = new ArrayList<>();
        for (Future<T> future : pool.invokeAll(tasks)) {
            results.add(future.get());
        }
        return results;
    }

    private static OnlineService connect(ServerAddress address, String fingerprint) {
        return new OnlineService(new ServerConnection(address, fingerprint));
    }

    private static double seconds(long since) {
        return (System.nanoTime() - since) / 1e9;
    }

    private static void check(boolean passed, String what) {
        if (!passed) {
            throw new IllegalStateException("不正確：" + what);
        }
        if (!what.startsWith("登入 ")) {
            System.out.println("OK  " + what);
        }
    }
}
