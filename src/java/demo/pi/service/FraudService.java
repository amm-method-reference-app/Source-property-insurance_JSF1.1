package demo.pi.service;

import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Ctx;
import demo.pi.core.PiException;
import demo.pi.db.Row;
import demo.pi.db.Tx;

/**
 * Rule-based claim fraud scoring. The rules and points are constants in this class
 * (not data), so a score can always be reproduced by hand from the claim, its policy
 * and its property:
 * <pre>
 *   LOSS_SOON_AFTER_BIND  40  loss_on is 0 to 30 days (calendar days) after the policy effective_on
 *   MULTIPLE_CLAIMS_12M   30  two or more OTHER claims on the same policy with loss_on in the
 *                             12 months up to and including this claim's loss_on
 *   REPEAT_TEXT           25  another claim (any policy) has exactly the same description (after trimming)
 *   HIGH_LIMIT_RATIO      30  policy limit_cents is at least 90% of property tiv_cents
 *                             (tested as limit * 10 >= tiv * 9, no rounding)
 * </pre>
 * Score is the sum of the points of the rules that fire. A score of 50 or more (FLAG_THRESHOLD)
 * sets claim.fraud_status to FLAGGED; a lower score leaves it NONE. The score is stored in
 * claim.fraud_score and one fraud_flag row is written per rule that fired.
 *
 * Re-evaluation (the FRAUD job, or a repeated call) rewrites the flag rows only when the result
 * changed. A claim whose fraud_status is CLEARED or CONFIRMED has been decided by a person, so it
 * is never re-scored or re-flagged: the stored score is returned unchanged. The status change is a
 * guarded UPDATE (... AND fraud_status IN ('NONE','FLAGGED')) so a concurrent review cannot be
 * overwritten.
 */
public final class FraudService {
    public static final int FLAG_THRESHOLD = 50;
    public static final int POINTS_LOSS_SOON_AFTER_BIND = 40;
    public static final int POINTS_MULTIPLE_CLAIMS_12M = 30;
    public static final int POINTS_REPEAT_TEXT = 25;
    public static final int POINTS_HIGH_LIMIT_RATIO = 30;

    private FraudService() {
    }

    /** Scores one claim inside the caller's transaction. No permission check. Returns the score. */
    public static int evaluateInTx(Tx tx, long claimId, String user) {
        return evaluate(tx, claimId, user)[0];
    }

    /**
     * Re-scores every OPEN, INVESTIGATING or APPROVED claim whose fraud_status is NONE or FLAGGED.
     * Returns the number of claims whose score, status or flags changed.
     */
    public static int reviewAllInTx(Tx tx, Ctx ctx) {
        List ids = tx.query("SELECT claim_id FROM claim WHERE status_code IN ('OPEN', 'INVESTIGATING', 'APPROVED') "
                + "AND fraud_status IN ('NONE', 'FLAGGED') ORDER BY claim_id", new Object[0]);
        int changed = 0;
        Iterator it = ids.iterator();
        while (it.hasNext()) {
            Map row = (Map) it.next();
            int[] r = evaluate(tx, Row.lng(row, "claim_id"), ctx.getUser());
            changed += r[1];
        }
        return changed;
    }

