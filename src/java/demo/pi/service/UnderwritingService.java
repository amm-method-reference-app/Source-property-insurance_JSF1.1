package demo.pi.service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.security.Authz;

/**
 * Underwriting: postal-code moratoria and the referral queue.
 * A moratorium covers whole days: start_on and end_on are both inclusive.
 */
public final class UnderwritingService {
    private static final String[] REFERRAL_STATUSES = {"OPEN", "APPROVED", "DECLINED"};

    private UnderwritingService() {
    }

    public static List listMoratoria(Ctx ctx) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_READ);
            List rows = tx.query("SELECT moratorium_id, postal_code, reason, start_on, end_on "
                    + "FROM moratorium ORDER BY start_on DESC, moratorium_id DESC", new Object[0], searchLimit());
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static long addMoratorium(Ctx ctx, String postalCode, String reason, Date startOn, Date endOn) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_UW_DECIDE);
            String postal = Validate.postal(postalCode);
            String why = Validate.required(reason, "Reason", 200);
            if (startOn == null || endOn == null) {
                throw PiException.validation("Start and end dates are required.");
            }
            Date start = Clock.startOfDay(startOn);
            Date end = Clock.startOfDay(endOn);
            if (end.before(start)) {
                throw PiException.validation("The end date cannot be before the start date.");
            }
            int id = tx.nextId("seq_moratorium");
            tx.update("INSERT INTO moratorium (moratorium_id, postal_code, reason, start_on, end_on) VALUES (?, ?, ?, ?, ?)",
                    new Object[] {new Integer(id), postal, why, start, end});
            Audit.ok(tx, ctx.getUser(), "MORATORIUM_ADD", "moratorium", Integer.toString(id),
                    "postal_code=" + postal + " from " + Clock.formatDate(start) + " to " + Clock.formatDate(end));
            tx.commit();
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** statusCode OPEN, APPROVED or DECLINED; null or empty lists all. Newest first. */
    public static List listReferrals(Ctx ctx, String statusCode) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_UW_DECIDE);
            StringBuffer sql = new StringBuffer(
                    "SELECT r.referral_id, r.policy_id, p.policy_no, r.reason, r.status_code, r.decision_note, "
                    + "r.created_at, r.decided_by, r.decided_at "
                    + "FROM underwriting_referral r, policy p WHERE p.policy_id = r.policy_id");
            List params = new ArrayList();
            String status = statusCode == null ? "" : statusCode.trim();
            if (status.length() > 0) {
                Validate.oneOf(status, "Status", REFERRAL_STATUSES);
                sql.append(" AND r.status_code = ?");
                params.add(status);
            }
            sql.append(" ORDER BY r.referral_id DESC");
            List rows = tx.query(sql.toString(), params.toArray(), searchLimit());
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /**
     * Approve moves the policy REFERRED to QUOTED; decline moves it to DECLINED. The referral must be OPEN.
     * Both updates are guarded on the current status, so a concurrent decision gives STATE and rolls back.
     */
    public static void decideReferral(Ctx ctx, long referralId, boolean approve, String note) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_UW_DECIDE);
            String text = Validate.optional(note, "Note", 300);
            Map ref = tx.queryOne("SELECT referral_id, policy_id, status_code FROM underwriting_referral WHERE referral_id = ?",
                    new Object[] {new Long(referralId)});
            if (ref == null) {
                throw PiException.notFound("Referral");
            }
            long policyId = Row.lng(ref, "policy_id");
            String newReferral = approve ? "APPROVED" : "DECLINED";
            int n = tx.update("UPDATE underwriting_referral SET status_code = ?, decision_note = ?, decided_by = ?, decided_at = ? "
                    + "WHERE referral_id = ? AND status_code = 'OPEN'",
                    new Object[] {newReferral, text == null ? (Object) Db.NULL_VARCHAR : (Object) text,
                        ctx.getUser(), Clock.now(), new Long(referralId)});
            if (n != 1) {
                throw PiException.state("That referral has already been decided.");
            }
            String newPolicy = approve ? "QUOTED" : "DECLINED";
            if (!PolicyService.changeStatus(tx, policyId, "REFERRED", newPolicy)) {
                throw PiException.state("The policy is no longer waiting for an underwriting decision.");
            }
            PolicyService.addEvent(tx, policyId, "DECIDE", 0L,
                    (approve ? "Approved" : "Declined") + (text == null ? "" : ": " + text), ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "REFERRAL_DECIDE", "referral", Long.toString(referralId),
                    newReferral + " policy_id=" + policyId);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** True when a moratorium covers the postal code on the calendar day of "on". Used inside other transactions. */
    public static boolean isMoratorium(Tx tx, String postalCode, Date on) {
        Date day = Clock.startOfDay(on);
        long n = tx.queryLong("SELECT COUNT(*) FROM moratorium WHERE postal_code = ? AND start_on <= ? AND end_on >= ?",
                new Object[] {postalCode, day, day});
        return n > 0;
    }

    private static int searchLimit() {
        return Db.config().getInt(Const.CFG_SEARCH_LIMIT, 200);
    }
}
