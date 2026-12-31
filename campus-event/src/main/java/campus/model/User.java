package campus.model;

/** 系統使用者的共同資料。 */
public abstract class User {

    protected final String id;
    protected final String name;
    private String salt;
    private String passwordHash;
    private boolean disabled;

    /**
     * @param salt         密碼鹽值（Base64）
     * @param passwordHash 密碼雜湊（Base64）；空字串代表尚未設定密碼，無法登入
     * @throws IllegalArgumentException 編號或姓名空白、含逗號或換行
     */
    protected User(String id, String name, String salt, String passwordHash) {
        this.id = TextRules.requireField(id, "編號");
        this.name = TextRules.requireField(name, "姓名");
        this.salt = salt;
        this.passwordHash = passwordHash;
    }

    /** 換成新的密碼雜湊。 */
    public void changePassword(String newSalt, String newHash) {
        salt = newSalt;
        passwordHash = newHash;
    }

    /** 停用後不能登入，其他資料都保留；可以再啟用。 */
    public void setDisabled(boolean disabled) {
        this.disabled = disabled;
    }

    public boolean isDisabled() {
        return disabled;
    }

    /** 開啟這種使用者的首頁，由子類別決定是哪一頁。 */
    public abstract void displayMenu(Navigator navigator);

    /** 存進 users.csv 的角色代號。 */
    public abstract String getRole();

    /** 顯示在畫面上的角色名稱。 */
    public abstract String getRoleName();

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getSalt() {
        return salt;
    }

    public String getPasswordHash() {
        return passwordHash;
    }
}
