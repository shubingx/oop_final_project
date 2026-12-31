package campus.official;

/**
 * 學生在學校官網的一筆報名。
 *
 * @param result 學校顯示的結果，例如「錄取」；學生自己回報、還沒向學校讀取時是空字串
 */
public record OfficialRegistration(OfficialActivity activity, String result) {

    /** 是否從學校的報名清單讀到。 */
    public boolean isVerified() {
        return !result.isEmpty();
    }
}
