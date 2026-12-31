package campus.demo;

import campus.MainApp;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Spinner;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import javax.imageio.ImageIO;

/**
 * 自動示範：啟動真正的系統，用滑鼠走一遍學生和主辦者的主要操作，並檢查每一步的結果。
 * 資料放在另外指定的示範資料夾，不會動到正式的 data。
 *
 * <p>執行參數：示範資料夾、截圖資料夾。
 */
public class DemoApp extends MainApp {

    private static final int MOVE_STEPS = 25;
    private static final long PAUSE_MILLIS = Integer.getInteger("demo.pause", 900);
    private static final long TIMEOUT_MILLIS = 15_000;
    /** 錄影時不在畫面上顯示字幕，改成輸出時間和位置，事後再加上字幕和放大效果。 */
    private static final boolean RECORDING = Boolean.getBoolean("demo.record");
    /** 期末簡報用的精簡流程，錄成 3 分鐘以內的影片。 */
    private static final boolean BRIEF = Boolean.getBoolean("demo.brief");
    /** 沿用上一次的示範資料，只確認重新開啟程式後資料還在。 */
    private static final boolean REOPEN = Boolean.getBoolean("demo.reopen");
    private static final Set<String> DETAILS = Set.of(
            "#sourceLabel", "#descriptionLabel", "#capacityLabel", "#statusLabel", "#participantTitle", "#locationLabel");

    private Path data;
    private Path shots;

    private final Popup caption = new Popup();
    private final Label captionText = new Label();
    private Stage stage;
    private Robot robot;
    private int shotCount;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void init() throws IOException {
        data = Path.of(getParameters().getRaw().get(0));
        shots = Path.of(getParameters().getRaw().get(1));
        Files.createDirectories(shots);
        if (!REOPEN) {
            writeDemoData();
        }
        System.setProperty("campus.data.dir", data.toString());
    }

    private void writeDemoData() throws IOException {
        Files.createDirectories(data);
        String organizer = "f+KJZxvTcUKsvv+tbCNuvg==,+xGDezhCVImsq/85NdHqhmb3LoY7/Zigd48anW/7LOc=";
        Files.write(data.resolve("users.csv"), List.of("id,name,role,salt,passwordHash",
                "S001,王小明,STUDENT,9I+p/wBWHasH7FZ8zqT4cw==,75cHQQq8/P7gjHJ3LvUHPyD6R/EmQzr4omqcesovz6w=",
                "S002,陳小華,STUDENT,t48xrf+MupR2v64W5ubxQg==,QS+Flz1Fg2QAKSHSuR9wKqh+2506DHU8i8KeRHr9X3A=",
                "T001,學生會,ORGANIZER," + organizer, "T002,資工系學會,ORGANIZER," + organizer));
        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now().withSecond(0).withNano(0);
        Files.write(data.resolve("events.csv"), List.of(
                "id,title,location,startTime,endTime,capacity,organizerId,description",
                event("E001", "迎新晚會", "活動中心", today.plusDays(9).atTime(18, 0), 3, 100, "T001", "有表演,也有抽獎"),
                event("E002", "職涯小講座", "會議室", today.plusDays(2).atTime(12, 0), 1, 1, "T001", "名額只有一位"),
                event("E003", "攝影展", "藝廊", now.minusHours(1), 5, 50, "T002", "自由參觀"),
                event("E004", "Java 工作坊", "電腦教室", today.plusDays(5).atTime(13, 30), 3, 30, "T002", "請自備筆電"),
                event("E005", "吉他之夜", "禮堂", today.plusDays(9).atTime(19, 0), 2, 40, "T002", "自由點歌")));
        Files.write(data.resolve("registrations.csv"), List.of("eventId,studentId", "E001,S002", "E002,S002"));
    }

    private static String event(String id, String title, String location, LocalDateTime start, int hours,
                                int capacity, String organizer, String description) {
        return String.join(",", id, title, location, start.toString(), start.plusHours(hours).toString(),
                String.valueOf(capacity), organizer, description);
    }

