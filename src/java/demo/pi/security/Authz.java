package demo.pi.security;

import demo.pi.core.Ctx;
import demo.pi.core.PiException;
import demo.pi.db.Tx;

/**
 * The trusted-boundary permission check. Every service method calls
 * Authz.require(tx, ctx, permission) before it reads or changes anything.
 * The permission comes from role_permission, not from the page; the JSF
 * "rendered" attributes only hide menu items and are not security.
 */
public final class Authz {
    private Authz() {
    }

    public static boolean has(Tx tx, Ctx ctx, String permission) {
        long n = tx.queryLong(
                "SELECT COUNT(*) FROM role_permission rp, app_user u "
                + "WHERE u.username = ? AND u.active_flag = 'Y' AND u.role_code = ? "
                + "AND rp.role_code = u.role_code AND rp.permission_code = ?",
                new Object[] {ctx.getUser(), ctx.getRole(), permission});
        return n > 0;
    }

    /** Throws DENIED (after writing a DENIED audit row on its own transaction) when missing. */
    public static void require(Tx tx, Ctx ctx, String permission) {
        if (!has(tx, ctx, permission)) {
            DeniedRecorder.record(ctx, permission);
            throw PiException.denied("You do not have permission to do that (" + permission + ").");
        }
    }
}
