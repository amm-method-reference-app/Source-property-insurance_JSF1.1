package demo.pi.service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.security.Authz;

/**
 * Claims: first notice of loss, search, reserves, payments, recoveries, status
 * changes and fraud review.
 *
 * Integrity rules (all checked inside the same transaction as the write):
 * <ul>
 * <li>Every money-moving operation (setReserve, pay, recover, changeStatus) first locks the claim
 *     row with SELECT ... FOR UPDATE. Two concurrent actors on one claim are therefore serialised,
 *     and the second one re-reads paid, reserved and recovered totals after the first has committed.</li>
 * <li>Status changes are guarded UPDATEs (WHERE claim_id = ? AND status_code = ?) whose row count is
 *     checked, so a stale status can never win.</li>
 * <li>A payment may not push total paid above the latest INDEMNITY reserve, nor above the policy limit
 *     (LIMIT). Payments need status APPROVED and a fraud status that is neither FLAGGED nor CONFIRMED.</li>
 * <li>Total recovered may not exceed total paid (LIMIT).</li>
 * <li>Every write is audited in the same transaction.</li>
 * </ul>
 * Loss window: effective_on and expires_on are both inclusive (dates are midnight UTC, so a loss
 * entered on the expiry date is accepted). A loss date in the future is not rejected (the contract
 * only defines the policy window).
 */
public final class ClaimService {
    private static final String[] RESERVE_TYPES = {"INDEMNITY", "EXPENSE"};

    private ClaimService() {
    }

    // ------------------------------------------------------------ first notice of loss

    public static long fnol(Ctx ctx, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_WRITE);
            long policyId = requireLong(in, "policy_id", "Policy");
            Date lossOn = requireDate(in, "loss_on", "Loss date");
            String cause = Validate.oneOf(Validate.get(in, "cause_code").toUpperCase(), "Cause", Const.CAUSES);
            String description = Validate.required(Validate.get(in, "description"), "Description", 400);

            Map p = one(tx, "SELECT policy_id, policy_no, status_code, effective_on, expires_on "
                    + "FROM policy WHERE policy_id = ? FOR UPDATE",
                    new Object[] {ref(policyId, "Policy")});
            if (p == null) {
                throw PiException.notFound("Policy");
            }
            if (!"BOUND".equals(Row.str(p, "status_code"))) {
                throw PiException.state("A claim can only be opened on a bound policy (this policy is "
                        + Row.str(p, "status_code") + ").");
            }
            Date eff = Row.date(p, "effective_on");
            Date exp = Row.date(p, "expires_on");
            Date lossDay = Clock.startOfDay(lossOn);
            if (lossDay.before(Clock.startOfDay(eff)) || lossDay.after(Clock.startOfDay(exp))) {
                throw PiException.state("The loss date " + Clock.formatDate(lossOn)
                        + " is outside the policy period " + Clock.formatDate(eff) + " to " + Clock.formatDate(exp) + ".");
            }

            Date now = Clock.now();
            int claimId = tx.nextId("seq_claim");
            String claimNo = tx.nextRef("seq_claim_no", "CL", 9);
            tx.update("INSERT INTO claim (claim_id, claim_no, policy_id, loss_on, reported_on, cause_code, description, "
                    + "status_code, fraud_score, fraud_status, assigned_to, closed_at, created_by, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, 'OPEN', 0, 'NONE', ?, ?, ?, ?)",
                    new Object[] {new Integer(claimId), claimNo, ref(policyId, "Policy"), lossOn, now, cause, description,
                        Db.NULL_VARCHAR, Db.NULL_TIMESTAMP, ctx.getUser(), now});

            int score = FraudService.evaluateInTx(tx, claimId, ctx.getUser());
            addActivityInTx(tx, claimId, "First notice of loss recorded", ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "CLAIM_FNOL", "claim", Integer.toString(claimId),
                    claimNo + " on " + Row.str(p, "policy_no") + ", cause " + cause + ", fraud score " + score);
            tx.commit();
            return claimId;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ reads