    @Override
    public void start(Stage primaryStage) {
        super.start(primaryStage);
        stage = primaryStage;
        stage.setMaximized(RECORDING);
        // 示範期間固定在最上層，滑鼠才不會點到其他程式。
        // 只在 Windows 設定：沒有視窗管理員的 Linux 會讓主視窗蓋住自己的對話框。
        if (System.getProperty("os.name").startsWith("Windows")) {
            stage.setAlwaysOnTop(true);
            Window.getWindows().addListener((ListChangeListener<Window>) change -> {
                while (change.next()) {
                    change.getAddedSubList().stream().filter(Stage.class::isInstance)
                            .forEach(window -> ((Stage) window).setAlwaysOnTop(true));
                }
            });
        }
        robot = new Robot();
        captionText.setStyle("-fx-background-color: #17303aee; -fx-background-radius: 10; -fx-text-fill: white;"
                + "-fx-font-family: 'Microsoft JhengHei UI'; -fx-font-size: 20px; -fx-padding: 8 22;");
        caption.getContent().add(captionText);
        Thread script = new Thread(this::runScript, "demo");
        script.setDaemon(true);
        script.start();
    }

    private void runScript() {
        try {
            if (REOPEN) {
                playReopen();
            } else if (BRIEF) {
                playBrief();
            } else {
                play();
            }
            say("示範完成，每一步的結果都正確");
            Files.writeString(shots.resolve("result.txt"), "PASS\n");
            pause(3);
        } catch (Exception | AssertionError e) {
            e.printStackTrace();
            try {
                Files.writeString(shots.resolve("result.txt"), "FAIL " + e + "\n");
                say("示範中斷：" + e.getMessage());
                shot();
                pause(5);
            } catch (Exception ignored) {
                // 已經在回報失敗，無法再處理。
            }
        }
        Platform.runLater(() -> {
            caption.hide();
            stage.close();
        });
    }

