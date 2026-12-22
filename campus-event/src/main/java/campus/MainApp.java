package campus;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

/** 程式進入點。 */
public class MainApp extends Application {

    @Override
    public void start(Stage stage) {
        stage.setTitle("校園活動管理系統");
        stage.setScene(new Scene(new BorderPane(), 1080, 680));
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
