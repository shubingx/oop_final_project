package campus.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 記住上次使用單機或哪一台伺服器。不會存帳號或密碼。
 *
 * @param online      是否連線到伺服器
 * @param address     最近使用的伺服器；從來沒有連線過時是空字串
 * @param fingerprint 核對過的識別碼，或公開網址的 PUBLIC
 */
public record ConnectionSettings(boolean online, String address, String fingerprint) {

    public static final ConnectionSettings LOCAL = new ConnectionSettings(false, "", "");
    private static final String FILE = "connection.properties";

    /** 沒有設定檔或內容損壞時使用單機，之後可以在登入畫面重新選擇。 */
    public static ConnectionSettings load(Path directory) throws IOException {
        Path file = directory.resolve(FILE);
        if (Files.notExists(file)) {
            return LOCAL;
        }
        Properties values = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            String address = values.getProperty("address", "");
            String fingerprint = values.getProperty("fingerprint", "");
            if (!fingerprint.equals(ServerConnection.PUBLIC_CERTIFICATE) && !fingerprint.matches("[0-9A-F]{64}")) {
                return LOCAL;
            }
            return new ConnectionSettings("online".equals(values.getProperty("mode")),
                    ServerAddress.parse(address).toString(), fingerprint);
        } catch (IllegalArgumentException | CharacterCodingException e) {
            return LOCAL;
        }
    }

    public void save(Path directory) throws IOException {
        Properties values = new Properties();
        values.setProperty("mode", online ? "online" : "local");
        values.setProperty("address", address);
        values.setProperty("fingerprint", fingerprint);
        Files.createDirectories(directory);
        try (Writer writer = Files.newBufferedWriter(directory.resolve(FILE), StandardCharsets.UTF_8)) {
            values.store(writer, null);
        }
    }
}
