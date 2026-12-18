package demo.pi.service;

import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Log;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.security.Authz;

/**
 * Billing: invoices, payments, refunds, payment plans and commissions.
 *
 * Integrity rules:
 * <ul>
 * <li>recordPayment locks the invoice row (SELECT ... FOR UPDATE), recomputes the balance from the
 *     payment rows in the same transaction, and refuses an amount above the balance (VALIDATION, which
 *     includes any payment on an already PAID invoice) or a VOID invoice (STATE). The PAID transition is a guarded UPDATE
 *     (... AND status_code IN ('OPEN','OVERDUE')) whose row count is checked.</li>
 * <li>decideRefund locks the refund row and uses a guarded UPDATE (... AND status_code = 'REQUESTED')
 *     so only one of two concurrent approvers can win. Separation of duties: the person who
 *     requested a refund cannot approve or reject it (STATE; checked before the threshold). A refund
 *     above the config value refund.approvalThresholdCents (read through Db.config()) needs role
 *     Manager or Admin to be decided either way (DENIED, also recorded as a DENIED audit row on its own
 *     transaction). A refund at exactly the threshold does not need the higher role.</li>
 * <li>requestRefund: all REQUESTED and APPROVED refunds of a policy together may not exceed the
 *     policy premium (LIMIT). The policy row is locked while the total is checked.</li>
 * <li>createPaymentPlan locks the policy and its invoices, refuses (STATE) when any invoice that
 *     would be voided already has a payment, or when the policy already has a PAID invoice, so the
 *     new invoices always add up to exactly the premium. OPEN and OVERDUE invoices are voided.
 *     Installment i (0-based) is due addMonths(start of today, i).</li>
 * <li>payCommission is a guarded UPDATE (ACCRUED to PAID).</li>
 * <li>Every write is audited in the same transaction.</li>
 * </ul>
 * An invoice is overdue-eligible when it is OPEN, due_on is before the start of the as-of day, and
 * its balance is above zero.
 */
public final class BillingService {
    /** Commission rate for new business in basis points (10%). */
    public static final int COMMISSION_BP = 1000;
    public static final String DEFAULT_AGENT = "AG001";

    private static final String BALANCE_SQL = "i.amount_cents - CAST(COALESCE((SELECT SUM(bp.amount_cents) "
            + "FROM billing_payment bp WHERE bp.invoice_id = i.invoice_id), 0) AS BIGINT)";
    private static final String PAID_SQL = "CAST(COALESCE((SELECT SUM(bp.amount_cents) "
            + "FROM billing_payment bp WHERE bp.invoice_id = i.invoice_id), 0) AS BIGINT)";
    private static final String[] COMMISSION_STATUSES = {"ACCRUED", "PAID", "VOID"};
    private static final String[] REFUND_STATUSES = {"REQUESTED", "APPROVED", "REJECTED"};

    private BillingService() {
    }

    // ------------------------------------------------------------ invoices

