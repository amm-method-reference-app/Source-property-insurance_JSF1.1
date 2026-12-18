package demo.pi.job;

import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Ctx;
import demo.pi.core.Log;
import demo.pi.core.PiException;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.service.PolicyService;

/**
 * Renews BOUND policies whose expiry is within 60 days of asOf (by calendar day) and that have
 * no renewal yet (no policy points back to them through renewed_from_id).
 *
 * Repeatable: PolicyService.renewInTx turns the old policy into RENEWED, so a second run on the
 * same date finds nothing to do.
 *
 * One policy failing does not stop the others: each renewal runs inside a savepoint (a failed SQL
 * statement would otherwise poison the whole PostgreSQL transaction). On failure the savepoint is
 * rolled back, the failure is written to error_log in a separate transaction, and the job continues.
 */
public final class RenewalJob {
    /** Days ahead of asOf in which a BOUND policy is picked up for renewal. */
    public static final int WINDOW_DAYS = 60;
    /** Upper bound of renewals in one run; the rest are picked up by the next run. */
    public static final int MAX_PER_RUN = 5000;

    private RenewalJob() {
    }

    /** Returns the number of policies renewed. */
    public static int run(Tx tx, Ctx ctx, Date asOf) {
        Date today = Clock.startOfDay(asOf);
        Date until = Clock.addDays(today, WINDOW_DAYS + 1);
        List due = tx.query(
                "SELECT p.policy_id, p.policy_no FROM policy p "
                + "WHERE p.status_code = ? AND p.expires_on >= ? AND p.expires_on < ? "
                + "AND NOT EXISTS (SELECT 1 FROM policy r WHERE r.renewed_from_id = p.policy_id) "
                + "ORDER BY p.policy_id",
                new Object[] {"BOUND", today, until}, MAX_PER_RUN);

        int renewed = 0;
        for (Iterator it = due.iterator(); it.hasNext();) {
            Map row = (Map) it.next();
            long policyId = Row.lng(row, "policy_id");
            String policyNo = Row.str(row, "policy_no");
            Savepoint sp = null;
            try {
                sp = tx.connection().setSavepoint();
            } catch (SQLException e) {
                throw new PiException(PiException.DB, "The renewal job could not set a savepoint.", e);
            }
            try {
                PolicyService.renewInTx(tx, ctx, policyId, asOf);
                releaseQuietly(tx, sp);
                renewed++;
            } catch (RuntimeException e) {
                rollbackTo(tx, sp);
                Log.error("renewal of policy " + policyNo + " failed", e);
                JobRunner.logErrorSeparately("job.RENEWAL", "Policy " + policyNo + ": " + JobRunner.describe(e));
            }
        }
        return renewed;
    }

    private static void rollbackTo(Tx tx, Savepoint sp) {
        try {
            tx.connection().rollback(sp);
        } catch (SQLException e) {
            // The transaction cannot be used any more; stop the whole job so it is recorded as FAILED.
            throw new PiException(PiException.DB, "The renewal job could not recover from a failed renewal.", e);
        }
    }

    private static void releaseQuietly(Tx tx, Savepoint sp) {
        try {
            tx.connection().releaseSavepoint(sp);
        } catch (SQLException e) {
            Log.warn("a renewal savepoint could not be released");
        }
    }
}