    public static List search(Ctx ctx, Map filter, int limit) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_READ);
            String claimNo = Validate.optional(Validate.get(filter, "claim_no"), "Claim number", 14);
            String policyNo = Validate.optional(Validate.get(filter, "policy_no"), "Policy number", 14);
            String status = Validate.optional(Validate.get(filter, "status_code"), "Status", 12);
            String cause = Validate.optional(Validate.get(filter, "cause_code"), "Cause", 20);
            if (status != null) {
                status = Validate.oneOf(status.toUpperCase(), "Status", Const.CLAIM_STATUSES);
            }
            if (cause != null) {
                cause = Validate.oneOf(cause.toUpperCase(), "Cause", Const.CAUSES);
            }
            StringBuffer sql = new StringBuffer(
                    "SELECT c.claim_id, c.claim_no, c.policy_id, p.policy_no, p.customer_id, "
                    + "cu.first_name || ' ' || cu.last_name AS customer_name, "
                    + "c.loss_on, c.reported_on, c.cause_code, c.description, c.status_code, c.fraud_score, "
                    + "c.fraud_status, c.assigned_to "
                    + "FROM claim c, policy p, customer cu "
                    + "WHERE p.policy_id = c.policy_id AND cu.customer_id = p.customer_id");
            List params = new ArrayList();
            if (claimNo != null) {
                sql.append(" AND c.claim_no = ?");
                params.add(claimNo.toUpperCase());
            }
            if (policyNo != null) {
                sql.append(" AND p.policy_no = ?");
                params.add(policyNo.toUpperCase());
            }
            if (status != null) {
                sql.append(" AND c.status_code = ?");
                params.add(status);
            }
            if (cause != null) {
                sql.append(" AND c.cause_code = ?");
                params.add(cause);
            }
            sql.append(" ORDER BY c.claim_id DESC");
            List rows = tx.query(sql.toString(), params.toArray(), cap(limit));
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static Map get(Ctx ctx, long claimId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_READ);
            Map c = tx.queryOne("SELECT c.claim_id, c.claim_no, c.policy_id, c.loss_on, c.reported_on, c.cause_code, "
                    + "c.description, c.status_code, c.fraud_score, c.fraud_status, c.assigned_to, c.closed_at, "
                    + "c.created_by, c.created_at, p.policy_no, p.customer_id, p.limit_cents AS policy_limit_cents, "
                    + "cu.first_name || ' ' || cu.last_name AS customer_name "
                    + "FROM claim c, policy p, customer cu "
                    + "WHERE c.claim_id = ? AND p.policy_id = c.policy_id AND cu.customer_id = p.customer_id",
                    new Object[] {ref(claimId, "Claim")});
            if (c == null) {
                throw PiException.notFound("Claim");
            }
            c.put("indemnity_reserve_cents", new Long(latestReserve(tx, claimId, "INDEMNITY")));
            c.put("expense_reserve_cents", new Long(latestReserve(tx, claimId, "EXPENSE")));
            c.put("paid_cents", new Long(paidTotal(tx, claimId)));
            c.put("recovered_cents", new Long(recoveredTotal(tx, claimId)));
            tx.commit();
            return c;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List reserves(Ctx ctx, long claimId) {
        return listFor(ctx, "SELECT reserve_id, claim_id, reserve_type, amount_cents, set_at, set_by "
                + "FROM claim_reserve WHERE claim_id = ? ORDER BY reserve_id", claimId);
    }

    public static List payments(Ctx ctx, long claimId) {
        return listFor(ctx, "SELECT payment_id, claim_id, amount_cents, payee, check_ref, paid_at, paid_by "
                + "FROM claim_payment WHERE claim_id = ? ORDER BY payment_id", claimId);
    }

    public static List activities(Ctx ctx, long claimId) {
        return listFor(ctx, "SELECT activity_id, claim_id, note, created_at, created_by "
                + "FROM claim_activity WHERE claim_id = ? ORDER BY activity_id", claimId);
    }

    public static List recoveries(Ctx ctx, long claimId) {
        return listFor(ctx, "SELECT recovery_id, claim_id, source_name, amount_cents, received_at "
                + "FROM recovery WHERE claim_id = ? ORDER BY recovery_id", claimId);
    }

    public static List fraudFlags(Ctx ctx, long claimId) {
        return listFor(ctx, "SELECT flag_id, claim_id, rule_code, points, detail, created_at "
                + "FROM fraud_flag WHERE claim_id = ? ORDER BY flag_id", claimId);
    }

    private static List listFor(Ctx ctx, String sql, long claimId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_READ);
            List rows = tx.query(sql, new Object[] {ref(claimId, "Claim")});
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ simple writes

    public static void assign(Ctx ctx, long claimId, String assignee) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_WRITE);
            String who = Validate.required(assignee, "Assignee", 40);
            long active = tx.queryLong("SELECT COUNT(*) FROM app_user WHERE username = ? AND active_flag = 'Y'",
                    new Object[] {who});
            if (active == 0) {
                throw PiException.validation("The assignee is not an active user.");
            }
            lockClaim(tx, claimId);
            tx.update("UPDATE claim SET assigned_to = ? WHERE claim_id = ?", new Object[] {who, ref(claimId, "Claim")});
            addActivityInTx(tx, claimId, "Assigned to " + who, ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "CLAIM_ASSIGN", "claim", Long.toString(claimId), "assigned to " + who);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static void addActivity(Ctx ctx, long claimId, String note) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_WRITE);
            String n = Validate.required(note, "Note", 400);
            lockClaim(tx, claimId);
            addActivityInTx(tx, claimId, n, ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "CLAIM_NOTE", "claim", Long.toString(claimId), "note added");
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ reserves

    public static void setReserve(Ctx ctx, long claimId, String reserveType, long amountCents) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_RESERVE);
            String type = Validate.oneOf(reserveType == null ? "" : reserveType.trim().toUpperCase(),
                    "Reserve type", RESERVE_TYPES);
            if (amountCents < 0) {
                throw PiException.validation("A reserve cannot be negative.");
            }
            if (amountCents > Money.MAX_CENTS) {
                throw PiException.validation("The amount is too large.");
            }
            Map c = lockClaim(tx, claimId);
            String status = Row.str(c, "status_code");
            if (!"OPEN".equals(status) && !"INVESTIGATING".equals(status)) {
                throw PiException.state("Reserves can only be set while a claim is OPEN or INVESTIGATING (it is "
                        + status + ").");
            }
            long limit = policyLimit(tx, c);
            if (amountCents > limit) {
                throw PiException.limit("A reserve of " + Money.format(amountCents)
                        + " is above the policy limit of " + Money.format(limit) + ".");
            }
            tx.update("INSERT INTO claim_reserve (reserve_id, claim_id, reserve_type, amount_cents, set_at, set_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_claim_reserve")), ref(claimId, "Claim"), type,
                        new Long(amountCents), Clock.now(), ctx.getUser()});
            Audit.ok(tx, ctx.getUser(), "CLAIM_RESERVE", "claim", Long.toString(claimId),
                    type + " reserve set to " + Money.format(amountCents));
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ status

    public static void changeStatus(Ctx ctx, long claimId, String newStatus, String note) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_WRITE);
            String to = Validate.oneOf(newStatus == null ? "" : newStatus.trim().toUpperCase(), "Status",
                    Const.CLAIM_STATUSES);
            String n = Validate.optional(note, "Note", 300);
            if ("DENIED".equals(to) && n == null) {
                throw PiException.validation("A note is required when a claim is denied.");
            }
            Map c = lockClaim(tx, claimId);
            String from = Row.str(c, "status_code");
            if (!allowed(from, to)) {
                throw PiException.state("A claim cannot move from " + from + " to " + to + ".");
            }
            if ("APPROVED".equals(to)) {
                String fs = Row.str(c, "fraud_status");
                if ("FLAGGED".equals(fs)) {
                    throw PiException.state("The claim is flagged for fraud. Review it before it can be approved.");
                }
                if ("CONFIRMED".equals(fs)) {
                    throw PiException.state("Fraud was confirmed on this claim, so it cannot be approved.");
                }
            }
            StringBuffer sql = new StringBuffer("UPDATE claim SET status_code = ?");
            List params = new ArrayList();
            params.add(to);
            if ("CLOSED".equals(to)) {
                sql.append(", closed_at = ?");
                params.add(Clock.now());
            }
            sql.append(" WHERE claim_id = ? AND status_code = ?");
            params.add(ref(claimId, "Claim"));
            params.add(from);
            if ("APPROVED".equals(to)) {
                sql.append(" AND fraud_status NOT IN ('FLAGGED', 'CONFIRMED')");
            }
            int rows = tx.update(sql.toString(), params.toArray());
            if (rows != 1) {
                throw PiException.state("The claim was changed by someone else. Reload it and try again.");
            }
            addActivityInTx(tx, claimId, "Status changed from " + from + " to " + to + (n == null ? "" : ": " + n),
                    ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "CLAIM_STATUS", "claim", Long.toString(claimId), from + " -> " + to);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ payments and recoveries

    public static void pay(Ctx ctx, long claimId, long amountCents, String payee, String checkRef) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_PAY);
            payInTx(tx, ctx, claimId, amountCents, payee, checkRef);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /**
     * The payment checks and writes without opening a transaction and without a permission check
     * (the caller must have authorised claim.pay). Used by pay() and by tests that need to prove
     * that a rolled-back transaction leaves the paid total unchanged.
     */
    public static void payInTx(Tx tx, Ctx ctx, long claimId, long amountCents, String payee, String checkRef) {
        if (amountCents <= 0) {
            throw PiException.validation("A payment must be greater than zero.");
        }
        if (amountCents > Money.MAX_CENTS) {
            throw PiException.validation("The amount is too large.");
        }
        String who = Validate.required(payee, "Payee", 80);
        String chk = Validate.optional(checkRef, "Check reference", 20);

        Map c = lockClaim(tx, claimId);
        String status = Row.str(c, "status_code");
        if (!"APPROVED".equals(status)) {
            throw PiException.state("Only an APPROVED claim can be paid (this claim is " + status + ").");
        }
        String fs = Row.str(c, "fraud_status");
        if ("FLAGGED".equals(fs) || "CONFIRMED".equals(fs)) {
            throw PiException.state("A claim with fraud status " + fs + " cannot be paid.");
        }
        long reserve = latestReserve(tx, claimId, "INDEMNITY");
        long limit = policyLimit(tx, c);
        long paid = paidTotal(tx, claimId);
        long after = Money.add(paid, amountCents);
        if (after > reserve) {
            throw PiException.limit("Paying " + Money.format(amountCents) + " would bring the total paid to "
                    + Money.format(after) + ", above the indemnity reserve of " + Money.format(reserve) + ".");
        }
        if (after > limit) {
            throw PiException.limit("Paying " + Money.format(amountCents) + " would bring the total paid to "
                    + Money.format(after) + ", above the policy limit of " + Money.format(limit) + ".");
        }
        tx.update("INSERT INTO claim_payment (payment_id, claim_id, amount_cents, payee, check_ref, paid_at, paid_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_claim_payment")), ref(claimId, "Claim"), new Long(amountCents),
                    who, chk == null ? (Object) Db.NULL_VARCHAR : (Object) chk, Clock.now(), ctx.getUser()});
        Audit.ok(tx, ctx.getUser(), "CLAIM_PAY", "claim", Long.toString(claimId),
                "paid " + Money.format(amountCents) + " to " + who + "; total paid " + Money.format(after));
    }

    public static void recover(Ctx ctx, long claimId, String source, long amountCents) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_WRITE);
            String src = Validate.required(source, "Source", 80);
            if (amountCents <= 0) {
                throw PiException.validation("A recovery must be greater than zero.");
            }
            if (amountCents > Money.MAX_CENTS) {
                throw PiException.validation("The amount is too large.");
            }
            lockClaim(tx, claimId);
            long paid = paidTotal(tx, claimId);
            long recovered = recoveredTotal(tx, claimId);
            long after = Money.add(recovered, amountCents);
            if (after > paid) {
                throw PiException.limit("Recoveries of " + Money.format(after) + " would exceed the amount paid, "
                        + Money.format(paid) + ".");
            }
            tx.update("INSERT INTO recovery (recovery_id, claim_id, source_name, amount_cents, received_at) "
                    + "VALUES (?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_recovery")), ref(claimId, "Claim"), src,
                        new Long(amountCents), Clock.now()});
            Audit.ok(tx, ctx.getUser(), "CLAIM_RECOVER", "claim", Long.toString(claimId),
                    "recovered " + Money.format(amountCents) + " from " + src + "; total recovered " + Money.format(after));
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ fraud review

    public static void reviewFraud(Ctx ctx, long claimId, boolean cleared, String note) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_CLAIM_WRITE);
            String n = Validate.optional(note, "Note", 300);
            lockClaim(tx, claimId);
            String to = cleared ? "CLEARED" : "CONFIRMED";
            int rows = tx.update("UPDATE claim SET fraud_status = ? WHERE claim_id = ? AND fraud_status = 'FLAGGED'",
                    new Object[] {to, ref(claimId, "Claim")});
            if (rows != 1) {
                throw PiException.state("Only a claim flagged for fraud can be reviewed.");
            }
            addActivityInTx(tx, claimId, "Fraud review: " + to + (n == null ? "" : " - " + n), ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "FRAUD_REVIEW", "claim", Long.toString(claimId), "FLAGGED -> " + to);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ helpers shared with FraudService

    /** Appends a claim_activity row; the caller owns the transaction. */
    public static void addActivityInTx(Tx tx, long claimId, String note, String user) {
        String n = note == null ? "" : note;
        if (n.length() > 400) {
            n = n.substring(0, 400);
        }
        tx.update("INSERT INTO claim_activity (activity_id, claim_id, note, created_at, created_by) VALUES (?, ?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_claim_activity")), ref(claimId, "Claim"), n, Clock.now(),
                    user == null ? (Object) Db.NULL_VARCHAR : (Object) user});
    }

    // ------------------------------------------------------------ private helpers

    private static boolean allowed(String from, String to) {
        if ("OPEN".equals(from)) {
            return "INVESTIGATING".equals(to) || "DENIED".equals(to);
        }
        if ("INVESTIGATING".equals(from)) {
            return "APPROVED".equals(to) || "DENIED".equals(to);
        }
        if ("APPROVED".equals(from) || "DENIED".equals(from)) {
            return "CLOSED".equals(to);
        }
        return false;
    }

    /** Locks the claim row for the rest of the transaction; NOT_FOUND when absent. */
    private static Map lockClaim(Tx tx, long claimId) {
        Map c = one(tx, "SELECT claim_id, claim_no, policy_id, status_code, fraud_status FROM claim "
                + "WHERE claim_id = ? FOR UPDATE", new Object[] {ref(claimId, "Claim")});
        if (c == null) {
            throw PiException.notFound("Claim");
        }
        return c;
    }

    private static long policyLimit(Tx tx, Map claim) {
        return tx.queryLong("SELECT limit_cents FROM policy WHERE policy_id = ?",
                new Object[] {new Integer(Row.integer(claim, "policy_id"))});
    }

    private static long latestReserve(Tx tx, long claimId, String type) {
        return tx.queryLong("SELECT amount_cents FROM claim_reserve WHERE claim_id = ? AND reserve_type = ? "
                + "ORDER BY reserve_id DESC", new Object[] {ref(claimId, "Claim"), type});
    }

    private static long paidTotal(Tx tx, long claimId) {
        return tx.queryLong("SELECT CAST(COALESCE(SUM(amount_cents), 0) AS BIGINT) FROM claim_payment WHERE claim_id = ?",
                new Object[] {ref(claimId, "Claim")});
    }

    private static long recoveredTotal(Tx tx, long claimId) {
        return tx.queryLong("SELECT CAST(COALESCE(SUM(amount_cents), 0) AS BIGINT) FROM recovery WHERE claim_id = ?",
                new Object[] {ref(claimId, "Claim")});
    }

    /** First row without a row limit (used with FOR UPDATE), or null. */
    private static Map one(Tx tx, String sql, Object[] params) {
        List rows = tx.query(sql, params);
        return rows.isEmpty() ? null : (Map) rows.get(0);
    }

    /** An id as an Integer bind value; NOT_FOUND when it cannot be a valid id. */
    private static Object ref(long id, String what) {
        if (id < 1 || id > Integer.MAX_VALUE) {
            throw PiException.notFound(what);
        }
        return new Integer((int) id);
    }

    private static long requireLong(Map in, String key, String label) {
        Object v = in == null ? null : in.get(key);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (NumberFormatException e) {
                throw PiException.validation(label + " is not valid.");
            }
        }
        throw PiException.validation(label + " is required.");
    }

    private static Date requireDate(Map in, String key, String label) {
        Object v = in == null ? null : in.get(key);
        if (v instanceof Date) {
            return (Date) v;
        }
        throw PiException.validation(label + " is required.");
    }

    private static int cap(int limit) {
        int max = Db.config().getInt(Const.CFG_SEARCH_LIMIT, 200);
        if (limit <= 0 || limit > max) {
            return max;
        }
        return limit;
    }
}
