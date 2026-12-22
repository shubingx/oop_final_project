package campus.view;

import campus.model.Event;
import campus.model.EventStatus;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;

/** 表格和詳情共用的顯示格式。 */
final class EventFormat {

    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm");

    private static final PseudoClass FULL = PseudoClass.getPseudoClass("full");

    private EventFormat() {
    }

    static String capacity(Event event) {
        return event.getParticipants().size() + "／" + event.getCapacity();
    }

    /** 讓進度條顯示報名比例，額滿時換成黃橘色。 */
    static void applyCapacity(ProgressBar bar, Event event) {
        bar.setProgress(Math.min(1, (double) event.getParticipants().size() / event.getCapacity()));
        bar.pseudoClassStateChanged(FULL, event.isFull());
    }

    /** 把標籤設成狀態文字和對應的顏色。 */
    static void applyStatus(Label label, EventStatus status) {
        label.setText(status.getLabel());
        label.getStyleClass().removeIf(name -> name.startsWith("status-"));
        label.getStyleClass().add("status-" + status.name().toLowerCase(Locale.ROOT));
    }
}
