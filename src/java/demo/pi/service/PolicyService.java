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
import demo.pi.rating.RatingService;
import demo.pi.security.Authz;

/**
 * Policy lifecycle: quote, bind, endorse, cancel, reinstate, renew, expire.
 *
 * Rules applied here (see docs/CONTRACT.md for the full list):
 * <ul>
 * <li>Quote rates the property (RatingService). A non-empty referral reason list
 *   creates the policy as REFERRED with an OPEN underwriting_referral row; otherwise QUOTED.</li>
 * <li>Coverage rows: DWELLING limit = policy limit; CONTENTS 50%, LIABILITY 10%, LOSS_OF_USE 20% of the
 *   policy limit (at least 1 cent). Premium is split across the four coverages with Money.split
 *   in that order, so the coverage premiums always add up to the policy premium.</li>
 * <li>Bind: QUOTED to BOUND, one OPEN invoice for the full premium due 30 days after effective_on,
 *   then BillingService.accrueForBindInTx.</li>
 * <li>Endorse: BOUND only. Re-rates with the same property and term (rating date = the policy
 *   effective date). Policy limit, deductible, premium, risk_score and the coverage rows are updated.
 *   Referral reasons are not re-evaluated on an endorsement. The premium delta is recorded as an
 *   ENDORSE event amount; it is not billed here.</li>
 * <li>Rating date: quote rates as of the effective date; renew rates as of the new effective date.</li>
 * <li>Cancel: BOUND to CANCELLED on the cancellation day. OPEN and OVERDUE invoices become VOID. A REQUESTED
 *   refund for the unearned premium is written when it is positive:
 *   premium * days left / term days, where days are whole calendar days, rounded half up.</li>
 * <li>Reinstate: CANCELLED to BOUND when cancelled_on is no more than 30 days before now. Refunds still
 *   REQUESTED are rejected. Voided invoices stay VOID and nothing is re-billed.</li>
 * <li>Renew: BOUND only, with expires_on from today (asOf) up to 60 days ahead. The new term starts on the
 *   old expiry date and runs 12 months, with the same limit and deductible. The old policy becomes RENEWED.</li>
 * <li>Expire: BOUND policies with expires_on before the given date become EXPIRED.</li>
 * </ul>
 * Every status change is one UPDATE guarded by the status the row must still hold; zero rows updated
 * gives STATE, so a concurrent change cannot slip through.
 */
public final class PolicyService {
    private static final int REINSTATE_DAYS = 30;
    private static final int RENEW_WINDOW_DAYS = 60;
    private static final int RENEW_TERM_MONTHS = 12;
    private static final int INVOICE_DUE_DAYS = 30;

    private PolicyService() {
    }

    /**
     * Keys: limit_cents (Long), deductible_cents (Long), term_months (Integer, 6 or 12),
     * effective_on (Date; time of day dropped, back-dating allowed). Returns policy_id.
     */
    public static long quote(Ctx ctx, long customerId, long propertyId, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_WRITE);
            Map customer = CustomerService.getInTx(tx, customerId);
            if ("INACTIVE".equals(Row.str(customer, "status_code"))) {
                throw PiException.state("The customer is inactive, so a policy cannot be quoted.");
            }
            Map property = PropertyService.getInTx(tx, propertyId);
            if (Row.lng(property, "customer_id") != customerId) {
                throw PiException.validation("That property does not belong to this customer.");
            }
            long limit = PropertyService.longValue(in, "limit_cents", "Limit");
            long deductible = PropertyService.longValue(in, "deductible_cents", "Deductible");
            int term = PropertyService.intValue(in, "term_months", "Term (months)", 1, 120);
            Date effective = effectiveDate(in);
            Date now = Clock.now();

            Map rated = RatingService.calculate(tx, property, limit, deductible, term, effective);
            long premium = Row.lng(rated, "premium_cents");
            int score = Row.integer(rated, "risk_score");
            String reasons = Row.str(rated, "referral_reasons");
            boolean referred = reasons.length() > 0;
            String status = referred ? "REFERRED" : "QUOTED";
            Date expires = Clock.addMonths(effective, term);

