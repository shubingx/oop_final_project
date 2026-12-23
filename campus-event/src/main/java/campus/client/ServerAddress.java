package campus.client;

import campus.protocol.Protocol;
import java.net.URI;
import java.net.URISyntaxException;
import java.text.Normalizer;

/** 伺服器的位址，例如 192.168.1.5 或 192.168.1.5:9000。 */
public record ServerAddress(String host, int port) {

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
                return new ServerAddress(uri.getHost(), uri.getPort() < 0 ? Protocol.DEFAULT_PORT : uri.getPort());
            }
        } catch (URISyntaxException e) {
            // 由下面統一提示。
        }
        throw new IllegalArgumentException("位址格式不正確，請照伺服器視窗上的內容輸入，例如 192.168.1.5");
    }

    URI resolve(String path) {
        return URI.create("https://" + host + ":" + port + path);
    }

    /** 使用預設連接埠時省略不寫。 */
    @Override
    public String toString() {
        return port == Protocol.DEFAULT_PORT ? host : host + ":" + port;
    }
}
