package campus.server;

import campus.protocol.Protocol;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * 伺服器的憑證。第一次啟動時自動產生，之後一直使用同一份，用戶端才認得出是同一台伺服器。
 */
final class ServerIdentity {

    static final String FILE = "server-key.p12";
    private static final String ALIAS = "server";
    /** 只是 PKCS12 格式的必填欄位；真正的保護是不讓別人讀到伺服器的 data 資料夾。 */
    private static final String PASSWORD = "campus-event";
    private static final String VALID_DAYS = "3650";
    private static final int KEYTOOL_SECONDS = 60;

    private final KeyStore keys;

    private ServerIdentity(KeyStore keys) {
        this.keys = keys;
    }

    static ServerIdentity loadOrCreate(Path directory) throws IOException {
        Path file = directory.resolve(FILE);
        if (Files.notExists(file)) {
            create(file);
        }
        try (InputStream in = Files.newInputStream(file)) {
            KeyStore keys = KeyStore.getInstance("PKCS12");
            keys.load(in, PASSWORD.toCharArray());
            if (keys.getCertificate(ALIAS) == null) {
                throw new IOException("裡面沒有憑證");
            }
            return new ServerIdentity(keys);
        } catch (IOException | GeneralSecurityException e) {
            throw new IOException("無法讀取伺服器憑證 " + file + "。刪除它會產生新的憑證，但所有人都要重新核對識別碼", e);
        }
    }

    /** 用 Java 附帶的 keytool 產生，不必另外安裝工具。先寫到暫存檔，中途失敗時不會留下壞掉的憑證。 */
    private static void create(Path file) throws IOException {
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        Path keytool = Path.of(System.getProperty("java.home"), "bin", windows ? "keytool.exe" : "keytool");
        Path temporary = file.resolveSibling(FILE + ".tmp");
        Files.deleteIfExists(temporary);
        Process process = new ProcessBuilder(List.of(keytool.toString(), "-genkeypair", "-alias", ALIAS,
                "-keyalg", "EC", "-groupname", "secp256r1", "-validity", VALID_DAYS, "-dname", "CN=campus-event",
                "-storetype", "PKCS12", "-keystore", temporary.toString(), "-storepass", PASSWORD))
                .redirectErrorStream(true).start();
        process.getOutputStream().close();
        String output = new String(process.getInputStream().readAllBytes(), Charset.defaultCharset());
        try {
            if (!process.waitFor(KEYTOOL_SECONDS, TimeUnit.SECONDS) || process.exitValue() != 0) {
                process.destroy();
                throw new IOException("無法產生伺服器憑證：" + output.strip());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("產生伺服器憑證時被中斷", e);
        }
        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
    }

    SSLContext createContext() throws IOException {
        try {
            KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(keys, PASSWORD.toCharArray());
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(factory.getKeyManagers(), null, null);
            return context;
        } catch (GeneralSecurityException e) {
            throw new IOException("無法使用伺服器憑證", e);
        }
    }

    String fingerprint() throws IOException {
        try {
            return Protocol.fingerprint(keys.getCertificate(ALIAS).getEncoded());
        } catch (GeneralSecurityException e) {
            throw new IOException("無法讀取伺服器憑證", e);
        }
    }
}
