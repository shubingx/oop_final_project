package campus.view;

import campus.model.Event;
import campus.model.EventStatus;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javafx.scene.control.Label;

/** 表格和詳情共用的顯示格式。 */
final class EventFormat {

    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm");

    private EventFormat() {
    }

    static String capacity(Event event) {
        return event.getParticipants().size() + "／" + event.getCapacity();
    }

    /** 把標籤設成狀態文字和對應的顏色。 */
    static void applyStatus(Label label, EventStatus status) {
        label.setText(status.getLabel());
        label.getStyleClass().removeIf(name -> name.startsWith("status-"));
        label.getStyleClass().add("status-" + status.name().toLowerCase(Locale.ROOT));
    }
}