    private void play() throws Exception {
        pause(1);
        say("① 新同學自己註冊帳號");
        click("#signUpButton");
        await("#newIdField");
        fill("#newIdField", "b11223344");
        fill("#newNameField", "林小美");
        fill("#newPasswordField", "new-password");
        fill("#confirmPasswordField", "new-password");
        shot();
        click("#submitButton");
        answer("請用 B11223344 登入");
        shot();

        say("忘記密碼時，說明要找管理者重設");
        click("#forgotButton");
        answer("聯絡管理者重設密碼");

        say("② 學生王小明登入，學號打小寫也可以");
        fill("#idField", "s001");
        fill("#passwordField", "test1234");
        shot();
        click("#loginButton");
        await("#searchField");
        pause(1);

        say("③ 雲科官方活動（即時讀取學校網站）和本系統活動並列");
        expect("#officialStatus", "雲科活動更新於");
        shot();
        say("只看雲科官方；報名要前往官方頁面");
        click("#officialSource");
        waitUntil(() -> search(DemoApp::isOfficialTitle) != null, "應該有雲科官方活動");
        String official = onFx(() -> ((TableCell<?, ?>) search(DemoApp::isOfficialTitle)).getText());
        clickCard(official);
        expect("#sourceLabel", "雲科官方");
        check(onFx(() -> !find("#registerButton").isVisible()), "官方活動不可在本系統報名");
        shot();
        say("只看本系統的活動");
        click("#localSource");
        expect("#rangeLabel", "5 個活動");

        say("④ 點活動卡片，右邊顯示詳情");
        clickCard("迎新晚會");
        expect("#descriptionLabel", "有表演,也有抽獎");
        shot();

        say("⑤ 點月曆日期，只看那一天的活動");
        click("#day-" + LocalDate.now().plusDays(5));
        expect("#rangeLabel", "1 個活動");
        shot();
        say("切換今日、全部");
        click("#todayButton");
        expect("#rangeLabel", "1 個活動");
        click("#allButton");
        expect("#rangeLabel", "5 個活動");

        say("⑥ 搜尋「java」");
        fill("#searchField", "java");
        expect("#rangeLabel", "1 個活動");
        fill("#searchField", "");

        say("⑦ 報名迎新晚會");
        clickCard("迎新晚會");
        click("#registerButton");
        answer("報名成功");
        expect("#capacityLabel", "2／100");
        say("報名後按鈕變成「已報名」，不能重複報名");
        check(onFx(() -> this.<Button>find("#registerButton").isDisabled()
                && this.<Button>find("#registerButton").getText().equals("已報名")), "已報名時按鈕應停用");
        shot();

        say("時間重疊的活動會先提醒，這裡選擇不報名");
        fill("#searchField", "吉他");
        expect("#rangeLabel", "1 個活動");
        clickCard("吉他之夜");
        click("#registerButton");
        answer("時間重疊", false);
        expect("#capacityLabel", "0／40");
        fill("#searchField", "");

        say("⑧ 額滿的活動不能報名");
        clickCard("職涯小講座");
        expect("#statusLabel", "額滿");
        check(onFx(() -> find("#registerButton").isDisabled()), "額滿時報名按鈕應停用");

        say("⑨ 再報名 Java 工作坊，然後取消");
        clickCard("Java 工作坊");
        click("#registerButton");
        answer("報名成功");
        clickTab(1);
        clickCard("Java 工作坊");
        shot();
        click("#cancelButton");
        answer("確定要取消");
        answer("已取消報名");

        say("⑩ 登出，換主辦者登入；先故意打錯密碼");
        chooseAccount("#logoutItem");
        fill("#idField", "T001");
        fill("#passwordField", "wrong");
        click("#loginButton");
        expect("#errorLabel", "帳號或密碼錯誤");
        shot();
        fill("#passwordField", "test1234");
        click("#loginButton");
        await("#createButton", "#tabs");

        say("⑪ 我的活動：名單裡有剛才報名的王小明");
        clickTab(1);
        clickCard("迎新晚會");
        expect("#participantTitle", "2 人");
        shot();

        say("⑫ 建立活動；沒填標題會被擋下");
        click("#createButton");
        await("#titleField");
        click("#saveButton");
        answer("標題不可空白");
        LocalDate day = LocalDate.now().plusDays(12);
        fill("#titleField", "校園路跑");
        say("填到一半按取消，會先確認才放棄");
        click(() -> find("#saveButton").getParent().lookup(".button"), "取消");
        answer("確定要放棄", false);
        fill("#locationField", "操場");
        choose("#startDate", () -> this.<DatePicker>find("#startDate").setValue(day));
        choose("#startTime", () -> this.<ComboBox<LocalTime>>find("#startTime").setValue(LocalTime.of(8, 0)));
        choose("#endTime", () -> this.<ComboBox<LocalTime>>find("#endTime").setValue(LocalTime.of(11, 0)));
        choose("#capacitySpinner", () -> this.<Spinner<Integer>>find("#capacitySpinner").getValueFactory().setValue(200));
        fill("#descriptionField", "3 公里,完賽有獎牌\n請穿運動鞋");
        shot();
        click("#saveButton");
        answer("活動已建立");

        say("⑬ 編輯剛建立的活動");
        clickCard("校園路跑");
        click("#editButton");
        await("#titleField");
        fill("#locationField", "田徑場");
        click("#saveButton");
        answer("活動已更新");
        expect("#locationLabel", "田徑場");
        shot();

        say("⑭ 取消迎新晚會");
        clickCard("迎新晚會");
        click("#cancelEventButton");
        answer("取消後不能復原");
        answer("活動已取消");
        expect("#statusLabel", "已取消");
        shot();

        say("⑮ 已報名的王小明登入時會收到通知");
        chooseAccount("#logoutItem");
        fill("#idField", "S001");
        fill("#passwordField", "test1234");
        click("#loginButton");
        answer("你報名的活動有變更");
        clickTab(1);
        clickCard("迎新晚會");
        expect("#statusLabel", "已取消");
        shot();

        say("⑯ 變更密碼");
        chooseAccount("#passwordItem");
        await("#currentPasswordField");
        fill("#currentPasswordField", "test1234");
        fill("#newPasswordField", "new-password");
        fill("#confirmPasswordField", "new-password");
        shot();
        click("#submitButton");
        answer("密碼已變更");

        say("⑰ 檢查資料已寫進檔案");
        check(Files.readString(data.resolve("events.csv")).contains("E006,校園路跑,田徑場,"), "events.csv 應有新活動");
        check(Files.readString(data.resolve("events.csv")).contains(",T001,true,有表演"), "events.csv 應標示已取消");
        List<String> registrations = Files.readAllLines(data.resolve("registrations.csv"));
        check(registrations.contains("E001,S001") && !registrations.contains("E004,S001"), "registrations.csv 不正確");
        check(Files.readString(data.resolve("users.csv")).contains("B11223344,林小美,STUDENT,"), "users.csv 應有新帳號");
        pause(1);
    }

