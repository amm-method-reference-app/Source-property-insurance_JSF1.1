package demo.pi.security;

import java.util.Date;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Config;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.service.Audit;

/**
 * Sign-in, password change and administrator password reset.
 *
 * Rules:
 * - An unknown user name, a wrong password and an inactive user all produce the same
 *   SESSION message, so the screen does not reveal which one it was. (A locked account
 *   does say LOCKED, as the contract requires; the attempt that causes the lock still
 *   answers with the ordinary SESSION message.)
 * - Failed-login counting, the lock and the FAILED audit row are committed first and
 *   the exception is thrown after the commit, so they survive the failed login.
 * - The password is checked against the per-user salt and iteration count stored in
 *   app_user (PasswordHasher.verify). The stored hash and the password are never
 *   written to the audit trail or the log.
 * - An unknown or inactive user still costs one hash computation, so response time
 *   does not separate those cases from a wrong password.
 */
public final class AuthService {
    private static final String BAD_LOGIN = "The user name or password is not correct.";
    private static final String BAD_SESSION = "Your session is no longer valid. Please sign in again.";
    /** A fixed salt used only for the dummy hash of an unknown or inactive user. It protects nothing. */
    private static final String DUMMY_SALT = "00000000000000000000000000000000";
    private static final String USER_SQL =
            "SELECT user_id, username, role_code, salt_hex, pw_hash_hex, pw_iterations, active_flag, "
            + "failed_count, locked_until FROM app_user WHERE username = ? FOR UPDATE";

    private AuthService() {
    }

