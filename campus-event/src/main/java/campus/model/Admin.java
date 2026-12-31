package campus.model;

/** 管理者，負責管理帳號，不能報名或主辦活動。 */
public class Admin extends User {

    /** users.csv 的角色代號。 */
    public static final String ROLE = "ADMIN";

    public Admin(String id, String name, String salt, String passwordHash) {
        super(id, name, salt, passwordHash);
    }

    @Override
    public void displayMenu(Navigator navigator) {
        navigator.showAdminHome(this);
    }

    @Override
    public String getRole() {
        return ROLE;
    }

    @Override
    public String getRoleName() {
        return "管理者";
    }
}
