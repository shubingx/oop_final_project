package campus.protocol;

import campus.model.Event;
import campus.service.LoginResult;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.List;

/** 伺服器和桌面程式之間傳送的內容（JSON）。兩邊共用這份定義，才不會各寫各的。 */
public final class Protocol {

    public static final String APPLICATION = "campus-event";
    /** 內容格式不相容時加一，讓舊版程式提示要更新。 */
    public static final int VERSION = 1;
    public static final int DEFAULT_PORT = 8443;
    /** 識別碼取憑證雜湊的前 80 位元，人能核對，也難以偽造。 */
    private static final int CODE_DIGITS = 20;
    private static final int CODE_GROUP = 4;

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(LocalDateTime.class, new TimeAdapter().nullSafe()).create();

    private Protocol() {
    }

    public record ServerInfo(String application, int version) {
    }

    public record Credentials(String id, String password) {
    }

    /** 沒有成功時，只有 result 有內容。 */
    public record LoginReply(LoginResult result, String token, Snapshot snapshot) {
    }

    public record NewStudent(String id, String name, String password, String confirmation) {
    }

    public record PasswordChange(String current, String password, String confirmation) {
    }

    /** 主辦者填寫的活動內容。 */
    public record EventDetails(String title, String location, String description,
                               LocalDateTime startTime, LocalDateTime endTime, int capacity) {

        public static EventDetails of(Event event) {
            return new EventDetails(event.getTitle(), event.getLocation(), event.getDescription(),
                    event.getStartTime(), event.getEndTime(), event.getCapacity());
        }
    }

    /** @param before 編輯前看到的內容，伺服器用來發現活動已經在別處改過 */
    public record EventEdit(EventDetails before, EventDetails after) {
    }

    public record SeenNotices(List<String> messages) {
    }

    public record Person(String id, String name) {
    }

    /**
     * 某位使用者看得到的一個活動。
     *
     * @param participants 報名名單；只有這個活動的主辦者收得到，其他人是 null
     */
    public record EventView(String id, EventDetails details, boolean cancelled, String organizerName,
                            boolean mine, boolean registered, int participantCount, List<Person> participants) {
    }

    /** 某位使用者看得到的所有資料。 */
    public record Snapshot(long revision, String role, Person user, List<EventView> events, List<String> notices) {
    }

    /** 操作的結果，以及操作後的最新資料。 */
    public record Reply(String value, Snapshot snapshot) {
    }

    public record Failure(String message) {
    }

    public static String toJson(Object value) {
        return GSON.toJson(value);
    }

    /** @throws IllegalArgumentException 內容不是正確的格式 */
    public static <T> T fromJson(String json, Class<T> type) {
        try {
            T value = GSON.fromJson(json, type);
            if (value == null) {
                throw new IllegalArgumentException("沒有內容");
            }
            return value;
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("內容格式錯誤", e);
        }
    }

    /** 憑證的完整識別碼（SHA-256，十六進位大寫）。 */
    public static String fingerprint(byte[] certificate) {
        try {
            return HexFormat.of().withUpperCase()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(certificate));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("這個 Java 環境不支援 SHA-256", e);
        }
    }

    /** 給人核對的短識別碼，例如 1A2B-3C4D-5E6F-7A8B-9C0D。 */
    public static String shortCode(String fingerprint) {
        return fingerprint.substring(0, CODE_DIGITS).replaceAll("(.{" + CODE_GROUP + "})(?=.)", "$1-");
    }

    private static final class TimeAdapter extends TypeAdapter<LocalDateTime> {
        @Override
        public void write(JsonWriter out, LocalDateTime value) throws IOException {
            out.value(value.toString());
        }

        @Override
        public LocalDateTime read(JsonReader in) throws IOException {
            try {
                return LocalDateTime.parse(in.nextString());
            } catch (DateTimeParseException e) {
                throw new JsonParseException("時間格式錯誤", e);
            }
        }
    }
}