    /**
     * Signs a user in. Returns the Ctx for the web session or a job. Throws SESSION for an
     * unknown user, a wrong password or an inactive user, and LOCKED while the account is locked.
     */
    public static Ctx login(String username, String password) {
        String name = username == null ? "" : username.trim().toLowerCase();
        String pw = password == null ? "" : password;
        Config cfg = Db.config();
        int threshold = positive(cfg.getInt(Const.CFG_LOCK_THRESHOLD, 5), 5);
        int lockMinutes = positive(cfg.getInt(Const.CFG_LOCK_MINUTES, 15), 15);
        int dummyIterations = iterations();

        PiException failure = null;
        Ctx result = null;
        Tx tx = Db.begin();
        try {
            Date now = Clock.now();
            Map u = null;
            if (name.length() > 0 && name.length() <= 40) {
                u = tx.queryOne(USER_SQL, new Object[] {name});
            }
            if (u == null) {
                dummyWork(pw, dummyIterations);
                Audit.write(tx, null, "LOGIN", "user", null, Const.FAILED, "unknown user name");
                failure = PiException.session(BAD_LOGIN);
            } else {
                String uname = Row.str(u, "username");
                Date lockedUntil = Row.date(u, "locked_until");
                if (lockedUntil != null && lockedUntil.after(now)) {
                    int mins = (int) ((lockedUntil.getTime() - now.getTime() + 59999L) / 60000L);
                    if (mins < 1) {
                        mins = 1;
                    }
                    Audit.write(tx, uname, "LOGIN", "user", uname, Const.FAILED, "account is locked");
                    failure = new PiException(PiException.LOCKED,
                            "The account is locked. Try again in " + mins + " minute(s).");
                } else if (!"Y".equals(Row.str(u, "active_flag"))) {
                    dummyWork(pw, dummyIterations);
                    Audit.write(tx, uname, "LOGIN", "user", uname, Const.FAILED, "inactive user");
                    failure = PiException.session(BAD_LOGIN);
                } else if (passwordMatches(pw, u)) {
                    tx.update("UPDATE app_user SET failed_count = 0, locked_until = NULL WHERE user_id = ?",
                            new Object[] {new Integer(Row.integer(u, "user_id"))});
                    Audit.ok(tx, uname, "LOGIN", "user", uname, "signed in");
                    result = new Ctx(uname, Row.str(u, "role_code"));
                } else {
                    recordFailure(tx, u, now, threshold, lockMinutes, "LOGIN");
                    failure = PiException.session(BAD_LOGIN);
                }
            }
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
        if (failure != null) {
            throw failure;
        }
        return result;
    }

    /**
     * Changes the signed-in user's own password. A wrong current password counts as a failed
     * attempt (and can lock the account) so a hijacked session cannot guess it freely.
     */
    public static void changePassword(Ctx ctx, String oldPassword, String newPassword) {
        if (ctx == null) {
            throw PiException.session(BAD_SESSION);
        }
        String oldPw = oldPassword == null ? "" : oldPassword;
        String newPw = newPassword == null ? "" : newPassword;
        Config cfg = Db.config();
        int threshold = positive(cfg.getInt(Const.CFG_LOCK_THRESHOLD, 5), 5);
        int lockMinutes = positive(cfg.getInt(Const.CFG_LOCK_MINUTES, 15), 15);
        int iterations = iterations();

        PiException failure = null;
        Tx tx = Db.begin();
        try {
            Date now = Clock.now();
            Map u = tx.queryOne(USER_SQL, new Object[] {ctx.getUser()});
            if (u == null || !"Y".equals(Row.str(u, "active_flag"))
                    || !Row.str(u, "role_code").equals(ctx.getRole())) {
                throw PiException.session(BAD_SESSION);
            }
            Date lockedUntil = Row.date(u, "locked_until");
            if (lockedUntil != null && lockedUntil.after(now)) {
                throw new PiException(PiException.LOCKED, "The account is locked. Try again later.");
            }
            String uname = Row.str(u, "username");
            if (!passwordMatches(oldPw, u)) {
                recordFailure(tx, u, now, threshold, lockMinutes, "PASSWORD_CHANGE");
                failure = PiException.session("The current password is not correct.");
            } else {
                PasswordHasher.checkStrength(newPw, uname);
                if (newPw.equals(oldPw)) {
                    throw PiException.validation("The new password must be different from the current one.");
                }
                storePassword(tx, Row.integer(u, "user_id"), newPw, iterations, "N");
                Audit.ok(tx, uname, "PASSWORD_CHANGE", "user", uname, "changed by the user");
            }
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Sets a new password for another user (admin.manage). A new salt is generated, the failed-login
     * count and any lock are cleared, and the user must change the password at the next sign-in.
     */
    public static void resetPassword(Ctx ctx, String username, String newPassword) {
        int iterations = iterations();
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_ADMIN);
            String uname = Validate.username(username);
            Map u = tx.queryOne(USER_SQL, new Object[] {uname});
            if (u == null) {
                throw PiException.notFound("User");
            }
            String newPw = newPassword == null ? "" : newPassword;
            PasswordHasher.checkStrength(newPw, uname);
            storePassword(tx, Row.integer(u, "user_id"), newPw, iterations, "Y");
            Audit.ok(tx, ctx.getUser(), "PASSWORD_RESET", "user", uname, "reset by an administrator");
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------------ helpers

    private static boolean passwordMatches(String pw, Map u) {
        if (pw.length() > PasswordHasher.MAX_LENGTH) {
            return false;
        }
        return PasswordHasher.verify(pw, Row.str(u, "salt_hex"), Row.integer(u, "pw_iterations"),
                Row.str(u, "pw_hash_hex"));
    }

    /** Spends about one hash of time without touching any account. */
    private static void dummyWork(String pw, int iterations) {
        String p = pw.length() > PasswordHasher.MAX_LENGTH ? "x" : pw;
        PasswordHasher.hash(p, DUMMY_SALT, iterations);
    }

    /**
     * Counts a wrong password. At the threshold the account is locked for lockMinutes and the
     * count restarts from zero. Writes the FAILED audit row. The caller commits.
     */
    private static void recordFailure(Tx tx, Map u, Date now, int threshold, int lockMinutes, String action) {
        String uname = Row.str(u, "username");
        Integer id = new Integer(Row.integer(u, "user_id"));
        int count = Row.integer(u, "failed_count") + 1;
        if (count >= threshold) {
            tx.update("UPDATE app_user SET failed_count = 0, locked_until = ? WHERE user_id = ?",
                    new Object[] {Clock.addMinutes(now, lockMinutes), id});
            Audit.write(tx, uname, action, "user", uname, Const.FAILED,
                    "wrong credentials; account locked for " + lockMinutes + " minute(s)");
        } else {
            tx.update("UPDATE app_user SET failed_count = ? WHERE user_id = ?",
                    new Object[] {new Integer(count), id});
            Audit.write(tx, uname, action, "user", uname, Const.FAILED,
                    "wrong credentials (" + count + " of " + threshold + ")");
        }
    }

    private static void storePassword(Tx tx, int userId, String password, int iterations, String mustChange) {
        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(password, salt, iterations);
        tx.update("UPDATE app_user SET salt_hex = ?, pw_hash_hex = ?, pw_iterations = ?, must_change = ?, "
                + "failed_count = 0, locked_until = NULL WHERE user_id = ?",
                new Object[] {salt, hash, new Integer(iterations), mustChange, new Integer(userId)});
    }

    /** The configured iteration count, never below the schema minimum of 1000. */
    private static int iterations() {
        int n = Db.config().getInt(Const.CFG_PW_ITERATIONS, 1000);
        return n < 1000 ? 1000 : n;
    }

    private static int positive(int value, int fallback) {
        return value < 1 ? fallback : value;
    }
}
