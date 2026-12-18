package demo.pi.tests;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import demo.pi.core.Clock;
import demo.pi.core.Ctx;
import demo.pi.core.PiException;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.rating.RatingService;
import demo.pi.service.CustomerService;
import demo.pi.service.PolicyService;
import demo.pi.service.PropertyService;
import demo.pi.service.UnderwritingService;

/**
 * Slice B tests: customers, properties, rating, quote, bind, referral, endorse, cancel,
 * reinstate, renew, expire, role denial and atomicity. Needs the demo database and a seeded
 * Admin user named admin1. Each run creates its own uniquely named customers; the rows stay
 * in the demo database afterwards (this is a demo datastore, not cleaned up).
 *
 * Hand-worked values are expectations written before running, not results. Nothing here
 * has been run.
 */
public class CustomerPolicyTest {
    private static final String CLEAN_POSTAL = "99901";
    private static final String MORATORIUM_POSTAL = "99977";
    private static final long TIV = 30000000L;

    private CustomerPolicyTest() {
    }

    public static void run(TestBase t) throws Exception {
        t.requireDemoDb();
        Ctx admin = adminCtx(t);
        if (admin == null) {
            return;
        }
        Ctx readOnly = readOnlyCtx(admin);
        if (readOnly == null) {
            t.fail("No active ReadOnly user exists; run the seed first.");
            return;
        }
        String tag = Long.toString(Clock.now().getTime());

        try {
            rating(t, admin, tag);
        } catch (Exception e) {
            t.fail("rating section threw " + e);
        }
        try {
            customers(t, admin, tag);
        } catch (Exception e) {
            t.fail("customer section threw " + e);
        }
        try {
            properties(t, admin, tag);
        } catch (Exception e) {
            t.fail("property section threw " + e);
        }
        try {
            lifecycle(t, admin, readOnly, tag);
        } catch (Exception e) {
            t.fail("lifecycle section threw " + e);
        }
        try {
            referrals(t, admin, readOnly, tag);
        } catch (Exception e) {
            t.fail("referral section threw " + e);
        }
        try {
            renewal(t, admin, readOnly, tag);
        } catch (Exception e) {
            t.fail("renewal section threw " + e);
        }
        try {
            expiry(t, admin, readOnly, tag);
        } catch (Exception e) {
            t.fail("expiry section threw " + e);
        }
        try {
            denial(t, admin, readOnly, tag);
        } catch (Exception e) {
            t.fail("role denial section threw " + e);
        }
        try {
            atomicity(t, admin, tag);
        } catch (Exception e) {
            t.fail("atomicity section threw " + e);
        }
    }

    // ------------------------------------------------------------------ rating

