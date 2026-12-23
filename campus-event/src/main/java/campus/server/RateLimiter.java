package campus.server;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** 限制同一個來源在一段時間內的次數。 */
final class RateLimiter {

    static final long WINDOW_NANOS = Duration.ofMinutes(10).toNanos();
    private static final int MAX_SOURCES = 10_000;
    private static final int IPV6_NETWORK_BYTES = 8;

    private final int limit;
    private final LongSupplier nanoTime;
    private final Map<String, Window> windows = new HashMap<>();

    private static final class Window {
        private final long start;
        private int count;

        private Window(long start) {
            this.start = start;
        }
    }

    RateLimiter(int limit, LongSupplier nanoTime) {
        this.limit = limit;
        this.nanoTime = nanoTime;
    }

    /** 計入一次；超過上限時回傳 false。 */
    synchronized boolean tryUse(InetAddress source) {
        if (windows.size() >= MAX_SOURCES) {
            windows.values().removeIf(this::isOver);
        }
        String key = keyOf(source);
        Window window = windows.get(key);
        if (window == null || isOver(window)) {
            window = new Window(nanoTime.getAsLong());
            windows.put(key, window);
        }
        if (window.count >= limit) {
            return false;
        }
        window.count++;
        return true;
    }

    /** 退回一次，例如登入成功時不算進失敗次數。 */
    synchronized void giveBack(InetAddress source) {
        Window window = windows.get(keyOf(source));
        if (window != null && window.count > 0) {
            window.count--;
        }
    }

    private boolean isOver(Window window) {
        return nanoTime.getAsLong() - window.start >= WINDOW_NANOS;
    }

    /** 一個 IPv6 使用者可以隨意換後半段位址，所以只看前半段。 */
    private static String keyOf(InetAddress source) {
        return source instanceof Inet6Address
                ? Arrays.toString(Arrays.copyOf(source.getAddress(), IPV6_NETWORK_BYTES)) : source.getHostAddress();
    }
}
