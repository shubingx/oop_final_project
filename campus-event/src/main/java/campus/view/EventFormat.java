package campus.view;

import java.time.format.DateTimeFormatter;
import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;

/** 表格和詳情共用的顯示格式。 */
final class EventFormat {

    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm");

    private static final PseudoClass FULL = PseudoClass.getPseudoClass("full");

    private EventFormat() {
    }

    /** 讓進度條顯示報名比例，額滿時換成黃橘色。 */
    static void applyCapacity(ProgressBar bar, EventItem item) {
        bar.setProgress(item.progress());
        bar.pseudoClassStateChanged(FULL, item.isFull());
    }

    /** 把標籤設成狀態文字和對應的顏色。 */
    static void applyStatus(Label label, EventItem item) {
        label.setText(item.status());
        replaceStyle(label, "status-", item.statusStyle());
    }

    /** 把標籤設成活動來源。 */
    static void applySource(Label label, EventItem item) {
        label.setText(item.source());
        replaceStyle(label, "source-", item.isOfficial() ? "source-official" : "source-local");
    }

    private static void replaceStyle(Label label, String prefix, String style) {
        label.getStyleClass().removeIf(name -> name.startsWith(prefix));
        label.getStyleClass().add(style);
    }
}
