package campus.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 主辦者，可以建立活動和編輯自己的活動。 */
public class Organizer extends User {

    /** users.csv 的角色代號。 */
    public static final String ROLE = "ORGANIZER";

    private static final int MAX_TITLE_LENGTH = 60;
    private static final int MAX_LOCATION_LENGTH = 60;
    private static final int MAX_DESCRIPTION_LENGTH = 500;

    private final List<Event> hostedEvents = new ArrayList<>();

    public Organizer(String id, String name, String salt, String passwordHash) {
        super(id, name, salt, passwordHash);
    }

    /**
     * 建立新活動。
     *
     * @throws IllegalArgumentException 欄位不合法，或開始時間不晚於現在
     */
    public Event createEvent(String eventId, String title, String location, String description,
                             LocalDateTime startTime, LocalDateTime endTime, int capacity) {
        requireFuture(startTime);
        requireLengths(title, location, description);
        return restoreEvent(eventId, title, location, description, startTime, endTime, capacity);
    }

    /** 還原檔案裡已取消的活動。 */
    public Event restoreCancelledEvent(String eventId, String title, String location, String description,
                                       LocalDateTime startTime, LocalDateTime endTime, int capacity) {
        Event event = restoreEvent(eventId, title, location, description, startTime, endTime, capacity);
        event.markCancelled();
        return event;
    }

    /** 還原檔案裡的活動。和建立活動相比，只差在允許開始時間已經過去。 */
    public Event restoreEvent(String eventId, String title, String location, String description,
                              LocalDateTime startTime, LocalDateTime endTime, int capacity) {
        Event event = new Event(eventId, title, location, description, startTime, endTime, capacity, this);
        hostedEvents.add(event);
        return event;
    }

    /**
     * 編輯自己的活動；任何檢查沒通過時，活動內容都不會改變。
     *
     * @throws SecurityException        不是這個活動的主辦者
     * @throws IllegalArgumentException 活動已開始，或欄位不合法
     */
    public void editEvent(Event event, String title, String location, String description,
                          LocalDateTime startTime, LocalDateTime endTime, int capacity) {
        if (event.getOrganizer() != this) {
            throw new SecurityException("只有主辦者能編輯自己的活動");
        }
        if (event.hasStarted()) {
            throw new IllegalArgumentException("活動已開始，不能再編輯");
        }
        if (event.isCancelled()) {
            throw new IllegalArgumentException("活動已取消，不能再編輯");
        }
        requireFuture(startTime);
        requireLengths(title, location, description);
        event.update(title, location, description, startTime, endTime, capacity);
    }

    /**
     * 取消自己的活動。活動和名單都會保留，但不能再報名，也不能復原。
     *
     * @throws SecurityException        不是這個活動的主辦者
     * @throws IllegalArgumentException 活動已開始或已經取消
     */
    public void cancelEvent(Event event) {
        if (event.getOrganizer() != this) {
            throw new SecurityException("只有主辦者能取消自己的活動");
        }
        if (event.isCancelled()) {
            throw new IllegalArgumentException("活動已經取消");
        }
        if (event.hasStarted()) {
            throw new IllegalArgumentException("活動已開始，不能取消");
        }
        event.markCancelled();
    }

    /** 只在建立和編輯時檢查，舊檔案裡較長的內容仍然讀得進來。 */
    private static void requireLengths(String title, String location, String description) {
        TextRules.requireLength(title, "標題", MAX_TITLE_LENGTH);
        TextRules.requireLength(location, "地點", MAX_LOCATION_LENGTH);
        TextRules.requireLength(description, "活動說明", MAX_DESCRIPTION_LENGTH);
    }

    private static void requireFuture(LocalDateTime startTime) {
        if (startTime != null && !startTime.isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("開始時間必須晚於現在");
        }
    }

    /** 記下目前主辦的活動，執行回傳值就能復原。 */
    public Runnable snapshot() {
        List<Event> saved = List.copyOf(hostedEvents);
        return () -> {
            hostedEvents.clear();
            hostedEvents.addAll(saved);
        };
    }

    @Override
    public void displayMenu(Navigator navigator) {
        navigator.showOrganizerHome(this);
    }

    @Override
    public String getRole() {
        return ROLE;
    }

    @Override
    public String getRoleName() {
        return "主辦者";
    }

    /** 自己主辦的活動（唯讀）。 */
    public List<Event> getHostedEvents() {
        return Collections.unmodifiableList(hostedEvents);
    }
}
