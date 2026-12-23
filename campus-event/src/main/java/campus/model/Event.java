package campus.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 校園活動。名單只能透過報名和取消修改。 */
public class Event implements Registerable {

    private final String id;
    private final Organizer organizer;
    private final List<Student> participants = new ArrayList<>();
    private String title;
    private String location;
    private String description;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private int capacity;
    private boolean cancelled;
    /** 只知道人數、不知道是誰的報名；連線時，伺服器不會把別人的學號傳給學生。 */
    private int hiddenParticipants;

    /** 活動必須由主辦者建立，請用 {@link Organizer#createEvent}。 */
    Event(String id, String title, String location, String description,
          LocalDateTime startTime, LocalDateTime endTime, int capacity, Organizer organizer) {
        this.id = TextRules.requireField(id, "活動編號");
        this.organizer = organizer;
        assign(title, location, description, startTime, endTime, capacity);
    }

    /** 更新活動內容；名額不可少於目前報名人數。 */
    void update(String newTitle, String newLocation, String newDescription,
                LocalDateTime newStart, LocalDateTime newEnd, int newCapacity) {
        if (newCapacity < getParticipantCount()) {
            throw new IllegalArgumentException("名額不可少於目前報名人數（" + getParticipantCount() + " 人）");
        }
        assign(newTitle, newLocation, newDescription, newStart, newEnd, newCapacity);
    }

    /** 全部檢查通過後才寫入欄位，避免只改到一半。 */
    private void assign(String newTitle, String newLocation, String newDescription,
                        LocalDateTime newStart, LocalDateTime newEnd, int newCapacity) {
        String checkedTitle = TextRules.requireField(newTitle, "標題");
        String checkedLocation = TextRules.requireField(newLocation, "地點");
        String checkedDescription = TextRules.requireSingleLine(newDescription, "活動說明");
        if (newStart == null || newEnd == null) {
            throw new IllegalArgumentException("請選擇開始和結束時間");
        }
        if (!newEnd.isAfter(newStart)) {
            throw new IllegalArgumentException("結束時間必須晚於開始時間");
        }
        if (newCapacity < 1) {
            throw new IllegalArgumentException("名額至少要 1 人");
        }
        title = checkedTitle;
        location = checkedLocation;
        description = checkedDescription;
        startTime = newStart;
        endTime = newEnd;
        capacity = newCapacity;
    }

    /** {@inheritDoc} 學生端請用 {@link Student#registerEvent}，兩邊的紀錄才會一起更新。 */
    @Override
    public RegisterResult register(Student student) {
        if (cancelled) {
            return RegisterResult.CANCELLED;
        }
        if (hasStarted()) {
            return RegisterResult.CLOSED;
        }
        if (participants.contains(student)) {
            return RegisterResult.ALREADY_REGISTERED;
        }
        if (isFull()) {
            return RegisterResult.FULL;
        }
        participants.add(student);
        return RegisterResult.SUCCESS;
    }

    /** {@inheritDoc} 學生端請用 {@link Student#cancelEvent}，兩邊的紀錄才會一起更新。 */
    @Override
    public boolean cancel(Student student) {
        return !hasStarted() && participants.remove(student);
    }

    /** 標示為已取消；名單會保留。 */
    void markCancelled() {
        cancelled = true;
    }

    /** 直接加入名單，不檢查時間和名額，只供讀檔使用。 */
    void restoreParticipant(Student student) {
        if (participants.contains(student)) {
            throw new IllegalArgumentException("重複報名");
        }
        participants.add(student);
    }

    /** 記下目前的內容和名單，執行回傳值就能復原。 */
    public Runnable snapshot() {
        String savedTitle = title;
        String savedLocation = location;
        String savedDescription = description;
        LocalDateTime savedStart = startTime;
        LocalDateTime savedEnd = endTime;
        int savedCapacity = capacity;
        boolean savedCancelled = cancelled;
        List<Student> savedParticipants = List.copyOf(participants);
        return () -> {
            title = savedTitle;
            location = savedLocation;
            description = savedDescription;
            startTime = savedStart;
            endTime = savedEnd;
            capacity = savedCapacity;
            cancelled = savedCancelled;
            participants.clear();
            participants.addAll(savedParticipants);
        };
    }

    public boolean isFull() {
        return getParticipantCount() >= capacity;
    }

    /** 活動是否已經開始（包含已結束）。 */
    public boolean hasStarted() {
        return !LocalDateTime.now().isBefore(startTime);
    }

    /** 活動在這段日期內（包含頭尾兩天）是否有舉行；跨日活動的每一天都算。 */
    public boolean occursBetween(LocalDate from, LocalDate to) {
        // 午夜 0 點結束的活動，最後一天是前一天。
        LocalDate lastDay = endTime.minusNanos(1).toLocalDate();
        return !startTime.toLocalDate().isAfter(to) && !lastDay.isBefore(from);
    }

    /** 兩個活動的時間是否重疊；一個結束時另一個剛好開始不算。 */
    public boolean overlaps(Event other) {
        return startTime.isBefore(other.endTime) && other.startTime.isBefore(endTime);
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /** 依目前時間和人數計算狀態。 */
    public EventStatus getStatus() {
        return getStatus(LocalDateTime.now());
    }

    EventStatus getStatus(LocalDateTime now) {
        if (cancelled) {
            return EventStatus.CANCELLED;
        }
        if (!now.isBefore(endTime)) {
            return EventStatus.ENDED;
        }
        if (!now.isBefore(startTime)) {
            return EventStatus.ONGOING;
        }
        return isFull() ? EventStatus.FULL : EventStatus.OPEN;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getLocation() {
        return location;
    }

    public String getDescription() {
        return description;
    }

    public LocalDateTime getStartTime() {
        return startTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public int getCapacity() {
        return capacity;
    }

    public Organizer getOrganizer() {
        return organizer;
    }

    /** 報名人數，包含不知道是誰的報名。 */
    public int getParticipantCount() {
        return participants.size() + hiddenParticipants;
    }

    /** 記下名單以外還有幾個人報名。 */
    public void hideParticipants(int count) {
        hiddenParticipants = count;
    }

    /** 報名名單（唯讀），依報名順序排列。 */
    public List<Student> getParticipants() {
        return Collections.unmodifiableList(participants);
    }
}
