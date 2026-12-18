package demo.pi.tests;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import demo.pi.core.Clock;
import demo.pi.core.Config;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.PiException;
import demo.pi.db.Db;
import demo.pi.db.Tx;
import demo.pi.security.AuthService;
import demo.pi.security.PasswordHasher;
import demo.pi.seed.SeedService;
import demo.pi.service.AdminService;

/**
 * Security checks against the demo database (TestRunner calls requireDemoDb first).
 * Test users get generated names (prefix sectst) and generated passwords that exist only in memory;
 * every one of them is deleted in the finally block. The only literal password-like value is the
 * RFC 6070 test input "password", which is a published vector and not a credential.
 */
public final class SecurityTest {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String NAME_PREFIX = "sectst";
    private static final String VALIDATION = PiException.VALIDATION;
    private static final String SESSION = PiException.SESSION;
    private static final String LOCKED = PiException.LOCKED;
    private static final String DENIED = PiException.DENIED;
    private static final String CONFLICT = PiException.CONFLICT;
    private static final String STATE = PiException.STATE;

    private SecurityTest() {
    }

    /** A test account: its name and its in-memory password. */
    private static final class Acct {
        final String name;
        final String password;

        Acct(String name, String password) {
            this.name = name;
            this.password = password;
        }
    }

    public static void run(TestBase t) throws Exception {
        t.requireDemoDb();
        List created = new ArrayList();
        try {
            pbkdf2Vectors(t);
            hashRoundTrip(t);
            strength(t);
            seedRefusal(t);
            signIn(t, created);
            lockout(t, created);
            inactive(t, created);
            authorizationDenial(t, created);
            createUserDuplicate(t, created);
            lastAdmin(t, created);
        } finally {
            cleanup(created);
        }
    }

    // ------------------------------------------------------------------ hashing

    private static void pbkdf2Vectors(TestBase t) {
        t.begin("SecurityTest PBKDF2 RFC 6070 vectors");
        t.same("0c60c80f961f0e71f3a9b524af6012062fe037a6", PasswordHasher.pbkdf2Hex("password", "salt", 1, 20),
                "1 iteration");
        t.same("ea6c014dc72d6f8ccd1ed92ace1d41f0d8de8957", PasswordHasher.pbkdf2Hex("password", "salt", 2, 20),
                "2 iterations");
        t.same("4b007901b765489abead49d926f721d065a429c1", PasswordHasher.pbkdf2Hex("password", "salt", 4096, 20),
                "4096 iterations");
    }

    private static void hashRoundTrip(TestBase t) {
        t.begin("SecurityTest hash and verify");
        String pw = newPassword();
        String salt = PasswordHasher.newSalt();
        t.sameNum(32L, salt.length(), "salt is 16 random bytes as 32 hex characters");
        String hash = PasswordHasher.hash(pw, salt, 1000);
        t.sameNum(40L, hash.length(), "hash is 20 bytes as 40 hex characters");
        t.ok(PasswordHasher.verify(pw, salt, 1000, hash), "the right password verifies");
        t.ok(!PasswordHasher.verify(pw + "9", salt, 1000, hash), "a wrong password does not verify");
        t.ok(!PasswordHasher.verify(pw, PasswordHasher.newSalt(), 1000, hash), "another salt does not verify");
    }

    // ------------------------------------------------------------------ password strength

