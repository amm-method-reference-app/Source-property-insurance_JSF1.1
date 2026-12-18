package demo.pi.service;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Csv;
import demo.pi.core.Ctx;
import demo.pi.core.PiException;
import demo.pi.core.Validate;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.security.Authz;

/**
 * Read-only reports. Filters are optional; every filter value is validated and bound.
 * Policy and claims reports return at most MAX_ROWS rows.
 */
public final class ReportService {
    /** Row cap for the policy and claims reports (and so for their CSV export). */
    public static final int MAX_ROWS = 5000;

    public static final String BUCKET_CURRENT = "current";
    public static final String BUCKET_1_30 = "1-30";
    public static final String BUCKET_31_60 = "31-60";
    public static final String BUCKET_61_PLUS = "61+";

    private ReportService() {
    }

    /**
     * Filter keys: status_code, state_code (property state), effective_from, effective_to (Dates, both inclusive by day).
     * Keys returned: policy_id, policy_no, customer_no, customer_name, state_code, status_code, effective_on,
     * expires_on, limit_cents, premium_cents.
     */
    public static List policyReport(Ctx ctx, Map filter) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REPORT_READ);
            String status = Validate.get(filter, "status_code");
            String state = Validate.get(filter, "state_code");
            Date from = dateOf(filter, "effective_from", "Effective from");
            Date to = dateOf(filter, "effective_to", "Effective to");

            StringBuffer sql = new StringBuffer(
                    "SELECT p.policy_id, p.policy_no, c.customer_no, c.first_name || ' ' || c.last_name AS customer_name, "
                    + "pr.state_code AS state_code, p.status_code, p.effective_on, p.expires_on, p.limit_cents, p.premium_cents "
                    + "FROM policy p, customer c, property pr "
                    + "WHERE p.customer_id = c.customer_id AND p.property_id = pr.property_id");
            List params = new ArrayList();
            if (status.length() > 0) {
                sql.append(" AND p.status_code = ?");
                params.add(Validate.oneOf(status, "Status", Const.POLICY_STATUSES));
            }
            if (state.length() > 0) {
                sql.append(" AND pr.state_code = ?");
                params.add(Validate.state(state));
            }
            if (from != null) {
                sql.append(" AND p.effective_on >= ?");
                params.add(Clock.startOfDay(from));
            }
            if (to != null) {
                sql.append(" AND p.effective_on < ?");
                params.add(Clock.addDays(Clock.startOfDay(to), 1));
            }
            sql.append(" ORDER BY p.policy_no");
            return tx.query(sql.toString(), params.toArray(), MAX_ROWS);
        } finally {
            tx.close();
        }
    }

    /**
     * Filter keys: status_code, cause_code, reported_from, reported_to (Dates, both inclusive by day).
     * Keys returned: claim_id, claim_no, policy_no, cause_code, status_code, fraud_status, fraud_score, loss_on, reported_on.
     */
    public static List claimsReport(Ctx ctx, Map filter) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REPORT_READ);
            String status = Validate.get(filter, "status_code");
            String cause = Validate.get(filter, "cause_code");
            Date from = dateOf(filter, "reported_from", "Reported from");
            Date to = dateOf(filter, "reported_to", "Reported to");

            StringBuffer sql = new StringBuffer(
                    "SELECT cl.claim_id, cl.claim_no, p.policy_no, cl.cause_code, cl.status_code, cl.fraud_status, "
                    + "cl.fraud_score, cl.loss_on, cl.reported_on "
                    + "FROM claim cl, policy p WHERE cl.policy_id = p.policy_id");
            List params = new ArrayList();
            if (status.length() > 0) {
                sql.append(" AND cl.status_code = ?");
                params.add(Validate.oneOf(status, "Status", Const.CLAIM_STATUSES));
            }
            if (cause.length() > 0) {
                sql.append(" AND cl.cause_code = ?");
                params.add(Validate.oneOf(cause, "Cause", Const.CAUSES));
            }
            if (from != null) {
                sql.append(" AND cl.reported_on >= ?");
                params.add(Clock.startOfDay(from));
            }
            if (to != null) {
                sql.append(" AND cl.reported_on < ?");
                params.add(Clock.addDays(Clock.startOfDay(to), 1));
            }
            sql.append(" ORDER BY cl.claim_no");
            return tx.query(sql.toString(), params.toArray(), MAX_ROWS);
        } finally {
            tx.close();
        }
    }

    /**
     * Unpaid balance of OPEN and OVERDUE invoices, in four rows (always all four, in this order):
     * current (due on or after asOf), 1-30, 31-60, 61+ (days past due at asOf).
     * Keys: bucket (String), count (Integer), balance_cents (Long). Invoices with no balance left are not counted.
     */
    public static List billingAging(Ctx ctx, Date asOf) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REPORT_READ);
            if (asOf == null) {
                throw PiException.validation("As-of date is required.");
            }
            List rows = tx.query(
                    "SELECT i.invoice_id, i.due_on, "
                    + "CAST(i.amount_cents - COALESCE((SELECT SUM(bp.amount_cents) FROM billing_payment bp "
                    + "WHERE bp.invoice_id = i.invoice_id), 0) AS BIGINT) AS balance_cents "
                    + "FROM invoice i WHERE i.status_code IN (?, ?)",
                    new Object[] {"OPEN", "OVERDUE"});

            int[] counts = new int[4];
            long[] sums = new long[4];
            for (Iterator it = rows.iterator(); it.hasNext();) {
                Map r = (Map) it.next();
                long balance = Row.lng(r, "balance_cents");
                if (balance <= 0) {
                    continue;
                }
                int daysPast = Clock.daysBetween(Row.date(r, "due_on"), asOf);
                int b;
                if (daysPast <= 0) {
                    b = 0;
                } else if (daysPast <= 30) {
                    b = 1;
                } else if (daysPast <= 60) {
                    b = 2;
                } else {
                    b = 3;
                }
                counts[b]++;
                sums[b] = demo.pi.core.Money.add(sums[b], balance);
            }
            String[] names = {BUCKET_CURRENT, BUCKET_1_30, BUCKET_31_60, BUCKET_61_PLUS};
            List out = new ArrayList();
            for (int i = 0; i < 4; i++) {
                Map m = new HashMap();
                m.put("bucket", names[i]);
                m.put("count", new Integer(counts[i]));
                m.put("balance_cents", new Long(sums[i]));
                out.add(m);
            }
            return out;
        } finally {
            tx.close();
        }
    }

    /** Job runs grouped by job_name and status. Keys: job_name, status, run_count (Long), rows_total (Long), last_run (Date). */
    public static List operationsSummary(Ctx ctx) {
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REPORT_READ);
            return tx.query("SELECT job_name, status AS status, COUNT(*) AS run_count, SUM(rows_changed) AS rows_total, "
                    + "MAX(started_at) AS last_run FROM job_run GROUP BY job_name, status ORDER BY job_name, status",
                    new Object[0]);
        } finally {
            tx.close();
        }
    }

    /**
     * CSV text of a report: reportName is policies, claims or aging.
     * Filter keys are those of the matching report; aging uses as_of (Date, default now).
     */
    public static String toCsv(Ctx ctx, String reportName, Map filter) {
        String name = reportName == null ? "" : reportName.trim();
        // The permission is checked first so that the report name cannot be probed without it.
        Tx tx = Db.begin();
        try {
            Authz.require(tx, ctx, Const.P_REPORT_READ);
        } finally {
            tx.close();
        }
        if ("policies".equals(name)) {
            return Csv.table(
                    new String[] {"Policy", "Customer no", "Customer", "State", "Status", "Effective", "Expires", "Limit", "Premium"},
                    new String[] {"policy_no", "customer_no", "customer_name", "state_code", "status_code", "effective_on",
                        "expires_on", "limit_cents", "premium_cents"},
                    new String[] {"limit_cents", "premium_cents"},
                    policyReport(ctx, filter));
        }
        if ("claims".equals(name)) {
            return Csv.table(
                    new String[] {"Claim", "Policy", "Cause", "Status", "Fraud status", "Fraud score", "Loss date", "Reported"},
                    new String[] {"claim_no", "policy_no", "cause_code", "status_code", "fraud_status", "fraud_score",
                        "loss_on", "reported_on"},
                    new String[0],
                    claimsReport(ctx, filter));
        }
        if ("aging".equals(name)) {
            Date asOf = dateOf(filter, "as_of", "As of");
            if (asOf == null) {
                asOf = Clock.now();
            }
            return Csv.table(
                    new String[] {"Bucket", "Invoices", "Balance"},
                    new String[] {"bucket", "count", "balance_cents"},
                    new String[] {"balance_cents"},
                    billingAging(ctx, asOf));
        }
        throw PiException.validation("Unknown report. Use policies, claims or aging.");
    }

    // ------------------------------------------------------------------ helpers (private)

    /** A Date from the filter: absent or empty gives null; a Date is used as is; text must be yyyy-mm-dd. */
    private static Date dateOf(Map filter, String key, String label) {
        Object v = filter == null ? null : filter.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof Date) {
            return (Date) v;
        }
        String s = v.toString().trim();
        if (s.length() == 0) {
            return null;
        }
        return Clock.parseDate(s, label);
    }
}
