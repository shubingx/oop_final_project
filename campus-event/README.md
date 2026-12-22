# 校園活動管理系統

JavaFX 桌面程式。主辦者建立並管理校園活動，學生瀏覽、報名和取消，資料存在 CSV 檔。

## 執行方式

### Windows 免安裝版

解壓縮 `campus-event-windows.zip`，打開資料夾後雙擊 `start.bat`。不需要另外安裝 Java。

請放在可以寫入的位置，例如桌面或文件夾，不要放在 `C:\Program Files`。

### 從原始碼執行

需要 JDK 17 以上，並設定 `JAVA_HOME`。不需要另外安裝 Maven，第一次執行會自動下載。

```text
mvnw.cmd javafx:run        （Windows）
./mvnw javafx:run          （macOS、Linux）
```

## 介面

- 學生首頁左邊的月曆會標示有活動的日期，底部黃橘色代表自己已報名。點日期會篩選活動，再點一次取消。
- 「今日、本月、全部」可以和搜尋一起使用。
- 配色和版面參考雲科大單一入口與行事曆專區，圖示為自行繪製，沒有使用校徽。

## 測試帳號

| 帳號 | 名稱 | 角色 | 密碼 |
| --- | --- | --- | --- |
| S001 | 王小明 | 學生 | test1234 |
| S002 | 陳小華 | 學生 | test1234 |
| T001 | 學生會 | 主辦者 | test1234 |

密碼寫在公開文件裡，只供開發和展示。**正式使用前，請先從 `data/users.csv` 刪除這三行**，再用下面的工具建立真正的帳號。範例活動由 T001 主辦，所以也要清空 `events.csv` 和 `registrations.csv`，各留下第一行標題列。

## 新增帳號

先關閉系統，再執行：

- 免安裝版：雙擊 `add-account.bat`
- 原始碼：先執行 `mvnw.cmd compile`，再執行 `java -cp target/classes campus.AccountTool`

重設密碼的方法是從 `users.csv` 刪除該帳號那一行，再用相同編號新增一次。中間不要開啟系統，否則這個帳號的活動和報名紀錄會因為找不到人而被略過。

## 資料與備份

資料都在 `data` 資料夾，備份時複製整個資料夾即可。

| 檔案 | 內容 |
| --- | --- |
| `users.csv` | 帳號、角色、密碼雜湊 |
| `events.csv` | 活動 |
| `registrations.csv` | 報名紀錄 |
| `*.bak`、`*.bak1`…… | 發現問題資料，或檔案在執行期間被其他程式改過時，自動留下的原檔 |
| `campus.log` | 錯誤紀錄 |

- 手動修改前請先關閉系統，並用 UTF-8 存檔。
- 同一份資料一次只能開啟一個程式。
- 要換資料夾時，在 Java 指令加上 `-Dcampus.data.dir=路徑`。

## 已知限制

- 資料存在這台電腦上，能打開檔案的人就能修改。多人在不同電腦共用需要伺服器，不在本專案範圍。
- 登入錯誤次數只存在記憶體，重新啟動就會歸零。
- 這版不能刪除或取消活動。

## 測試

```text
mvnw.cmd test              一般測試
mvnw.cmd test -Pui         再加上畫面測試，執行時請不要動滑鼠和鍵盤
```

覆蓋率報告在 `target/site/jacoco/index.html`。測試標準和驗收結果見 [docs/測試與驗收報告.md](docs/測試與驗收報告.md)，類別圖見 [docs/類別圖.md](docs/類別圖.md)。

## 重新打包

`scripts/build-windows-zip.sh` 會產生 Windows 免安裝版，所需環境寫在檔案開頭。
