package campus.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

/** 取消活動、變更通知、重疊提醒、放棄表單和小視窗。 */
@Tag("ui")
class EventChangeUiTest extends UiTestBase {

    @Test
    void 取消活動後學生收到一次通知_列表不再出現() throws Exception {
        loginAs("T001");
        openTab(1);
        assertTrue(disabled("#cancelEventButton"));
        select("結束的比賽");
        assertTrue(disabled("#cancelEventButton"));
        select("迎新晚會");
        clickOn("#cancelEventButton");
        answer("已報名的 1 位學生", ButtonType.CANCEL);
        assertEquals("開放中", this.<Label>node("#statusLabel").getText());
        clickOn("#cancelEventButton");
        answer("取消後不能復原", ButtonType.OK);
        answer("活動已取消", ButtonType.OK);
        assertEquals(List.of("小型講座", "迎新晚會", "結束的比賽"), titles());
        assertEquals("已取消", this.<Label>node("#statusLabel").getText());
        assertTrue(disabled("#editButton"));
        assertTrue(disabled("#cancelEventButton"));
        openTab(0);
        assertFalse(titles().contains("迎新晚會"));
        clickOn("#logoutButton");

        loginAs("S002");
        String notice = this.<TextArea>node(".dialog-pane .text-area").getText();
        assertTrue(notice.startsWith("「迎新晚會」已取消"), notice);
        Window window = node(".dialog-pane").getScene().getWindow();
        assertTrue(window.getWidth() >= 460, "視窗太窄：" + window.getWidth());
        answer("共 1 則", ButtonType.OK);
        assertFalse(titles().contains("迎新晚會"));
        openTab(1);
        assertEquals(List.of("小型講座", "迎新晚會"), titles());
        clickOn("#logoutButton");
        loginAs("S002");
        assertFalse(lookup(".dialog-pane").tryQuery().isPresent());
    }

    @Test
    void 時間重疊時先提醒_可以仍然報名() throws Exception {
        stop();
        LocalDate day = LocalDate.now().plusDays(9);
        Files.write(dir.resolve("events.csv"), List.of(
                "id,title,location,startTime,endTime,capacity,organizerId,cancelled,description",
                "E001,晚會,禮堂," + day + "T18:00," + day + "T21:00,9,T001,false,",
                "E002,講座,會議室," + day + "T20:00," + day + "T22:00,9,T001,false,"));
        Files.write(dir.resolve("registrations.csv"), List.of("eventId,studentId", "E001,S001"));
        start();
        loginAs("S001");
        select("講座");
        clickOn("#registerButton");
        answer("晚會", ButtonType.CANCEL);
        assertEquals("0／9", this.<Label>node("#capacityLabel").getText());
        clickOn("#registerButton");
        answer("時間重疊", ButtonType.OK);
        answer("報名成功", ButtonType.OK);
        assertEquals("1／9", this.<Label>node("#capacityLabel").getText());
    }

    @Test
    void 有修改的表單要確認才放棄_沒修改直接關閉() throws Exception {
        loginAs("T001");
        openTab(1);
        clickOn("#createButton");
        push(KeyCode.ESCAPE);
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(lookup("#titleField").tryQuery().isPresent());

        // 等作業系統把焦點還給主視窗，太早點擊會被忽略。
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> node("#createButton").getScene().getWindow().isFocused());
        clickOn("#createButton");
        clickOn("#titleField").write("half");
        push(KeyCode.ESCAPE);
        answer("確定要放棄", ButtonType.CANCEL);
        assertEquals("half", this.<TextField>node("#titleField").getText());
        Stage dialog = (Stage) node("#titleField").getScene().getWindow();
        Platform.runLater(() -> dialog.fireEvent(
                new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST)));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> lookup(".dialog-pane").tryQuery().isPresent());
        answer("確定要放棄", ButtonType.OK);
        assertFalse(lookup("#titleField").tryQuery().isPresent());
    }

    @Test
    void 建立相同的活動會先提醒() throws Exception {
        loginAs("T001");
        openTab(1);
        LocalDate day = LocalDate.now().plusDays(3);
        clickOn("#createButton");
        fillForm("新活動", day, LocalTime.of(18, 0), day, LocalTime.of(20, 0), "25");
        clickOn("#saveButton");
        answer("活動已建立", ButtonType.OK);
        clickOn("#createButton");
        fillForm("新活動", day, LocalTime.of(18, 0), day, LocalTime.of(20, 0), "25");
        clickOn("#saveButton");
        answer("都相同的活動", ButtonType.CANCEL);
        assertEquals(4, titles().size());
        assertTrue(lookup("#titleField").tryQuery().isPresent());
        clickOn("#saveButton");
        answer("都相同的活動", ButtonType.OK);
        answer("活動已建立", ButtonType.OK);
        assertEquals(5, titles().size());
    }

    @Test
    void 可用寬度很小時_狀態欄仍完整顯示() throws Exception {
        loginAs("S001");
        Stage stage = (Stage) node("#calendar").getScene().getWindow();
        for (int width : new int[] {1097, 1024, 930, 1260}) {
            interact(() -> {
                stage.setMinWidth(width);
                stage.setWidth(width);
            });
            WaitForAsyncUtils.waitForFxEvents();
            double columns = table().getVisibleLeafColumns().stream().mapToDouble(TableColumn::getWidth).sum();
            assertTrue(columns <= table().getWidth(), width + "：" + columns + " > " + table().getWidth());
            assertTrue(table().getVisibleLeafColumns().stream().anyMatch(column -> column.getText().equals("狀態")));
            assertEquals(width == 1260 ? 6 : 5, Math.max(5, table().getVisibleLeafColumns().size()));
        }
    }
}
