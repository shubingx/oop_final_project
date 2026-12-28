package campus.model;

/** 可以讓學生報名和取消的項目。 */
public interface Registerable {

    /** 嘗試加入學生，並回傳成功或被拒絕的原因。 */
    RegisterResult register(Student student);

    /** 移除學生；沒有報名、已截止或活動已取消時回傳 false。 */
    boolean cancel(Student student);
}
