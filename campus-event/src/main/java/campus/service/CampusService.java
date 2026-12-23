package campus.service;

import campus.model.Event;
import campus.model.Organizer;
import campus.model.RegisterResult;
import campus.model.Student;
import campus.model.User;
import campus.storage.FileManager;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 畫面使用的所有功能。資料在這台電腦時由 {@link EventManager} 實作，在伺服器時由 OnlineService 實作，
 * 畫面不必知道是哪一種。瀏覽、搜尋和排序只看目前的資料，寫在這裡由兩者共用。
 */
public abstract class CampusService {

    private static final Comparator<Event> BY_START_TIME =
            Comparator.comparing(Event::getStartTime).thenComparing(Event::getId);

    // ---- 帳號 ----

    /** 登入；成功後會記住目前使用者。 */
    public abstract LoginResult login(String id, String password) throws IOException;

    /** 登出並清除目前使用者。 */
    public abstract void logout();

    /** 目前登入的使用者；未登入時是 null。 */
    public abstract User getCurrentUser();

    /** 學生自行註冊；資料不合法或學號已有人使用時丟出 IllegalArgumentException。 */
    public abstract Student registerStudent(String id, String name, String password, String confirmation)
            throws IOException;

    /** 目前使用者更換自己的密碼。 */
    public abstract void changePassword(String current, String password, String confirmation) throws IOException;

    // ---- 資料來源 ----

    /** 目前看得到的所有活動。 */
    public abstract Collection<Event> getEvents();

    /** 資料是不是在伺服器上。連線的操作要等待，畫面會改在背景執行。 */
    public boolean isOnline() {
        return false;
    }

    /**
     * 向伺服器取得最新資料；單機時資料一定是最新的，不必做任何事。
     *
     * @return 有沒有收到新的資料
     */
    public boolean sync() throws IOException {
        return false;
    }

    // ---- 瀏覽 ----

    /** 尚未結束、也沒有取消的活動，依開始時間由近到遠排列。 */
    public List<Event> listUpcoming() {
        return getEvents().stream()
                .filter(event -> event.getStatus().isActive())
                .sorted(BY_START_TIME)
                .toList();
    }

    /** 還沒結束的排前面，由近到遠；結束或取消的放後面，最近的在前。 */
    private static List<Event> sortActiveFirst(List<Event> source) {
        List<Event> sorted = new ArrayList<>();
        source.stream().filter(event -> event.getStatus().isActive()).sorted(BY_START_TIME).forEach(sorted::add);
        source.stream().filter(event -> !event.getStatus().isActive()).sorted(BY_START_TIME.reversed())
                .forEach(sorted::add);
        return List.copyOf(sorted);
    }

    /** 在尚未結束的活動中，搜尋標題、地點、說明和主辦者；不分大小寫。 */
    public List<Event> search(String keyword) {
        String target = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        return listUpcoming().stream()
                .filter(event -> String.join("\n", event.getTitle(), event.getLocation(),
                                event.getDescription(), event.getOrganizer().getName())
                        .toLowerCase(Locale.ROOT).contains(target))
                .toList();
    }

    /** 搜尋在這段日期內（包含頭尾兩天）舉行的活動。 */
    public List<Event> search(String keyword, LocalDate from, LocalDate to) {
        return search(keyword).stream().filter(event -> event.occursBetween(from, to)).toList();
    }

    // ---- 學生 ----

    /** 目前學生的報名紀錄；已結束或取消的排在後面。 */
    public List<Event> listMyRegistrations() {
        return sortActiveFirst(requireStudent().getRegisteredEvents());
    }

    /** 目前學生已報名、而且時間和這個活動重疊的活動。 */
    public List<Event> listConflicts(Event event) {
        return requireStudent().getRegisteredEvents().stream()
                .filter(other -> !isSame(other, event) && other.getStatus().isActive() && other.overlaps(event))
                .sorted(BY_START_TIME).toList();
    }

    /** 目前學生還沒看過的活動變更通知。 */
    public abstract List<String> listMyNotices();

    /**
     * 目前學生看過通知後清除。
     *
     * @param seen 看過的通知
     */
    public abstract void clearMyNotices(List<String> seen) throws IOException;

    /** 替目前學生報名。 */
    public abstract RegisterResult register(Event event) throws IOException;

    /** 取消目前學生的報名；沒有報名或活動已開始時回傳 false。 */
    public abstract boolean cancel(Event event) throws IOException;

    // ---- 主辦者 ----

    /** 目前主辦者的所有活動；已結束或取消的排在後面。 */
    public List<Event> listMyEvents() {
        return sortActiveFirst(requireOrganizer().getHostedEvents());
    }

    /**
     * 目前主辦者是否已有標題、地點和開始時間都相同的活動。
     *
     * @param except 正在編輯的活動，不和自己比較；null 代表建立新活動
     */
    public boolean hasSameEvent(String title, String location, LocalDateTime startTime, Event except) {
        return requireOrganizer().getHostedEvents().stream()
                .anyMatch(event -> !isSame(event, except) && event.getStatus().isActive()
                        && event.getTitle().equals(title.strip()) && event.getLocation().equals(location.strip())
                        && event.getStartTime().equals(startTime));
    }

    /** 由目前主辦者建立活動，編號自動產生。 */
    public abstract Event createEvent(String title, String location, String description,
                                      LocalDateTime startTime, LocalDateTime endTime, int capacity)
            throws IOException;

    /** 編輯目前主辦者自己的活動；時間或地點改變時，會通知已報名的學生。 */
    public abstract void editEvent(Event event, String title, String location, String description,
                                   LocalDateTime startTime, LocalDateTime endTime, int capacity) throws IOException;

    /** 取消目前主辦者自己的活動，並通知已報名的學生。 */
    public abstract void cancelEvent(Event event) throws IOException;

    /** 查看報名名單，只有該活動的主辦者可以呼叫。 */
    public List<Student> listParticipants(Event event) {
        requireOwner(event);
        return event.getParticipants();
    }

    /** 把報名名單匯出成 Excel 能開啟的 CSV，只有該活動的主辦者可以呼叫。 */
    public void exportParticipants(Event event, Path target) throws IOException {
        requireOwner(event);
        FileManager.exportParticipants(event, target);
    }

    // ---- 權限 ----

    protected final Student requireStudent() {
        if (getCurrentUser() instanceof Student student) {
            return student;
        }
        throw new SecurityException("只有學生能執行這個操作");
    }

    protected final Organizer requireOrganizer() {
        if (getCurrentUser() instanceof Organizer organizer) {
            return organizer;
        }
        throw new SecurityException("只有主辦者能執行這個操作");
    }

    private void requireOwner(Event event) {
        if (!event.getOrganizer().getId().equals(requireOrganizer().getId())) {
            throw new SecurityException("只有這個活動的主辦者能執行這個操作");
        }
    }

    /** 連線時每次更新都會換成新的物件，所以用編號判斷是不是同一個活動。 */
    private static boolean isSame(Event first, Event second) {
        return second != null && first.getId().equals(second.getId());
    }
}
