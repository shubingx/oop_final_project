package campus.server;

import campus.protocol.Protocol;
import campus.service.EventManager;
import campus.service.LoginResult;
import campus.storage.DataImport;
import campus.storage.FileManager;
import java.io.Console;
import java.io.IOException;
import java.io.PrintStream;
import java.net.BindException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/** 伺服器的進入點：顯示連線位址和識別碼，直到視窗關閉。 */
public final class ServerMain {

    private static final int LOG_LIMIT_BYTES = 5_000_000;
    private static final int LOG_FILES = 3;
    private static final Logger LOGGER = Logger.getLogger("campus");
    private static final List<String> SAMPLE_ACCOUNTS = List.of("S001", "S002", "T001");
    private static final String SAMPLE_PASSWORD = "test1234";

    private ServerMain() {
    }

    /** @param args 資料夾（預設 data）、連接埠（預設 8443） */
    public static void main(String[] args) {
        Path directory = Path.of(args.length > 0 ? args[0] : "data").toAbsolutePath();
        try {
            int port = args.length > 1 ? parsePort(args[1]) : Protocol.DEFAULT_PORT;
            offerPreviousData(directory);
            RunningServer running = open(directory, port, System.out);
            Runtime.getRuntime().addShutdownHook(new Thread(running::close, "shutdown"));
        } catch (IllegalArgumentException | IllegalStateException e) {
            fail(e.getMessage());
        } catch (BindException e) {
            fail("這個連接埠已經有程式在使用。請關閉另一個伺服器，或在指令最後指定其他連接埠。");
        } catch (IOException e) {
            fail("無法啟動，沒有修改任何資料：" + e.getMessage());
        }
    }

    private static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }

    private static int parsePort(String text) {
        try {
            int port = Integer.parseInt(text);
            if (port >= 0 && port <= 65_535) {
                return port;
            }
        } catch (NumberFormatException e) {
            // 和超出範圍一樣，由下面提示。
        }
        throw new IllegalArgumentException("連接埠要是 0 到 65535 的整數（" + text + "）");
    }

    private static void offerPreviousData(Path directory) throws IOException {
        Path previous = DataImport.findPrevious(directory).orElse(null);
        if (previous == null) {
            return;
        }
        Console console = System.console();
        if (console == null) {
            System.out.println("找到之前使用的資料，但沒有帶入：" + previous);
            return;
        }
        String answer = console.readLine("找到之前使用的資料：%n%s%n要帶入這個版本嗎？舊版的資料會保留。（Y 帶入，N 不帶入）：", previous);
        if (answer != null && answer.strip().equalsIgnoreCase("Y")) {
            DataImport.copy(previous, directory);
        } else {
            console.printf("沒有帶入，使用這個資料夾裡的資料。%n");
        }
    }

    /** 執行中的伺服器，以及關閉時要一起釋放的檔案。 */
    record RunningServer(CampusServer server, FileManager storage, FileHandler log) implements AutoCloseable {
        @Override
        public void close() {
            server.close();
            try {
                storage.close();
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "無法解除資料夾鎖定", e);
            }
            LOGGER.info("伺服器已停止");
            LOGGER.removeHandler(log);
            log.close();
        }
    }

    /**
     * 載入資料並開始接受連線。
     *
     * @throws IllegalStateException 資料夾正被另一個程式使用
     */
    static RunningServer open(Path directory, int port, PrintStream out) throws IOException {
        FileManager storage = new FileManager(directory);
        if (!storage.tryLock()) {
            throw new IllegalStateException("這個資料夾正在使用中，請先關閉校園活動管理系統或另一個伺服器。");
        }
        FileHandler log = null;
        try {
            log = openLog(directory);
            EventManager manager = new EventManager(storage);
            List<String> warnings = manager.load();
            CampusServer server = new CampusServer(manager, ServerIdentity.loadOrCreate(directory), port);
            server.start();
            LOGGER.info("伺服器已啟動，連接埠 " + server.getPort());
            warnings.forEach(LOGGER::warning);
            describe(server, manager, warnings, out);
            return new RunningServer(server, storage, log);
        } catch (IOException | RuntimeException e) {
            if (log != null) {
                LOGGER.removeHandler(log);
                log.close();
            }
            storage.close();
            throw e;
        }
    }

    /**
     * 啟動之後的紀錄只寫進檔案，不印在視窗：在 Windows 的命令視窗按一下滑鼠會暫停輸出，
     * 處理連線的執行緒如果正要印出內容，就會一起停住。
     */
    private static FileHandler openLog(Path directory) throws IOException {
        FileHandler handler = new FileHandler(directory.resolve("server.log").toString().replace("%", "%%") + ".%g",
                LOG_LIMIT_BYTES, LOG_FILES, true);
        handler.setEncoding("UTF-8");
        handler.setFormatter(new SimpleFormatter());
        LOGGER.setUseParentHandlers(false);
        LOGGER.addHandler(handler);
        return handler;
    }

    private static void describe(CampusServer server, EventManager manager, List<String> warnings, PrintStream out) {
        String suffix = server.getPort() == Protocol.DEFAULT_PORT ? "" : ":" + server.getPort();
        out.println();
        out.println("校園活動管理系統 伺服器已啟動");
        out.println();
        out.println("  其他電腦請輸入位址（有多個時，選和對方在同一個網路的）：");
        List<String> addresses = listAddresses();
        addresses.forEach(address -> out.println("    " + address.replaceFirst("(?= |$)", suffix)));
        if (addresses.isEmpty()) {
            out.println("    （沒有連上網路，目前只有這台電腦能使用 localhost" + suffix + "）");
        }
        out.println();
        out.println("  識別碼，第一次連線時請核對：");
        out.println("    " + Protocol.shortCode(server.getFingerprint()));
        out.println();
        if (!warnings.isEmpty()) {
            out.println("注意：有 " + warnings.size() + " 行資料有問題，暫不使用，明細在 data 資料夾的 server.log.0。");
        }
        if (hasSamplePasswords(manager)) {
            out.println("注意：測試帳號還在使用公開的密碼。正式開放前請依 README 移除，否則任何人都能登入。");
        }
        out.println("請讓這個視窗開著。關閉視窗或按 Ctrl+C 會停止伺服器，資料都已存檔。");
    }

    private static boolean hasSamplePasswords(EventManager manager) {
        return SAMPLE_ACCOUNTS.stream().filter(id -> manager.findUser(id) != null)
                .anyMatch(id -> manager.authenticate(id, SAMPLE_PASSWORD).result() == LoginResult.SUCCESS);
    }

    /** 這台電腦在區域網路上的 IPv4 位址，附上網路卡名稱方便分辨。 */
    private static List<String> listAddresses() {
        List<String> addresses = new ArrayList<>();
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback()) {
                    continue;
                }
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLinkLocalAddress()) {
                        addresses.add(address.getHostAddress() + "  （" + network.getDisplayName() + "）");
                    }
                }
            }
        } catch (SocketException e) {
            LOGGER.log(Level.WARNING, "無法列出網路位址", e);
        }
        return addresses;
    }
}
