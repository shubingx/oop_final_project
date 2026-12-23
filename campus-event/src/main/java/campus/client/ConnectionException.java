package campus.client;

import java.io.IOException;

/** 連不到伺服器，或伺服器無法完成；訊息可以直接顯示給使用者。 */
public class ConnectionException extends IOException {

    private static final long serialVersionUID = 1L;

    public ConnectionException(String message) {
        super(message);
    }

    public ConnectionException(String message, Throwable cause) {
        super(message, cause);
    }
}
