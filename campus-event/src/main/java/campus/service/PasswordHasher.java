package campus.service;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** 用 PBKDF2 雜湊密碼，檔案裡不會出現明文。 */
public final class PasswordHasher {

    private static final int ITERATIONS = 600_000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;

    private PasswordHasher() {
    }

    /** 產生隨機鹽值（Base64）。 */
    public static String newSalt() {
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        return Base64.getEncoder().encodeToString(salt);
    }

    /** 計算密碼雜湊（Base64）。 */
    public static String hash(String password, String salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(),
                Base64.getDecoder().decode(salt), ITERATIONS, KEY_BITS);
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
            return Base64.getEncoder().encodeToString(key);
        } finally {
            spec.clearPassword();
        }
    }

    /** 比對密碼，花費的時間不會透露有幾個位元組相同。 */
    public static boolean verify(String password, String salt, String expected)
            throws GeneralSecurityException {
        return MessageDigest.isEqual(
                Base64.getDecoder().decode(hash(password, salt)),
                Base64.getDecoder().decode(expected));
    }
}
