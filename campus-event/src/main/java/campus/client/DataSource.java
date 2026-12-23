package campus.client;

import campus.service.CampusService;
import campus.service.EventManager;
import campus.storage.FileManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** 決定現在用哪一份資料：這台電腦的 CSV，或伺服器。 */
public final class DataSource implements AutoCloseable {

    private final Path directory;
    private ConnectionSettings settings = ConnectionSettings.LOCAL;
    /** 單機時使用；連線時是 null，資料夾可以讓給伺服器。 */
    private FileManager storage;
    private EventManager local;
    private CampusService service;

    /** 資料夾正被另一個程式或伺服器使用。 */
    public static final class InUseException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        private InUseException() {
            super("校園活動管理系統已經開啟，請先關閉另一個視窗或伺服器。");
        }
    }

    /** @param directory 存放 CSV 和連線設定的資料夾 */
    public DataSource(Path directory) {
        this.directory = directory;
        // 選好資料來源之前先用空的，登入畫面才能開啟。
        service = new EventManager(new FileManager(directory));
    }

    public Path getDirectory() {
        return directory;
    }

    public CampusService getService() {
        return service;
    }

    /** 目前的設定；單機時仍保留上次的伺服器位址，方便切換回去。 */
    public ConnectionSettings getSettings() {
        return settings;
    }

    public void loadSettings() throws IOException {
        settings = ConnectionSettings.load(directory);
    }

    /** 依上次的設定開啟。連線時這裡不會等待網路，登入時才連到伺服器。 */
    public List<String> open() throws IOException {
        if (settings.online()) {
            service = connect(settings);
            return List.of();
        }
        return openLocal();
    }

    /**
     * 改用這台電腦的資料。
     *
     * @return 載入時要提示使用者的訊息
     * @throws InUseException 資料夾正被使用；此時繼續使用原本的來源
     */
    public List<String> useLocal() throws IOException {
        if (local != null) {
            return List.of();
        }
        CampusService previous = service;
        List<String> warnings = openLocal();
        closeOnline(previous);
        remember(new ConnectionSettings(false, settings.address(), settings.fingerprint()));
        return warnings;
    }

    /** 改用伺服器的資料；識別碼要先由使用者核對過。 */
    public void useServer(ServerAddress address, String fingerprint) throws IOException {
        CampusService previous = service;
        ConnectionSettings next = new ConnectionSettings(true, address.toString(), fingerprint);
        save();
        remember(next);
        closeLocal();
        closeOnline(previous);
        service = connect(next);
    }

    private void remember(ConnectionSettings next) throws IOException {
        next.save(directory);
        settings = next;
    }

    private static OnlineService connect(ConnectionSettings settings) {
        return new OnlineService(new ServerConnection(ServerAddress.parse(settings.address()),
                settings.fingerprint()));
    }

    private List<String> openLocal() throws IOException {
        FileManager files = new FileManager(directory);
        if (!files.tryLock()) {
            throw new InUseException();
        }
        EventManager manager = new EventManager(files);
        List<String> warnings;
        try {
            warnings = manager.load();
        } catch (IOException | RuntimeException e) {
            files.close();
            throw e;
        }
        storage = files;
        local = manager;
        service = manager;
        return warnings;
    }

    /** 關閉視窗前再存一次；連線時資料都在伺服器上，不必存檔。 */
    public void save() throws IOException {
        if (local != null) {
            local.save();
        }
    }

    private void closeLocal() throws IOException {
        if (storage != null) {
            save();
            storage.close();
            storage = null;
            local = null;
        }
    }

    private static void closeOnline(CampusService previous) {
        if (previous instanceof OnlineService online) {
            online.close();
        }
    }

    @Override
    public void close() throws IOException {
        closeOnline(service);
        if (storage != null) {
            storage.close();
        }
    }
}