            int id = tx.nextId("seq_policy");
            String policyNo = tx.nextRef("seq_policy_no", "P", 9);
            tx.update("INSERT INTO policy (policy_id, policy_no, customer_id, property_id, status_code, term_months, "
                    + "effective_on, expires_on, limit_cents, deductible_cents, premium_cents, risk_score, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {
                        new Integer(id), policyNo, new Long(customerId), new Long(propertyId), status,
                        new Integer(term), effective, expires, new Long(limit), new Long(deductible),
                        new Long(premium), new Integer(score), now, ctx.getUser()});
            insertCoverages(tx, id, limit, premium);
            addEvent(tx, id, "QUOTE", premium, policyNo + " quoted, premium " + Money.format(premium), ctx.getUser());
            if (referred) {
                insertReferral(tx, id, reasons);
                addEvent(tx, id, "REFER", 0L, reasons, ctx.getUser());
            }
            Audit.ok(tx, ctx.getUser(), "POLICY_QUOTE", "policy", Integer.toString(id),
                    policyNo + " status=" + status + " premium_cents=" + premium);
            tx.commit();
            return id;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** QUOTED only. A REFERRED policy needs an underwriting decision first. */
    public static void bind(Ctx ctx, long policyId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_WRITE);
            Map p = policyInTx(tx, policyId);
            String status = Row.str(p, "status_code");
            if ("REFERRED".equals(status)) {
                throw PiException.state("Referred policies need an underwriting decision");
            }
            if (!"QUOTED".equals(status)) {
                throw PiException.state("Only quoted policies can be bound (status is " + status + ").");
            }
            long premium = Row.lng(p, "premium_cents");
            Date effective = Row.date(p, "effective_on");
            if (!changeStatus(tx, policyId, "QUOTED", "BOUND")) {
                throw PiException.state("The policy changed while it was being bound. Reload it and try again.");
            }
            addEvent(tx, policyId, "BIND", premium, "Bound", ctx.getUser());
            insertInvoice(tx, policyId, premium, Clock.addDays(effective, INVOICE_DUE_DAYS));
            BillingService.accrueForBindInTx(tx, ctx, policyId, premium);
            Audit.ok(tx, ctx.getUser(), "POLICY_BIND", "policy", Long.toString(policyId),
                    "premium_cents=" + premium);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** BOUND only. Keys: limit_cents, deductible_cents. */
    public static void endorse(Ctx ctx, long policyId, Map in) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_WRITE);
            Map p = policyInTx(tx, policyId);
            requireStatus(p, "BOUND", "Only bound policies can be endorsed.");
            long limit = PropertyService.longValue(in, "limit_cents", "Limit");
            long deductible = PropertyService.longValue(in, "deductible_cents", "Deductible");
            Map property = PropertyService.getInTx(tx, Row.lng(p, "property_id"));
            int term = Row.integer(p, "term_months");
            Map rated = RatingService.calculate(tx, property, limit, deductible, term, Row.date(p, "effective_on"));
            long newPremium = Row.lng(rated, "premium_cents");
            long delta = newPremium - Row.lng(p, "premium_cents");
            int n = tx.update("UPDATE policy SET limit_cents = ?, deductible_cents = ?, premium_cents = ?, risk_score = ? "
                    + "WHERE policy_id = ? AND status_code = ?",
                    new Object[] {new Long(limit), new Long(deductible), new Long(newPremium),
                        new Integer(Row.integer(rated, "risk_score")), new Long(policyId), "BOUND"});
            if (n != 1) {
                throw PiException.state("The policy changed while it was being endorsed. Reload it and try again.");
            }
            updateCoverages(tx, policyId, limit, newPremium);
            addEvent(tx, policyId, "ENDORSE", delta, "Limit " + Money.format(limit) + ", deductible "
                    + Money.format(deductible) + ", premium change " + Money.format(delta), ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "POLICY_ENDORSE", "policy", Long.toString(policyId),
                    "limit_cents=" + limit + " deductible_cents=" + deductible + " delta_cents=" + delta);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** BOUND only. cancelOn must fall between the effective date and the expiry date (both inclusive). */
    public static void cancel(Ctx ctx, long policyId, Date cancelOn, String reason) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_WRITE);
            Map p = policyInTx(tx, policyId);
            requireStatus(p, "BOUND", "Only bound policies can be cancelled.");
            if (cancelOn == null) {
                throw PiException.validation("The cancellation date is required.");
            }
            String why = Validate.required(reason, "Reason", 200);
            Date cancelDay = Clock.startOfDay(cancelOn);
            Date effectiveDay = Clock.startOfDay(Row.date(p, "effective_on"));
            Date expiresDay = Clock.startOfDay(Row.date(p, "expires_on"));
            if (cancelDay.before(effectiveDay) || cancelDay.after(expiresDay)) {
                throw PiException.validation("The cancellation date must be between the effective date and the expiry date.");
            }
            int termDays = Clock.daysBetween(effectiveDay, expiresDay);
            int daysLeft = Clock.daysBetween(cancelDay, expiresDay);
            long premium = Row.lng(p, "premium_cents");
            // premium * daysLeft / termDays, rounded half up, in exact integer arithmetic.
            long refund = termDays > 0 ? (premium * daysLeft * 2L + termDays) / (2L * termDays) : 0L;

            int n = tx.update("UPDATE policy SET status_code = ?, cancelled_on = ? WHERE policy_id = ? AND status_code = ?",
                    new Object[] {"CANCELLED", cancelDay, new Long(policyId), "BOUND"});
            if (n != 1) {
                throw PiException.state("The policy changed while it was being cancelled. Reload it and try again.");
            }
            tx.update("UPDATE invoice SET status_code = ? WHERE policy_id = ? AND status_code IN (?, ?)",
                    new Object[] {"VOID", new Long(policyId), "OPEN", "OVERDUE"});
            if (refund > 0) {
                insertRefund(tx, policyId, refund, "Unearned premium after cancellation: " + why, ctx.getUser());
            }
            addEvent(tx, policyId, "CANCEL", refund, why + (refund > 0
                    ? "; unearned premium " + Money.format(refund) + " refund requested" : "; no refund due"),
                    ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "POLICY_CANCEL", "policy", Long.toString(policyId),
                    "cancelled_on=" + Clock.formatDate(cancelDay) + " refund_cents=" + refund);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** CANCELLED only, and cancelled_on no more than 30 days before now. */
    public static void reinstate(Ctx ctx, long policyId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_WRITE);
            Map p = policyInTx(tx, policyId);
            requireStatus(p, "CANCELLED", "Only cancelled policies can be reinstated.");
            Date cancelledOn = Row.date(p, "cancelled_on");
            if (cancelledOn == null) {
                throw PiException.state("The cancellation date is missing, so the policy cannot be reinstated.");
            }
            if (Clock.daysBetween(cancelledOn, Clock.now()) > REINSTATE_DAYS) {
                throw PiException.state("Reinstatement is allowed only within 30 days of cancellation.");
            }
            if (tx.queryLong("SELECT COUNT(*) FROM refund WHERE policy_id = ? AND status_code = ?",
                    new Object[] {new Long(policyId), "APPROVED"}) > 0) {
                throw PiException.state("A refund for this cancellation has already been approved, so the policy cannot be reinstated.");
            }
            if (!changeStatus(tx, policyId, "CANCELLED", "BOUND")) {
                throw PiException.state("The policy changed while it was being reinstated. Reload it and try again.");
            }
            tx.update("UPDATE refund SET status_code = ? WHERE policy_id = ? AND status_code = ?",
                    new Object[] {"REJECTED", new Long(policyId), "REQUESTED"});
            addEvent(tx, policyId, "REINSTATE", 0L, "Reinstated after cancellation", ctx.getUser());
            Audit.ok(tx, ctx.getUser(), "POLICY_REINSTATE", "policy", Long.toString(policyId), "reinstated");
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Public renewal (policy.write). asOf null means now. Returns the new policy_id. */
    public static long renew(Ctx ctx, long policyId, Date asOf) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_WRITE);
            long newId = renewInTx(tx, ctx, policyId, asOf == null ? Clock.now() : asOf);
            tx.commit();
            return newId;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /**
     * Renewal with no permission check, for RenewalJob (which runs inside its own transaction).
     * The policy must be BOUND and expire no more than 60 days after asOf and not before it.
     * The new policy is BOUND with an invoice (and commission accrual), or REFERRED with an
     * OPEN referral when the re-rating gives referral reasons.
     */
    public static long renewInTx(Tx tx, Ctx ctx, long policyId, Date asOf) {
        if (asOf == null) {
            throw PiException.validation("The renewal date is required.");
        }
        Map p = policyInTx(tx, policyId);
        requireStatus(p, "BOUND", "Only bound policies can be renewed.");
        Date expires = Row.date(p, "expires_on");
        int days = Clock.daysBetween(asOf, expires);
        if (days < 0) {
            throw PiException.state("The policy has already passed its expiry date and cannot be renewed.");
        }
        if (days > RENEW_WINDOW_DAYS) {
            throw PiException.state("Renewal is allowed only within 60 days of expiry.");
        }
        long customerId = Row.lng(p, "customer_id");
        long propertyId = Row.lng(p, "property_id");
        long limit = Row.lng(p, "limit_cents");
        long deductible = Row.lng(p, "deductible_cents");
        Map property = PropertyService.getInTx(tx, propertyId);
        Date newEffective = Clock.startOfDay(expires);
        Map rated = RatingService.calculate(tx, property, limit, deductible, RENEW_TERM_MONTHS, newEffective);
        long premium = Row.lng(rated, "premium_cents");
        int score = Row.integer(rated, "risk_score");
        String reasons = Row.str(rated, "referral_reasons");
        boolean referred = reasons.length() > 0;
        String status = referred ? "REFERRED" : "BOUND";
        Date newExpires = Clock.addMonths(newEffective, RENEW_TERM_MONTHS);

        if (!changeStatus(tx, policyId, "BOUND", "RENEWED")) {
            throw PiException.state("The policy changed while it was being renewed. Reload it and try again.");
        }
        int newId = tx.nextId("seq_policy");
        String policyNo = tx.nextRef("seq_policy_no", "P", 9);
        Date now = Clock.now();
        tx.update("INSERT INTO policy (policy_id, policy_no, customer_id, property_id, status_code, term_months, "
                + "effective_on, expires_on, limit_cents, deductible_cents, premium_cents, risk_score, "
                + "renewed_from_id, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                new Object[] {
                    new Integer(newId), policyNo, new Long(customerId), new Long(propertyId), status,
                    new Integer(RENEW_TERM_MONTHS), newEffective, newExpires, new Long(limit), new Long(deductible),
                    new Long(premium), new Integer(score), new Long(policyId), now, ctx.getUser()});
        insertCoverages(tx, newId, limit, premium);
        addEvent(tx, policyId, "RENEW", 0L, "Renewed as " + policyNo, ctx.getUser());
        addEvent(tx, newId, "RENEW", premium, "Renewed from policy " + Long.toString(policyId)
                + ", status " + status, ctx.getUser());
        if (referred) {
            insertReferral(tx, newId, reasons);
            addEvent(tx, newId, "REFER", 0L, reasons, ctx.getUser());
        } else {
            insertInvoice(tx, newId, premium, Clock.addDays(newEffective, INVOICE_DUE_DAYS));
            BillingService.accrueForBindInTx(tx, ctx, newId, premium);
        }
        Audit.ok(tx, ctx.getUser(), "POLICY_RENEW", "policy", Long.toString(policyId),
                "renewed as " + policyNo + " status=" + status);
        return newId;
    }

    /** Public expiry run (policy.write). asOf null means now. Returns the number of policies expired. */
    public static int expireDue(Ctx ctx, Date asOf) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_WRITE);
            int n = expireDueInTx(tx, ctx, asOf == null ? Clock.now() : asOf);
            tx.commit();
            return n;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /**
     * Expiry with no permission check, for ExpirationJob. BOUND policies with expires_on before asOf
     * become EXPIRED, one EXPIRE event each, plus one summary audit row when anything changed.
     */
    public static int expireDueInTx(Tx tx, Ctx ctx, Date asOf) {
        if (asOf == null) {
            throw PiException.validation("The expiry date is required.");
        }
        List rows = tx.query("SELECT policy_id FROM policy WHERE status_code = ? AND expires_on < ? ORDER BY policy_id",
                new Object[] {"BOUND", asOf}, 0);
        int count = 0;
        for (int i = 0; i < rows.size(); i++) {
            long id = Row.lng((Map) rows.get(i), "policy_id");
            if (!changeStatus(tx, id, "BOUND", "EXPIRED")) {
                throw PiException.state("A policy changed while expiry was running. The run was rolled back; try again.");
            }
            addEvent(tx, id, "EXPIRE", 0L, "Expired on " + Clock.formatDate(asOf), ctx.getUser());
            count++;
        }
        if (count > 0) {
            Audit.ok(tx, ctx.getUser(), "POLICY_EXPIRE", "policy", null,
                    count + " policies expired before " + Clock.formatDate(asOf));
        }
        return count;
    }

    /** Filter keys: policy_no, customer_no (exact), status_code. Capped at search.limit. */
    public static List search(Ctx ctx, Map filter, int limit) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_READ);
            StringBuffer sql = new StringBuffer(
                    "SELECT p.policy_id, p.policy_no, c.customer_no, (c.last_name || ', ' || c.first_name) AS customer_name, "
                    + "p.status_code, p.effective_on, p.expires_on, p.premium_cents "
                    + "FROM policy p, customer c WHERE c.customer_id = p.customer_id");
            List params = new ArrayList();
            String policyNo = Validate.get(filter, "policy_no").toUpperCase();
            if (policyNo.length() > 0) {
                if (policyNo.length() > 14) {
                    throw PiException.validation("Policy number must be at most 14 characters.");
                }
                sql.append(" AND p.policy_no = ?");
                params.add(policyNo);
            }
            String customerNo = Validate.get(filter, "customer_no").toUpperCase();
            if (customerNo.length() > 0) {
                if (customerNo.length() > 12) {
                    throw PiException.validation("Customer number must be at most 12 characters.");
                }
                sql.append(" AND c.customer_no = ?");
                params.add(customerNo);
            }
            String status = Validate.get(filter, "status_code");
            if (status.length() > 0) {
                Validate.oneOf(status, "Status", Const.POLICY_STATUSES);
                sql.append(" AND p.status_code = ?");
                params.add(status);
            }
            sql.append(" ORDER BY p.policy_id DESC");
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

    /** Policy with joined customer and property fields. NOT_FOUND when absent. */
    public static Map get(Ctx ctx, long policyId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_READ);
            Map row = tx.queryOne(
                    "SELECT p.*, c.customer_no, (c.last_name || ', ' || c.first_name) AS customer_name, "
                    + "(pr.address1 || ', ' || pr.city || ', ' || pr.state_code || ' ' || pr.postal_code) AS property_address "
                    + "FROM policy p, customer c, property pr "
                    + "WHERE p.policy_id = ? AND c.customer_id = p.customer_id AND pr.property_id = p.property_id",
                    new Object[] {new Long(policyId)});
            if (row == null) {
                throw PiException.notFound("Policy");
            }
            tx.commit();
            return row;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List coverages(Ctx ctx, long policyId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_READ);
            policyInTx(tx, policyId);
            List rows = tx.query("SELECT coverage_id, coverage_code, limit_cents, premium_cents "
                    + "FROM coverage WHERE policy_id = ? ORDER BY coverage_id",
                    new Object[] {new Long(policyId)}, 0);
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List events(Ctx ctx, long policyId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_POLICY_READ);
            policyInTx(tx, policyId);
            List rows = tx.query("SELECT event_id, event_type, amount_cents, detail, created_at, created_by "
                    + "FROM policy_event WHERE policy_id = ? ORDER BY event_id",
                    new Object[] {new Long(policyId)}, 0);
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ package-visible helpers

    /** Policy row, NOT_FOUND when absent. No permission check. */
    static Map policyInTx(Tx tx, long policyId) {
        Map row = tx.queryOne("SELECT * FROM policy WHERE policy_id = ?", new Object[] {new Long(policyId)});
        if (row == null) {
            throw PiException.notFound("Policy");
        }
        return row;
    }

    /**
     * One guarded status change. Returns false when the row no longer holds the expected status
     * (the caller turns that into a STATE error).
     */
    static boolean changeStatus(Tx tx, long policyId, String from, String to) {
        int n = tx.update("UPDATE policy SET status_code = ? WHERE policy_id = ? AND status_code = ?",
                new Object[] {to, new Long(policyId), from});
        return n == 1;
    }

    /** Appends a policy_event row. Detail is cut to 300 characters. */
    static void addEvent(Tx tx, long policyId, String type, long amount, String detail, String user) {
        String d = detail;
        if (d != null && d.length() > 300) {
            d = d.substring(0, 300);
        }
        tx.update("INSERT INTO policy_event (event_id, policy_id, event_type, amount_cents, detail, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                new Object[] {
                    new Integer(tx.nextId("seq_policy_event")), new Long(policyId), type, new Long(amount),
                    d == null ? (Object) Db.NULL_VARCHAR : (Object) d, Clock.now(),
                    user == null ? (Object) Db.NULL_VARCHAR : (Object) user});
    }

    // ------------------------------------------------------------ private helpers

    private static void requireStatus(Map p, String status, String message) {
        if (!status.equals(Row.str(p, "status_code"))) {
            throw PiException.state(message);
        }
    }

    /** Input effective date: must be a Date; the time of day is dropped (midnight UTC). Past dates are allowed (back-dated quotes). */
    private static Date effectiveDate(Map in) {
        Object v = in == null ? null : in.get("effective_on");
        if (!(v instanceof Date)) {
            throw PiException.validation("Effective date is required.");
        }
        return Clock.startOfDay((Date) v);
    }

    /** Coverage limits in Const.COVERAGES order: DWELLING, CONTENTS, LIABILITY, LOSS_OF_USE. */
    private static long[] coverageLimits(long limit) {
        long[] out = new long[Const.COVERAGES.length];
        out[0] = limit;
        out[1] = atLeastOneCent(Money.mulBp(limit, 5000L));
        out[2] = atLeastOneCent(Money.mulBp(limit, 1000L));
        out[3] = atLeastOneCent(Money.mulBp(limit, 2000L));
        return out;
    }

    private static long atLeastOneCent(long v) {
        return v < 1L ? 1L : v;
    }

    private static void insertCoverages(Tx tx, long policyId, long limit, long premium) {
        long[] limits = coverageLimits(limit);
        long[] parts = Money.split(premium, Const.COVERAGES.length);
        for (int i = 0; i < Const.COVERAGES.length; i++) {
            tx.update("INSERT INTO coverage (coverage_id, policy_id, coverage_code, limit_cents, premium_cents) "
                    + "VALUES (?, ?, ?, ?, ?)",
                    new Object[] {
                        new Integer(tx.nextId("seq_coverage")), new Long(policyId), Const.COVERAGES[i],
                        new Long(limits[i]), new Long(parts[i])});
        }
    }

    private static void updateCoverages(Tx tx, long policyId, long limit, long premium) {
        long[] limits = coverageLimits(limit);
        long[] parts = Money.split(premium, Const.COVERAGES.length);
        for (int i = 0; i < Const.COVERAGES.length; i++) {
            int n = tx.update("UPDATE coverage SET limit_cents = ?, premium_cents = ? WHERE policy_id = ? AND coverage_code = ?",
                    new Object[] {new Long(limits[i]), new Long(parts[i]), new Long(policyId), Const.COVERAGES[i]});
            if (n != 1) {
                throw PiException.state("The coverage rows for this policy are incomplete.");
            }
        }
    }

    private static void insertReferral(Tx tx, long policyId, String reasons) {
        String reason = reasons.length() > 200 ? reasons.substring(0, 200) : reasons;
        tx.update("INSERT INTO underwriting_referral (referral_id, policy_id, reason, status_code, created_at) "
                + "VALUES (?, ?, ?, ?, ?)",
                new Object[] {
                    new Integer(tx.nextId("seq_underwriting_referral")), new Long(policyId), reason, "OPEN", Clock.now()});
    }

    private static void insertInvoice(Tx tx, long policyId, long amount, Date dueOn) {
        int id = tx.nextId("seq_invoice");
        String no = tx.nextRef("seq_invoice_no", "INV", 9);
        tx.update("INSERT INTO invoice (invoice_id, invoice_no, policy_id, amount_cents, due_on, status_code, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                new Object[] {
                    new Integer(id), no, new Long(policyId), new Long(amount), dueOn, "OPEN", Clock.now()});
    }

    private static void insertRefund(Tx tx, long policyId, long amount, String reason, String requestedBy) {
        String text = reason.length() > 200 ? reason.substring(0, 200) : reason;
        tx.update("INSERT INTO refund (refund_id, policy_id, amount_cents, reason, status_code, requested_by, approved_by, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                new Object[] {
                    new Integer(tx.nextId("seq_refund")), new Long(policyId), new Long(amount), text, "REQUESTED",
                    requestedBy, Db.NULL_VARCHAR, Clock.now()});
    }

    private static int cap(int requested) {
        int max = Db.config().getInt(Const.CFG_SEARCH_LIMIT, 200);
        if (requested <= 0 || requested > max) {
            return max;
        }
        return requested;
    }
}