    /*
     * Hand-worked expected premium (not a run result). Property: tiv 30,000,000 cents, MASONRY,
     * protection class 3, flood X, built 2010, postal 99901. Limit 30,000,000, deductible 100,000, 12 months.
     *   base  = mulBp(30,000,000, 35)  = 1,050,000,000 / 10000                    = 105,000
     *   p1    = mulBp(105,000, 10000)  (CONSTRUCTION_MASONRY)                     = 105,000
     *   p2    = mulBp(105,000, 9000)   (PROTECTION_1_4)  = 945,000,000+5000 / 10000 = 94,500
     *   p3    = mulBp(94,500, 10000)   (FLOOD_X)                                  = 94,500
     *   p4    = mulBp(94,500, 9700)    (DED_1000, deductible 100,000 is in 100,000..249,999)
     *           = (916,650,000+5000) / 10000 = 91,665 (exactly 91,665.0 before the half-up step)
     *   prem  = mulBp(91,665, 10000)   (TERM_12)                                  = 91,665
     * Six months: mulBp(91,665, 5500) = 504,157,500+5000 / 10000 = 50,416 (50,416.25).
     * Deductible 250,000 (DED_2500, 9300): mulBp(94,500, 9300) = 878,850,000+5000 / 10000 = 87,885.
     * risk_score (2026 rating date, age 16): MASONRY 10 + (3-1)*3 = 6 + flood X 0 + age under 25 = 0
     *   + tiv not above 100,000,000 = 0 -> 16.
     */
    private static void rating(TestBase t, Ctx admin, String tag) throws Exception {
        t.begin("CustomerPolicyTest rating");
        final Date on = Clock.parseDate("2026-06-01", "on");
        final Map prop = propMap("MASONRY", 3, "X", 2010, TIV, CLEAN_POSTAL);

        Map r = rateOnly(prop, TIV, 100000L, 12, on);
        t.same(new Long(91665L), r.get("premium_cents"), "hand-worked 12-month premium");
        t.same(new Integer(16), r.get("risk_score"), "hand-worked risk score");
        t.same("", r.get("referral_reasons"), "no referral for the plain property");
        t.same(new Long(105000L), r.get("base_cents"), "hand-worked base premium");
        t.same(new Integer(10000), r.get("construction_factor_bp"), "masonry factor");
        t.same(new Integer(9000), r.get("protection_factor_bp"), "protection 1-4 factor");
        t.same(new Integer(10000), r.get("flood_factor_bp"), "flood X factor");
        t.same(new Integer(9700), r.get("deductible_factor_bp"), "DED_1000 factor");
        t.same(new Integer(10000), r.get("term_factor_bp"), "TERM_12 factor");

        Map six = rateOnly(prop, TIV, 100000L, 6, on);
        t.same(new Long(50416L), six.get("premium_cents"), "hand-worked 6-month premium");
        Map ded = rateOnly(prop, TIV, 250000L, 12, on);
        t.same(new Long(87885L), ded.get("premium_cents"), "hand-worked premium with 2,500 deductible");

        Map again = rateOnly(prop, TIV, 100000L, 12, on);
        t.same(r.get("premium_cents"), again.get("premium_cents"), "calculate is deterministic");

        // High risk: FRAME 25 + class 10 = 27 + flood A 25 + age 126 (15) = 92, which is at or above 40.
        Map risky = rateOnly(propMap("FRAME", 10, "A", 1900, TIV, CLEAN_POSTAL), TIV, 100000L, 12, on);
        t.same(new Integer(92), risky.get("risk_score"), "hand-worked high risk score");
        t.ok(Row.str(risky, "referral_reasons").indexOf("Risk score 92") >= 0, "high score gives a referral reason");

        // TIV above 2,000,000,000 cents is referred (MASONRY 10 + class 1 0 + X 0 + age 0 + tiv 8 = 18).
        Map big = rateOnly(propMap("MASONRY", 1, "X", 2020, 2500000000L, CLEAN_POSTAL), 2500000000L, 100000L, 12, on);
        t.same(new Integer(18), big.get("risk_score"), "hand-worked score for a very large TIV");
        t.ok(Row.str(big, "referral_reasons").indexOf("Total insured value") >= 0, "large TIV gives a referral reason");

        // Moratorium forces a referral.
        UnderwritingService.addMoratorium(admin, MORATORIUM_POSTAL, "Test moratorium " + tag,
                Clock.parseDate("2000-01-01", "start"), Clock.parseDate("2100-01-01", "end"));
        Map mor = rateOnly(propMap("MASONRY", 3, "X", 2010, TIV, MORATORIUM_POSTAL), TIV, 100000L, 12, on);
        t.ok(Row.str(mor, "referral_reasons").indexOf("Moratorium") >= 0, "moratorium forces a referral");
        t.same(new Long(91665L), mor.get("premium_cents"), "moratorium does not change the premium");
        t.ok(containsPostal(UnderwritingService.listMoratoria(admin), MORATORIUM_POSTAL), "moratorium is listed");

        // Validation.
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                rateOnly(prop, TIV + 1L, 100000L, 12, on);
            }
        }, "limit above TIV is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                rateOnly(prop, TIV, TIV, 12, on);
            }
        }, "deductible equal to the limit is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                rateOnly(prop, TIV, 100000L, 7, on);
            }
        }, "term of 7 months is VALIDATION");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                rateOnly(prop, 0L, 0L, 12, on);
            }
        }, "zero limit is VALIDATION");
    }

    // ------------------------------------------------------------------ customers

    private static void customers(final TestBase t, final Ctx admin, String tag) throws Exception {
        t.begin("CustomerPolicyTest customers");
        final String last = "Zc" + tag;
        final Map in = customerMap(last, "Ann", CLEAN_POSTAL);
        long id1 = CustomerService.create(admin, in);
        t.ok(id1 > 0, "customer created");
        Map c = CustomerService.get(admin, id1);
        t.ok(Row.str(c, "customer_no").startsWith("C"), "customer number starts with C");
        t.same("ACTIVE", c.get("status_code"), "new customer is ACTIVE");

        t.expectCode("CONFLICT", new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.create(admin, in);
            }
        }, "duplicate customer is CONFLICT");

        List dups = CustomerService.findDuplicates(admin, in);
        t.sameNum(1, dups.size(), "findDuplicates finds the first customer");

        Map forced = customerMap(last, "Ann", CLEAN_POSTAL);
        forced.put("force", "Y");
        long id2 = CustomerService.create(admin, forced);
        t.ok(id2 > 0 && id2 != id1, "force creates a second customer");
        t.sameNum(2, CustomerService.findDuplicates(admin, in).size(), "findDuplicates now finds two");

        Map f = new HashMap();
        t.expectCode("VALIDATION", searchAction(admin, f), "search with no filter is VALIDATION");
        f.put("last_name", last.substring(0, last.length() - 1));
        List found = CustomerService.search(admin, f, 50);
        t.sameNum(2, found.size(), "search by last-name prefix finds both");
        t.sameNum(1, CustomerService.search(admin, f, 1).size(), "search honours a caller limit of 1");
        int cap = Db.config().getInt("search.limit", 200);
        t.ok(CustomerService.search(admin, f, 1000000).size() <= cap, "search limit is capped at search.limit");
        Map byNo = new HashMap();
        byNo.put("customer_no", c.get("customer_no"));
        t.sameNum(1, CustomerService.search(admin, byNo, 10).size(), "search by customer number");
        Map byPostal = new HashMap();
        byPostal.put("postal_code", CLEAN_POSTAL);
        t.ok(CustomerService.search(admin, byPostal, 10).size() >= 1, "search by postal code");
        Map wild = new HashMap();
        wild.put("last_name", "%");
        t.sameNum(0, CustomerService.search(admin, wild, 10).size(), "a percent sign is not a wildcard");

        // Validation of create input.
        final Map bad = customerMap("Zbad" + tag, "Bob", CLEAN_POSTAL);
        bad.put("email", "not-an-email");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.create(admin, bad);
            }
        }, "bad email is VALIDATION");
        final Map bad2 = customerMap("Zbad" + tag, "Bob", "12");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.create(admin, bad2);
            }
        }, "bad postal code is VALIDATION");
        final Map bad3 = customerMap("", "Bob", CLEAN_POSTAL);
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.create(admin, bad3);
            }
        }, "missing last name is VALIDATION");

        // Update and status.
        final long uid = id1;
        Map upd = customerMap(last, "Annette", CLEAN_POSTAL);
        upd.put("status_code", "INACTIVE");
        CustomerService.update(admin, id1, upd);
        Map after = CustomerService.get(admin, id1);
        t.same("Annette", after.get("first_name"), "update changed the first name");
        t.same("INACTIVE", after.get("status_code"), "update changed the status");
        final Map badStatus = customerMap(last, "Annette", CLEAN_POSTAL);
        badStatus.put("status_code", "BOGUS");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.update(admin, uid, badStatus);
            }
        }, "unknown status is VALIDATION");
        t.expectCode("NOT_FOUND", new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.get(admin, 2147000000L);
            }
        }, "unknown customer is NOT_FOUND");

        Map hist = CustomerService.history(admin, id2);
        t.ok(hist.get("policies") instanceof List, "history has policies");
        t.ok(hist.get("claims") instanceof List, "history has claims");
        t.ok(hist.get("documents") instanceof List, "history has documents");
        t.sameNum(0, ((List) hist.get("policies")).size(), "new customer has no policies");
    }

    // ------------------------------------------------------------------ properties

    private static void properties(final TestBase t, final Ctx admin, String tag) throws Exception {
        t.begin("CustomerPolicyTest properties");
        final long cust = newCustomer(admin, "Zp" + tag, "Pat", CLEAN_POSTAL);
        long pid = PropertyService.add(admin, cust, propInput("MASONRY", 3, "X", 2010, TIV, CLEAN_POSTAL));
        t.ok(pid > 0, "property added");
        Map p = PropertyService.get(admin, pid);
        t.same(new Long(TIV), p.get("tiv_cents"), "stored TIV");
        t.same("MASONRY", p.get("construction_code"), "stored construction");
        t.sameNum(1, PropertyService.listFor(admin, cust).size(), "listFor returns the property");

        final Map badConstruction = propInput("STRAW", 3, "X", 2010, TIV, CLEAN_POSTAL);
        t.expectCode("VALIDATION", addAction(admin, cust, badConstruction), "unknown construction is VALIDATION");
        final Map badTiv = propInput("MASONRY", 3, "X", 2010, 0L, CLEAN_POSTAL);
        t.expectCode("VALIDATION", addAction(admin, cust, badTiv), "zero TIV is VALIDATION");
        final Map badClass = propInput("MASONRY", 11, "X", 2010, TIV, CLEAN_POSTAL);
        t.expectCode("VALIDATION", addAction(admin, cust, badClass), "protection class 11 is VALIDATION");
        final Map badYear = propInput("MASONRY", 3, "X", 1700, TIV, CLEAN_POSTAL);
        t.expectCode("VALIDATION", addAction(admin, cust, badYear), "year 1700 is VALIDATION");
        final Map badFlood = propInput("MASONRY", 3, "Q", 2010, TIV, CLEAN_POSTAL);
        t.expectCode("VALIDATION", addAction(admin, cust, badFlood), "unknown flood zone is VALIDATION");
        final Map badPostal = propInput("MASONRY", 3, "X", 2010, TIV, "ABC");
        t.expectCode("VALIDATION", addAction(admin, cust, badPostal), "bad postal code is VALIDATION");
        t.expectCode("NOT_FOUND", addAction(admin, 2147000000L, propInput("MASONRY", 3, "X", 2010, TIV, CLEAN_POSTAL)),
                "property for an unknown customer is NOT_FOUND");
        t.sameNum(1, PropertyService.listFor(admin, cust).size(), "failed adds left no rows");
    }

    // ------------------------------------------------------------------ quote, bind, endorse, cancel, reinstate

    private static void lifecycle(final TestBase t, final Ctx admin, final Ctx readOnly, String tag) throws Exception {
        t.begin("CustomerPolicyTest quote bind invoice");
        final long cust = newCustomer(admin, "Zlife" + tag, "Ann", CLEAN_POSTAL);
        long prop = newProperty(admin, cust, CLEAN_POSTAL, "MASONRY", 3, "X", 2010, TIV);
        final Date today = Clock.startOfDay(Clock.now());
        final long pol = PolicyService.quote(admin, cust, prop, quoteIn(TIV, 100000L, 12, today));

        Map p = PolicyService.get(admin, pol);
        t.same("QUOTED", p.get("status_code"), "quote gives QUOTED");
        t.sameNum(91665L, Row.lng(p, "premium_cents"), "quoted premium matches the hand-worked value");
        t.ok(Row.integer(p, "risk_score") >= 16, "quoted risk score is at least the hand-worked value (age grows with time)");
        t.ok(Row.str(p, "policy_no").startsWith("P"), "policy number starts with P");
        t.sameNum(cust, Row.lng(p, "customer_id"), "policy customer");
        t.same(today, p.get("effective_on"), "effective date");
        t.same(Clock.addMonths(today, 12), p.get("expires_on"), "expiry is effective plus 12 months");
        t.ok(Row.str(p, "property_address").indexOf("Test Way") >= 0, "joined property address");
        t.ok(Row.str(p, "customer_name").startsWith("Zlife"), "joined customer name");

        // Hand-worked split of 91,665 over four coverages: 91,665 / 4 = 22,916 remainder 1, first part gets the cent.
        List cov = PolicyService.coverages(admin, pol);
        t.sameNum(4, cov.size(), "four coverage rows");
        t.same("DWELLING", ((Map) cov.get(0)).get("coverage_code"), "first coverage is DWELLING");
        t.sameNum(22917L, Row.lng((Map) cov.get(0), "premium_cents"), "hand-worked first coverage premium");
        t.sameNum(22916L, Row.lng((Map) cov.get(1), "premium_cents"), "hand-worked second coverage premium");
        t.sameNum(TIV, Row.lng((Map) cov.get(0), "limit_cents"), "dwelling limit equals the policy limit");
        t.sameNum(91665L, sumPremium(cov), "coverage premiums add up to the policy premium");
        List ev = PolicyService.events(admin, pol);
        t.sameNum(1, ev.size(), "one event after quote");
        t.same("QUOTE", ((Map) ev.get(0)).get("event_type"), "first event is QUOTE");

        t.sameNum(0, invoices(pol).size(), "no invoice before bind");
        PolicyService.bind(admin, pol);
        p = PolicyService.get(admin, pol);
        t.same("BOUND", p.get("status_code"), "bind gives BOUND");
        List inv = invoices(pol);
        t.sameNum(1, inv.size(), "bind creates one invoice");
        Map i0 = (Map) inv.get(0);
        t.sameNum(91665L, Row.lng(i0, "amount_cents"), "invoice is for the full premium");
        t.same("OPEN", i0.get("status_code"), "invoice is OPEN");
        t.same(Clock.addDays(today, 30), i0.get("due_on"), "invoice is due 30 days after the effective date");
        t.ok(Row.str(i0, "invoice_no").startsWith("INV"), "invoice number starts with INV");
        t.sameNum(2, PolicyService.events(admin, pol).size(), "bind adds an event");
        t.expectCode("STATE", bindAction(admin, pol), "binding a bound policy is STATE");
        t.sameNum(1, invoices(pol).size(), "the failed bind added no invoice");

        Map found = new HashMap();
        found.put("policy_no", p.get("policy_no"));
        List hits = PolicyService.search(admin, found, 10);
        t.sameNum(1, hits.size(), "search by policy number");
        t.same(p.get("policy_no"), ((Map) hits.get(0)).get("policy_no"), "search returns the policy");
        Map byStatus = new HashMap();
        byStatus.put("status_code", "BOGUS");
        final Map byStatusF = byStatus;
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.search(admin, byStatusF, 10);
            }
        }, "unknown status filter is VALIDATION");

        // Endorse. Hand-worked: limit 25,000,000 and deductible 250,000 give premium 87,885 (see the rating section),
        // so the delta is 87,885 - 91,665 = -3,780. The invoice already issued is not re-billed.
        final Map endIn = new HashMap();
        endIn.put("limit_cents", new Long(25000000L));
        endIn.put("deductible_cents", new Long(250000L));
        PolicyService.endorse(admin, pol, endIn);
        p = PolicyService.get(admin, pol);
        t.sameNum(87885L, Row.lng(p, "premium_cents"), "endorsed premium matches the hand-worked value");
        t.sameNum(25000000L, Row.lng(p, "limit_cents"), "endorsed limit");
        t.sameNum(250000L, Row.lng(p, "deductible_cents"), "endorsed deductible");
        ev = PolicyService.events(admin, pol);
        Map last = (Map) ev.get(ev.size() - 1);
        t.same("ENDORSE", last.get("event_type"), "last event is ENDORSE");
        t.sameNum(-3780L, Row.lng(last, "amount_cents"), "endorse event holds the negative delta");
        cov = PolicyService.coverages(admin, pol);
        t.sameNum(87885L, sumPremium(cov), "coverage premiums follow the endorsement");
        t.sameNum(25000000L, Row.lng((Map) cov.get(0), "limit_cents"), "dwelling limit follows the endorsement");
        final Map tooBig = new HashMap();
        tooBig.put("limit_cents", new Long(TIV + 1L));
        tooBig.put("deductible_cents", new Long(100000L));
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.endorse(admin, pol, tooBig);
            }
        }, "endorse with limit above TIV is VALIDATION");
        t.sameNum(87885L, Row.lng(PolicyService.get(admin, pol), "premium_cents"), "failed endorse changed nothing");

        // Cancel. Cancelling on the effective date leaves the whole term unearned, so refund = premium = 87,885.
        t.expectCode("VALIDATION", cancelAction(admin, pol, Clock.addDays(today, -1), "too early"),
                "cancel before the effective date is VALIDATION");
        t.expectCode("VALIDATION", cancelAction(admin, pol, today, ""), "cancel without a reason is VALIDATION");
        t.expectCode("DENIED", cancelAction(readOnly, pol, today, "not allowed"), "ReadOnly cannot cancel");
        t.same("BOUND", PolicyService.get(admin, pol).get("status_code"), "failed cancels left the policy BOUND");
        PolicyService.cancel(admin, pol, today, "Test cancel");
        p = PolicyService.get(admin, pol);
        t.same("CANCELLED", p.get("status_code"), "cancel gives CANCELLED");
        t.same(today, p.get("cancelled_on"), "cancelled_on is the cancellation day");
        inv = invoices(pol);
        t.sameNum(1, inv.size(), "still one invoice");
        t.same("VOID", ((Map) inv.get(0)).get("status_code"), "cancel voids the OPEN invoice");
        List refunds = refunds(pol);
        t.sameNum(1, refunds.size(), "cancel creates one refund");
        t.same("REQUESTED", ((Map) refunds.get(0)).get("status_code"), "refund is REQUESTED");
        t.sameNum(87885L, Row.lng((Map) refunds.get(0), "amount_cents"), "refund is the unearned premium");
        t.same(admin.getUser(), ((Map) refunds.get(0)).get("requested_by"), "refund requester");
        ev = PolicyService.events(admin, pol);
        t.same("CANCEL", ((Map) ev.get(ev.size() - 1)).get("event_type"), "last event is CANCEL");
        t.expectCode("STATE", cancelAction(admin, pol, today, "again"), "cancelling a cancelled policy is STATE");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.endorse(admin, pol, endIn);
            }
        }, "endorsing a cancelled policy is STATE");

        // Reinstate: 31 days after cancellation is refused, 30 days is accepted.
        t.begin("CustomerPolicyTest reinstate");
        try {
            Clock.setFixed(Clock.addDays(today, 31));
            t.expectCode("STATE", reinstateAction(admin, pol), "reinstate after 31 days is STATE");
            t.same("CANCELLED", PolicyService.get(admin, pol).get("status_code"), "refused reinstate left it CANCELLED");
            Clock.setFixed(Clock.addDays(today, 30));
            t.expectCode("DENIED", reinstateAction(readOnly, pol), "ReadOnly cannot reinstate");
            PolicyService.reinstate(admin, pol);
        } finally {
            Clock.clearFixed();
        }
        p = PolicyService.get(admin, pol);
        t.same("BOUND", p.get("status_code"), "reinstate within 30 days gives BOUND");
        refunds = refunds(pol);
        t.same("REJECTED", ((Map) refunds.get(0)).get("status_code"), "reinstate rejects the pending refund");
        t.same("VOID", ((Map) invoices(pol).get(0)).get("status_code"), "voided invoice stays VOID");
        ev = PolicyService.events(admin, pol);
        t.same("REINSTATE", ((Map) ev.get(ev.size() - 1)).get("event_type"), "last event is REINSTATE");
        t.expectCode("STATE", reinstateAction(admin, pol), "reinstating a bound policy is STATE");
    }

    // ------------------------------------------------------------------ referral

    private static void referrals(final TestBase t, final Ctx admin, final Ctx readOnly, String tag) throws Exception {
        t.begin("CustomerPolicyTest referral");
        final long cust = newCustomer(admin, "Zref" + tag, "Rae", MORATORIUM_POSTAL);
        long prop = newProperty(admin, cust, MORATORIUM_POSTAL, "MASONRY", 3, "X", 2010, TIV);
        Date today = Clock.startOfDay(Clock.now());
        final long pol = PolicyService.quote(admin, cust, prop, quoteIn(TIV, 100000L, 12, today));
        Map p = PolicyService.get(admin, pol);
        t.same("REFERRED", p.get("status_code"), "moratorium postal gives a REFERRED policy");
        t.sameNum(91665L, Row.lng(p, "premium_cents"), "referred policy still carries the premium");
        final long ref = referralId(pol);
        t.ok(ref > 0, "an OPEN referral row exists");
        Map rr = referral(ref);
        t.same("OPEN", rr.get("status_code"), "referral is OPEN");
        t.ok(Row.str(rr, "reason").indexOf("Moratorium") >= 0, "referral reason names the moratorium");
        t.ok(listHasPolicy(UnderwritingService.listReferrals(admin, "OPEN"), Row.str(p, "policy_no")),
                "OPEN referrals include this policy");

        t.expectCode("STATE", bindAction(admin, pol), "bind of a REFERRED policy is STATE");
        t.sameNum(0, invoices(pol).size(), "no invoice for the refused bind");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                UnderwritingService.decideReferral(readOnly, ref, true, "no");
            }
        }, "ReadOnly cannot decide a referral");
        UnderwritingService.decideReferral(admin, ref, true, "Approved by test");
        t.same("QUOTED", PolicyService.get(admin, pol).get("status_code"), "approval moves the policy to QUOTED");
        rr = referral(ref);
        t.same("APPROVED", rr.get("status_code"), "referral is APPROVED");
        t.same(admin.getUser(), rr.get("decided_by"), "decided_by is recorded");
        List ev = PolicyService.events(admin, pol);
        boolean decide = false;
        for (int i = 0; i < ev.size(); i++) {
            if ("DECIDE".equals(((Map) ev.get(i)).get("event_type"))) {
                decide = true;
            }
        }
        t.ok(decide, "a DECIDE event was written");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                UnderwritingService.decideReferral(admin, ref, false, "second decision");
            }
        }, "deciding a referral twice is STATE");

        PolicyService.bind(admin, pol);
        t.same("BOUND", PolicyService.get(admin, pol).get("status_code"), "bind after approval gives BOUND");
        t.sameNum(1, invoices(pol).size(), "bind after approval creates the invoice");

        // Decline path.
        final long pol2 = PolicyService.quote(admin, cust, prop, quoteIn(TIV, 100000L, 12, today));
        t.same("REFERRED", PolicyService.get(admin, pol2).get("status_code"), "second quote is REFERRED");
        UnderwritingService.decideReferral(admin, referralId(pol2), false, "Declined by test");
        t.same("DECLINED", PolicyService.get(admin, pol2).get("status_code"), "decline gives DECLINED");
        t.expectCode("STATE", bindAction(admin, pol2), "bind of a DECLINED policy is STATE");
    }

    // ------------------------------------------------------------------ renewal

    private static void renewal(final TestBase t, final Ctx admin, final Ctx readOnly, String tag) throws Exception {
        t.begin("CustomerPolicyTest renew");
        final long cust = newCustomer(admin, "Zren" + tag, "Rob", CLEAN_POSTAL);
        long prop = newProperty(admin, cust, CLEAN_POSTAL, "MASONRY", 3, "X", 2010, TIV);
        Date today = Clock.startOfDay(Clock.now());
        // A six-month term that began five months ago expires one month from now, inside the 60-day window.
        Date eff = Clock.addMonths(today, -5);
        final long pol = PolicyService.quote(admin, cust, prop, quoteIn(TIV, 100000L, 6, eff));
        PolicyService.bind(admin, pol);
        Map old = PolicyService.get(admin, pol);

        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.renew(readOnly, pol, Clock.now());
            }
        }, "ReadOnly cannot renew");
        long newId = PolicyService.renew(admin, pol, Clock.now());
        t.ok(newId > 0 && newId != pol, "renew returns a new policy id");
        Map renewed = PolicyService.get(admin, newId);
        t.same("RENEWED", PolicyService.get(admin, pol).get("status_code"), "old policy is RENEWED");
        t.same("BOUND", renewed.get("status_code"), "new policy is BOUND");
        t.sameNum(pol, Row.lng(renewed, "renewed_from_id"), "renewed_from_id points at the old policy");
        t.sameNum(12, Row.integer(renewed, "term_months"), "renewal term is 12 months");
        t.same(Clock.startOfDay(Row.date(old, "expires_on")), renewed.get("effective_on"), "renewal starts at the old expiry");
        t.same(Clock.addMonths(Clock.startOfDay(Row.date(old, "expires_on")), 12), renewed.get("expires_on"),
                "renewal ends 12 months later");
        t.sameNum(Row.lng(old, "limit_cents"), Row.lng(renewed, "limit_cents"), "same limit");
        t.sameNum(Row.lng(old, "deductible_cents"), Row.lng(renewed, "deductible_cents"), "same deductible");
        t.sameNum(91665L, Row.lng(renewed, "premium_cents"), "renewal premium matches the hand-worked 12-month value");
        List inv = invoices(newId);
        t.sameNum(1, inv.size(), "renewal creates an invoice");
        t.sameNum(91665L, Row.lng((Map) inv.get(0), "amount_cents"), "renewal invoice amount");
        t.sameNum(4, PolicyService.coverages(admin, newId).size(), "renewal has four coverages");

        final long renewedId = newId;
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.renew(admin, pol, Clock.now());
            }
        }, "renewing a RENEWED policy is STATE");
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.renew(admin, renewedId, Clock.now());
            }
        }, "renewing a policy far from expiry is STATE");
    }

    // ------------------------------------------------------------------ expiry

    private static void expiry(final TestBase t, final Ctx admin, final Ctx readOnly, String tag) throws Exception {
        t.begin("CustomerPolicyTest expireDue");
        long cust = newCustomer(admin, "Zexp" + tag, "Eve", CLEAN_POSTAL);
        long prop = newProperty(admin, cust, CLEAN_POSTAL, "MASONRY", 3, "X", 2010, TIV);
        // A six-month term from 2001-01-01 expires 2001-07-01. asOf 2001-07-02 is long before any other data.
        final Date asOf = Clock.parseDate("2001-07-02", "asOf");
        long pol = PolicyService.quote(admin, cust, prop, quoteIn(TIV, 100000L, 6, Clock.parseDate("2001-01-01", "eff")));
        PolicyService.bind(admin, pol);
        t.same("BOUND", PolicyService.get(admin, pol).get("status_code"), "old policy is BOUND");

        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.expireDue(readOnly, asOf);
            }
        }, "ReadOnly cannot run expireDue");
        t.same("BOUND", PolicyService.get(admin, pol).get("status_code"), "denied run changed nothing");
        int n = PolicyService.expireDue(admin, asOf);
        t.ok(n >= 1, "expireDue expired at least the test policy");
        t.same("EXPIRED", PolicyService.get(admin, pol).get("status_code"), "policy is EXPIRED");
        List ev = PolicyService.events(admin, pol);
        t.same("EXPIRE", ((Map) ev.get(ev.size() - 1)).get("event_type"), "last event is EXPIRE");
        t.sameNum(0, PolicyService.expireDue(admin, asOf), "a second run expires nothing");
    }

    // ------------------------------------------------------------------ role denial

    private static void denial(final TestBase t, final Ctx admin, final Ctx readOnly, String tag) throws Exception {
        t.begin("CustomerPolicyTest role denial");
        final long cust = newCustomer(admin, "Zden" + tag, "Dan", CLEAN_POSTAL);
        final long prop = newProperty(admin, cust, CLEAN_POSTAL, "MASONRY", 3, "X", 2010, TIV);
        final Date today = Clock.startOfDay(Clock.now());
        long pol = PolicyService.quote(admin, cust, prop, quoteIn(TIV, 100000L, 12, today));
        long policiesBefore = count("SELECT COUNT(*) FROM policy WHERE customer_id = ?", new Object[] {new Long(cust)});

        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.quote(readOnly, cust, prop, quoteIn(TIV, 100000L, 12, today));
            }
        }, "a ReadOnly Ctx cannot quote");
        t.sameNum(policiesBefore, count("SELECT COUNT(*) FROM policy WHERE customer_id = ?", new Object[] {new Long(cust)}),
                "the denied quote created no policy");
        t.expectCode("DENIED", bindAction(readOnly, pol), "a ReadOnly Ctx cannot bind");
        t.same("QUOTED", PolicyService.get(admin, pol).get("status_code"), "denied bind left the policy QUOTED");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.create(readOnly, customerMap("Zdeny", "Nope", CLEAN_POSTAL));
            }
        }, "a ReadOnly Ctx cannot create a customer");
        t.expectCode("DENIED", addAction(readOnly, cust, propInput("MASONRY", 3, "X", 2010, TIV, CLEAN_POSTAL)),
                "a ReadOnly Ctx cannot add a property");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                UnderwritingService.addMoratorium(readOnly, "99950", "no", Clock.now(), Clock.now());
            }
        }, "a ReadOnly Ctx cannot add a moratorium");
        t.expectCode("DENIED", new TestBase.Action() {
            public void run() throws Exception {
                UnderwritingService.listReferrals(readOnly, "OPEN");
            }
        }, "a ReadOnly Ctx cannot list referrals");

        // ReadOnly can read.
        Map f = new HashMap();
        f.put("last_name", "Zden" + tag);
        t.sameNum(1, CustomerService.search(readOnly, f, 10).size(), "ReadOnly can search customers");
        t.sameNum(4, PolicyService.coverages(readOnly, pol).size(), "ReadOnly can read coverages");
    }

    // ------------------------------------------------------------------ atomicity

    private static void atomicity(final TestBase t, final Ctx admin, String tag) throws Exception {
        t.begin("CustomerPolicyTest atomicity");
        final long cust = newCustomer(admin, "Zatom" + tag, "Abe", CLEAN_POSTAL);
        final long prop = newProperty(admin, cust, CLEAN_POSTAL, "MASONRY", 3, "X", 2010, TIV);
        final long otherCust = newCustomer(admin, "Zatom2" + tag, "Bea", CLEAN_POSTAL);
        final Date today = Clock.startOfDay(Clock.now());

        long invoicesBefore = count("SELECT COUNT(*) FROM invoice", new Object[0]);
        long eventsBefore = count("SELECT COUNT(*) FROM policy_event", new Object[0]);
        long auditBefore = count("SELECT COUNT(*) FROM audit_log WHERE action_code = ? AND outcome = ?",
                new Object[] {"POLICY_BIND", "OK"});
        t.expectCode("NOT_FOUND", bindAction(admin, 2147000000L), "bind of a nonexistent policy is NOT_FOUND");
        t.sameNum(invoicesBefore, count("SELECT COUNT(*) FROM invoice", new Object[0]), "no invoice row was left behind");
        t.sameNum(eventsBefore, count("SELECT COUNT(*) FROM policy_event", new Object[0]), "no event row was left behind");
        t.sameNum(auditBefore, count("SELECT COUNT(*) FROM audit_log WHERE action_code = ? AND outcome = ?",
                new Object[] {"POLICY_BIND", "OK"}), "no OK audit row was left behind");

        // A quote that fails after validation leaves no policy, coverage or event rows.
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.quote(admin, cust, prop, quoteIn(TIV + 1L, 100000L, 12, today));
            }
        }, "quote with limit above TIV is VALIDATION");
        t.sameNum(0, count("SELECT COUNT(*) FROM policy WHERE customer_id = ?", new Object[] {new Long(cust)}),
                "the failed quote left no policy");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.quote(admin, otherCust, prop, quoteIn(TIV, 100000L, 12, today));
            }
        }, "quote with another customer's property is VALIDATION");
        t.sameNum(0, count("SELECT COUNT(*) FROM policy WHERE customer_id = ?", new Object[] {new Long(otherCust)}),
                "the refused quote left no policy");

        // An inactive customer cannot be quoted.
        Map upd = customerMap("Zatom" + tag, "Abe", CLEAN_POSTAL);
        upd.put("status_code", "INACTIVE");
        CustomerService.update(admin, cust, upd);
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.quote(admin, cust, prop, quoteIn(TIV, 100000L, 12, today));
            }
        }, "quote for an inactive customer is STATE");
        t.sameNum(0, count("SELECT COUNT(*) FROM policy WHERE customer_id = ?", new Object[] {new Long(cust)}),
                "still no policy for the inactive customer");

        // Duplicate refusal writes no customer row.
        long before = count("SELECT COUNT(*) FROM customer WHERE last_name = ?", new Object[] {"Zatom" + tag});
        final Map dup = customerMap("Zatom" + tag, "Abe", CLEAN_POSTAL);
        t.expectCode("CONFLICT", new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.create(admin, dup);
            }
        }, "duplicate create is CONFLICT");
        t.sameNum(before, count("SELECT COUNT(*) FROM customer WHERE last_name = ?", new Object[] {"Zatom" + tag}),
                "the refused duplicate wrote no customer row");
    }

    // ------------------------------------------------------------------ fixtures and helpers

    private static Ctx adminCtx(TestBase t) {
        Tx tx = Db.begin();
        try {
            Map u = tx.queryOne("SELECT username FROM app_user WHERE username = ? AND role_code = ? AND active_flag = 'Y'",
                    new Object[] {"admin1", "Admin"});
            if (u == null) {
                t.fail("No active Admin user named admin1 exists; run the seed first.");
                return null;
            }
            return new Ctx(Row.str(u, "username"), "Admin");
        } finally {
            tx.close();
        }
    }

    /** An active seeded ReadOnly user, or null when none exists. */
    private static Ctx readOnlyCtx(Ctx admin) {
        Tx tx = Db.begin();
        try {
            Map u = tx.queryOne("SELECT username FROM app_user WHERE role_code = ? AND active_flag = 'Y' ORDER BY user_id",
                    new Object[] {"ReadOnly"});
            if (u == null) {
                return null;
            }
            return new Ctx(Row.str(u, "username"), "ReadOnly");
        } finally {
            tx.close();
        }
    }

    private static Map customerMap(String last, String first, String postal) {
        Map m = new HashMap();
        m.put("last_name", last);
        m.put("first_name", first);
        m.put("email", "test@example.com");
        m.put("phone", "555-010-0123");
        m.put("address1", "1 Test Way");
        m.put("city", "Testville");
        m.put("state_code", "TX");
        m.put("postal_code", postal);
        return m;
    }

    private static long newCustomer(Ctx admin, String last, String first, String postal) {
        return CustomerService.create(admin, customerMap(last, first, postal));
    }

    /** Typed input for PropertyService.add. */
    private static Map propInput(String construction, int protection, String flood, int year, long tiv, String postal) {
        Map m = new HashMap();
        m.put("address1", "1 Test Way");
        m.put("city", "Testville");
        m.put("state_code", "TX");
        m.put("postal_code", postal);
        m.put("construction_code", construction);
        m.put("year_built", new Integer(year));
        m.put("sq_ft", new Integer(1800));
        m.put("protection_class", new Integer(protection));
        m.put("tiv_cents", new Long(tiv));
        m.put("flood_zone", flood);
        return m;
    }

    /** An unsaved property row for RatingService.calculate. */
    private static Map propMap(String construction, int protection, String flood, int year, long tiv, String postal) {
        return propInput(construction, protection, flood, year, tiv, postal);
    }

    private static long newProperty(Ctx admin, long cust, String postal, String construction, int protection,
            String flood, int year, long tiv) {
        return PropertyService.add(admin, cust, propInput(construction, protection, flood, year, tiv, postal));
    }

    private static Map quoteIn(long limit, long deductible, int term, Date effective) {
        Map m = new HashMap();
        m.put("limit_cents", new Long(limit));
        m.put("deductible_cents", new Long(deductible));
        m.put("term_months", new Integer(term));
        m.put("effective_on", effective);
        return m;
    }

    private static Map rateOnly(Map prop, long limit, long deductible, int term, Date on) {
        Tx tx = Db.begin();
        try {
            return RatingService.calculate(tx, prop, limit, deductible, term, on);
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

    private static long count(String sql, Object[] params) {
        Tx tx = Db.begin();
        try {
            return tx.queryLong(sql, params);
        } finally {
            tx.close();
        }
    }

    private static List invoices(long policyId) {
        return rows("SELECT invoice_id, invoice_no, amount_cents, due_on, status_code FROM invoice "
                + "WHERE policy_id = ? ORDER BY invoice_id", new Object[] {new Long(policyId)});
    }

    private static List refunds(long policyId) {
        return rows("SELECT refund_id, amount_cents, status_code, requested_by FROM refund "
                + "WHERE policy_id = ? ORDER BY refund_id", new Object[] {new Long(policyId)});
    }

    private static long referralId(long policyId) {
        List r = rows("SELECT referral_id FROM underwriting_referral WHERE policy_id = ? ORDER BY referral_id DESC",
                new Object[] {new Long(policyId)});
        return r.isEmpty() ? 0L : Row.lng((Map) r.get(0), "referral_id");
    }

    private static Map referral(long referralId) {
        List r = rows("SELECT * FROM underwriting_referral WHERE referral_id = ?", new Object[] {new Long(referralId)});
        return r.isEmpty() ? new HashMap() : (Map) r.get(0);
    }

    private static long sumPremium(List coverages) {
        long sum = 0L;
        for (int i = 0; i < coverages.size(); i++) {
            sum += Row.lng((Map) coverages.get(i), "premium_cents");
        }
        return sum;
    }

    private static boolean containsPostal(List moratoria, String postal) {
        for (int i = 0; i < moratoria.size(); i++) {
            if (postal.equals(Row.str((Map) moratoria.get(i), "postal_code"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean listHasPolicy(List referrals, String policyNo) {
        for (int i = 0; i < referrals.size(); i++) {
            if (policyNo.equals(Row.str((Map) referrals.get(i), "policy_no"))) {
                return true;
            }
        }
        return false;
    }

    // Actions (Java 1.4 has no lambdas).

    private static TestBase.Action searchAction(final Ctx ctx, final Map filter) {
        return new TestBase.Action() {
            public void run() throws Exception {
                CustomerService.search(ctx, filter, 10);
            }
        };
    }

    private static TestBase.Action addAction(final Ctx ctx, final long customerId, final Map in) {
        return new TestBase.Action() {
            public void run() throws Exception {
                PropertyService.add(ctx, customerId, in);
            }
        };
    }

    private static TestBase.Action bindAction(final Ctx ctx, final long policyId) {
        return new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.bind(ctx, policyId);
            }
        };
    }

    private static TestBase.Action cancelAction(final Ctx ctx, final long policyId, final Date on, final String reason) {
        return new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.cancel(ctx, policyId, on, reason);
            }
        };
    }

    private static TestBase.Action reinstateAction(final Ctx ctx, final long policyId) {
        return new TestBase.Action() {
            public void run() throws Exception {
                PolicyService.reinstate(ctx, policyId);
            }
        };
    }
}
