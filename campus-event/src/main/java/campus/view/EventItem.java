package campus.view;

import campus.model.Event;
import campus.official.OfficialActivity;
import java.time.LocalDateTime;
import java.util.Locale;

/** 列表和詳情上的一場活動：本系統自建的，或雲科官方的。 */
sealed interface EventItem {

    /** 重新讀取後用來找回同一場活動。 */
    Object key();

    String title();

    LocalDateTime startTime();

    /** 不知道時是 null。 */
    LocalDateTime endTime();

    String location();

    String organizer();

    int participants();

    /** 人數和名額的文字。 */
    String capacity();

    /** 報名比例；沒有名額上限時是 0。 */
    double progress();

    boolean isFull();

    String status();

    /** 狀態標籤的 CSS 類別。 */
    String statusStyle();

    /** 來源標籤的文字。 */
    String source();

    /** 詳情下方的說明。 */
    String description();

    boolean isOfficial();

    /** 長期開放的官方服務，排在一般活動後面。 */
    boolean isLongRunning();

    /** 本系統的活動，可以報名和管理。 */
    record Local(Event event) implements EventItem {

        @Override
        public Object key() {
            return event;
        }

        @Override
        public String title() {
            return event.getTitle();
        }

        @Override
        public LocalDateTime startTime() {
            return event.getStartTime();
        }

        @Override
        public LocalDateTime endTime() {
            return event.getEndTime();
        }

        @Override
        public String location() {
            return event.getLocation();
        }

        @Override
        public String organizer() {
            return event.getOrganizer().getName();
        }

        @Override
        public int participants() {
            return event.getParticipants().size();
        }

        @Override
        public String capacity() {
            return participants() + "／" + event.getCapacity();
        }

        @Override
        public double progress() {
            return Math.min(1, (double) participants() / event.getCapacity());
        }

        @Override
        public boolean isFull() {
            return event.isFull();
        }

        @Override
        public String status() {
            return event.getStatus().getLabel();
        }

        @Override
        public String statusStyle() {
            return "status-" + event.getStatus().name().toLowerCase(Locale.ROOT);
        }

        @Override
        public String source() {
            return "本系統";
        }

        @Override
        public String description() {
            return event.getDescription().isEmpty() ? "（沒有說明）" : event.getDescription();
        }

        @Override
        public boolean isOfficial() {
            return false;
        }

        @Override
        public boolean isLongRunning() {
            return false;
        }
    }

    /**
     * 雲科官方的活動，只能前往官方頁面報名。
     *
     * @param result 目前學生的報名結果，例如學校顯示的「錄取」；自己回報的是空字串，沒有報名時是 null
     */
    record Official(OfficialActivity activity, String result) implements EventItem {

        @Override
        public Object key() {
            return activity.id();
        }

        @Override
        public String title() {
            return activity.title();
        }

        @Override
        public LocalDateTime startTime() {
            return activity.startTime();
        }

        @Override
        public LocalDateTime endTime() {
            return activity.endTime();
        }

        @Override
        public String location() {
            return activity.location();
        }

        @Override
        public String organizer() {
            return activity.organizer();
        }

        @Override
        public int participants() {
            return activity.registered();
        }

        @Override
        public String capacity() {
            if (activity.registered() < 0) {
                return "—";
            }
            return activity.registered() + (activity.capacity() > 0 ? "／" + activity.capacity() : "／不限");
        }

        @Override
        public double progress() {
            return activity.capacity() > 0 ? Math.min(1, (double) activity.registered() / activity.capacity()) : 0;
        }

        @Override
        public boolean isFull() {
            return activity.capacity() > 0 && activity.registered() >= activity.capacity();
        }

        @Override
        public String status() {
            return !registered() ? activity.state().getLabel() : result.isEmpty() ? "報名成功" : result;
        }

        @Override
        public String statusStyle() {
            if (registered()) {
                return switch (result) {
                    case "", "錄取", "正取", "已報名" -> "status-registered";
                    case "活動取消", "未錄取", "不錄取" -> "status-cancelled";
                    default -> "status-full"; // 備取、審核中等還沒確定的結果
                };
            }
            return switch (activity.state()) {
                case OPEN, INTERNAL -> "status-open";
                case SOON -> "status-ongoing";
                case FULL -> "status-full";
                case CLOSED, UNKNOWN -> "status-ended";
            };
        }

        @Override
        public String source() {
            return "雲科官方";
        }

        @Override
        public String description() {
            StringBuilder text = new StringBuilder();
            if (!activity.category().isEmpty()) {
                text.append("類別：").append(activity.category()).append('\n');
            }
            if (!activity.deadline().isEmpty()) {
                text.append(activity.deadline()).append('\n');
            }
            return text.append(!registered() ? "\n報名在學校網站完成，本系統會讀取報名結果。"
                    : result.isEmpty() ? "\n這是你自己回報的紀錄。要修改或取消報名，請到學校網站。"
                    : "\n學校顯示的報名結果是「" + result + "」。要修改或取消報名，請到學校網站。").toString().strip();
        }

        @Override
        public boolean isOfficial() {
            return true;
        }

        @Override
        public boolean isLongRunning() {
            return activity.isLongRunning();
        }

        boolean registered() {
            return result != null;
        }

        /** 目前能不能到官方頁面報名。 */
        boolean isOpen() {
            return switch (activity.state()) {
                case OPEN, INTERNAL -> true;
                case SOON, FULL, CLOSED, UNKNOWN -> false;
            };
        }
    }
}