    public static List listInvoices(Ctx ctx, Map filter, int limit) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_READ);
            String policyNo = Validate.optional(Validate.get(filter, "policy_no"), "Policy number", 14);
            String status = Validate.optional(Validate.get(filter, "status_code"), "Status", 10);
            if (status != null) {
                status = Validate.oneOf(status.toUpperCase(), "Status", Const.INVOICE_STATUSES);
            }
            boolean overdueOnly = "Y".equalsIgnoreCase(Validate.get(filter, "overdue_only"));
            StringBuffer sql = new StringBuffer(
                    "SELECT i.invoice_id, i.invoice_no, i.policy_id, p.policy_no, i.amount_cents, i.due_on, "
                    + "i.status_code, i.created_at, " + PAID_SQL + " AS paid_cents, " + BALANCE_SQL + " AS balance_cents "
                    + "FROM invoice i, policy p WHERE p.policy_id = i.policy_id");
            List params = new ArrayList();
            if (policyNo != null) {
                sql.append(" AND p.policy_no = ?");
                params.add(policyNo.toUpperCase());
            }
            if (status != null) {
                sql.append(" AND i.status_code = ?");
                params.add(status);
            }
            if (overdueOnly) {
                sql.append(" AND (i.status_code = 'OVERDUE' OR (i.status_code = 'OPEN' AND i.due_on < ?))");
                params.add(Clock.startOfDay(Clock.now()));
            }
            sql.append(" ORDER BY i.due_on, i.invoice_id");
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

    public static Map getInvoice(Ctx ctx, long invoiceId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_READ);
            Map inv = tx.queryOne("SELECT i.invoice_id, i.invoice_no, i.policy_id, p.policy_no, i.amount_cents, i.due_on, "
                    + "i.status_code, i.created_at, " + PAID_SQL + " AS paid_cents, " + BALANCE_SQL + " AS balance_cents "
                    + "FROM invoice i, policy p WHERE i.invoice_id = ? AND p.policy_id = i.policy_id",
                    new Object[] {ref(invoiceId, "Invoice")});
            if (inv == null) {
                throw PiException.notFound("Invoice");
            }
            tx.commit();
            return inv;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List payments(Ctx ctx, long invoiceId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_READ);
            List rows = tx.query("SELECT payment_id, invoice_id, amount_cents, method_code, reference, received_at, "
                    + "received_by FROM billing_payment WHERE invoice_id = ? ORDER BY payment_id",
                    new Object[] {ref(invoiceId, "Invoice")});
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static void recordPayment(Ctx ctx, long invoiceId, long amountCents, String method, String reference) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_WRITE);
            if (amountCents <= 0) {
                throw PiException.validation("A payment must be greater than zero.");
            }
            if (amountCents > Money.MAX_CENTS) {
                throw PiException.validation("The amount is too large.");
            }
            String m = Validate.oneOf(method == null ? "" : method.trim().toUpperCase(), "Payment method",
                    Const.PAY_METHODS);
            String ref = Validate.optional(reference, "Reference", 30);

            Object id = ref(invoiceId, "Invoice");
            List found = tx.query("SELECT invoice_id, invoice_no, amount_cents, status_code FROM invoice "
                    + "WHERE invoice_id = ? FOR UPDATE", new Object[] {id});
            if (found.isEmpty()) {
                throw PiException.notFound("Invoice");
            }
            Map inv = (Map) found.get(0);
            String status = Row.str(inv, "status_code");
            if ("VOID".equals(status)) {
                throw PiException.state("A void invoice cannot take a payment.");
            }
            // A PAID invoice has a balance of zero, so any amount falls through to the balance check below.
            long paid = tx.queryLong("SELECT CAST(COALESCE(SUM(amount_cents), 0) AS BIGINT) FROM billing_payment "
                    + "WHERE invoice_id = ?", new Object[] {id});
            long balance = Row.lng(inv, "amount_cents") - paid;
            if (amountCents > balance) {
                throw PiException.validation("The payment of " + Money.format(amountCents)
                        + " is more than the balance of " + Money.format(balance) + ".");
            }
            tx.update("INSERT INTO billing_payment (payment_id, invoice_id, amount_cents, method_code, reference, "
                    + "received_at, received_by) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_billing_payment")), id, new Long(amountCents), m,
                        ref == null ? (Object) Db.NULL_VARCHAR : (Object) ref, Clock.now(), ctx.getUser()});
            long after = balance - amountCents;
            String detail = Row.str(inv, "invoice_no") + " payment " + Money.format(amountCents) + " by " + m
                    + "; balance " + Money.format(after);
            if (after == 0) {
                int rows = tx.update("UPDATE invoice SET status_code = 'PAID' WHERE invoice_id = ? "
                        + "AND status_code IN ('OPEN', 'OVERDUE')", new Object[] {id});
                if (rows != 1) {
                    throw PiException.state("The invoice changed while the payment was being recorded. Try again.");
                }
                detail = detail + "; marked PAID";
            }
            Audit.ok(tx, ctx.getUser(), "INVOICE_PAYMENT", "invoice", Long.toString(invoiceId), detail);
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ refunds

    public static long requestRefund(Ctx ctx, long policyId, long amountCents, String reason) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_WRITE);
            if (amountCents <= 0) {
                throw PiException.validation("A refund must be greater than zero.");
            }
            if (amountCents > Money.MAX_CENTS) {
                throw PiException.validation("The amount is too large.");
            }
            String why = Validate.required(reason, "Reason", 200);
            Object pid = ref(policyId, "Policy");
            List found = tx.query("SELECT policy_id, policy_no, premium_cents FROM policy WHERE policy_id = ? FOR UPDATE",
                    new Object[] {pid});
            if (found.isEmpty()) {
                throw PiException.notFound("Policy");
            }
            Map p = (Map) found.get(0);
            long premium = Row.lng(p, "premium_cents");
            long open = tx.queryLong("SELECT CAST(COALESCE(SUM(amount_cents), 0) AS BIGINT) FROM refund "
                    + "WHERE policy_id = ? AND status_code IN ('REQUESTED', 'APPROVED')", new Object[] {pid});
            long total = Money.add(open, amountCents);
            if (total > premium) {
                throw PiException.limit("Refunds of " + Money.format(total) + " would exceed the policy premium of "
                        + Money.format(premium) + ".");
            }
            int refundId = tx.nextId("seq_refund");
            tx.update("INSERT INTO refund (refund_id, policy_id, amount_cents, reason, status_code, requested_by, "
                    + "approved_by, created_at) VALUES (?, ?, ?, ?, 'REQUESTED', ?, ?, ?)",
                    new Object[] {new Integer(refundId), pid, new Long(amountCents), why, ctx.getUser(),
                        Db.NULL_VARCHAR, Clock.now()});
            Audit.ok(tx, ctx.getUser(), "REFUND_REQUEST", "refund", Integer.toString(refundId),
                    Row.str(p, "policy_no") + " amount " + Money.format(amountCents));
            tx.commit();
            return refundId;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static void decideRefund(Ctx ctx, long refundId, boolean approve) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REFUND_APPROVE);
            Object id = ref(refundId, "Refund");
            List found = tx.query("SELECT refund_id, policy_id, amount_cents, status_code, requested_by FROM refund "
                    + "WHERE refund_id = ? FOR UPDATE", new Object[] {id});
            if (found.isEmpty()) {
                throw PiException.notFound("Refund");
            }
            Map r = (Map) found.get(0);
            if (!"REQUESTED".equals(Row.str(r, "status_code"))) {
                throw PiException.state("Only a REQUESTED refund can be decided (this one is "
                        + Row.str(r, "status_code") + ").");
            }
            if (ctx.getUser().equals(Row.strOrNull(r, "requested_by"))) {
                throw PiException.state("You requested this refund, so someone else must decide it.");
            }
            long amount = Row.lng(r, "amount_cents");
            long threshold = Db.config().getLong(Const.CFG_REFUND_APPROVAL_CENTS, 500000L);
            boolean senior = "Manager".equals(ctx.getRole()) || "Admin".equals(ctx.getRole());
            if (amount > threshold && !senior) {
                recordDenied(ctx, "refund " + refundId + " above approval threshold, role " + ctx.getRole());
                throw PiException.denied("A refund above " + Money.format(threshold)
                        + " must be approved by a Manager or an Admin.");
            }
            String to = approve ? "APPROVED" : "REJECTED";
            int rows = tx.update("UPDATE refund SET status_code = ?, approved_by = ? WHERE refund_id = ? "
                    + "AND status_code = 'REQUESTED'", new Object[] {to, ctx.getUser(), id});
            if (rows != 1) {
                throw PiException.state("The refund was decided by someone else.");
            }
            Audit.ok(tx, ctx.getUser(), "REFUND_DECIDE", "refund", Long.toString(refundId),
                    to + " amount " + Money.format(amount));
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static List listRefunds(Ctx ctx, String statusCode) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_READ);
            String status = Validate.optional(statusCode, "Status", 10);
            StringBuffer sql = new StringBuffer(
                    "SELECT r.refund_id, r.policy_id, p.policy_no, r.amount_cents, r.reason, r.status_code, "
                    + "r.requested_by, r.approved_by, r.created_at FROM refund r, policy p WHERE p.policy_id = r.policy_id");
            List params = new ArrayList();
            if (status != null) {
                status = Validate.oneOf(status.toUpperCase(), "Status", REFUND_STATUSES);
                sql.append(" AND r.status_code = ?");
                params.add(status);
            }
            sql.append(" ORDER BY r.refund_id DESC");
            List rows = tx.query(sql.toString(), params.toArray(), cap(0));
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ payment plans

    public static int createPaymentPlan(Ctx ctx, long policyId, int installments) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_WRITE);
            if (installments < 2 || installments > 12) {
                throw PiException.validation("Installments must be between 2 and 12.");
            }
            Object pid = ref(policyId, "Policy");
            List found = tx.query("SELECT policy_id, policy_no, status_code, premium_cents FROM policy "
                    + "WHERE policy_id = ? FOR UPDATE", new Object[] {pid});
            if (found.isEmpty()) {
                throw PiException.notFound("Policy");
            }
            Map p = (Map) found.get(0);
            if (!"BOUND".equals(Row.str(p, "status_code"))) {
                throw PiException.state("A payment plan needs a BOUND policy (this one is " + Row.str(p, "status_code") + ").");
            }
            long premium = Row.lng(p, "premium_cents");
            if (premium < installments) {
                throw PiException.validation("The premium is too small to split into " + installments + " installments.");
            }
            List invoices = tx.query("SELECT i.invoice_id, i.invoice_no, i.status_code, "
                    + "CAST((SELECT COUNT(*) FROM billing_payment bp WHERE bp.invoice_id = i.invoice_id) AS BIGINT) AS pay_count "
                    + "FROM invoice i WHERE i.policy_id = ? ORDER BY i.invoice_id FOR UPDATE",
                    new Object[] {pid});
            Iterator it = invoices.iterator();
            while (it.hasNext()) {
                Map inv = (Map) it.next();
                String st = Row.str(inv, "status_code");
                if ("PAID".equals(st)) {
                    throw PiException.state("Invoice " + Row.str(inv, "invoice_no")
                            + " is already paid, so a payment plan for the full premium is not possible.");
                }
                if (("OPEN".equals(st) || "OVERDUE".equals(st)) && Row.lng(inv, "pay_count") > 0) {
                    throw PiException.state("Invoice " + Row.str(inv, "invoice_no")
                            + " already has a payment, so it cannot be replaced by a payment plan.");
                }
            }
            int voided = 0;
            it = invoices.iterator();
            while (it.hasNext()) {
                Map inv = (Map) it.next();
                String st = Row.str(inv, "status_code");
                if ("OPEN".equals(st) || "OVERDUE".equals(st)) {
                    int rows = tx.update("UPDATE invoice SET status_code = 'VOID' WHERE invoice_id = ? "
                            + "AND status_code IN ('OPEN', 'OVERDUE')",
                            new Object[] {new Integer(Row.integer(inv, "invoice_id"))});
                    if (rows != 1) {
                        throw PiException.state("An invoice changed while the plan was being created. Try again.");
                    }
                    voided++;
                }
            }
            long[] parts = Money.split(premium, installments);
            Date now = Clock.now();
            Date today = Clock.startOfDay(now);
            for (int i = 0; i < parts.length; i++) {
                tx.update("INSERT INTO invoice (invoice_id, invoice_no, policy_id, amount_cents, due_on, status_code, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'OPEN', ?)",
                        new Object[] {new Integer(tx.nextId("seq_invoice")), tx.nextRef("seq_invoice_no", "INV", 9), pid,
                            new Long(parts[i]), Clock.addMonths(today, i), now});
            }
            Audit.ok(tx, ctx.getUser(), "PAYMENT_PLAN", "policy", Long.toString(policyId),
                    Row.str(p, "policy_no") + ": " + installments + " installments of a premium of " + Money.format(premium)
                    + "; " + voided + " invoice(s) voided");
            tx.commit();
            return parts.length;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------ commissions

    public static List listCommissions(Ctx ctx, String statusCode) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_READ);
            String status = Validate.optional(statusCode, "Status", 10);
            StringBuffer sql = new StringBuffer(
                    "SELECT c.commission_id, c.policy_id, p.policy_no, c.agent_code, c.amount_cents, c.status_code, "
                    + "c.accrued_at FROM commission c, policy p WHERE p.policy_id = c.policy_id");
            List params = new ArrayList();
            if (status != null) {
                status = Validate.oneOf(status.toUpperCase(), "Status", COMMISSION_STATUSES);
                sql.append(" AND c.status_code = ?");
                params.add(status);
            }
            sql.append(" ORDER BY c.commission_id DESC");
            List rows = tx.query(sql.toString(), params.toArray(), cap(0));
            tx.commit();
            return rows;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    public static void payCommission(Ctx ctx, long commissionId) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_BILLING_WRITE);
            Object id = ref(commissionId, "Commission");
            Map c = tx.queryOne("SELECT commission_id, amount_cents, status_code FROM commission WHERE commission_id = ?",
                    new Object[] {id});
            if (c == null) {
                throw PiException.notFound("Commission");
            }
            int rows = tx.update("UPDATE commission SET status_code = 'PAID' WHERE commission_id = ? AND status_code = 'ACCRUED'",
                    new Object[] {id});
            if (rows != 1) {
                throw PiException.state("Only an ACCRUED commission can be paid.");
            }
            Audit.ok(tx, ctx.getUser(), "COMMISSION_PAY", "commission", Long.toString(commissionId),
                    "paid " + Money.format(Row.lng(c, "amount_cents")));
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** No permission check: called from PolicyService.bind inside its transaction. Inserts a 10% ACCRUED commission. */
    public static void accrueForBindInTx(Tx tx, Ctx ctx, long policyId, long premiumCents) {
        if (premiumCents < 0) {
            throw PiException.validation("The premium cannot be negative.");
        }
        long amount = Money.mulBp(premiumCents, COMMISSION_BP);
        int id = tx.nextId("seq_commission");
        tx.update("INSERT INTO commission (commission_id, policy_id, agent_code, amount_cents, status_code, accrued_at) "
                + "VALUES (?, ?, ?, ?, 'ACCRUED', ?)",
                new Object[] {new Integer(id), ref(policyId, "Policy"), DEFAULT_AGENT, new Long(amount), Clock.now()});
        Audit.ok(tx, ctx.getUser(), "COMMISSION_ACCRUE", "commission", Integer.toString(id),
                "policy " + policyId + " premium " + Money.format(premiumCents) + " commission " + Money.format(amount));
    }

    // ------------------------------------------------------------ overdue job support

    /**
     * No permission check: called by PaymentJob inside the job transaction. OPEN invoices with due_on before
     * the start of the as-of day and a balance above zero become OVERDUE (guarded UPDATE), and each gets an
     * OPEN task. Returns the number of invoices changed.
     */
    public static int markOverdueInTx(Tx tx, Date asOf) {
        Date cutoff = Clock.startOfDay(asOf);
        String user = Db.config().getString("job.user", "batch");
        List due = tx.query("SELECT i.invoice_id, i.invoice_no FROM invoice i WHERE i.status_code = 'OPEN' AND i.due_on < ? "
                + "AND " + BALANCE_SQL + " > 0 ORDER BY i.invoice_id FOR UPDATE",
                new Object[] {cutoff});
        int count = 0;
        Date now = Clock.now();
        Iterator it = due.iterator();
        while (it.hasNext()) {
            Map inv = (Map) it.next();
            Integer id = new Integer(Row.integer(inv, "invoice_id"));
            int rows = tx.update("UPDATE invoice SET status_code = 'OVERDUE' WHERE invoice_id = ? AND status_code = 'OPEN'",
                    new Object[] {id});
            if (rows != 1) {
                continue;
            }
            String no = Row.str(inv, "invoice_no");
            tx.update("INSERT INTO task (task_id, title, task_kind, status_code, due_on, assigned_to, related_type, "
                    + "related_id, created_at, completed_at) VALUES (?, ?, 'COLLECTION', 'OPEN', ?, ?, 'INVOICE', ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_task")), "Collect overdue invoice " + no, cutoff,
                        Db.NULL_VARCHAR, id, now, Db.NULL_TIMESTAMP});
            Audit.ok(tx, user, "INVOICE_OVERDUE", "invoice", id.toString(), no + " marked OVERDUE, task created");
            count++;
        }
        return count;
    }

    // ------------------------------------------------------------ private helpers

    /** Writes a DENIED audit row on its own transaction so it survives the caller's rollback. */
    private static void recordDenied(Ctx ctx, String detail) {
        Tx t2 = null;
        try {
            t2 = Db.begin();
            Audit.write(t2, ctx.getUser(), "REFUND_DECIDE", "refund", null, Const.DENIED, detail);
            t2.commit();
        } catch (RuntimeException e) {
            Log.warn("could not record a denied refund decision");
        } finally {
            if (t2 != null) {
                t2.close();
            }
        }
    }

    private static Object ref(long id, String what) {
        if (id < 1 || id > Integer.MAX_VALUE) {
            throw PiException.notFound(what);
        }
        return new Integer((int) id);
    }

    private static int cap(int limit) {
        int max = Db.config().getInt(Const.CFG_SEARCH_LIMIT, 200);
        if (limit <= 0 || limit > max) {
            return max;
        }
        return limit;
    }
}
