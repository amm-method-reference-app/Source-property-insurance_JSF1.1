package demo.pi.tests;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Const;
import demo.pi.core.Ctx;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.service.Audit;
import demo.pi.service.BillingService;
import demo.pi.service.ClaimService;
import demo.pi.service.PolicyService;
import demo.pi.service.ReinsuranceService;

/**
 * Claims, fraud, billing, refunds, commissions and reinsurance tests. Needs the labelled demo
 * database. Every run creates its own uniquely tagged customer, property, policies, invoices and
 * temporary users (the tag comes from a database sequence), and removes the temporary users at the end.
 *
 * Policies used for most tests are inserted directly with chosen premium, limit and dates so the
 * expected numbers do not depend on the rating tables. Only the "commission accrued on bind" test goes
 * through PolicyService.quote and bind. All expected values marked "hand-worked" were calculated on
 * paper from the rules in the service class comments; they are not results of a run.
 */
public final class ClaimBillingTest {

    private ClaimBillingTest() {
    }

    /** Shared fixture ids and contexts. */
    private static final class Fx {
        String tag;
        String adminName;
        String csrName;
        String billingName;
        String managerName;
        Ctx admin;
        Ctx csr;
        Ctx billing;
        Ctx manager;
        int customer;
        int property;
        int p1;
        int p2;
        int pLow;
        int pPlan;
        int pQuoted;
        int pRefund;
        int pBill;
        long threshold;
        long refundPremium;
        int invOpen;
        int invVoid;
        int invOver;
        int invPlanOld;
        long claimA;
        long claimA2;
        long claimA3;
        long claimB;
        String descA;
        String descB;
    }

    public static void run(TestBase t) throws Exception {
        t.requireDemoDb();
        Fx f = new Fx();
        f.adminName = findAdmin();
        if (f.adminName == null) {
            t.fail("ClaimBilling: no active Admin user in app_user (load the demo data first)");
            return;
        }
        f.admin = new Ctx(f.adminName, "Admin");
        try {
            setup(f);
            fnolAndFraud(t, f);
            claimLifecycle(t, f);
            paymentsAndAtomicity(t, f);
            recoveries(t, f);
            fraudJobSupport(t, f);
            invoices(t, f);
            overdue(t, f);
            refunds(t, f);
            paymentPlan(t, f);
            commissionOnBind(t, f);
            reinsurance(t, f);
            roleDenial(t, f);
        } finally {
            removeUsers(f);
        }
    }

    // ------------------------------------------------------------ fixtures

    private static String findAdmin() {
        Tx tx = Db.begin();
        try {
            Map r = tx.queryOne("SELECT username FROM app_user WHERE role_code = 'Admin' AND active_flag = 'Y' "
                    + "ORDER BY user_id", new Object[0]);
            return r == null ? null : Row.str(r, "username");
        } finally {
            tx.close();
        }
    }

