package campus.model;

/** 切換主畫面的方法。模型只認識這個介面，不必依賴 JavaFX。 */
public interface Navigator {

    void showStudentHome(Student student);

    void showOrganizerHome(Organizer organizer);

    void showAdminHome(Admin admin);

    void showLogin();
}
