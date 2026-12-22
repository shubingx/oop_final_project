package campus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import campus.Fixtures;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class PasswordHasherTest {

    @Test
    void 設計文檔的三個測試帳號密碼都是test1234() throws Exception {
        for (String line : Fixtures.USERS.subList(1, 4)) {
            String[] fields = line.split(",");
            assertTrue(PasswordHasher.verify("test1234", fields[3], fields[4]), fields[0]);
            assertFalse(PasswordHasher.verify("test12345", fields[3], fields[4]), fields[0]);
        }
    }

    @Test
    void 相同密碼搭配不同鹽值會得到不同雜湊() throws Exception {
        String salt = PasswordHasher.newSalt();
        String other = PasswordHasher.newSalt();
        assertEquals(16, Base64.getDecoder().decode(salt).length);
        assertNotEquals(salt, other);
        assertNotEquals(PasswordHasher.hash("密碼", salt), PasswordHasher.hash("密碼", other));
        assertTrue(PasswordHasher.verify("密碼", salt, PasswordHasher.hash("密碼", salt)));
    }
}