    private void playBrief() throws Exception {
        pause(1);
        say("學生登入：密碼打錯時，不透露帳號是否存在");
        login("S001", "wrong");
        expect("#errorLabel", "帳號或密碼錯誤");
        pause(1);
        fill("#passwordField", "test1234");
        click("#loginButton");
        await("#searchField");
        pause(1);

        say("學生首頁：本系統活動與雲科官方活動並列");
        expect("#officialStatus", "雲科活動更新於");
        pause(2);
        say("點月曆日期，只看那一天的活動");
        click("#localSource");
        click("#day-" + LocalDate.now().plusDays(5));
        expect("#rangeLabel", "1 個活動");
        pause(1);
        click("#allButton");

        say("報名活動：人數立刻更新，按鈕變成「已報名」");
        clickCard("迎新晚會");
        click("#registerButton");
        answer("報名成功");
        expect("#capacityLabel", "2／100");
        check(onFx(() -> this.<Button>find("#registerButton").getText().equals("已報名")), "應顯示已報名");

        say("時間重疊時先提醒，由學生決定");
        fill("#searchField", "吉他");
        expect("#rangeLabel", "1 個活動");
        clickCard("吉他之夜");
        click("#registerButton");
        answer("時間重疊", false);
        fill("#searchField", "");

        say("額滿的活動不能報名");
        clickCard("職涯小講座");
        expect("#statusLabel", "額滿");
        check(onFx(() -> find("#registerButton").isDisabled()), "額滿時報名按鈕應停用");

        say("在「我的報名」查看紀錄，也可以取消報名");
        clickCard("Java 工作坊");
        click("#registerButton");
        answer("報名成功");
        clickTab(1);
        clickCard("Java 工作坊");
        click("#cancelButton");
        answer("確定要取消");
        answer("已取消報名");

        say("主辦者登入：同一個登入畫面，開啟不同的首頁");
        chooseAccount("#logoutItem");
        login("T001", "test1234");
        await("#createButton", "#tabs");
        pause(1);

        say("我的活動：名單裡有剛才報名的王小明");
        clickTab(1);
        clickCard("迎新晚會");
        expect("#participantTitle", "2 人");
        pause(2);

        say("建立活動：沒填標題會被擋下，表單保持開啟");
        click("#createButton");
        await("#titleField");
        click("#saveButton");
        answer("標題不可空白");
        LocalDate day = LocalDate.now().plusDays(12);
        fill("#titleField", "校園路跑");
        fill("#locationField", "操場");
        choose("#startDate", () -> this.<DatePicker>find("#startDate").setValue(day));
        choose("#startTime", () -> this.<ComboBox<LocalTime>>find("#startTime").setValue(LocalTime.of(8, 0)));
        choose("#endTime", () -> this.<ComboBox<LocalTime>>find("#endTime").setValue(LocalTime.of(11, 0)));
        choose("#capacitySpinner", () -> this.<Spinner<Integer>>find("#capacitySpinner").getValueFactory().setValue(200));
        fill("#descriptionField", "3 公里,完賽有獎牌\n請穿運動鞋");
        click("#saveButton");
        answer("活動已建立");

        say("編輯活動：把地點改成田徑場");
        clickCard("校園路跑");
        click("#editButton");
        await("#titleField");
        fill("#locationField", "田徑場");
        click("#saveButton");
        answer("活動已更新");
        expect("#locationLabel", "田徑場");

        say("取消活動：不能復原，所以先確認");
        clickCard("迎新晚會");
        click("#cancelEventButton");
        answer("取消後不能復原");
        answer("活動已取消");
        expect("#statusLabel", "已取消");

        say("已報名的學生下次登入時會收到通知");
        chooseAccount("#logoutItem");
        login("S001", "test1234");
        answer("你報名的活動有變更");

        check(Files.readString(data.resolve("events.csv")).contains("E006,校園路跑,田徑場,"), "events.csv 應有新活動");
        check(Files.readString(data.resolve("events.csv")).contains(",T001,true,有表演"), "events.csv 應標示已取消");
        List<String> registrations = Files.readAllLines(data.resolve("registrations.csv"));
        check(registrations.contains("E001,S001") && !registrations.contains("E004,S001"), "registrations.csv 不正確");
        pause(1);
    }

