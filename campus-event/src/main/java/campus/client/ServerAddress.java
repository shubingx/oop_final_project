package campus.client;

import campus.protocol.Protocol;
import java.net.URI;
import java.net.URISyntaxException;
import java.text.Normalizer;

/**
 * 伺服器的位址，例如 192.168.1.5、192.168.1.5:9000，或公開網址 example.trycloudflare.com。
 * 公開網址沒寫連接埠時用 443，其他用 8443。
 */
public record ServerAddress(String host, int port) {

    private static final int HTTPS_PORT = 443;

    /** @throws IllegalArgumentException 不是正確的位址 */
    public static ServerAddress parse(String text) {
        String address = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC).strip()
                .replaceFirst("(?i)^https://", "").replaceFirst("/$", "");
        if (address.isEmpty()) {
            throw new IllegalArgumentException("請輸入伺服器位址");
        }
        try {
            URI uri = new URI("https://" + address);
            if (uri.getHost() != null && uri.getPort() != 0 && uri.getPort() <= 65_535
                    && uri.toString().equals("https://" + uri.getRawAuthority()) && uri.getUserInfo() == null) {
                return new ServerAddress(uri.getHost(), uri.getPort() < 0 ? defaultPort(uri.getHost()) : uri.getPort());
            }
        } catch (URISyntaxException e) {
            // 由下面統一提示。
        }
        throw new IllegalArgumentException("位址格式不正確，請照伺服器視窗上的內容輸入，例如 192.168.1.5");
    }

    private static int defaultPort(String host) {
        return isDomain(host) ? HTTPS_PORT : Protocol.DEFAULT_PORT;
    }

    /** 像 example.com 的網域名稱；IP、電腦名稱和區域網路的 .local 都不算。 */
    private static boolean isDomain(String host) {
        String last = host.substring(host.lastIndexOf('.') + 1);
        return host.contains(".") && !host.startsWith("[") && !last.matches("\\d+") && !last.equalsIgnoreCase("local");
    }

    /** 是不是公開網址。這種位址必須有正式憑證，不能用識別碼代替。 */
    boolean isPublic() {
        return port == HTTPS_PORT && isDomain(host);
    }

    URI resolve(String path) {
        return URI.create("https://" + host + ":" + port + path);
    }

    /** 使用預設連接埠時省略不寫。 */
    @Override
    public String toString() {
        return port == defaultPort(host) ? host : host + ":" + port;
    }
}