    /** Returns {score, changed(0 or 1)}. */
    private static int[] evaluate(Tx tx, long claimId, String user) {
        if (claimId < 1 || claimId > Integer.MAX_VALUE) {
            throw PiException.notFound("Claim");
        }
        Integer cid = new Integer((int) claimId);
        List found = tx.query("SELECT claim_id, claim_no, policy_id, loss_on, description, status_code, fraud_status, "
                + "fraud_score FROM claim WHERE claim_id = ? FOR UPDATE", new Object[] {cid});
        if (found.isEmpty()) {
            throw PiException.notFound("Claim");
        }
        Map c = (Map) found.get(0);
        int oldScore = Row.integer(c, "fraud_score");
        String oldStatus = Row.str(c, "fraud_status");
        if (!"NONE".equals(oldStatus) && !"FLAGGED".equals(oldStatus)) {
            return new int[] {oldScore, 0};
        }
        Date lossOn = Row.date(c, "loss_on");
        Integer policyId = new Integer(Row.integer(c, "policy_id"));

        Map p = tx.queryOne("SELECT p.effective_on, p.limit_cents, pr.tiv_cents FROM policy p, property pr "
                + "WHERE p.policy_id = ? AND pr.property_id = p.property_id", new Object[] {policyId});
        if (p == null) {
            throw PiException.notFound("Policy");
        }
        Date eff = Row.date(p, "effective_on");
        long limit = Row.lng(p, "limit_cents");
        long tiv = Row.lng(p, "tiv_cents");

        List rules = new ArrayList();   // each element: String[] {rule, points, detail}
        int score = 0;

        int days = Clock.daysBetween(eff, lossOn);
        if (days >= 0 && days <= 30) {
            score += POINTS_LOSS_SOON_AFTER_BIND;
            rules.add(new String[] {"LOSS_SOON_AFTER_BIND", Integer.toString(POINTS_LOSS_SOON_AFTER_BIND),
                "Loss " + days + " days after the policy effective date"});
        }

        long others = tx.queryLong("SELECT COUNT(*) FROM claim WHERE policy_id = ? AND claim_id <> ? "
                + "AND loss_on >= ? AND loss_on <= ?",
                new Object[] {policyId, cid, Clock.addMonths(lossOn, -12), lossOn});
        if (others >= 2) {
            score += POINTS_MULTIPLE_CLAIMS_12M;
            rules.add(new String[] {"MULTIPLE_CLAIMS_12M", Integer.toString(POINTS_MULTIPLE_CLAIMS_12M),
                others + " other claims on this policy in the 12 months before the loss"});
        }

        long same = tx.queryLong("SELECT COUNT(*) FROM claim WHERE claim_id <> ? AND description = ?",
                new Object[] {cid, Row.str(c, "description")});
        if (same > 0) {
            score += POINTS_REPEAT_TEXT;
            rules.add(new String[] {"REPEAT_TEXT", Integer.toString(POINTS_REPEAT_TEXT),
                "The same description appears on " + same + " other claim(s)"});
        }

        if (tiv > 0 && limit * 10L >= tiv * 9L) {
            score += POINTS_HIGH_LIMIT_RATIO;
            rules.add(new String[] {"HIGH_LIMIT_RATIO", Integer.toString(POINTS_HIGH_LIMIT_RATIO),
                "Policy limit is at least 90% of the insured value"});
        }

        String newStatus = score >= FLAG_THRESHOLD ? "FLAGGED" : "NONE";

        // Unchanged result: nothing to write.
        List oldFlags = tx.query("SELECT rule_code, points FROM fraud_flag WHERE claim_id = ? ORDER BY flag_id",
                new Object[] {cid});
        if (score == oldScore && newStatus.equals(oldStatus) && sameFlags(oldFlags, rules)) {
            return new int[] {score, 0};
        }

        int rows = tx.update("UPDATE claim SET fraud_score = ?, fraud_status = ? "
                + "WHERE claim_id = ? AND fraud_status IN ('NONE', 'FLAGGED')",
                new Object[] {new Integer(score), newStatus, cid});
        if (rows != 1) {
            // A reviewer decided the claim between the read and the update; leave it alone.
            return new int[] {oldScore, 0};
        }
        tx.update("DELETE FROM fraud_flag WHERE claim_id = ?", new Object[] {cid});
        Date now = Clock.now();
        for (int i = 0; i < rules.size(); i++) {
            String[] r = (String[]) rules.get(i);
            tx.update("INSERT INTO fraud_flag (flag_id, claim_id, rule_code, points, detail, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_fraud_flag")), cid, r[0], new Integer(Integer.parseInt(r[1])),
                        r[2], now});
        }
        if ("FLAGGED".equals(newStatus) && !"FLAGGED".equals(oldStatus)) {
            ClaimService.addActivityInTx(tx, claimId, "Flagged for fraud review (score " + score + ")", user);
        }
        Audit.ok(tx, user, "FRAUD_EVAL", "claim", Long.toString(claimId),
                "score " + oldScore + " -> " + score + ", status " + oldStatus + " -> " + newStatus);
        return new int[] {score, 1};
    }

    private static boolean sameFlags(List oldFlags, List rules) {
        if (oldFlags.size() != rules.size()) {
            return false;
        }
        for (int i = 0; i < rules.size(); i++) {
            Map o = (Map) oldFlags.get(i);
            String[] r = (String[]) rules.get(i);
            if (!r[0].equals(Row.str(o, "rule_code")) || Integer.parseInt(r[1]) != Row.integer(o, "points")) {
                return false;
            }
        }
        return true;
    }
}
