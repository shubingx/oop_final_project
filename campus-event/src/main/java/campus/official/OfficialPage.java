package campus.official;

import java.time.Instant;
import java.util.List;

/**
 * 一次讀取的結果。
 *
 * @param fetchedAt 內容從學校網站取得的時間
 * @param outdated  這次更新失敗，內容是上次留下的
 */
public record OfficialPage<T>(List<T> items, Instant fetchedAt, boolean outdated) {
}
