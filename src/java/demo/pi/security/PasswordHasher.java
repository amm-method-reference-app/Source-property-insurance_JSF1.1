package demo.pi.security;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import demo.pi.core.Hex;
import demo.pi.core.PiException;

/**
 * Password storage: PBKDF2 with HMAC-SHA1 (RFC 2898), a random 16-byte salt per
 * user, 20-byte output, iteration count stored per user. Written against the
 * JCE Mac class because JDK 1.4 and 5 have no built-in PBKDF2 factory.
 * Verification recomputes with the stored salt and iterations.
 *
 * Limits: SHA-1 is weak by today's standards, and the iteration default is
 * era-sized. Both are disclosed in docs/STATUS.md.
 */
public final class PasswordHasher {
    public static final int MIN_LENGTH = 10;
    public static final int MAX_LENGTH = 100;
    private static final int OUT_BYTES = 20;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {
    }

    public static String newSalt() {
        byte[] b = new byte[16];
        synchronized (RANDOM) {
            RANDOM.nextBytes(b);
        }
        return Hex.toHex(b);
    }

    public static String hash(String password, String saltHex, int iterations) {
        return Hex.toHex(pbkdf2(password.getBytes(utf8()), Hex.fromHex(saltHex), iterations, OUT_BYTES));
    }

    public static boolean verify(String password, String saltHex, int iterations, String expectedHex) {
        String actual = hash(password, saltHex, iterations);
        return constantTimeEquals(actual, expectedHex);
    }

    /** Throws VALIDATION if the password is not acceptable. */
    public static void checkStrength(String password, String username) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw PiException.validation("The password must be at least " + MIN_LENGTH + " characters.");
        }
        if (password.length() > MAX_LENGTH) {
            throw PiException.validation("The password must be at most " + MAX_LENGTH + " characters.");
        }
        boolean letter = false;
        boolean digit = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isLetter(c)) {
                letter = true;
            }
            if (Character.isDigit(c)) {
                digit = true;
            }
        }
        if (!letter || !digit) {
            throw PiException.validation("The password must contain at least one letter and one digit.");
        }
        if (username != null && password.toLowerCase().indexOf(username.toLowerCase()) >= 0) {
            throw PiException.validation("The password must not contain the user name.");
        }
    }

    /** PBKDF2-HMAC-SHA1 per RFC 2898 section 5.2. */
    static byte[] pbkdf2(byte[] password, byte[] salt, int iterations, int outLen) {
        if (iterations < 1) {
            throw new IllegalArgumentException("iterations");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(password.length == 0 ? new byte[] {0} : password, "HmacSHA1"));
            int hLen = mac.getMacLength();
            int blocks = (outLen + hLen - 1) / hLen;
            byte[] out = new byte[outLen];
            for (int block = 1; block <= blocks; block++) {
                mac.update(salt);
                mac.update(new byte[] {(byte) (block >>> 24), (byte) (block >>> 16), (byte) (block >>> 8), (byte) block});
                byte[] u = mac.doFinal();
                byte[] t = (byte[]) u.clone();
                for (int i = 1; i < iterations; i++) {
                    u = mac.doFinal(u);
                    for (int j = 0; j < t.length; j++) {
                        t[j] ^= u[j];
                    }
                }
                int offset = (block - 1) * hLen;
                int len = Math.min(hLen, outLen - offset);
                System.arraycopy(t, 0, out, offset, len);
            }
            return out;
        } catch (GeneralSecurityException e) {
            throw new PiException(PiException.DB, "Password hashing is not available on this JVM.", e);
        }
    }

    /** Exposed so a test can check the RFC 6070 vectors. */
    public static String pbkdf2Hex(String password, String salt, int iterations, int outLen) {
        return Hex.toHex(pbkdf2(password.getBytes(utf8()), salt.getBytes(utf8()), iterations, outLen));
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= a.charAt(i) ^ b.charAt(i);
        }
        return diff == 0;
    }

    private static String utf8() {
        return "UTF-8";
    }
}
