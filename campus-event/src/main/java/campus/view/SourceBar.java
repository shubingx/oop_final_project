package campus.view;

import campus.model.Event;
import campus.official.OfficialActivity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** 活動來源的篩選，以及雲科活動的更新狀態。學生和主辦者的首頁共用。 */
public class SourceBar extends HBox {

    private final ToggleGroup group = new ToggleGroup();
    private final RadioButton all = createOption("allSources", "全部來源");
    private final RadioButton official = createOption("officialSource", "雲科官方");
    private final RadioButton local = createOption("localSource", "本系統");
    private final Label status = new Label();
    private final Tooltip statusTip = new Tooltip();
    private final Button update = new Button("更新");

    public SourceBar() {
        getStyleClass().add("source-bar");
        all.setSelected(true);
        HBox options = new HBox(all, official, local);
        options.getStyleClass().add("segments");
        options.setMinWidth(Region.USE_PREF_SIZE);
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        status.setId("officialStatus");
        status.setTooltip(statusTip);
        update.setId("updateOfficial");
        update.getStyleClass().add("small");
        update.setMinWidth(Region.USE_PREF_SIZE);
        update.setAccessibleText("更新雲科活動");
        getChildren().addAll(options, space, status, update);
    }

    private RadioButton createOption(String id, String text) {
        RadioButton button = new RadioButton(text);
        button.setId(id);
        button.setToggleGroup(group);
        return button;
    }

    void setUp(OfficialFeed feed, Runnable onChange) {
        group.selectedToggleProperty().addListener((observable, before, after) -> onChange.run());
        update.setOnAction(event -> {
            feed.update(true);
            showStatus(feed);
        });
    }

    void showStatus(OfficialFeed feed) {
        status.setText(feed.getStatus());
        statusTip.setText(feed.getStatus());
        status.getStyleClass().removeAll("problem");
        if (feed.hasProblem()) {
            status.getStyleClass().add("problem");
        }
        update.setDisable(feed.isLoading());
    }

    /**
     * 依選取的來源合併兩種活動，照開始時間排列；長期開放的服務放在最後，才不會擠掉近期活動。
     *
     * @param registered 目前學生已在學校官網報名的活動編號
     */
    List<EventItem> merge(List<Event> events, List<OfficialActivity> activities,
                          Predicate<OfficialActivity> condition, Set<Long> registered) {
        List<EventItem> items = new ArrayList<>();
        if (!official.isSelected()) {
            events.forEach(event -> items.add(new EventItem.Local(event)));
        }
        if (!local.isSelected()) {
            activities.stream().filter(condition).forEach(activity ->
                    items.add(new EventItem.Official(activity, registered.contains(activity.id()))));
        }
        items.sort(Comparator.comparing(EventItem::isLongRunning).thenComparing(EventItem::startTime));
        return items;
    }
}
