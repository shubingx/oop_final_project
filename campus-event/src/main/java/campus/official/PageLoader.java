package campus.official;

import java.io.IOException;
import java.net.URI;

/** 取得網頁內容；測試時可以換成假的來源。 */
@FunctionalInterface
public interface PageLoader {
    String load(URI address) throws IOException;
}