    private static void setup(Fx f) {
        Tx tx = Db.begin();
        try {
            f.tag = Integer.toString(tx.nextId("seq_app_user"));
            f.csrName = "tc_csr_" + f.tag;
            f.billingName = "tc_bill_" + f.tag;
            f.managerName = "tc_mgr_" + f.tag;
            insertUser(tx, f.csrName, "CSR");
            insertUser(tx, f.billingName, "Billing");
            insertUser(tx, f.managerName, "Manager");
            f.csr = new Ctx(f.csrName, "CSR");
            f.billing = new Ctx(f.billingName, "Billing");
            f.manager = new Ctx(f.managerName, "Manager");

            f.threshold = Db.config().getLong(Const.CFG_REFUND_APPROVAL_CENTS, 500000L);
            f.refundPremium = 2L * f.threshold + 1000L;

            Date today = Clock.startOfDay(Clock.now());
            f.customer = insertCustomer(tx, f.tag);
            f.property = insertProperty(tx, f.customer, 100000000L);

            // hand-worked fixtures (premium in cents, limit in cents)
            f.p1 = insertPolicy(tx, f.customer, f.property, "BOUND", Clock.addDays(today, -60), 50000000L, 120000L);
            f.p2 = insertPolicy(tx, f.customer, f.property, "BOUND", Clock.addDays(today, -20), 95000000L, 150000L);
            f.pLow = insertPolicy(tx, f.customer, f.property, "BOUND", Clock.addDays(today, -60), 5000000L, 77777L);
            f.pPlan = insertPolicy(tx, f.customer, f.property, "BOUND", Clock.addDays(today, -1), 50000000L, 100001L);
            f.pQuoted = insertPolicy(tx, f.customer, f.property, "QUOTED", today, 50000000L, 100000L);
            f.pRefund = insertPolicy(tx, f.customer, f.property, "BOUND", Clock.addDays(today, -5), 50000000L, f.refundPremium);
            f.pBill = insertPolicy(tx, f.customer, f.property, "BOUND", Clock.addDays(today, -5), 50000000L, 100000L);

            f.invOpen = insertInvoice(tx, f.pBill, 100000L, Clock.addDays(today, 10), "OPEN");
            f.invVoid = insertInvoice(tx, f.pBill, 5000L, Clock.addDays(today, 10), "VOID");
            f.invOver = insertInvoice(tx, f.pBill, 20000L, Clock.addDays(today, -5), "OPEN");
            f.invPlanOld = insertInvoice(tx, f.pPlan, 100001L, Clock.addDays(today, 20), "OPEN");

            f.descA = "TC" + f.tag + " kitchen fire alpha";
            f.descB = "TC" + f.tag + " basement flood bravo";
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    private static void insertUser(Tx tx, String username, String role) {
        tx.update("INSERT INTO app_user (user_id, username, full_name, role_code, salt_hex, pw_hash_hex, pw_iterations, "
                + "active_flag, failed_count, locked_until, must_change, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 'Y', 0, ?, 'N', ?)",
                new Object[] {new Integer(tx.nextId("seq_app_user")), username, "Test user " + username, role,
                    "00", "00", new Integer(1000), Db.NULL_TIMESTAMP, Clock.now()});
    }

    private static void removeUsers(Fx f) {
        if (f.tag == null) {
            return;
        }
        Tx tx = Db.begin();
        try {
            tx.update("DELETE FROM app_user WHERE username = ? OR username = ? OR username = ?",
                    new Object[] {f.csrName, f.billingName, f.managerName});
            tx.commit();
        } catch (RuntimeException e) {
            tx.rollback();
        } finally {
            tx.close();
        }
    }

    private static int insertCustomer(Tx tx, String tag) {
        int id = tx.nextId("seq_customer");
        tx.update("INSERT INTO customer (customer_id, customer_no, last_name, first_name, email, phone, address1, city, "
                + "state_code, postal_code, status_code, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)",
                new Object[] {new Integer(id), tx.nextRef("seq_customer_no", "C", 7), "TCtest" + tag, "Claim",
                    Db.NULL_VARCHAR, Db.NULL_VARCHAR, "1 Test Way", "Testville", "TX", "00977", Clock.now(), "claimbillingtest"});
        return id;
    }

    private static int insertProperty(Tx tx, int customerId, long tiv) {
        int id = tx.nextId("seq_property");
        tx.update("INSERT INTO property (property_id, customer_id, address1, city, state_code, postal_code, construction_code, "
                + "year_built, sq_ft, protection_class, tiv_cents, flood_zone, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, 'MASONRY', ?, ?, ?, ?, 'X', ?)",
                new Object[] {new Integer(id), new Integer(customerId), "1 Test Way", "Testville", "TX", "00977",
                    new Integer(2010), new Integer(2000), new Integer(3), new Long(tiv), Clock.now()});
        return id;
    }

    private static int insertPolicy(Tx tx, int customerId, int propertyId, String status, Date eff, long limit, long premium) {
        int id = tx.nextId("seq_policy");
        tx.update("INSERT INTO policy (policy_id, policy_no, customer_id, property_id, status_code, term_months, effective_on, "
                + "expires_on, limit_cents, deductible_cents, premium_cents, risk_score, renewed_from_id, cancelled_on, "
                + "created_at, created_by) VALUES (?, ?, ?, ?, ?, 12, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?)",
                new Object[] {new Integer(id), tx.nextRef("seq_policy_no", "P", 9), new Integer(customerId),
                    new Integer(propertyId), status, eff, Clock.addMonths(eff, 12), new Long(limit), new Long(100000L),
                    new Long(premium), Db.NULL_INTEGER, Db.NULL_TIMESTAMP, Clock.now(), "claimbillingtest"});
        return id;
    }

    private static int insertInvoice(Tx tx, int policyId, long amount, Date due, String status) {
        int id = tx.nextId("seq_invoice");
        tx.update("INSERT INTO invoice (invoice_id, invoice_no, policy_id, amount_cents, due_on, status_code, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(id), tx.nextRef("seq_invoice_no", "INV", 9), new Integer(policyId),
                    new Long(amount), due, status, Clock.now()});
        return id;
    }

    // ------------------------------------------------------------ small read helpers

    private static Map row(String sql, Object[] params) {
        Tx tx = Db.begin();
        try {
            return tx.queryOne(sql, params);
        } finally {
            tx.close();
        }
    }

    private static long num(String sql, Object[] params) {
        Tx tx = Db.begin();
        try {
            return tx.queryLong(sql, params);
        } finally {
            tx.close();
        }
    }

    private static List rows(String sql, Object[] params) {
        Tx tx = Db.begin();
        try {
            return tx.query(sql, params);
        } finally {
            tx.close();
        }
    }

    private static String policyNo(int policyId) {
        return Row.str(row("SELECT policy_no FROM policy WHERE policy_id = ?", new Object[] {new Integer(policyId)}), "policy_no");
    }

    private static long newClaim(Ctx ctx, int policyId, Date loss, String cause, String desc) {
        Map in = new HashMap();
        in.put("policy_id", new Long(policyId));
        in.put("loss_on", loss);
        in.put("cause_code", cause);
        in.put("description", desc);
        return ClaimService.fnol(ctx, in);
    }

    private static String claimStatus(Ctx ctx, long claimId) {
        return Row.str(ClaimService.get(ctx, claimId), "status_code");
    }

    private static String fraudStatus(Ctx ctx, long claimId) {
        return Row.str(ClaimService.get(ctx, claimId), "fraud_status");
    }

    private static long paidOf(Ctx ctx, long claimId) {
        return Row.lng(ClaimService.get(ctx, claimId), "paid_cents");
    }

    // ------------------------------------------------------------ FNOL and fraud scoring

    private static void fnolAndFraud(TestBase t, final Fx f) throws Exception {
        t.begin("Claim notice and fraud scoring");
        final Ctx admin = f.admin;
        Date today = Clock.startOfDay(Clock.now());
        final Date lossMinus10 = Clock.addDays(today, -10);

        // FNOL on a bound policy
        f.claimA = newClaim(admin, f.p1, lossMinus10, "FIRE", f.descA);
        Map a = ClaimService.get(admin, f.claimA);
        t.same("OPEN", Row.str(a, "status_code"), "FNOL: new claim is OPEN");
        t.same(policyNo(f.p1), Row.str(a, "policy_no"), "FNOL: claim carries the policy number");
        t.sameNum(50000000L, Row.lng(a, "policy_limit_cents"), "FNOL: policy limit shown on the claim");
        t.ok(Row.str(a, "claim_no").startsWith("CL"), "FNOL: claim number starts with CL");
        boolean noted = false;
        List acts = ClaimService.activities(admin, f.claimA);
        for (int i = 0; i < acts.size(); i++) {
            if ("First notice of loss recorded".equals(Row.str((Map) acts.get(i), "note"))) {
                noted = true;
            }
        }
        t.ok(noted, "FNOL: activity note 'First notice of loss recorded' written");

        // loss-date window and policy state rules
        final long polQuoted = f.pQuoted;
        final long polP1 = f.p1;
        final Date beforeStart = Clock.addDays(today, -61);        // p1 effective_on is today - 60
        final Date afterEnd = Clock.addDays(Clock.addMonths(Clock.addDays(today, -60), 12), 1);
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                newClaim(admin, (int) polP1, beforeStart, "FIRE", "TC window before");
            }
        }, "FNOL: loss before the policy effective date is STATE");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                newClaim(admin, (int) polP1, afterEnd, "FIRE", "TC window after");
            }
        }, "FNOL: loss after the policy expiry date is STATE");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                newClaim(admin, (int) polQuoted, lossMinus10, "FIRE", "TC not bound");
            }
        }, "FNOL: a policy that is not BOUND is STATE");
        t.expectCode("NOT_FOUND", new TestBase.Action() {
            public void run() throws Exception {
                newClaim(admin, 2000000000, lossMinus10, "FIRE", "TC missing policy");
            }
        }, "FNOL: unknown policy is NOT_FOUND");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                newClaim(admin, (int) polP1, lossMinus10, "METEOR", "TC bad cause");
            }
        }, "FNOL: unknown cause is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                newClaim(admin, (int) polP1, lossMinus10, "FIRE", "   ");
            }
        }, "FNOL: blank description is VALIDATION");

        // Fraud scoring (hand-worked, see FraudService class comment).
        // p1: effective today-60, limit 50,000,000, property TIV 100,000,000 (limit is 50%, below 90%).
        // Claim A  loss today-10: 50 days after effective (no LOSS_SOON), no other claims, unique text, ratio 50% => 0.
        t.sameNum(0, Row.integer(a, "fraud_score"), "Fraud (hand-worked): claim A scores 0");
        t.same("NONE", Row.str(a, "fraud_status"), "Fraud (hand-worked): claim A is not flagged");

        // Claim A2 loss today-9, same description as A => REPEAT_TEXT 25 only (one other claim on the policy, not two).
        f.claimA2 = newClaim(admin, f.p1, Clock.addDays(today, -9), "FIRE", f.descA);
        Map a2 = ClaimService.get(admin, f.claimA2);
        t.sameNum(25, Row.integer(a2, "fraud_score"), "Fraud (hand-worked): repeated text scores 25");
        t.same("NONE", Row.str(a2, "fraud_status"), "Fraud (hand-worked): 25 is below the flag threshold");

        // Claim A3 loss today-8, new text => MULTIPLE_CLAIMS_12M 30 (A and A2 are two other claims in the 12 months).
        f.claimA3 = newClaim(admin, f.p1, Clock.addDays(today, -8), "WATER", "TC" + f.tag + " pipe burst charlie");
        Map a3 = ClaimService.get(admin, f.claimA3);
        t.sameNum(30, Row.integer(a3, "fraud_score"), "Fraud (hand-worked): two other claims in 12 months scores 30");
        t.same("NONE", Row.str(a3, "fraud_status"), "Fraud (hand-worked): 30 is below the flag threshold");

        // Claim B on p2: effective today-20, loss today-10 (10 days after: LOSS_SOON_AFTER_BIND 40),
        // limit 95,000,000 is 95% of TIV 100,000,000 (HIGH_LIMIT_RATIO 30), unique text => 70, FLAGGED.
        f.claimB = newClaim(admin, f.p2, lossMinus10, "FIRE", f.descB);
        Map b = ClaimService.get(admin, f.claimB);
        t.sameNum(70, Row.integer(b, "fraud_score"), "Fraud (hand-worked): 40 + 30 = 70");
        t.same("FLAGGED", Row.str(b, "fraud_status"), "Fraud (hand-worked): 70 is at or above 50, so FLAGGED");
        List flags = ClaimService.fraudFlags(admin, f.claimB);
        t.sameNum(2, flags.size(), "Fraud: two flag rows written for claim B");
        int sum = 0;
        boolean soon = false;
        boolean high = false;
        for (int i = 0; i < flags.size(); i++) {
            Map fl = (Map) flags.get(i);
            sum += Row.integer(fl, "points");
            if ("LOSS_SOON_AFTER_BIND".equals(Row.str(fl, "rule_code"))) {
                soon = true;
            }
            if ("HIGH_LIMIT_RATIO".equals(Row.str(fl, "rule_code"))) {
                high = true;
            }
        }
        t.sameNum(70, sum, "Fraud: flag points add up to the score");
        t.ok(soon && high, "Fraud: LOSS_SOON_AFTER_BIND and HIGH_LIMIT_RATIO rows present");

        // Search finds the claim by number.
        Map filter = new HashMap();
        filter.put("claim_no", Row.str(b, "claim_no"));
        List found = ClaimService.search(admin, filter, 10);
        t.sameNum(1, found.size(), "Search: claim found by claim_no");
    }

    // ------------------------------------------------------------ status rules, reserves, review

    private static void claimLifecycle(TestBase t, final Fx f) throws Exception {
        t.begin("Claim lifecycle");
        final Ctx admin = f.admin;
        final long claimA = f.claimA;
        final long claimA3 = f.claimA3;
        final long claimB = f.claimB;

        // invalid transitions are STATE
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.changeStatus(admin, claimA3, "CLOSED", "skip ahead");
            }
        }, "Status: OPEN to CLOSED is STATE");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.changeStatus(admin, claimA3, "APPROVED", "skip ahead");
            }
        }, "Status: OPEN to APPROVED is STATE");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.changeStatus(admin, claimA3, "SETTLED", null);
            }
        }, "Status: unknown status is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.changeStatus(admin, claimA, "DENIED", null);
            }
        }, "Status: DENIED without a note is VALIDATION");
        t.same("OPEN", claimStatus(admin, f.claimA), "Status: claim A unchanged after the refused changes");

        // deny with a note, then close; closed_at is set
        ClaimService.changeStatus(admin, claimA, "DENIED", "Not covered: wear and tear");
        t.same("DENIED", claimStatus(admin, claimA), "Status: OPEN to DENIED with a note");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.changeStatus(admin, claimA, "INVESTIGATING", "reopen");
            }
        }, "Status: DENIED to INVESTIGATING is STATE");
        ClaimService.changeStatus(admin, claimA, "CLOSED", null);
        Map closed = ClaimService.get(admin, claimA);
        t.same("CLOSED", Row.str(closed, "status_code"), "Status: DENIED to CLOSED");
        t.ok(closed.get("closed_at") != null, "Status: closed_at is set on CLOSED");

        // a claim that is not APPROVED cannot be paid
        final long claimA2 = f.claimA2;
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.pay(admin, claimA2, 100L, "Payee", null);
            }
        }, "Pay: an OPEN claim cannot be paid (STATE)");

        // reserves: validation, limit, history
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.setReserve(admin, claimB, "BOGUS", 1000L);
            }
        }, "Reserve: unknown type is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.setReserve(admin, claimB, "INDEMNITY", -1L);
            }
        }, "Reserve: negative amount is VALIDATION");
        t.expectCode("LIMIT", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.setReserve(admin, claimB, "INDEMNITY", 95000001L);
            }
        }, "Reserve: above the policy limit of 95,000,000 is LIMIT");
        ClaimService.setReserve(admin, claimB, "INDEMNITY", 500000L);
        ClaimService.setReserve(admin, claimB, "INDEMNITY", 1000000L);   // history: latest wins
        ClaimService.setReserve(admin, claimB, "EXPENSE", 50000L);
        Map b = ClaimService.get(admin, claimB);
        t.sameNum(1000000L, Row.lng(b, "indemnity_reserve_cents"), "Reserve: latest INDEMNITY reserve is used");
        t.sameNum(50000L, Row.lng(b, "expense_reserve_cents"), "Reserve: EXPENSE reserve tracked separately");
        t.sameNum(3, ClaimService.reserves(admin, claimB).size(), "Reserve: every change is kept as history");

        // fraud: a FLAGGED claim cannot be APPROVED until reviewed
        ClaimService.changeStatus(admin, claimB, "INVESTIGATING", "assigned");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.changeStatus(admin, claimB, "APPROVED", "try");
            }
        }, "Fraud: a FLAGGED claim cannot be APPROVED (STATE)");
        t.same("INVESTIGATING", claimStatus(admin, claimB), "Fraud: refused approval left the status alone");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.reviewFraud(admin, claimA3, true, "not flagged, nothing to review");
            }
        }, "Fraud: reviewing a claim that is not FLAGGED is STATE");
        ClaimService.reviewFraud(admin, claimB, true, "Checked the invoice and photos");
        t.same("CLEARED", fraudStatus(admin, claimB), "Fraud: reviewFraud(cleared) sets CLEARED");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.reviewFraud(admin, claimB, false, "second review");
            }
        }, "Fraud: a second review of a CLEARED claim is STATE");
        ClaimService.changeStatus(admin, claimB, "APPROVED", "approved after review");
        t.same("APPROVED", claimStatus(admin, claimB), "Fraud: after review the claim can be APPROVED");
        boolean reviewNote = false;
        List acts = ClaimService.activities(admin, claimB);
        for (int i = 0; i < acts.size(); i++) {
            if (Row.str((Map) acts.get(i), "note").startsWith("Fraud review: CLEARED")) {
                reviewNote = true;
            }
        }
        t.ok(reviewNote, "Fraud: review wrote an activity note");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.setReserve(admin, claimB, "INDEMNITY", 2000000L);
            }
        }, "Reserve: not allowed once the claim is APPROVED (STATE)");
    }

    // ------------------------------------------------------------ pay, overpay, atomicity

    private static void paymentsAndAtomicity(TestBase t, final Fx f) throws Exception {
        t.begin("Claim payments and atomicity");
        final Ctx admin = f.admin;
        final long claimB = f.claimB;
        // claim B: INDEMNITY reserve 1,000,000, policy limit 95,000,000, APPROVED, fraud CLEARED

        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.pay(admin, claimB, 0L, "Payee", null);
            }
        }, "Pay: zero amount is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.pay(admin, claimB, 100L, "  ", null);
            }
        }, "Pay: blank payee is VALIDATION");

        ClaimService.pay(admin, claimB, 600000L, "Pat Payee", "CHK-1");
        t.sameNum(600000L, paidOf(admin, claimB), "Pay: first payment of 600,000 recorded");

        // overpay against the reserve: 600,000 + 500,000 > 1,000,000
        final long payRows = num("SELECT COUNT(*) FROM claim_payment WHERE claim_id = ?", new Object[] {new Integer((int) claimB)});
        t.expectCode("LIMIT", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.pay(admin, claimB, 500000L, "Pat Payee", "CHK-2");
            }
        }, "Pay: more than the INDEMNITY reserve is LIMIT");
        t.sameNum(600000L, paidOf(admin, claimB), "Atomicity: a refused overpayment leaves the paid total unchanged");
        t.sameNum(payRows, num("SELECT COUNT(*) FROM claim_payment WHERE claim_id = ?", new Object[] {new Integer((int) claimB)}),
                "Atomicity: a refused overpayment adds no payment row");

        // Atomicity: payment inserted, then a later statement in the same transaction fails; nothing may remain.
        long auditBefore = num("SELECT COUNT(*) FROM audit_log WHERE action_code = 'CLAIM_PAY' AND entity_id = ?",
                new Object[] {Long.toString(claimB)});
        Tx tx = Db.begin();
        boolean failed = false;
        try {
            ClaimService.payInTx(tx, admin, claimB, 100000L, "Atomic Payee", null);
            // outcome is VARCHAR(10): this value is too long, so the statement fails after the payment was written
            Audit.write(tx, f.adminName, "TEST", "claim", Long.toString(claimB), "THIS-OUTCOME-IS-TOO-LONG", "forced failure");
            tx.commit();
        } catch (PiException e) {
            failed = true;
            tx.rollback();
        } finally {
            tx.close();
        }
        t.ok(failed, "Atomicity: the forced failure was raised");
        t.sameNum(600000L, paidOf(admin, claimB), "Atomicity: a failing payment transaction leaves the paid total unchanged");
        t.sameNum(payRows, num("SELECT COUNT(*) FROM claim_payment WHERE claim_id = ?", new Object[] {new Integer((int) claimB)}),
                "Atomicity: the rolled-back payment row is gone");
        t.sameNum(auditBefore, num("SELECT COUNT(*) FROM audit_log WHERE action_code = 'CLAIM_PAY' AND entity_id = ?",
                new Object[] {Long.toString(claimB)}), "Atomicity: the rolled-back payment audit row is gone");

        // pay up to exactly the reserve, then one more cent is refused
        ClaimService.pay(admin, claimB, 400000L, "Pat Payee", null);
        t.sameNum(1000000L, paidOf(admin, claimB), "Pay: paying exactly up to the reserve is allowed");
        t.expectCode("LIMIT", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.pay(admin, claimB, 1L, "Pat Payee", null);
            }
        }, "Pay: one cent above the reserve is LIMIT");
        t.sameNum(2, ClaimService.payments(admin, claimB).size(), "Pay: two payments listed");
    }

    private static void recoveries(TestBase t, final Fx f) throws Exception {
        t.begin("Recoveries");
        final Ctx admin = f.admin;
        final long claimB = f.claimB;
        // paid total is 1,000,000
        t.expectCode("LIMIT", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.recover(admin, claimB, "Salvage Co", 1000001L);
            }
        }, "Recover: more than the amount paid is LIMIT");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.recover(admin, claimB, "Salvage Co", 0L);
            }
        }, "Recover: zero is VALIDATION");
        ClaimService.recover(admin, claimB, "Salvage Co", 300000L);
        t.expectCode("LIMIT", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.recover(admin, claimB, "Subrogation", 700001L);
            }
        }, "Recover: 300,000 + 700,001 exceeds 1,000,000 paid (LIMIT)");
        ClaimService.recover(admin, claimB, "Subrogation", 700000L);
        t.sameNum(1000000L, Row.lng(ClaimService.get(admin, claimB), "recovered_cents"),
                "Recover: total recovered may equal total paid");
        t.sameNum(2, ClaimService.recoveries(admin, claimB).size(), "Recover: two recovery rows");
    }

    private static void fraudJobSupport(TestBase t, Fx f) throws Exception {
        t.begin("Fraud review support");
        // Runs in a transaction that is rolled back, so the shared demo data is not changed.
        Tx tx = Db.begin();
        try {
            int again = demo.pi.service.FraudService.evaluateInTx(tx, f.claimA3, f.adminName);
            t.sameNum(30, again, "Fraud: re-evaluating claim A3 gives the same score (30)");
            int changed = demo.pi.service.FraudService.reviewAllInTx(tx, f.admin);
            t.ok(changed >= 0, "Fraud: reviewAllInTx runs");
            Map a3 = tx.queryOne("SELECT fraud_score, fraud_status FROM claim WHERE claim_id = ?",
                    new Object[] {new Integer((int) f.claimA3)});
            t.sameNum(30, Row.integer(a3, "fraud_score"), "Fraud: reviewAllInTx keeps claim A3 at 30");
            Map b = tx.queryOne("SELECT fraud_score, fraud_status FROM claim WHERE claim_id = ?",
                    new Object[] {new Integer((int) f.claimB)});
            t.same("CLEARED", Row.str(b, "fraud_status"), "Fraud: a reviewed (CLEARED) claim is not re-flagged");
            t.sameNum(70, Row.integer(b, "fraud_score"), "Fraud: a reviewed claim keeps its stored score");
        } finally {
            tx.rollback();
            tx.close();
        }
    }

    // ------------------------------------------------------------ invoices

    private static void invoices(TestBase t, final Fx f) throws Exception {
        t.begin("Invoices and payments");
        final Ctx billing = f.billing;
        final long inv = f.invOpen;
        final long invVoid = f.invVoid;

        Map i0 = BillingService.getInvoice(billing, inv);
        t.sameNum(100000L, Row.lng(i0, "balance_cents"), "Invoice: new invoice balance equals the amount");

        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.recordPayment(billing, inv, 0L, "CHECK", null);
            }
        }, "Invoice: zero payment is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.recordPayment(billing, inv, 100L, "BITCOIN", null);
            }
        }, "Invoice: unknown payment method is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.recordPayment(billing, inv, 100001L, "CHECK", null);
            }
        }, "Invoice: paying more than the balance is VALIDATION");

        BillingService.recordPayment(billing, inv, 40000L, "CHECK", "T-REF-1");
        Map i1 = BillingService.getInvoice(billing, inv);
        t.sameNum(60000L, Row.lng(i1, "balance_cents"), "Invoice: balance after a partial payment (100,000 - 40,000)");
        t.same("OPEN", Row.str(i1, "status_code"), "Invoice: still OPEN with a balance");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.recordPayment(billing, inv, 60001L, "CARD", null);
            }
        }, "Invoice: overpaying the remaining balance is VALIDATION");
        t.sameNum(60000L, Row.lng(BillingService.getInvoice(billing, inv), "balance_cents"),
                "Invoice: a refused overpayment leaves the balance unchanged");

        BillingService.recordPayment(billing, inv, 60000L, "EFT", null);
        Map i2 = BillingService.getInvoice(billing, inv);
        t.sameNum(0L, Row.lng(i2, "balance_cents"), "Invoice: balance is zero after paying the rest");
        t.same("PAID", Row.str(i2, "status_code"), "Invoice: a zero balance marks the invoice PAID");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.recordPayment(billing, inv, 1L, "CASH", null);
            }
        }, "Invoice: any payment on a PAID invoice is VALIDATION");
        t.sameNum(2, BillingService.payments(billing, inv).size(), "Invoice: two payments listed");

        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.recordPayment(billing, invVoid, 100L, "CHECK", null);
            }
        }, "Invoice: a payment on a VOID invoice is STATE");
        t.expectCode("NOT_FOUND", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.recordPayment(billing, 2000000000L, 100L, "CHECK", null);
            }
        }, "Invoice: unknown invoice is NOT_FOUND");
    }

    private static void overdue(TestBase t, Fx f) throws Exception {
        t.begin("Overdue invoices");
        // listing: the overdue-only filter shows invOver (OPEN, due 5 days ago) and not the not-yet-due invoice
        Map filter = new HashMap();
        filter.put("policy_no", policyNo(f.pBill));
        filter.put("overdue_only", "Y");
        List over = BillingService.listInvoices(f.billing, filter, 50);
        t.sameNum(1, over.size(), "Overdue: exactly one past-due invoice listed for the policy");
        if (over.size() == 1) {
            t.sameNum(f.invOver, Row.lng((Map) over.get(0), "invoice_id"), "Overdue: it is the past-due invoice");
        }

        // markOverdueInTx in a transaction that is rolled back (other demo invoices are not changed)
        Tx tx = Db.begin();
        try {
            int n = BillingService.markOverdueInTx(tx, Clock.now());
            t.ok(n >= 1, "Overdue: markOverdueInTx changed at least the fixture invoice");
            Map inv = tx.queryOne("SELECT invoice_no, status_code FROM invoice WHERE invoice_id = ?",
                    new Object[] {new Integer(f.invOver)});
            t.same("OVERDUE", Row.str(inv, "status_code"), "Overdue: past-due invoice becomes OVERDUE");
            Map notDue = tx.queryOne("SELECT status_code FROM invoice WHERE invoice_id = ?",
                    new Object[] {new Integer(f.invPlanOld)});
            t.same("OPEN", Row.str(notDue, "status_code"), "Overdue: an invoice not yet due stays OPEN");
            long tasks = tx.queryLong("SELECT COUNT(*) FROM task WHERE title = ? AND status_code = 'OPEN'",
                    new Object[] {"Collect overdue invoice " + Row.str(inv, "invoice_no")});
            t.sameNum(1, tasks, "Overdue: one OPEN collection task created");
            int second = BillingService.markOverdueInTx(tx, Clock.now());
            t.sameNum(0, second, "Overdue: a second run changes nothing");
        } finally {
            tx.rollback();
            tx.close();
        }
    }

    // ------------------------------------------------------------ refunds

    private static void refunds(TestBase t, final Fx f) throws Exception {
        t.begin("Refunds");
        final Ctx admin = f.admin;
        final Ctx billing = f.billing;
        final Ctx manager = f.manager;
        final Ctx csr = f.csr;
        final long thr = f.threshold;
        final long policy = f.pRefund;
        if (thr < 1) {
            t.fail("Refund: the configured threshold must be at least 1 cent for this test");
            return;
        }

        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.requestRefund(admin, policy, 0L, "reason");
            }
        }, "Refund: zero amount is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.requestRefund(admin, policy, 100L, " ");
            }
        }, "Refund: blank reason is VALIDATION");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.requestRefund(csr, policy, 100L, "csr cannot request");
            }
        }, "Refund: CSR lacks billing.write (DENIED)");

        final long r1 = BillingService.requestRefund(admin, f.pRefund, thr, "TC refund at the threshold");
        final long r2 = BillingService.requestRefund(admin, f.pRefund, thr + 1L, "TC refund just above the threshold");
        final long refundPremium = f.refundPremium;
        t.expectCode("LIMIT", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.requestRefund(admin, policy, refundPremium, "more than the premium in total");
            }
        }, "Refund: open refunds beyond the premium are LIMIT");

        // separation of duties
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.decideRefund(admin, r1, true);
            }
        }, "Refund: the requester cannot decide their own refund (STATE)");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.decideRefund(csr, r1, true);
            }
        }, "Refund: CSR lacks refund.approve (DENIED)");

        // threshold: above it needs Manager or Admin
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.decideRefund(billing, r2, true);
            }
        }, "Refund: a Billing user cannot approve above the threshold (DENIED)");
        t.same("REQUESTED", refundStatus(f, r2), "Refund: a denied decision leaves the refund REQUESTED");

        BillingService.decideRefund(billing, r1, true);
        t.same("APPROVED", refundStatus(f, r1), "Refund: a Billing user can approve an amount equal to the threshold");
        t.same(f.billingName, Row.str(row("SELECT approved_by FROM refund WHERE refund_id = ?", new Object[] {new Integer((int) r1)}),
                "approved_by"), "Refund: approver recorded");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.decideRefund(manager, r1, true);
            }
        }, "Refund: an already APPROVED refund cannot be decided again (STATE)");

        BillingService.decideRefund(manager, r2, true);
        t.same("APPROVED", refundStatus(f, r2), "Refund: a Manager can approve above the threshold");

        // rejection path (small amount; premium room left is 2*thr + 1000 - (2*thr + 1) = 999)
        long r3 = BillingService.requestRefund(admin, f.pRefund, 500L, "TC small refund to reject");
        BillingService.decideRefund(billing, r3, false);
        t.same("REJECTED", refundStatus(f, r3), "Refund: reject path");

        List requested = BillingService.listRefunds(billing, "REQUESTED");
        boolean stillListed = false;
        for (int i = 0; i < requested.size(); i++) {
            long id = Row.lng((Map) requested.get(i), "refund_id");
            if (id == r1 || id == r2 || id == r3) {
                stillListed = true;
            }
        }
        t.ok(!stillListed, "Refund: decided refunds are not listed as REQUESTED");
    }

    private static String refundStatus(Fx f, long refundId) {
        return Row.str(row("SELECT status_code FROM refund WHERE refund_id = ?", new Object[] {new Integer((int) refundId)}),
                "status_code");
    }

    // ------------------------------------------------------------ payment plan

    private static void paymentPlan(TestBase t, final Fx f) throws Exception {
        t.begin("Payment plans");
        final Ctx billing = f.billing;
        final long plan = f.pPlan;
        final long quoted = f.pQuoted;

        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.createPaymentPlan(billing, plan, 1);
            }
        }, "Plan: one installment is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.createPaymentPlan(billing, plan, 13);
            }
        }, "Plan: thirteen installments is VALIDATION");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.createPaymentPlan(billing, quoted, 3);
            }
        }, "Plan: a policy that is not BOUND is STATE");

        // hand-worked: premium 100,001 in 3 parts = 33,334 + 33,334 + 33,333
        int n = BillingService.createPaymentPlan(billing, plan, 3);
        t.sameNum(3, n, "Plan: three invoices created");
        long[] expected = Money.split(100001L, 3);
        t.sameNum(33334L, expected[0], "Plan (hand-worked): first part 33,334");
        t.sameNum(33334L, expected[1], "Plan (hand-worked): second part 33,334");
        t.sameNum(33333L, expected[2], "Plan (hand-worked): third part 33,333");

        Object[] p = new Object[] {new Integer(f.pPlan)};
        List open = rows("SELECT amount_cents, due_on FROM invoice WHERE policy_id = ? AND status_code = 'OPEN' ORDER BY invoice_id", p);
        t.sameNum(3, open.size(), "Plan: three OPEN invoices");
        long total = 0L;
        for (int i = 0; i < open.size() && i < 3; i++) {
            long amt = Row.lng((Map) open.get(i), "amount_cents");
            total += amt;
            t.sameNum(expected[i], amt, "Plan: installment " + (i + 1) + " amount");
        }
        t.sameNum(100001L, total, "Plan: the installments add up to the premium");
        if (open.size() == 3) {
            Date today = Clock.startOfDay(Clock.now());
            t.same(today, Row.date((Map) open.get(0), "due_on"), "Plan: first installment due today");
            t.same(Clock.addMonths(today, 1), Row.date((Map) open.get(1), "due_on"), "Plan: second installment due in one month");
        }
        t.same("VOID", Row.str(row("SELECT status_code FROM invoice WHERE invoice_id = ?",
                new Object[] {new Integer(f.invPlanOld)}), "status_code"), "Plan: the earlier OPEN invoice is voided");
    }

    // ------------------------------------------------------------ commission on bind (uses PolicyService)

    private static void commissionOnBind(TestBase t, final Fx f) throws Exception {
        t.begin("Commission on bind");
        long policyId;
        try {
            Map in = new HashMap();
            in.put("limit_cents", new Long(20000000L));
            in.put("deductible_cents", new Long(100000L));
            in.put("term_months", new Integer(12));
            in.put("effective_on", Clock.startOfDay(Clock.now()));
            policyId = PolicyService.quote(f.admin, f.customer, f.property, in);
            String st = Row.str(PolicyService.get(f.admin, policyId), "status_code");
            if (!"QUOTED".equals(st)) {
                t.fail("Commission: the quote came back " + st + ", so it cannot be bound for this test");
                return;
            }
            PolicyService.bind(f.admin, policyId);
        } catch (PiException e) {
            t.fail("Commission: could not quote and bind a policy: " + e.getCode() + " " + e.getMessage());
            return;
        }
        long premium = Row.lng(PolicyService.get(f.admin, policyId), "premium_cents");
        // 10 percent = 1000 bp, half up: premium * 1000 / 10000
        long expected = Money.mulBp(premium, 1000L);
        List rows = rows("SELECT commission_id, agent_code, amount_cents, status_code FROM commission WHERE policy_id = ?",
                new Object[] {new Integer((int) policyId)});
        t.sameNum(1, rows.size(), "Commission: one commission row after bind");
        if (rows.size() != 1) {
            return;
        }
        final Map c = (Map) rows.get(0);
        t.same("AG001", Row.str(c, "agent_code"), "Commission: agent AG001");
        t.sameNum(expected, Row.lng(c, "amount_cents"), "Commission: 10% of the premium " + premium + " is " + expected);
        t.same("ACCRUED", Row.str(c, "status_code"), "Commission: ACCRUED on bind");

        final Ctx billing = f.billing;
        final long cid = Row.lng(c, "commission_id");
        BillingService.payCommission(billing, cid);
        t.same("PAID", Row.str(row("SELECT status_code FROM commission WHERE commission_id = ?",
                new Object[] {new Integer((int) cid)}), "status_code"), "Commission: ACCRUED to PAID");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.payCommission(billing, cid);
            }
        }, "Commission: paying twice is STATE");
    }

    // ------------------------------------------------------------ reinsurance

    private static void reinsurance(TestBase t, final Fx f) throws Exception {
        t.begin("Reinsurance");
        final Ctx admin = f.admin;
        final Ctx csr = f.csr;
        final Date today = Clock.startOfDay(Clock.now());
        final String code = "TC" + f.tag;

        final Map in = new HashMap();
        in.put("treaty_code", code);
        in.put("name", "Test quota share " + f.tag);
        in.put("retention_cents", new Long(10000000L));
        in.put("limit_cents", new Long(1000000000L));
        in.put("share_bp", new Integer(4000));
        in.put("effective_on", today);

        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                ReinsuranceService.createTreaty(csr, in);
            }
        }, "Treaty: CSR lacks reinsurance.manage (DENIED)");
        final Map bad = new HashMap(in);
        bad.put("treaty_code", code + "X");
        bad.put("share_bp", new Integer(0));
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ReinsuranceService.createTreaty(admin, bad);
            }
        }, "Treaty: share of 0 bp is VALIDATION");

        long treatyId = ReinsuranceService.createTreaty(admin, in);
        t.expectCode("CONFLICT", new TestBase.Action() {
            public void run() throws Exception {
                ReinsuranceService.createTreaty(admin, in);
            }
        }, "Treaty: duplicate treaty code is CONFLICT");

        int n = ReinsuranceService.cedeBoundPolicies(admin, treatyId);
        t.ok(n >= 6, "Cession: at least the six BOUND fixture policies were ceded (got " + n + ")");
        List ces = ReinsuranceService.listCessions(admin, treatyId);
        t.sameNum(n, ces.size(), "Cession: one cession row per ceded policy");

        // hand-worked, retention 10,000,000 and share 4000 bp (40%):
        //   p1    limit 50,000,000 > retention, premium 120,000 -> 120,000 * 4000 / 10000 = 48,000
        //   pPlan limit 50,000,000 > retention, premium 100,001 -> 400,004,000 / 10000 = 40,000.4 -> 40,000
        //   pLow  limit  5,000,000 <= retention                 -> 0
        t.sameNum(48000L, cededFor(ces, f.p1), "Cession (hand-worked): premium 120,000 at 40% cedes 48,000");
        t.sameNum(40000L, cededFor(ces, f.pPlan), "Cession (hand-worked): premium 100,001 at 40% cedes 40,000 (rounded)");
        t.sameNum(0L, cededFor(ces, f.pLow), "Cession (hand-worked): limit within retention cedes 0");
        t.sameNum(-1L, cededFor(ces, f.pQuoted), "Cession: a QUOTED policy is not ceded");
        t.sameNum(Money.mulBp(120000L, 4000L), cededFor(ces, f.p1), "Cession: matches Money.mulBp");

        t.sameNum(0, ReinsuranceService.cedeBoundPolicies(admin, treatyId), "Cession: a second run cedes nothing new");
    }

    private static long cededFor(List cessions, int policyId) {
        for (int i = 0; i < cessions.size(); i++) {
            Map c = (Map) cessions.get(i);
            if (Row.lng(c, "policy_id") == (long) policyId) {
                return Row.lng(c, "ceded_cents");
            }
        }
        return -1L;
    }

    // ------------------------------------------------------------ role denial

    private static void roleDenial(TestBase t, final Fx f) throws Exception {
        t.begin("Role denial");
        final Ctx csr = f.csr;
        final long claimB = f.claimB;
        final long claimA3 = f.claimA3;
        final long paidBefore = paidOf(f.admin, claimB);
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.pay(csr, claimB, 100L, "Pat Payee", null);
            }
        }, "Role: a CSR cannot pay a claim (DENIED)");
        t.sameNum(paidBefore, paidOf(f.admin, claimB), "Role: the denied payment changed nothing");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.setReserve(csr, claimA3, "INDEMNITY", 100L);
            }
        }, "Role: a CSR cannot set a reserve (DENIED)");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                ClaimService.changeStatus(csr, claimA3, "INVESTIGATING", null);
            }
        }, "Role: a CSR cannot change claim status (DENIED)");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                BillingService.recordPayment(csr, 1L, 100L, "CHECK", null);
            }
        }, "Role: a CSR cannot record an invoice payment (DENIED)");
        long denied = num("SELECT COUNT(*) FROM audit_log WHERE user_name = ? AND outcome = 'DENIED'",
                new Object[] {f.csrName});
        t.ok(denied >= 4, "Role: denied attempts were audited (found " + denied + ")");
    }
}
