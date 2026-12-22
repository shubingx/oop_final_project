package campus.demo;

import campus.official.YuntechService;
import java.nio.file.Path;
import java.time.YearMonth;

/** 不開視窗，確認這台電腦能讀到雲科的活動和行事曆。參數是快取資料夾。 */
public final class ConnectionCheck {

    private ConnectionCheck() {
    }

    public static void main(String[] args) throws Exception {
        YuntechService service = new YuntechService(Path.of(args[0]));
        System.out.println("activities=" + service.getActivities(true).items().size());
        System.out.println("calendar=" + service.getCalendar(YearMonth.now(), true).items().size());
    }
}