    private void playReopen() throws Exception {
        pause(1);
        say("關閉程式再重新開啟：活動、名單和取消狀態都還在");
        login("T001", "test1234");
        await("#createButton", "#tabs");
        clickTab(1);
        clickCard("校園路跑");
        expect("#locationLabel", "田徑場");
        clickCard("迎新晚會");
        expect("#participantTitle", "2 人");
        expect("#statusLabel", "已取消");
        pause(1);
    }

    private void login(String id, String password) throws Exception {
        fill("#idField", id);
        fill("#passwordField", password);
        click("#loginButton");
    }

    private static boolean isOfficialTitle(Node node) {
        return node.getStyleClass().contains("title-column") && node instanceof TableCell<?, ?> cell
                && cell.getText() != null && node.lookup(".source-official") != null;
    }

    // ---- 操作 ----

    private void say(String text) throws Exception {
        if (RECORDING) {
            mark("SAY " + text);
            pause(1);
            return;
        }
        onFx(() -> {
            captionText.setText(text);
            if (!caption.isShowing()) {
                caption.show(stage);
            }
            captionText.applyCss();
            caption.sizeToScene();
            caption.setX(stage.getX() + (stage.getWidth() - caption.getWidth()) / 2);
            caption.setY(stage.getY() + stage.getScene().getY() + 2);
            return null;
        });
        System.out.println(text);
        pause(1);
    }

    private static void mark(String text) {
        System.out.println("@" + System.currentTimeMillis() + " " + text);
    }

    /** 記下目前最上層視窗的位置，影片會放大到這個範圍。 */
    private void markFocus() throws Exception {
        if (RECORDING) {
            Window top = onFx(() -> Window.getWindows().stream().filter(Stage.class::isInstance)
                    .reduce((first, second) -> second).orElseThrow());
            mark(top == stage ? "WIDE" : String.format("FOCUS %.0f %.0f %.0f %.0f",
                    top.getX(), top.getY(), top.getWidth(), top.getHeight()));
        }
    }

    private void click(String query) throws Exception {
        click(() -> find(query), query);
    }

    /** 每次都重新查找元件，因為表格重畫後原本的元件會失效。 */
    private void click(Callable<Node> target, String name) throws Exception {
        moveTo(target, name);
        waitUntil(() -> isOnScreen(target.call()), "找不到 " + name);
        onFx(() -> {
            // 點之前重新對準，避免示範途中有人碰到滑鼠。
            Point2D point = centerOf(target.call());
            robot.mouseMove(point);
            if (RECORDING) {
                mark(String.format("CLICK %.0f %.0f", point.getX(), point.getY()));
            }
            robot.mouseClick(MouseButton.PRIMARY);
            return null;
        });
        pause(1);
        markFocus();
    }

    private void moveTo(Callable<Node> target, String name) throws Exception {
        waitUntil(() -> isOnScreen(target.call()), "找不到 " + name);
        Point2D from = onFx(robot::getMousePosition);
        Point2D to = onFx(() -> centerOf(target.call()));
        for (int i = 1; i <= MOVE_STEPS; i++) {
            double progress = (1 - Math.cos(Math.PI * i / MOVE_STEPS)) / 2;
            Point2D point = from.interpolate(to, progress);
            onFx(() -> {
                robot.mouseMove(point);
                return null;
            });
            Thread.sleep(18);
        }
    }

    private static boolean isOnScreen(Node node) {
        return node != null && node.localToScreen(node.getBoundsInLocal()) != null;
    }

    private static Point2D centerOf(Node node) {
        Bounds bounds = node.localToScreen(node.getBoundsInLocal());
        return new Point2D(bounds.getCenterX(), bounds.getCenterY());
    }

    /** 逐字填入。不經過鍵盤，才不會受中文輸入法影響。 */
    private void fill(String query, String text) throws Exception {
        click(query);
        TextInputControl field = onFx(() -> find(query));
        onFx(() -> {
            field.clear();
            return null;
        });
        for (int end = 1; end <= text.length(); end++) {
            String part = text.substring(0, end);
            onFx(() -> {
                field.setText(part);
                field.end();
                return null;
            });
            Thread.sleep(70);
        }
        Thread.sleep(PAUSE_MILLIS / 3);
    }

    private void choose(String query, Runnable action) throws Exception {
        moveTo(() -> find(query), query);
        onFx(() -> {
            action.run();
            return null;
        });
        Thread.sleep(PAUSE_MILLIS / 3);
    }

