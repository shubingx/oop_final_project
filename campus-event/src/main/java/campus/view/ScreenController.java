package campus.view;

import campus.service.EventManager;

/** 每個畫面 Controller 的共同介面。 */
interface ScreenController {

    /** FXML 載入後呼叫一次，傳入共用的物件。 */
    void open(SceneManager scenes, EventManager manager);

    /** 重新讀取資料並更新畫面；活動狀態會隨時間改變，所以也會定時呼叫。 */
    default void refresh() {
    }

    /** 使用者從其他程式切換回來時呼叫。 */
    default void resume() {
    }
}