    private static void strength(TestBase t) {
        t.begin("SecurityTest password strength");
        final String userName = "sectstcase";
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                PasswordHasher.checkStrength(repeat("a", 8) + "1", null);
            }
        }, "nine characters is refused (minimum is ten)");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                PasswordHasher.checkStrength(repeat("a", 12), null);
            }
        }, "letters only is refused");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                PasswordHasher.checkStrength(repeat("1", 12), null);
            }
        }, "digits only is refused");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                PasswordHasher.checkStrength(userName.toUpperCase() + "1234", userName);
            }
        }, "a password containing the user name is refused, ignoring case");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                PasswordHasher.checkStrength(repeat("a1", 51), null);
            }
        }, "102 characters is refused (maximum is 100)");
        t.ok(accepts(repeat("a", 9) + "1", null), "exactly ten characters with a letter and a digit is accepted");
        t.ok(accepts(newPassword(), "zzother"), "a generated password is accepted");
    }

    // ------------------------------------------------------------------ seed guard

    private static void seedRefusal(TestBase t) {
        t.begin("SecurityTest seed refusal");
        // The seed checks the password before it touches the database, so these calls write nothing.
        // The configuration is swapped for a copy holding only the bad value, then restored.
        final Config original = Db.config();
        try {
            Properties empty = new Properties();
            empty.setProperty("seed.demoPassword", "");
            Db.init(Config.fromProperties(empty));
            t.expectCode(VALIDATION, new TestBase.Action() {
                public void run() {
                    SeedService.load(SeedService.LOAD_PHRASE);
                }
            }, "load refuses an empty seed.demoPassword");

            Properties short1 = new Properties();
            short1.setProperty("seed.demoPassword", repeat("a", 5) + "1");
            Db.init(Config.fromProperties(short1));
            t.expectCode(VALIDATION, new TestBase.Action() {
                public void run() {
                    SeedService.load(SeedService.LOAD_PHRASE);
                }
            }, "load refuses a seed.demoPassword shorter than ten characters");
        } finally {
            Db.init(original);
        }
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                SeedService.load("load it");
            }
        }, "load refuses a wrong confirmation phrase");
        t.expectCode(VALIDATION, new TestBase.Action() {
            public void run() {
                SeedService.reset("delete it");
            }
        }, "reset refuses a wrong confirmation phrase");
    }

    // ------------------------------------------------------------------ sign-in

    private static void signIn(TestBase t, List created) {
        t.begin("SecurityTest sign-in");
        final Acct ro = addUser(created, "ReadOnly", true);
        final String unknown = freeName();
        final String wrong = ro.password + "9";

        Ctx c = loginOrNull(ro.name, ro.password);
        t.ok(c != null, "correct password signs in");
        if (c != null) {
            t.same(ro.name, c.getUser(), "the Ctx carries the user name");
            t.same("ReadOnly", c.getRole(), "the Ctx carries the role");
        }
        expectLogin(t, SESSION, ro.name, wrong, "wrong password is SESSION");
        expectLogin(t, SESSION, unknown, ro.password, "unknown user is SESSION");

        String wrongMsg = loginFailure(ro.name, wrong);
        String unknownMsg = loginFailure(unknown, ro.password);
        t.same(wrongMsg, unknownMsg, "wrong password and unknown user give the same message");
    }

    // ------------------------------------------------------------------ lockout and unlock

    private static void lockout(TestBase t, List created) {
        t.begin("SecurityTest lockout and unlock");
        final Acct locked = addUser(created, "ReadOnly", true);
        final String wrong = locked.password + "9";
        final Acct admin = addUser(created, "Admin", true);
        final Ctx adminCtx = signInAs(admin);
        int threshold = Math.max(1, Db.config().getInt(Const.CFG_LOCK_THRESHOLD, 5));

        for (int i = 1; i < threshold; i++) {
            expectLogin(t, SESSION, locked.name, wrong, "wrong password attempt " + i + " is SESSION");
        }
        // the failures before the threshold are committed even though each login throws
        t.sameNum(threshold - 1, failedCount(locked.name), "failed count survives the failed logins");

        expectLogin(t, SESSION, locked.name, wrong, "the attempt that reaches the threshold is SESSION");
        t.ok(lockedUntil(locked.name) != null, "the account is locked after the threshold");
        expectLogin(t, LOCKED, locked.name, locked.password, "the right password is refused while locked");

        runOk(t, new TestBase.Action() {
            public void run() {
                AdminService.unlock(adminCtx, locked.name);
            }
        }, "an administrator can unlock the account");
        t.ok(lockedUntil(locked.name) == null, "unlock clears locked_until");
        t.sameNum(0L, failedCount(locked.name), "unlock clears the failed count");
        t.ok(loginOrNull(locked.name, locked.password) != null, "the right password signs in after unlock");
    }

    // ------------------------------------------------------------------ inactive user

    private static void inactive(TestBase t, List created) {
        t.begin("SecurityTest inactive user");
        final Acct off = addUser(created, "Billing", false);
        expectLogin(t, SESSION, off.name, off.password, "inactive user with the right password is SESSION");
        t.same(loginFailure(off.name, off.password), loginFailure(off.name, off.password + "9"),
                "inactive and wrong-password give the same message");
    }

    // ------------------------------------------------------------------ authorization

    private static void authorizationDenial(TestBase t, List created) {
        t.begin("SecurityTest authorization denial");
        final Acct ro = addUser(created, "ReadOnly", true);
        final Ctx roCtx = signInAs(ro);
        long before = auditCount(ro.name, "PERMISSION_CHECK", "DENIED");
        t.expectCode(DENIED, new TestBase.Action() {
            public void run() {
                AdminService.listUsers(roCtx);
            }
        }, "a ReadOnly user cannot list users");
        long after = auditCount(ro.name, "PERMISSION_CHECK", "DENIED");
        t.ok(after > before, "the denial writes a DENIED audit row (before " + before + ", after " + after + ")");
    }

    // ------------------------------------------------------------------ user creation

    private static void createUserDuplicate(TestBase t, List created) {
        t.begin("SecurityTest createUser duplicate");
        final Acct admin = addUser(created, "Admin", true);
        final Ctx adminCtx = signInAs(admin);
        final String name = freeName();
        final Map in = new HashMap();
        in.put("username", name);
        in.put("full_name", "Security Test");
        in.put("role_code", "ReadOnly");
        in.put("password", newPassword());
        long id = AdminService.createUser(adminCtx, in);
        created.add(name);
        t.ok(id > 0L, "the first create succeeds");
        t.expectCode(CONFLICT, new TestBase.Action() {
            public void run() {
                AdminService.createUser(adminCtx, in);
            }
        }, "a second user with the same name is CONFLICT");
    }

    // ------------------------------------------------------------------ last active Admin

    private static void lastAdmin(TestBase t, List created) {
        t.begin("SecurityTest last active Admin");
        final Acct a1 = addUser(created, "Admin", true);
        final Acct a2 = addUser(created, "Admin", true);
        final Ctx ctxA1 = signInAs(a1);
        final Ctx ctxA2 = signInAs(a2);

        runOk(t, new TestBase.Action() {
            public void run() {
                AdminService.setActive(ctxA2, a1.name, false);
            }
        }, "an Admin can deactivate another Admin when one more active Admin remains");
        t.same("N", activeFlag(a1.name), "the deactivated Admin shows inactive");
        runOk(t, new TestBase.Action() {
            public void run() {
                AdminService.setActive(ctxA2, a1.name, true);
            }
        }, "the Admin is reactivated");
        t.same("Y", activeFlag(a1.name), "the reactivated Admin shows active");

        // Make a1 the only active Admin: deactivate every other active Admin, then restore them.
        List others = activeAdminsExcept(a1.name);
        try {
            for (int i = 0; i < others.size(); i++) {
                setActiveFlag((String) others.get(i), "N");
            }
            t.expectCode(STATE, new TestBase.Action() {
                public void run() {
                    AdminService.setActive(ctxA1, a1.name, false);
                }
            }, "the last active Admin cannot be deactivated");
            t.same("Y", activeFlag(a1.name), "the refused deactivation leaves the Admin active");
        } finally {
            for (int i = 0; i < others.size(); i++) {
                setActiveFlag((String) others.get(i), "Y");
            }
        }
    }

    // ------------------------------------------------------------------ helpers: accounts

    /** Inserts an account directly (the test needs a known password, which the admin screen never shows). */
    private static Acct addUser(List created, String role, boolean active) {
        String name = freeName();
        String pw = newPassword();
        String salt = PasswordHasher.newSalt();
        int iterations = iterations();
        String hash = PasswordHasher.hash(pw, salt, iterations);
        Tx tx = Db.begin();
        try {
            int id = tx.nextId("seq_app_user");
            tx.update("INSERT INTO app_user (user_id, username, full_name, role_code, salt_hex, pw_hash_hex, "
                    + "pw_iterations, active_flag, failed_count, must_change, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(id), name, "Security test account", role, salt, hash,
                        new Integer(iterations), active ? "Y" : "N", new Integer(0), "N", Clock.now()});
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
        created.add(name);
        return new Acct(name, pw);
    }

    private static Ctx signInAs(Acct a) {
        return AuthService.login(a.name, a.password);
    }

    private static Ctx loginOrNull(String name, String pw) {
        try {
            return AuthService.login(name, pw);
        } catch (PiException e) {
            return null;
        }
    }

    /** The code and message of a failed login, or "none" when it succeeds. */
    private static String loginFailure(String name, String pw) {
        try {
            AuthService.login(name, pw);
            return "none";
        } catch (PiException e) {
            return e.getCode() + "|" + e.getMessage();
        }
    }

    private static void expectLogin(TestBase t, String code, final String name, final String pw, String label) {
        t.expectCode(code, new TestBase.Action() {
            public void run() {
                AuthService.login(name, pw);
            }
        }, label);
    }

    private static void runOk(TestBase t, TestBase.Action action, String label) {
        try {
            action.run();
            t.ok(true, label);
        } catch (Exception e) {
            t.ok(false, label + " (" + e + ")");
        }
    }

    private static String freeName() {
        for (int i = 0; i < 20; i++) {
            String n = NAME_PREFIX + (1000000000 + RANDOM.nextInt(1000000000));
            if (count("SELECT COUNT(*) FROM app_user WHERE username = ?", new Object[] {n}) == 0L) {
                return n;
            }
        }
        throw new IllegalStateException("no free test user name");
    }

    /** A generated 12-character password with letters and digits. It exists only in memory. */
    private static String newPassword() {
        String letters = "abcdefghjkmnpqrstuvwxyz";
        String digits = "23456789";
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < 8; i++) {
            sb.append(letters.charAt(RANDOM.nextInt(letters.length())));
        }
        for (int i = 0; i < 4; i++) {
            sb.append(digits.charAt(RANDOM.nextInt(digits.length())));
        }
        return sb.toString();
    }

    private static boolean accepts(String pw, String userName) {
        try {
            PasswordHasher.checkStrength(pw, userName);
            return true;
        } catch (PiException e) {
            return false;
        }
    }

    private static String repeat(String s, int n) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < n; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    private static int iterations() {
        int n = Db.config().getInt(Const.CFG_PW_ITERATIONS, 1000);
        return n < 1000 ? 1000 : n;
    }

    // ------------------------------------------------------------------ helpers: database

    private static long count(String sql, Object[] params) {
        Tx tx = Db.begin();
        try {
            long n = tx.queryLong(sql, params);
            tx.commit();
            return n;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    private static Map userRow(String name) {
        Tx tx = Db.begin();
        try {
            Map m = tx.queryOne("SELECT failed_count, locked_until, active_flag FROM app_user WHERE username = ?",
                    new Object[] {name});
            tx.commit();
            return m;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    private static int failedCount(String name) {
        Map m = userRow(name);
        return m == null ? -1 : ((Number) m.get("failed_count")).intValue();
    }

    private static Object lockedUntil(String name) {
        Map m = userRow(name);
        return m == null ? null : m.get("locked_until");
    }

    private static String activeFlag(String name) {
        Map m = userRow(name);
        return m == null ? "" : (String) m.get("active_flag");
    }

    private static long auditCount(String user, String action, String outcome) {
        return count("SELECT COUNT(*) FROM audit_log WHERE user_name = ? AND action_code = ? AND outcome = ?",
                new Object[] {user, action, outcome});
    }

    private static List activeAdminsExcept(String name) {
        Tx tx = Db.begin();
        try {
            List rows = tx.query("SELECT username FROM app_user WHERE role_code = ? AND active_flag = ? AND username <> ?",
                    new Object[] {"Admin", "Y", name});
            tx.commit();
            List names = new ArrayList();
            for (int i = 0; i < rows.size(); i++) {
                names.add(((Map) rows.get(i)).get("username"));
            }
            return names;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    private static void setActiveFlag(String name, String flag) {
        Tx tx = Db.begin();
        try {
            tx.update("UPDATE app_user SET active_flag = ? WHERE username = ?", new Object[] {flag, name});
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    private static void cleanup(List created) {
        for (int i = 0; i < created.size(); i++) {
            Tx tx = Db.begin();
            try {
                tx.update("DELETE FROM app_user WHERE username = ?", new Object[] {created.get(i)});
                tx.commit();
            } catch (RuntimeException e) {
                tx.rollback();
                throw e;
            } finally {
                tx.close();
            }
        }
        created.clear();
    }
}
