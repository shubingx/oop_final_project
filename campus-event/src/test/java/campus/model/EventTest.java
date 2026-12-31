package campus.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EventTest {

    private final Organizer organizer = Fixtures.organizer("T001");
    private final Student first = Fixtures.student("S001");
    private final Student second = Fixtures.student("S002");

    @Test
    void 報名成功後雙方都有紀錄() {
        Event event = Fixtures.upcoming(organizer, "E001", 2);
        assertEquals(RegisterResult.SUCCESS, first.registerEvent(event));
        assertEquals(List.of(first), event.getParticipants());
        assertEquals(List.of(event), first.getRegisteredEvents());
    }

    @Test
    void 直接對活動報名和取消_雙方紀錄也一致() {
        Event event = Fixtures.upcoming(organizer, "E001", 2);
        assertEquals(RegisterResult.SUCCESS, event.register(first));
        assertEquals(List.of(first), event.getParticipants());
        assertEquals(List.of(event), first.getRegisteredEvents());
        assertEquals(RegisterResult.ALREADY_REGISTERED, first.registerEvent(event));
        assertTrue(event.cancel(first));
        assertTrue(event.getParticipants().isEmpty());
        assertTrue(first.getRegisteredEvents().isEmpty());
    }

    @Test
    void 主辦者取消活動後_學生不能取消報名_名單保留() {
        Event event = Fixtures.upcoming(organizer, "E001", 2);
        first.registerEvent(event);
        organizer.cancelEvent(event);
        assertFalse(first.cancelEvent(event));
        assertFalse(event.cancel(first));
        assertEquals(List.of(first), event.getParticipants());
        assertEquals(List.of(event), first.getRegisteredEvents());
    }

    @Test
    void 名額一人時第二位學生會被拒絕() {
        Event event = Fixtures.upcoming(organizer, "E001", 1);
        first.registerEvent(event);
        assertEquals(RegisterResult.FULL, second.registerEvent(event));
        assertEquals(1, event.getParticipants().size());
        assertTrue(second.getRegisteredEvents().isEmpty());
    }

    @Test
    void 重複報名會被拒絕_而且優先於額滿() {
        Event event = Fixtures.upcoming(organizer, "E001", 1);
        first.registerEvent(event);
        assertEquals(RegisterResult.ALREADY_REGISTERED, first.registerEvent(event));
        assertEquals(1, event.getParticipants().size());
        assertEquals(1, first.getRegisteredEvents().size());
    }

    @Test
    void 已開始的活動不能報名_而且優先於重複報名() {
        Event event = Fixtures.ongoing(organizer, "E001", 1);
        first.restoreRegistration(event);
        assertEquals(RegisterResult.CLOSED, first.registerEvent(event));
        assertEquals(RegisterResult.CLOSED, second.registerEvent(event));
        assertEquals(RegisterResult.CLOSED, second.registerEvent(Fixtures.ended(organizer, "E002", 5)));
    }

    @Test
    void 取消後名額釋出_其他學生可以報名() {
        Event event = Fixtures.upcoming(organizer, "E001", 1);
        first.registerEvent(event);
        assertTrue(first.cancelEvent(event));
        assertTrue(first.getRegisteredEvents().isEmpty());
        assertTrue(event.getParticipants().isEmpty());
        assertEquals(RegisterResult.SUCCESS, second.registerEvent(event));
    }

    @Test
    void 沒報名或活動已開始都不能取消() {
        assertFalse(first.cancelEvent(Fixtures.upcoming(organizer, "E001", 1)));
        Event ongoing = Fixtures.ongoing(organizer, "E002", 1);
        first.restoreRegistration(ongoing);
        assertFalse(first.cancelEvent(ongoing));
        assertEquals(List.of(first), ongoing.getParticipants());
        assertEquals(List.of(ongoing), first.getRegisteredEvents());
    }

    @Test
    void 狀態在開始與結束的瞬間切換() {
        LocalDateTime start = LocalDateTime.of(2027, 3, 5, 18, 0);
        LocalDateTime end = start.plusHours(3);
        Event event = organizer.restoreEvent("E001", "迎新", "禮堂", "", start, end, 1);
        assertEquals(EventStatus.OPEN, event.getStatus(start.minusNanos(1)));
        first.restoreRegistration(event);
        assertEquals(EventStatus.FULL, event.getStatus(start.minusNanos(1)));
        assertEquals(EventStatus.ONGOING, event.getStatus(start));
        assertEquals(EventStatus.ONGOING, event.getStatus(end.minusNanos(1)));
        assertEquals(EventStatus.ENDED, event.getStatus(end));
    }

    @Test
    void 狀態預設依目前時間計算() {
        assertEquals(EventStatus.OPEN, Fixtures.upcoming(organizer, "E001", 1).getStatus());
        assertEquals(EventStatus.ONGOING, Fixtures.ongoing(organizer, "E002", 1).getStatus());
        assertEquals(EventStatus.ENDED, Fixtures.ended(organizer, "E003", 1).getStatus());
    }

    @Test
    void 跨日活動每一天都算舉行_午夜結束不算隔天() {
        LocalDateTime start = LocalDateTime.of(2027, 3, 5, 18, 0);
        LocalDate day = start.toLocalDate();
        Event event = organizer.restoreEvent("E001", "營隊", "禮堂", "", start,
                day.plusDays(3).atStartOfDay(), 1);
        assertFalse(event.occursBetween(day.minusDays(9), day.minusDays(1)));
        assertTrue(event.occursBetween(day.minusDays(9), day));
        assertTrue(event.occursBetween(day.plusDays(1), day.plusDays(1)));
        assertTrue(event.occursBetween(day.plusDays(2), day.plusDays(9)));
        assertFalse(event.occursBetween(day.plusDays(3), day.plusDays(9)));
    }

    @Test
    void 名單只能透過報名修改() {
        Event event = Fixtures.upcoming(organizer, "E001", 1);
        assertThrows(UnsupportedOperationException.class, () -> event.getParticipants().add(first));
        assertThrows(UnsupportedOperationException.class, () -> first.getRegisteredEvents().add(event));
        assertThrows(UnsupportedOperationException.class, () -> organizer.getHostedEvents().clear());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "迎新,晚會", "迎新\n晚會", "迎新\r晚會", "迎新\u2028晚會"})
    void 標題和地點不可空白_含逗號或換行(String bad) {
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertThrows(IllegalArgumentException.class, () ->
                organizer.createEvent("E001", bad, "禮堂", "", start, start.plusHours(1), 1));
        assertThrows(IllegalArgumentException.class, () ->
                organizer.createEvent("E001", "迎新", bad, "", start, start.plusHours(1), 1));
        assertTrue(organizer.getHostedEvents().isEmpty());
    }

    @Test
    void 說明可以空白_含逗號或換行() {
        LocalDateTime start = Fixtures.now().plusDays(1);
        Event event = organizer.createEvent("E001", " 迎新 ", " 禮堂 ", "有表演,也有抽獎",
                start, start.plusHours(1), 1);
        assertEquals("迎新", event.getTitle());
        assertEquals("禮堂", event.getLocation());
        assertEquals("有表演,也有抽獎", event.getDescription());
        assertEquals("", organizer.createEvent("E002", "迎新", "禮堂", null,
                start, start.plusHours(1), 1).getDescription());
        assertEquals("一\n二\n\n三", organizer.createEvent("E003", "迎新", "禮堂", " 一\r\n二\r\u2028三\n",
                start, start.plusHours(1), 1).getDescription());
    }

    @Test
    void 時間和名額不合理會被擋下() {
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertThrows(IllegalArgumentException.class, () -> create(Fixtures.now().minusHours(1), start, 1));
        assertThrows(IllegalArgumentException.class, () -> create(start, start, 1));
        assertThrows(IllegalArgumentException.class, () -> create(start, start.minusHours(1), 1));
        assertThrows(IllegalArgumentException.class, () -> create(null, start, 1));
        assertThrows(IllegalArgumentException.class, () -> create(start, null, 1));
        assertThrows(IllegalArgumentException.class, () -> create(start, start.plusHours(1), 0));
        assertEquals(1, create(start, start.plusHours(1), 1).getCapacity());
    }

    private Event create(LocalDateTime start, LocalDateTime end, int capacity) {
        return organizer.createEvent("E001", "迎新", "禮堂", "", start, end, capacity);
    }

    @Test
    void 編輯會更新所有欄位() {
        Event event = Fixtures.upcoming(organizer, "E001", 5);
        LocalDateTime start = Fixtures.now().plusDays(9);
        organizer.editEvent(event, "新標題", "新地點", "新說明", start, start.plusHours(4), 8);
        assertEquals("新標題", event.getTitle());
        assertEquals("新地點", event.getLocation());
        assertEquals("新說明", event.getDescription());
        assertEquals(start, event.getStartTime());
        assertEquals(start.plusHours(4), event.getEndTime());
        assertEquals(8, event.getCapacity());
    }

    @Test
    void 名額不可少於已報名人數_而且失敗時活動不變() {
        Event event = Fixtures.upcoming(organizer, "E001", 5);
        first.registerEvent(event);
        second.registerEvent(event);
        assertThrows(IllegalArgumentException.class, () -> organizer.editEvent(event, "新標題", "新地點", "",
                event.getStartTime(), event.getEndTime(), 1));
        assertEquals("活動E001", event.getTitle());
        assertEquals(5, event.getCapacity());
        organizer.editEvent(event, "新標題", "新地點", "", event.getStartTime(), event.getEndTime(), 2);
        assertEquals(2, event.getCapacity());
    }

    @Test
    void 不能編輯別人的活動() {
        Event event = Fixtures.upcoming(organizer, "E001", 5);
        assertThrows(SecurityException.class, () -> Fixtures.organizer("T002").editEvent(event, "x", "y", "",
                event.getStartTime(), event.getEndTime(), 5));
        assertEquals("活動E001", event.getTitle());
    }

    @Test
    void 已開始的活動不能編輯_也不能改到過去() {
        LocalDateTime start = Fixtures.now().plusDays(1);
        assertThrows(IllegalArgumentException.class, () -> organizer.editEvent(
                Fixtures.ongoing(organizer, "E001", 5), "x", "y", "", start, start.plusHours(1), 5));
        assertThrows(IllegalArgumentException.class, () -> organizer.editEvent(
                Fixtures.upcoming(organizer, "E002", 5), "x", "y", "",
                Fixtures.now().minusHours(1), start, 5));
    }

    @Test
    void 登入後依實際類別開啟首頁() {
        StringBuilder opened = new StringBuilder();
        Navigator navigator = new Navigator() {
            @Override
            public void showStudentHome(Student student) {
                opened.append("student:").append(student.getId()).append(' ');
            }

            @Override
            public void showOrganizerHome(Organizer host) {
                opened.append("organizer:").append(host.getId());
            }

            @Override
            public void showAdminHome(Admin admin) {
                opened.append(" admin:").append(admin.getId());
            }

            @Override
            public void showLogin() {
                opened.append("login");
            }
        };
        for (User user : List.of(first, organizer, new Admin("A001", "系統管理員", "", ""))) {
            user.displayMenu(navigator);
        }
        assertEquals("student:S001 organizer:T001 admin:A001", opened.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "S,1", "S\n1"})
    void 使用者編號和姓名不可空白_含逗號或換行(String bad) {
        assertThrows(IllegalArgumentException.class, () -> new Student(bad, "王小明", "", ""));
        assertThrows(IllegalArgumentException.class, () -> new Student("S001", bad, "", ""));
    }
}
