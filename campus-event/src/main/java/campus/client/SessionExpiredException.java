package campus.client;

/** 登入已失效，例如伺服器重新啟動過，或在另一台電腦改了密碼。 */
public final class SessionExpiredException extends ConnectionException {

    private static final long serialVersionUID = 1L;

    public SessionExpiredException(String message) {
        super(message);
    }
}
