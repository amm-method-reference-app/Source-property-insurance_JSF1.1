package demo.pi.security;

import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Log;
import demo.pi.db.Db;
import demo.pi.db.Tx;
import demo.pi.service.Audit;

/**
 * Writes the DENIED audit row on a separate connection, so the record
 * survives the rollback of the caller's transaction.
 */
final class DeniedRecorder {
    private DeniedRecorder() {
    }

    static void record(Ctx ctx, String permission) {
        Tx tx = null;
        try {
            tx = Db.begin();
            Audit.write(tx, ctx.getUser(), "PERMISSION_CHECK", "permission", permission, Const.DENIED,
                    "role " + ctx.getRole());
            tx.commit();
        } catch (RuntimeException e) {
            Log.warn("could not record a denied action");
        } finally {
            if (tx != null) {
                tx.close();
            }
        }
    }
}
