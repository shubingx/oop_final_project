package campus.server;

import campus.model.User;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** 已登入的連線：隨機的登入憑證對應到使用者。只存在記憶體，伺服器重新啟動後要重新登入。 */
final class Sessions {

    static final long IDLE_NANOS = Duration.ofMinutes(30).toNanos();
    private static final int TOKEN_BYTES = 32;

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Session> sessions = new HashMap<>();
    private final LongSupplier nanoTime;

    private static final class Session {
        private final User user;
        private long lastUsed;

        private Session(User user, long lastUsed) {
            this.user = user;
            this.lastUsed = lastUsed;
        }
    }

    /** @param nanoTime 測試時可以換掉時鐘 */
    Sessions(LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
    }

    synchronized String open(User user) {
        sessions.values().removeIf(this::isExpired);
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(token, new Session(user, nanoTime.getAsLong()));
        return token;
    }

    /** 找出憑證的使用者，並重新計算期限；沒有登入或已過期時是 null。 */
    synchronized User find(String token) {
        Session session = sessions.get(token);
        if (session == null) {
            return null;
        }
        if (isExpired(session)) {
            sessions.remove(token);
            return null;
        }
        session.lastUsed = nanoTime.getAsLong();
        return session.user;
    }

    synchronized void close(String token) {
        sessions.remove(token);
    }

    /** 改密碼後，讓同一帳號的其他連線失效。 */
    synchronized void closeOthers(User user, String token) {
        sessions.entrySet().removeIf(entry -> entry.getValue().user == user && !entry.getKey().equals(token));
    }

    private boolean isExpired(Session session) {
        return nanoTime.getAsLong() - session.lastUsed >= IDLE_NANOS;
    }
}
