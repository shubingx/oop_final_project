package campus.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class OrganizerControllerTest {

    @Test
    void 匯出檔名會換掉Windows不允許的字元() {
        assertEquals("Q_A_ 上_下__報名名單.csv", OrganizerController.exportFileName("Q/A: 上\\下?"));
        assertEquals("迎新晚會_報名名單.csv", OrganizerController.exportFileName("迎新晚會"));
    }
}