    private void clickCard(String title) throws Exception {
        Predicate<Node> isTitle = node -> node instanceof TableCell<?, ?> cell && title.equals(cell.getText());
        click(() -> search(isTitle), "活動 " + title);
    }

    /** 打開右上角的帳號選單，選擇其中一項。 */
    private void chooseAccount(String item) throws Exception {
        click("#accountMenu");
        await(item);
        click(item);
    }

    private void clickTab(int index) throws Exception {
        click(() -> new ArrayList<>(this.<TabPane>find("#tabs").lookupAll(".tab")).get(index), "分頁");
    }

    /** 確認訊息視窗的內容，按下同意的按鈕。 */
    private void answer(String expected) throws Exception {
        answer(expected, true);
    }

    private void answer(String expected, boolean accept) throws Exception {
        waitUntil(() -> dialog(expected) != null, "沒有出現訊息：" + expected);
        Thread.sleep(400); // 等視窗畫好再截圖
        markFocus();
        shot();
        pause(RECORDING ? 2 : 0);
        DialogPane pane = onFx(() -> dialog(expected));
        click(() -> pane.lookupAll(".button").stream()
                .filter(node -> node instanceof Button button
                        && accept != button.isCancelButton())
                .findFirst().orElseThrow(), "訊息按鈕");
        waitUntil(() -> dialog(expected) == null, "訊息視窗沒有關閉");
    }

    private static DialogPane dialog(String expected) {
        return Window.getWindows().stream()
                .filter(window -> window.isShowing() && window.getScene().getRoot() instanceof DialogPane pane
                        && pane.getContentText().contains(expected))
                .map(window -> (DialogPane) window.getScene().getRoot()).findFirst().orElse(null);
    }

    private void expect(String query, String text) throws Exception {
        waitUntil(() -> this.<Labeled>find(query) != null && this.<Labeled>find(query).getText().contains(text),
                query + " 應該顯示「" + text + "」");
        if (RECORDING && DETAILS.contains(query)) {
            Bounds panel = onFx(() -> {
                Node node = find(".side-panel");
                return node.localToScreen(node.getBoundsInLocal());
            });
            mark(String.format("FOCUS %.0f %.0f %.0f %.0f",
                    panel.getMinX(), panel.getMinY(), panel.getWidth(), panel.getHeight() * 0.6));
            pause(2);
            mark("WIDE");
        }
    }

    private void await(String... queries) throws Exception {
        for (String query : queries) {
            waitUntil(() -> find(query) != null, "找不到 " + query);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private void waitUntil(Callable<Boolean> condition, String message) throws Exception {
        long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (!onFx(condition)) {
            check(System.currentTimeMillis() < deadline, message);
            Thread.sleep(100);
        }
    }

    /** 先找後開的視窗，表單開啟時才會找到表單裡的元件。 */
    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String query) {
        List<Window> windows = Window.getWindows();
        for (int i = windows.size() - 1; i >= 0; i--) {
            Node node = windows.get(i).getScene().lookup(query);
            if (node != null) {
                return (T) node;
            }
        }
        return null;
    }

    private Node search(Predicate<Node> condition) {
        int tab = this.<TabPane>find("#tabs").getSelectionModel().getSelectedIndex();
        Node content = this.<TabPane>find("#tabs").getTabs().get(tab).getContent();
        return content.lookupAll(".table-cell").stream()
                .filter(node -> node.isVisible() && condition.test(node)).findFirst().orElse(null);
    }

    private static void pause(int times) throws InterruptedException {
        Thread.sleep(PAUSE_MILLIS * times);
    }

    /** 擷取系統視窗所在的畫面。 */
    private void shot() throws Exception {
        WritableImage image = onFx(() -> robot.getScreenCapture(null, new Rectangle2D(
                stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight())));
        BufferedImage copy = new BufferedImage((int) image.getWidth(), (int) image.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < copy.getHeight(); y++) {
            for (int x = 0; x < copy.getWidth(); x++) {
                copy.setRGB(x, y, image.getPixelReader().getArgb(x, y));
            }
        }
        shotCount++;
        ImageIO.write(copy, "png", shots.resolve(String.format("%02d.png", shotCount)).toFile());
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get();
    }
}
