package demo.pi.job;

import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Ctx;
import demo.pi.core.Money;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.service.Audit;

/**
 * OPEN and INVESTIGATING claims that have no INDEMNITY reserve get one at 5% of the policy limit
 * (500 basis points, half-up), and a claim_activity note records it. Repeatable: once a claim has
 * an INDEMNITY reserve it is not selected again. The asOf date is not used.
 */
public final class ReserveJob {
    /** Initial reserve as basis points of the policy limit. */
    public static final long RESERVE_BP = 500L;
    /** Upper bound of claims handled in one run; the rest are picked up by the next run. */
    public static final int MAX_PER_RUN = 5000;

    private ReserveJob() {
    }

    /** Returns the number of reserves created. */
    public static int run(Tx tx, Ctx ctx, Date asOf) {
        List claims = tx.query(
                "SELECT c.claim_id, c.claim_no, p.limit_cents FROM claim c, policy p "
                + "WHERE c.policy_id = p.policy_id AND c.status_code IN (?, ?) "
                + "AND NOT EXISTS (SELECT 1 FROM claim_reserve r WHERE r.claim_id = c.claim_id AND r.reserve_type = ?) "
                + "ORDER BY c.claim_id",
                new Object[] {"OPEN", "INVESTIGATING", "INDEMNITY"}, MAX_PER_RUN);

        int created = 0;
        for (Iterator it = claims.iterator(); it.hasNext();) {
            Map row = (Map) it.next();
            Integer claimId = new Integer(Row.integer(row, "claim_id"));
            String claimNo = Row.str(row, "claim_no");
            long amount = Money.mulBp(Row.lng(row, "limit_cents"), RESERVE_BP);
            Date now = Clock.now();

            tx.update("INSERT INTO claim_reserve (reserve_id, claim_id, reserve_type, amount_cents, set_at, set_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_claim_reserve")), claimId, "INDEMNITY",
                        new Long(amount), now, ctx.getUser()});
            tx.update("INSERT INTO claim_activity (activity_id, claim_id, note, created_at, created_by) VALUES (?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_claim_activity")), claimId,
                        "Initial indemnity reserve of " + Money.format(amount) + " set by the reserve job (5% of the policy limit)",
                        now, ctx.getUser()});
            Audit.ok(tx, ctx.getUser(), "RESERVE_INITIAL", "claim", claimId.toString(),
                    claimNo + " indemnity reserve " + Money.format(amount));
            created++;
        }
        return created;
    }
}
