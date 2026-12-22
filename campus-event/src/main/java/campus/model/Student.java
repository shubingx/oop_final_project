package campus.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 學生，可以報名和取消活動。 */
public class Student extends User {

    /** users.csv 的角色代號。 */
    public static final String ROLE = "STUDENT";

    private final List<Event> registeredEvents = new ArrayList<>();

    public Student(String id, String name, String salt, String passwordHash) {
        super(id, name, salt, passwordHash);
    }

    /** 報名活動；成功時活動名單和自己的紀錄會一起更新。 */
    public RegisterResult registerEvent(Event event) {
        RegisterResult result = event.register(this);
        if (result == RegisterResult.SUCCESS) {
            registeredEvents.add(event);
        }
        return result;
    }

    /** 取消報名；沒有報名或活動已開始時回傳 false。 */
    public boolean cancelEvent(Event event) {
        boolean cancelled = event.cancel(this);
        if (cancelled) {
            registeredEvents.remove(event);
        }
        return cancelled;
    }

    /**
     * 還原檔案裡的報名紀錄。不檢查時間和名額，否則已開始的活動會被拒絕。
     *
     * @throws IllegalArgumentException 已經有相同的報名紀錄
     */
    public void restoreRegistration(Event event) {
        event.restoreParticipant(this);
        registeredEvents.add(event);
    }

    /** 記下目前的報名紀錄，執行回傳值就能復原。 */
    public Runnable snapshot() {
        List<Event> saved = List.copyOf(registeredEvents);
        return () -> {
            registeredEvents.clear();
            registeredEvents.addAll(saved);
        };
    }

    @Override
    public void displayMenu(Navigator navigator) {
        navigator.showStudentHome(this);
    }

    @Override
    public String getRole() {
        return ROLE;
    }

    /** 自己報名的活動（唯讀）。 */
    public List<Event> getRegisteredEvents() {
        return Collections.unmodifiableList(registeredEvents);
    }
}
