# 校園活動管理系統

物件導向程式設計期末專題。用 JavaFX 寫的桌面程式：主辦者建立並管理校園活動，學生瀏覽、報名和取消，資料存在 CSV 檔。

![學生首頁：月曆、活動列表和活動詳情](campus-event/docs/images/學生首頁.png)

| 建立活動，說明可以輸入多行 | 取消活動前先確認 |
| --- | --- |
| ![建立活動的表單](campus-event/docs/images/建立活動.png) | ![取消活動的確認視窗](campus-event/docs/images/取消活動.png) |

管理者登入後的帳號管理畫面：

![帳號列表、角色篩選，以及重設密碼和停用按鈕](campus-event/docs/images/帳號管理.png)

## 主要功能

- **學生**：註冊帳號、用月曆或關鍵字找活動、報名和取消、查看自己的報名。活動時間重疊會先提醒，活動變更或取消會收到通知。
- **主辦者**：建立、編輯和取消自己的活動，查看報名名單並匯出 CSV。
- **管理者**：在帳號管理畫面查看所有帳號、新增主辦者、重設密碼，以及停用或啟用帳號。
- **雲科官方活動**：一併列出學校網站的公開活動和校務日程，只供瀏覽，報名仍在學校網站完成。
- **資料安全**：密碼只存雜湊，連續輸錯會暫停登入；每次變更都會自動存檔，存檔失敗會復原。

## 執行

需要 JDK 17 以上，並設定 `JAVA_HOME`。不需要另外安裝 Maven，第一次執行會自動下載。

```text
git clone https://github.com/shubingx/oop_final_project.git
cd oop_final_project/campus-event
mvnw.cmd javafx:run        （Windows）
./mvnw javafx:run          （macOS、Linux）
```

測試帳號的密碼都是 `test1234`，管理者的密碼是 `admin`：

| 帳號 | 角色 |
| --- | --- |
| `S001`、`S002` | 學生 |
| `T001` | 主辦者 |
| `admin` | 管理者 |

## 物件導向設計

| 概念 | 用在哪裡 |
| --- | --- |
| 抽象類別與繼承 | [`Student`](campus-event/src/main/java/campus/model/Student.java)、[`Organizer`](campus-event/src/main/java/campus/model/Organizer.java) 和 [`Admin`](campus-event/src/main/java/campus/model/Admin.java) 繼承抽象類別 [`User`](campus-event/src/main/java/campus/model/User.java) |
| 多型 | 登入後只呼叫 `user.displayMenu(navigator)`，不用判斷角色就會開啟對應的首頁 |
| 介面 | [`Event`](campus-event/src/main/java/campus/model/Event.java) 實作 `Registerable`；`SceneManager` 實作 `Navigator`，讓資料類別不必依賴 JavaFX |
| 封裝 | 報名名單是 `private`，只能透過 `register()` 和 `cancel()` 修改，活動和學生兩邊的紀錄會一起更新；getter 只回傳唯讀清單 |

## 程式結構

程式在 [`campus-event/src/main/java/campus`](campus-event/src/main/java/campus)：

| 套件 | 負責的事 |
| --- | --- |
| `model` | 使用者、活動和報名規則 |
| `service` | 登入、權限和所有操作的入口 `EventManager` |
| `storage` | 讀寫 CSV、備份和帶入舊版資料 |
| `official` | 讀取雲科的公開活動和行事曆 |
| `view` | JavaFX 畫面 |

## 測試

在 `campus-event` 資料夾執行：

```text
mvnw.cmd test              一般測試
mvnw.cmd test -Pui         再加上畫面測試，執行時請不要動滑鼠和鍵盤
```

## 文件

- [使用說明](campus-event/README.md)：免安裝版、帳號管理、資料與備份、已知限制
- [設計文檔](<校園活動管理系統 設計文檔.md>)：開發前的規劃
- [類別圖](campus-event/docs/類別圖.md)：依完成後的程式更新，並列出和設計文檔的差異
- [測試與驗收報告](campus-event/docs/測試與驗收報告.md)
