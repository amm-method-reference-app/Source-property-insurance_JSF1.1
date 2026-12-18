package demo.pi.seed;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import demo.pi.core.Clock;
import demo.pi.core.Config;
import demo.pi.core.Const;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.db.Db;
import demo.pi.db.Tx;
import demo.pi.security.PasswordHasher;
import demo.pi.service.Audit;

/**
 * Loads and removes the synthetic demo data set. Every name, address and number here is
 * invented; postal codes are random and the sample moratorium uses 99999, which no seeded
 * property uses.
 *
 * load(phrase):
 * - The phrase must be exactly LOAD DEMO DATA (VALIDATION otherwise).
 * - seed.demoPassword must be set, at least 10 characters, and pass PasswordHasher.checkStrength
 *   for every seeded user name (VALIDATION otherwise). The config example leaves it empty, so the
 *   example value is always refused.
 * - The URL must be local and the database named pi_demo or *_test (STATE). The demo_marker row
 *   PI-DEMO-PG is then inserted into app_meta when missing (a different value is refused), and
 *   Db.assertDemoDatastore runs. All of this is in the one seed transaction, so a refusal leaves
 *   nothing behind, not even the marker.
 * - The customer table must be empty (STATE). The ten seed user names must not exist yet (STATE).
 * - Reference rows (role_permission, lookup_value, rate_table, letter_template, the treaty and the
 *   sample moratorium) are inserted only when missing, so a load after a reset, or onto a database
 *   where a lead script already wrote reference data, works the same way.
 * - Operational rows are written with direct SQL following the rules and number formats of the
 *   contract (tx.nextRef). The services of the other slices are not called, because their compile
 *   order is not known here. Premiums use the contract formula and the seeded rate_table values;
 *   the risk score is a seed approximation (slice B owns the real one).
 * - Deterministic: java.util.Random(20050119) drives every choice, and every timestamp is derived
 *   from Clock.now() (tests may fix the clock). Only the password salts are random (SecureRandom),
 *   because a salt must never be predictable. Ids and business numbers depend on the sequences.
 * - Returns per-table insert counts (LinkedHashMap, table name to Integer) plus the keys
 *   total_reference and total_operational. These are counted while inserting; nothing is assumed.
 *
 * reset(phrase): the phrase must be exactly DELETE DEMO DATA, and Db.assertDemoDatastore must pass
 * (the demo password is not needed to delete). The choice made for reset: it removes ALL rows from
 * every table except app_meta, in foreign-key-safe order, including the reference tables, the
 * audit, job and error logs, and the ten seeded user accounts. User accounts that were not seeded
 * (created on the admin screen or by tests) are kept, but they hold no permissions until the next
 * load writes role_permission again. app_meta (with the demo marker), the schema and the sequence
 * values stay. Uploaded document files under storage.docDir are not touched; only their rows go.
 * A SEED_RESET audit row is written after the deletes, so the log records who reset and when.
 */
public final class SeedService {
    public static final String LOAD_PHRASE = "LOAD DEMO DATA";
    public static final String DELETE_PHRASE = "DELETE DEMO DATA";
    public static final long RANDOM_SEED = 20050119L;
    public static final String TOTAL_REFERENCE = "total_reference";
    public static final String TOTAL_OPERATIONAL = "total_operational";
    public static final String TOTAL_DELETED = "total";
    private static final String SEED_USER = "seed";
    private static final String MARKER_KEY = "demo_marker";

    private static final int CUSTOMERS = 100;
    private static final int CLAIMS = 40;
    private static final int LETTERS = 30;

    /** username, full name, role. One per role plus uw2, adj2 and the job user batch (Manager). */
    private static final String[][] USERS = {
        {"admin1", "Avery Admin", "Admin"},
        {"uw1", "Uma Underwriter", "Underwriter"},
        {"uw2", "Ulric Underwriter", "Underwriter"},
        {"adj1", "Adele Adjuster", "Adjuster"},
        {"adj2", "Arlo Adjuster", "Adjuster"},
        {"bill1", "Bella Billing", "Billing"},
        {"csr1", "Casey Service", "CSR"},
        {"mgr1", "Morgan Manager", "Manager"},
        {"ro1", "Riley Reader", "ReadOnly"},
        {"batch", "Batch Jobs", "Manager"}
    };

    private static final String[] REFERENCE_TABLES = {
        "role_permission", "lookup_value", "rate_table", "letter_template", "treaty", "moratorium", "app_user"
    };
    private static final String[] OPERATIONAL_TABLES = {
        "customer", "property", "policy", "coverage", "policy_event", "underwriting_referral",
        "invoice", "billing_payment", "commission", "refund",
        "claim", "claim_reserve", "claim_activity", "claim_payment", "recovery", "fraud_flag",
        "task", "correspondence"
    };

    /** Children before parents (see sql/schema.sql). app_meta is never listed. */
    private static final String[] DELETE_SQL = {
        "DELETE FROM cession",
        "DELETE FROM fraud_flag",
        "DELETE FROM recovery",
        "DELETE FROM claim_activity",
        "DELETE FROM claim_payment",
        "DELETE FROM claim_reserve",
        "DELETE FROM document",
        "DELETE FROM correspondence",
        "DELETE FROM billing_payment",
        "DELETE FROM invoice",
        "DELETE FROM refund",
        "DELETE FROM commission",
        "DELETE FROM underwriting_referral",
        "DELETE FROM policy_event",
        "DELETE FROM coverage",
        "DELETE FROM claim",
        "DELETE FROM policy",
        "DELETE FROM property",
        "DELETE FROM customer",
        "DELETE FROM task",
        "DELETE FROM treaty",
        "DELETE FROM letter_template",
        "DELETE FROM moratorium",
        "DELETE FROM rate_table",
        "DELETE FROM lookup_value",
        "DELETE FROM role_permission",
        "DELETE FROM job_run",
        "DELETE FROM error_log",
        "DELETE FROM audit_log"
    };

    /** code, description, basis points (contract values). */
    private static final String[][] RATES = {
        {"BASE", "Base rate, basis points of TIV per year", "35"},
        {"CONSTRUCTION_FRAME", "Construction factor: frame", "11500"},
        {"CONSTRUCTION_MASONRY", "Construction factor: masonry", "10000"},
        {"CONSTRUCTION_STEEL", "Construction factor: steel", "9500"},
        {"CONSTRUCTION_MIXED", "Construction factor: mixed", "10500"},
        {"PROTECTION_1_4", "Protection class 1 to 4", "9000"},
        {"PROTECTION_5_7", "Protection class 5 to 7", "10000"},
        {"PROTECTION_8_10", "Protection class 8 to 10", "12500"},
        {"FLOOD_A", "Flood zone A", "15000"},
        {"FLOOD_B", "Flood zone B", "12500"},
        {"FLOOD_C", "Flood zone C", "11000"},
        {"FLOOD_X", "Flood zone X", "10000"},
        {"DED_500", "Deductible 500.00", "10000"},
        {"DED_1000", "Deductible 1,000.00", "9700"},
        {"DED_2500", "Deductible 2,500.00", "9300"},
        {"DED_5000", "Deductible 5,000.00", "8800"},
        {"TERM_6", "Term factor: 6 months", "5500"},
        {"TERM_12", "Term factor: 12 months", "10000"}
    };

    /** type, code, label. sort_order is the position within the type times 10. */
    private static final String[][] LOOKUPS = {
        {"CAUSE", "FIRE", "Fire"}, {"CAUSE", "WATER", "Water"}, {"CAUSE", "WIND", "Wind"},
        {"CAUSE", "THEFT", "Theft"}, {"CAUSE", "LIABILITY", "Liability"}, {"CAUSE", "OTHER", "Other"},
        {"CONSTRUCTION", "FRAME", "Frame"}, {"CONSTRUCTION", "MASONRY", "Masonry"},
        {"CONSTRUCTION", "STEEL", "Steel"}, {"CONSTRUCTION", "MIXED", "Mixed"},
        {"FLOOD_ZONE", "A", "Zone A (high risk)"}, {"FLOOD_ZONE", "B", "Zone B (moderate)"},
        {"FLOOD_ZONE", "C", "Zone C (low)"}, {"FLOOD_ZONE", "X", "Zone X (minimal)"},
        {"PAY_METHOD", "CHECK", "Check"}, {"PAY_METHOD", "CARD", "Card"},
        {"PAY_METHOD", "CASH", "Cash"}, {"PAY_METHOD", "EFT", "Electronic transfer"},
        {"COVERAGE", "DWELLING", "Dwelling"}, {"COVERAGE", "CONTENTS", "Contents"},
        {"COVERAGE", "LIABILITY", "Personal liability"}, {"COVERAGE", "LOSS_OF_USE", "Loss of use"},
        {"TERM", "6", "6 months"}, {"TERM", "12", "12 months"},
        {"DEDUCTIBLE", "50000", "500.00"}, {"DEDUCTIBLE", "100000", "1,000.00"},
        {"DEDUCTIBLE", "250000", "2,500.00"}, {"DEDUCTIBLE", "500000", "5,000.00"},
        {"TASK_KIND", "FOLLOW_UP", "Follow up"}, {"TASK_KIND", "REFERRAL", "Referral review"},
        {"TASK_KIND", "COLLECTION", "Collection"}, {"TASK_KIND", "FRAUD_REVIEW", "Fraud review"},
        {"STATE", "CO", "Colorado"}, {"STATE", "FL", "Florida"}, {"STATE", "IL", "Illinois"},
        {"STATE", "NJ", "New Jersey"}, {"STATE", "OH", "Ohio"}, {"STATE", "PA", "Pennsylvania"},
        {"STATE", "TX", "Texas"}, {"STATE", "WA", "Washington"}
    };

    /** code, title, body with the placeholders of DocumentService.renderLetter. */
    private static final String[][] TEMPLATES = {
        {"WELCOME", "Welcome letter",
            "Dear {customer_name},\n\nWelcome. Your customer number is {customer_no}. Your current policy is {policy_no}.\n\n"
            + "This letter was produced on {today} by a training system and contains synthetic data only."},
        {"RENEWAL_NOTICE", "Renewal notice",
            "Dear {customer_name} ({customer_no}),\n\nPolicy {policy_no} is due for renewal. No action is needed if your "
            + "details have not changed.\n\nDate: {today}. Synthetic training data."},
        {"CLAIM_ACK", "Claim acknowledgement",
            "Dear {customer_name},\n\nWe have received your claim under policy {policy_no} (customer {customer_no}). "
            + "An adjuster will contact you.\n\nDate: {today}. Synthetic training data."},
        {"CANCEL_NOTICE", "Cancellation notice",
            "Dear {customer_name} ({customer_no}),\n\nPolicy {policy_no} has been cancelled. Any unearned premium "
            + "will be refunded.\n\nDate: {today}. Synthetic training data."}
    };

    private static final String[] LAST = {
        "Abbott", "Barker", "Calloway", "Dunmore", "Ellison", "Fairbanks", "Galloway", "Hartwell", "Ingram",
        "Jessup", "Kendrick", "Langley", "Merriman", "Norwood", "Oakley", "Pemberton", "Quill", "Ramsey",
        "Sutton", "Thornbury", "Upton", "Vance", "Whitcombe", "Yardley", "Zeller"
    };
    private static final String[] FIRST = {
        "Alice", "Brian", "Carmen", "Derek", "Elena", "Felix", "Grace", "Hector", "Irene", "Jonah",
        "Kara", "Leon", "Maya", "Nolan", "Olive", "Peter", "Rosa", "Simon", "Tessa", "Victor"
    };
    /** city, state, first two digits of the postal code (never 99). */
    private static final String[][] TOWNS = {
        {"Maple Falls", "OH", "43"}, {"Cedar Grove", "NJ", "07"}, {"Pine Hollow", "PA", "17"},
        {"Riverbend", "IL", "61"}, {"Stonebridge", "TX", "75"}, {"Lakeside", "FL", "33"},
        {"Willow Creek", "CO", "80"}, {"Harbor View", "WA", "98"}
    };
    private static final String[] STREETS = {"Oak", "Elm", "Main", "Birch", "Hill", "Lake", "Mill", "Park"};
    private static final String[] STREET_KINDS = {"Street", "Avenue", "Road", "Lane"};
    private static final long[] DEDUCTIBLES = {50000L, 100000L, 250000L, 500000L};
    private static final String[] CLAIM_FLOW = {
        "OPEN", "OPEN", "OPEN", "INVESTIGATING", "APPROVED", "APPROVED", "DENIED", "CLOSED"
    };
    private static final String[] LOSS_TEXT = {
        "Kitchen fire damaged cabinets and ceiling",
        "Burst pipe flooded the basement",
        "Wind storm removed roof shingles",
        "Break-in; electronics and jewellery taken",
        "Visitor slipped on the front steps",
        "Fallen tree damaged the garage"
    };

    // ------------------------------------------------------------------ records used while seeding

    private static final class Cust {
        int id;
        String no;
        String first;
        String last;
        String postal;
        Date created;
        int propertyId;
        String construction;
        int protection;
        String flood;
        int yearBuilt;
        long tiv;
        String boundPolicyNo;
    }

    private static final class Pol {
        int id;
        String no;
        Cust cust;
        String status;
        Date eff;
        Date exp;
        Date cancelled;
        Date created;
        int term;
        long limit;
        long premium;
    }

    private static final class Inv {
        int id;
        String no;
        long amount;
        Date due;
    }

    private final Tx tx;
    private final Date now;
    private final Date today;
    private final Random rnd;
    private final Map counts = new LinkedHashMap();
    private final Map rateCache = new HashMap();
    private final List customers = new ArrayList();
    private final List policies = new ArrayList();
    /** long[] {policy_id, loss time} of claims already written, for the multiple-claims rule. */
    private final List losses = new ArrayList();

    private SeedService(Tx tx, Date now) {
        this.tx = tx;
        this.now = now;
        this.today = Clock.startOfDay(now);
        this.rnd = new Random(RANDOM_SEED);
        for (int i = 0; i < REFERENCE_TABLES.length; i++) {
            counts.put(REFERENCE_TABLES[i], new Integer(0));
        }
        for (int i = 0; i < OPERATIONAL_TABLES.length; i++) {
            counts.put(OPERATIONAL_TABLES[i], new Integer(0));
        }
    }

    // ------------------------------------------------------------------ public API

    /** True when the customer table is empty. */
    public static boolean isNeeded() {
        Tx tx = Db.begin();
        try {
            long n = tx.queryLong("SELECT COUNT(*) FROM customer", new Object[0]);
            tx.commit();
            return n == 0;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Loads the demo data set. See the class comment for the guards. Returns the insert counts. */
    public static Map load(String typedPhrase) {
        if (!LOAD_PHRASE.equals(typedPhrase)) {
            throw PiException.validation("Refused: the confirmation phrase does not match. Type " + LOAD_PHRASE + " exactly.");
        }
        Config cfg = Db.config();
        String demoPassword = checkedDemoPassword(cfg);
        int iterations = cfg.getInt(Const.CFG_PW_ITERATIONS, 1000);
        if (iterations < 1000) {
            iterations = 1000;
        }
        checkLocalDemoUrl(cfg);

        Tx tx = Db.begin();
        try {
            ensureMarker(tx);
            Db.assertDemoDatastore(tx);
            tx.update("LOCK TABLE customer IN EXCLUSIVE MODE", new Object[0]);
            if (tx.queryLong("SELECT COUNT(*) FROM customer", new Object[0]) > 0) {
                throw PiException.state("Refused: the customer table already has rows. Run the reset first.");
            }
            for (int i = 0; i < USERS.length; i++) {
                if (tx.queryLong("SELECT COUNT(*) FROM app_user WHERE username = ?", new Object[] {USERS[i][0]}) > 0) {
                    throw PiException.state("Refused: the user " + USERS[i][0] + " already exists. Run the reset first.");
                }
            }
            SeedService s = new SeedService(tx, Clock.now());
            s.seedAll(demoPassword, iterations);
            Map result = s.summary();
            Audit.ok(tx, SEED_USER, "SEED_LOAD", "app_meta", MARKER_KEY,
                    "operational rows " + result.get(TOTAL_OPERATIONAL) + ", reference rows " + result.get(TOTAL_REFERENCE));
            tx.commit();
            return result;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    /** Deletes the demo data (see the class comment). Returns deleted counts per table plus "total". */
    public static Map reset(String typedPhrase) {
        if (!DELETE_PHRASE.equals(typedPhrase)) {
            throw PiException.validation("Refused: the confirmation phrase does not match. Type " + DELETE_PHRASE + " exactly.");
        }
        Tx tx = Db.begin();
        try {
            Db.assertDemoDatastore(tx);
            Map out = new LinkedHashMap();
            int total = 0;
            for (int i = 0; i < DELETE_SQL.length; i++) {
                int n = tx.update(DELETE_SQL[i], new Object[0]);
                out.put(DELETE_SQL[i].substring("DELETE FROM ".length()), new Integer(n));
                total += n;
            }
            int users = 0;
            for (int i = 0; i < USERS.length; i++) {
                users += tx.update("DELETE FROM app_user WHERE username = ?", new Object[] {USERS[i][0]});
            }
            out.put("app_user", new Integer(users));
            total += users;
            out.put(TOTAL_DELETED, new Integer(total));
            Audit.ok(tx, SEED_USER, "SEED_RESET", "app_meta", MARKER_KEY, "rows deleted " + total);
            tx.commit();
            return out;
        } catch (RuntimeException e) {
            tx.rollback();
            throw e;
        } finally {
            tx.close();
        }
    }

    // ------------------------------------------------------------------ guards

    private static String checkedDemoPassword(Config cfg) {
        String pw = cfg.getString("seed.demoPassword", "");
        if (pw == null || pw.length() == 0) {
            throw PiException.validation("Refused: seed.demoPassword is empty in the configuration file. "
                    + "Set a demo password of at least " + PasswordHasher.MIN_LENGTH + " characters with letters and digits.");
        }
        if (pw.length() < PasswordHasher.MIN_LENGTH) {
            throw PiException.validation("Refused: seed.demoPassword must be at least " + PasswordHasher.MIN_LENGTH + " characters.");
        }
        for (int i = 0; i < USERS.length; i++) {
            try {
                PasswordHasher.checkStrength(pw, USERS[i][0]);
            } catch (PiException e) {
                throw PiException.validation("Refused: seed.demoPassword is not acceptable. " + e.getMessage());
            }
        }
        return pw;
    }

    /** The URL and database-name half of Db.assertDemoDatastore, for the first load before the marker exists. */
    private static void checkLocalDemoUrl(Config cfg) {
        String url = cfg.require("db.url");
        if (!Db.isLocalUrl(url)) {
            throw PiException.state("Refused: the database is not on this machine.");
        }
        int slash = url.lastIndexOf('/');
        String name = slash < 0 ? "" : url.substring(slash + 1);
        int q = name.indexOf('?');
        if (q >= 0) {
            name = name.substring(0, q);
        }
        if (!(name.equals("pi_demo") || name.endsWith("_test"))) {
            throw PiException.state("Refused: the database name must be pi_demo or end in _test.");
        }
    }

    private static void ensureMarker(Tx tx) {
        Map row = tx.queryOne("SELECT meta_value FROM app_meta WHERE meta_key = ?", new Object[] {MARKER_KEY});
        if (row == null) {
            tx.update("INSERT INTO app_meta (meta_key, meta_value) VALUES (?, ?)", new Object[] {MARKER_KEY, Db.DEMO_MARKER});
        } else if (!Db.DEMO_MARKER.equals(row.get("meta_value"))) {
            throw PiException.state("Refused: app_meta holds a different demo_marker value; this is not the demo datastore.");
        }
    }

    // ------------------------------------------------------------------ the seed itself

    private void seedAll(String demoPassword, int iterations) {
        seedRolePermissions();
        seedLookups();
        seedRates();
        seedTemplates();
        seedTreaty();
        seedMoratorium();
        seedUsers(demoPassword, iterations);
        seedCustomers();
        seedPolicies();
        seedClaims();
        seedLetters();
    }

    private Map summary() {
        Map out = new LinkedHashMap(counts);
        int ref = 0;
        for (int i = 0; i < REFERENCE_TABLES.length; i++) {
            ref += ((Integer) counts.get(REFERENCE_TABLES[i])).intValue();
        }
        int ops = 0;
        for (int i = 0; i < OPERATIONAL_TABLES.length; i++) {
            ops += ((Integer) counts.get(OPERATIONAL_TABLES[i])).intValue();
        }
        out.put(TOTAL_REFERENCE, new Integer(ref));
        out.put(TOTAL_OPERATIONAL, new Integer(ops));
        return out;
    }

    private void seedRolePermissions() {
        for (int i = 0; i < Const.ROLES.length; i++) {
            String[] perms = Const.ROLE_PERMISSIONS[i];
            for (int j = 0; j < perms.length; j++) {
                long n = tx.queryLong("SELECT COUNT(*) FROM role_permission WHERE role_code = ? AND permission_code = ?",
                        new Object[] {Const.ROLES[i], perms[j]});
                if (n == 0) {
                    ins("INSERT INTO role_permission (role_code, permission_code) VALUES (?, ?)",
                            new Object[] {Const.ROLES[i], perms[j]});
                }
            }
        }
    }

    private void seedLookups() {
        String type = "";
        int pos = 0;
        for (int i = 0; i < LOOKUPS.length; i++) {
            if (!LOOKUPS[i][0].equals(type)) {
                type = LOOKUPS[i][0];
                pos = 0;
            }
            pos++;
            long n = tx.queryLong("SELECT COUNT(*) FROM lookup_value WHERE lookup_type = ? AND lookup_code = ?",
                    new Object[] {LOOKUPS[i][0], LOOKUPS[i][1]});
            if (n == 0) {
                ins("INSERT INTO lookup_value (lookup_type, lookup_code, label, sort_order) VALUES (?, ?, ?, ?)",
                        new Object[] {LOOKUPS[i][0], LOOKUPS[i][1], LOOKUPS[i][2], new Integer(pos * 10)});
            }
        }
    }

    private void seedRates() {
        Date effective = Clock.parseDate("2000-01-01", "Rate effective date");
        for (int i = 0; i < RATES.length; i++) {
            long n = tx.queryLong("SELECT COUNT(*) FROM rate_table WHERE rate_code = ?", new Object[] {RATES[i][0]});
            if (n == 0) {
                ins("INSERT INTO rate_table (rate_code, description, rate_bp, effective_on) VALUES (?, ?, ?, ?)",
                        new Object[] {RATES[i][0], RATES[i][1], new Integer(Integer.parseInt(RATES[i][2])), effective});
            }
        }
    }

    private void seedTemplates() {
        for (int i = 0; i < TEMPLATES.length; i++) {
            long n = tx.queryLong("SELECT COUNT(*) FROM letter_template WHERE template_code = ?", new Object[] {TEMPLATES[i][0]});
            if (n == 0) {
                ins("INSERT INTO letter_template (template_code, title, body) VALUES (?, ?, ?)",
                        new Object[] {TEMPLATES[i][0], TEMPLATES[i][1], TEMPLATES[i][2]});
            }
        }
    }

    private void seedTreaty() {
        long n = tx.queryLong("SELECT COUNT(*) FROM treaty WHERE treaty_code = ?", new Object[] {"QS-DEMO-01"});
        if (n == 0) {
            ins("INSERT INTO treaty (treaty_id, treaty_code, name, retention_cents, limit_cents, share_bp, effective_on) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_treaty")), "QS-DEMO-01", "Demo quota share (synthetic)",
                        new Long(25000000L), new Long(500000000L), new Integer(4000), Clock.addMonths(today, -12)});
        }
    }

    private void seedMoratorium() {
        long n = tx.queryLong("SELECT COUNT(*) FROM moratorium WHERE postal_code = ?", new Object[] {"99999"});
        if (n == 0) {
            ins("INSERT INTO moratorium (moratorium_id, postal_code, reason, start_on, end_on) VALUES (?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_moratorium")), "99999",
                        "Sample moratorium for training (no seeded property uses this postal code)",
                        Clock.addDays(today, -30), Clock.addDays(today, 365)});
        }
    }

    private void seedUsers(String demoPassword, int iterations) {
        for (int i = 0; i < USERS.length; i++) {
            String salt = PasswordHasher.newSalt();
            String hash = PasswordHasher.hash(demoPassword, salt, iterations);
            ins("INSERT INTO app_user (user_id, username, full_name, role_code, salt_hex, pw_hash_hex, pw_iterations, "
                    + "active_flag, failed_count, must_change, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_app_user")), USERS[i][0], USERS[i][1], USERS[i][2],
                        salt, hash, new Integer(iterations), "Y", new Integer(0), "N", now});
        }
    }

    private void seedCustomers() {
        int maxYear = Math.min(Clock.yearOf(today) - 1, 2030);
        if (maxYear < 1950) {
            maxYear = 1950;
        }
        for (int i = 0; i < CUSTOMERS; i++) {
            Cust c = new Cust();
            c.last = LAST[i % LAST.length];
            // (i % 25, (i + 3 * (i / 25)) % 20) never repeats for i < 100, so no seeded duplicates
            c.first = FIRST[(i + 3 * (i / LAST.length)) % FIRST.length];
            String[] town = TOWNS[rnd.nextInt(TOWNS.length)];
            c.postal = town[2] + (100 + rnd.nextInt(900));
            String address = (100 + rnd.nextInt(9800)) + " " + STREETS[rnd.nextInt(STREETS.length)] + " "
                    + STREET_KINDS[rnd.nextInt(STREET_KINDS.length)];
            String email = (c.first + "." + c.last).toLowerCase() + (i + 1) + "@example.com";
            String phone = "555-" + (1000 + rnd.nextInt(9000));
            c.created = Clock.addDays(today, -(760 + rnd.nextInt(200)));
            c.id = tx.nextId("seq_customer");
            c.no = tx.nextRef("seq_customer_no", "C", 7);
            ins("INSERT INTO customer (customer_id, customer_no, last_name, first_name, email, phone, address1, city, "
                    + "state_code, postal_code, status_code, created_at, created_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(c.id), c.no, c.last, c.first, email, phone, address, town[0], town[1],
                        c.postal, "ACTIVE", c.created, "csr1"});

            c.construction = Const.CONSTRUCTIONS[rnd.nextInt(Const.CONSTRUCTIONS.length)];
            c.yearBuilt = 1950 + rnd.nextInt(maxYear - 1950 + 1);
            int sqFt = 900 + rnd.nextInt(3101);
            c.protection = 1 + rnd.nextInt(10);
            c.tiv = (long) sqFt * (long) (100 + rnd.nextInt(101)) * 100L;
            int f = rnd.nextInt(20);
            c.flood = f == 0 ? "A" : (f < 3 ? "B" : (f < 6 ? "C" : "X"));
            c.propertyId = tx.nextId("seq_property");
            ins("INSERT INTO property (property_id, customer_id, address1, city, state_code, postal_code, construction_code, "
                    + "year_built, sq_ft, protection_class, tiv_cents, flood_zone, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(c.propertyId), new Integer(c.id), address, town[0], town[1], c.postal,
                        c.construction, new Integer(c.yearBuilt), new Integer(sqFt), new Integer(c.protection),
                        new Long(c.tiv), c.flood, Clock.addDays(c.created, 1)});
            customers.add(c);
        }
    }

    /**
     * 150 policies: customers 0-49 get a RENEWED policy and its BOUND renewal (100 policies);
     * customers 50-99 get one policy each: 30 BOUND, 5 QUOTED, 2 REFERRED, 3 DECLINED, 5 CANCELLED, 5 EXPIRED.
     */
    private void seedPolicies() {
        int cancelSeen = 0;
        for (int i = 0; i < customers.size(); i++) {
            Cust c = (Cust) customers.get(i);
            long limit = Money.mulBp(c.tiv, 8000 + rnd.nextInt(2001));
            long ded = DEDUCTIBLES[rnd.nextInt(DEDUCTIBLES.length)];
            if (i < 50) {
                Date newEff = Clock.addDays(today, -rnd.nextInt(340));
                Date oldEff = Clock.addMonths(newEff, -12);
                Pol old = policy(c, "RENEWED", oldEff, 12, limit, ded, null, null,
                        Clock.addDays(oldEff, -(5 + rnd.nextInt(20))));
                Date oldBind = past(Clock.addDays(old.created, 1));
                event(old, "QUOTE", old.premium, "Quoted", old.created, "uw1");
                event(old, "BIND", old.premium, "Bound", oldBind, "uw1");
                Inv oldInv = invoice(old, "PAID", oldBind);
                payment(oldInv, oldInv.amount, Clock.addDays(oldInv.due, -(1 + rnd.nextInt(20))));
                commission(old, "PAID", oldBind);

                Date renewedAt = past(Clock.addDays(old.exp, -(10 + rnd.nextInt(40))));
                Pol nw = policy(c, "BOUND", old.exp, 12, limit, ded, old, null, renewedAt);
                event(old, "RENEW", 0L, "Renewed as " + nw.no, renewedAt, "batch");
                event(nw, "RENEW", nw.premium, "Renewal of " + old.no, renewedAt, "batch");
                billCurrent(nw, renewedAt);
                commission(nw, "ACCRUED", renewedAt);
                c.boundPolicyNo = nw.no;
            } else {
                int j = i - 50;
                int kind = j % 10;
                if (kind <= 5) {
                    int term = rnd.nextInt(5) == 0 ? 6 : 12;
                    Date eff = Clock.addDays(today, -rnd.nextInt(term == 6 ? 150 : 330));
                    Pol p = policy(c, "BOUND", eff, term, limit, ded, null, null, Clock.addDays(eff, -(3 + rnd.nextInt(20))));
                    Date bindAt = past(Clock.addDays(p.created, 1));
                    event(p, "QUOTE", p.premium, "Quoted", p.created, "uw1");
                    event(p, "BIND", p.premium, "Bound", bindAt, "uw1");
                    billCurrent(p, bindAt);
                    commission(p, "ACCRUED", bindAt);
                    c.boundPolicyNo = p.no;
                } else if (kind == 6) {
                    Date eff = Clock.addDays(today, 5 + rnd.nextInt(25));
                    Pol p = policy(c, "QUOTED", eff, 12, limit, ded, null, null, Clock.addDays(today, -rnd.nextInt(5)));
                    event(p, "QUOTE", p.premium, "Quoted", p.created, "csr1");
                } else if (kind == 7) {
                    Date eff = Clock.addDays(today, 5 + rnd.nextInt(25));
                    boolean declined = j >= 25;
                    Pol p = policy(c, declined ? "DECLINED" : "REFERRED", eff, 12, limit, ded, null, null,
                            Clock.addDays(today, -(1 + rnd.nextInt(5))));
                    String reason = "Risk score " + riskScore(c) + " needs underwriter review (seed sample)";
                    event(p, "QUOTE", p.premium, "Quoted", p.created, "csr1");
                    event(p, "REFER", 0L, reason, p.created, "csr1");
                    int refId = tx.nextId("seq_underwriting_referral");
                    if (declined) {
                        Date decidedAt = past(Clock.addDays(p.created, 1));
                        ins("INSERT INTO underwriting_referral (referral_id, policy_id, reason, status_code, decision_note, "
                                + "created_at, decided_by, decided_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                                new Object[] {new Integer(refId), new Integer(p.id), reason, "DECLINED",
                                    "Outside appetite for this construction and protection class", p.created, "uw2", decidedAt});
                        event(p, "DECIDE", 0L, "Referral declined", decidedAt, "uw2");
                    } else {
                        ins("INSERT INTO underwriting_referral (referral_id, policy_id, reason, status_code, decision_note, "
                                + "created_at, decided_by, decided_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                                new Object[] {new Integer(refId), new Integer(p.id), reason, "OPEN", Db.NULL_VARCHAR,
                                    p.created, Db.NULL_VARCHAR, Db.NULL_TIMESTAMP});
                        task("Review referral for " + p.no, "REFERRAL", Clock.addDays(today, 3), "uw1", "policy", p.id);
                    }
                } else if (kind == 8) {
                    Date eff = Clock.addDays(today, -(120 + rnd.nextInt(120)));
                    // the first cancellation is recent, so the reinstate screen has a candidate
                    Date cancelOn = cancelSeen == 0 ? Clock.addDays(today, -5) : Clock.addDays(eff, 30 + rnd.nextInt(60));
                    cancelSeen++;
                    Pol p = policy(c, "CANCELLED", eff, 12, limit, ded, null, cancelOn, Clock.addDays(eff, -(3 + rnd.nextInt(20))));
                    Date bindAt = past(Clock.addDays(p.created, 1));
                    event(p, "QUOTE", p.premium, "Quoted", p.created, "uw1");
                    event(p, "BIND", p.premium, "Bound", bindAt, "uw1");
                    boolean paid = rnd.nextBoolean();
                    Inv inv = invoice(p, paid ? "PAID" : "VOID", bindAt);
                    if (paid) {
                        payment(inv, inv.amount, Clock.addDays(inv.due, -(1 + rnd.nextInt(20))));
                    }
                    commission(p, "VOID", bindAt);
                    long termDays = Clock.daysBetween(p.eff, p.exp);
                    long daysLeft = Clock.daysBetween(cancelOn, p.exp);
                    long unearned = termDays <= 0 || daysLeft <= 0 ? 0L : p.premium * daysLeft / termDays;
                    event(p, "CANCEL", 0L, "Cancelled at the insured's request", cancelOn, "csr1");
                    if (unearned > 0) {
                        boolean approved = cancelSeen % 2 == 0;
                        ins("INSERT INTO refund (refund_id, policy_id, amount_cents, reason, status_code, requested_by, "
                                + "approved_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                                new Object[] {new Integer(tx.nextId("seq_refund")), new Integer(p.id), new Long(unearned),
                                    "Unearned premium after cancellation", approved ? "APPROVED" : "REQUESTED", "bill1",
                                    approved ? (Object) "mgr1" : Db.NULL_VARCHAR, past(cancelOn)});
                    }
                } else {
                    Date eff = Clock.addDays(Clock.addMonths(today, -12), -(10 + rnd.nextInt(90)));
                    Pol p = policy(c, "EXPIRED", eff, 12, limit, ded, null, null, Clock.addDays(eff, -(3 + rnd.nextInt(20))));
                    Date bindAt = past(Clock.addDays(p.created, 1));
                    event(p, "QUOTE", p.premium, "Quoted", p.created, "uw1");
                    event(p, "BIND", p.premium, "Bound", bindAt, "uw1");
                    Inv inv = invoice(p, "PAID", bindAt);
                    payment(inv, inv.amount, Clock.addDays(inv.due, -(1 + rnd.nextInt(20))));
                    commission(p, "PAID", bindAt);
                    event(p, "EXPIRE", 0L, "Expired without renewal", p.exp, "batch");
                }
            }
        }
    }

    /** About 40 claims on policies that were in force, with reserves, payments, activities and fraud flags. */
    private void seedClaims() {
        List eligible = new ArrayList();
        for (int i = 0; i < policies.size(); i++) {
            Pol p = (Pol) policies.get(i);
            if ("BOUND".equals(p.status) || "RENEWED".equals(p.status) || "EXPIRED".equals(p.status)
                    || "CANCELLED".equals(p.status)) {
                eligible.add(p);
            }
        }
        if (eligible.size() == 0) {
            return;
        }
        Date yesterday = Clock.addDays(today, -1);
        int written = 0;
        for (int attempt = 0; attempt < CLAIMS * 10 && written < CLAIMS; attempt++) {
            Pol p = (Pol) eligible.get(rnd.nextInt(eligible.size()));
            Date end = p.exp;
            if (p.cancelled != null && p.cancelled.before(end)) {
                end = p.cancelled;
            }
            if (end.after(yesterday)) {
                end = yesterday;
            }
            int span = Clock.daysBetween(p.eff, end);
            if (span < 1) {
                continue;
            }
            claim(p, written, Clock.addDays(p.eff, rnd.nextInt(span + 1)));
            written++;
        }
    }

    private void claim(Pol p, int k, Date loss) {
        String cause = Const.CAUSES[rnd.nextInt(Const.CAUSES.length)];
        int causeIndex = 0;
        for (int i = 0; i < Const.CAUSES.length; i++) {
            if (Const.CAUSES[i].equals(cause)) {
                causeIndex = i;
            }
        }
        // a unique suffix keeps the REPEAT_TEXT rule quiet for seeded claims
        String description = LOSS_TEXT[causeIndex] + " (seed claim " + (k + 1) + ")";
        Date reported = past(Clock.addDays(loss, rnd.nextInt(4)));
        String adjuster = k % 2 == 0 ? "adj1" : "adj2";
        String customerName = p.cust.first + " " + p.cust.last;

        // fraud rules as listed in the contract (FraudService owns them at run time)
        int score = 0;
        List flags = new ArrayList();
        if (Clock.daysBetween(p.eff, loss) <= 30) {
            score += 40;
            flags.add(new Object[] {"LOSS_SOON_AFTER_BIND", new Integer(40), "Loss within 30 days of the effective date"});
        }
        Date yearBefore = Clock.addMonths(loss, -12);
        int others = 0;
        for (int i = 0; i < losses.size(); i++) {
            long[] l = (long[]) losses.get(i);
            if (l[0] == p.id && l[1] >= yearBefore.getTime() && l[1] <= loss.getTime()) {
                others++;
            }
        }
        if (others >= 2) {
            score += 30;
            flags.add(new Object[] {"MULTIPLE_CLAIMS_12M", new Integer(30), "Two or more other claims in the 12 months before the loss"});
        }
        if (p.limit * 10L >= p.cust.tiv * 9L) {
            score += 30;
            flags.add(new Object[] {"HIGH_LIMIT_RATIO", new Integer(30), "Policy limit is at least 90% of the TIV"});
        }
        String fraudStatus = score >= 50 ? "FLAGGED" : "NONE";
        String status = CLAIM_FLOW[k % CLAIM_FLOW.length];
        if ("FLAGGED".equals(fraudStatus) && ("APPROVED".equals(status) || "CLOSED".equals(status))) {
            status = "INVESTIGATING";
        }
        Date closedAt = "CLOSED".equals(status) ? past(Clock.addDays(reported, 45)) : null;

        int claimId = tx.nextId("seq_claim");
        String claimNo = tx.nextRef("seq_claim_no", "CL", 9);
        ins("INSERT INTO claim (claim_id, claim_no, policy_id, loss_on, reported_on, cause_code, description, status_code, "
                + "fraud_score, fraud_status, assigned_to, closed_at, created_by, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(claimId), claimNo, new Integer(p.id), loss, reported, cause, description, status,
                    new Integer(score), fraudStatus, adjuster, closedAt == null ? Db.NULL_TIMESTAMP : (Object) closedAt,
                    "csr1", reported});
        losses.add(new long[] {p.id, loss.getTime()});

        for (int i = 0; i < flags.size(); i++) {
            Object[] f = (Object[]) flags.get(i);
            ins("INSERT INTO fraud_flag (flag_id, claim_id, rule_code, points, detail, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_fraud_flag")), new Integer(claimId), f[0], f[1], f[2], reported});
        }

        activity(claimId, "First notice of loss recorded", reported, "csr1");
        activity(claimId, "Assigned to " + adjuster, reported, "csr1");
        if ("FLAGGED".equals(fraudStatus)) {
            activity(claimId, "Fraud review required (score " + score + ")", reported, "batch");
            task("Review fraud flags on " + claimNo, "FRAUD_REVIEW", Clock.addDays(today, 5), adjuster, "claim", claimId);
        }

        // every third OPEN claim is left without a reserve so the reserve job has work
        boolean noReserve = "OPEN".equals(status) && k % 3 == 0;
        long indemnity = 0L;
        if (!noReserve) {
            indemnity = Math.min(p.limit, 50000L + (long) rnd.nextInt(4950001));
            Date setAt = past(Clock.addDays(reported, 1));
            reserve(claimId, "INDEMNITY", indemnity, setAt, adjuster);
            reserve(claimId, "EXPENSE", Money.mulBp(indemnity, 1000), setAt, adjuster);
            activity(claimId, "Reserves set", setAt, adjuster);
        }
        if (!"OPEN".equals(status)) {
            activity(claimId, "Investigation started", past(Clock.addDays(reported, 3)), adjuster);
        }
        if ("APPROVED".equals(status) || "CLOSED".equals(status)) {
            if (indemnity == 0L) {
                indemnity = Math.min(p.limit, 50000L + (long) rnd.nextInt(4950001));
            }
            indemnity = Math.min(p.limit, Money.mulBp(indemnity, 11000));
            Date revisedAt = past(Clock.addDays(reported, 10));
            reserve(claimId, "INDEMNITY", indemnity, revisedAt, adjuster);
            activity(claimId, "Indemnity reserve revised after inspection", revisedAt, adjuster);
            activity(claimId, "Claim approved", past(Clock.addDays(reported, 12)), adjuster);
            long pay = "CLOSED".equals(status) ? indemnity : indemnity / 2L;
            if (pay > 0) {
                Date paidAt = past(Clock.addDays(reported, 15));
                ins("INSERT INTO claim_payment (payment_id, claim_id, amount_cents, payee, check_ref, paid_at, paid_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                        new Object[] {new Integer(tx.nextId("seq_claim_payment")), new Integer(claimId), new Long(pay),
                            customerName, "CHK" + (100000 + k), paidAt, adjuster});
                activity(claimId, "Payment issued", paidAt, adjuster);
                if ("CLOSED".equals(status) && k % 16 == 7 && pay / 2L > 0) {
                    ins("INSERT INTO recovery (recovery_id, claim_id, source_name, amount_cents, received_at) VALUES (?, ?, ?, ?, ?)",
                            new Object[] {new Integer(tx.nextId("seq_recovery")), new Integer(claimId),
                                "Subrogation from a third-party insurer", new Long(pay / 2L), past(Clock.addDays(reported, 40))});
                }
            }
            if ("CLOSED".equals(status)) {
                activity(claimId, "Claim closed after final payment", closedAt, adjuster);
            }
        } else if ("DENIED".equals(status)) {
            activity(claimId, "Claim denied: the loss is excluded by the policy wording", past(Clock.addDays(reported, 12)), adjuster);
        }
    }

    /** WELCOME letters for the first customers, rendered with the stored template body. */
    private void seedLetters() {
        Map t = tx.queryOne("SELECT body FROM letter_template WHERE template_code = ?", new Object[] {"WELCOME"});
        if (t == null) {
            return;
        }
        String body = (String) t.get("body");
        String day = Clock.formatDate(today);
        for (int i = 0; i < LETTERS && i < customers.size(); i++) {
            Cust c = (Cust) customers.get(i);
            String text = body;
            text = replaceAll(text, "{customer_name}", c.first + " " + c.last);
            text = replaceAll(text, "{customer_no}", c.no);
            text = replaceAll(text, "{policy_no}", c.boundPolicyNo == null ? "none" : c.boundPolicyNo);
            text = replaceAll(text, "{today}", day);
            if (text.length() > 2000) {
                text = text.substring(0, 2000);
            }
            ins("INSERT INTO correspondence (corr_id, customer_id, template_code, rendered_text, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_correspondence")), new Integer(c.id), "WELCOME", text, now, "csr1"});
        }
    }

    // ------------------------------------------------------------------ row writers

    private Pol policy(Cust c, String status, Date eff, int term, long limit, long ded, Pol renewedFrom,
            Date cancelledOn, Date created) {
        Pol p = new Pol();
        p.cust = c;
        p.status = status;
        p.eff = eff;
        p.exp = Clock.addMonths(eff, term);
        p.term = term;
        p.limit = limit;
        p.premium = premium(c, ded, term);
        p.cancelled = cancelledOn;
        p.created = past(created);
        p.id = tx.nextId("seq_policy");
        p.no = tx.nextRef("seq_policy_no", "P", 9);
        ins("INSERT INTO policy (policy_id, policy_no, customer_id, property_id, status_code, term_months, effective_on, "
                + "expires_on, limit_cents, deductible_cents, premium_cents, risk_score, renewed_from_id, cancelled_on, "
                + "created_at, created_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(p.id), p.no, new Integer(c.id), new Integer(c.propertyId), status,
                    new Integer(term), eff, p.exp, new Long(limit), new Long(ded), new Long(p.premium),
                    new Integer(riskScore(c)),
                    renewedFrom == null ? Db.NULL_INTEGER : (Object) new Integer(renewedFrom.id),
                    cancelledOn == null ? Db.NULL_TIMESTAMP : (Object) cancelledOn,
                    p.created, "uw1"});
        long[] parts = Money.split(p.premium, Const.COVERAGES.length);
        long[] limits = {limit, Money.mulBp(limit, 5000), 30000000L, Money.mulBp(limit, 2000)};
        for (int i = 0; i < Const.COVERAGES.length; i++) {
            ins("INSERT INTO coverage (coverage_id, policy_id, coverage_code, limit_cents, premium_cents) VALUES (?, ?, ?, ?, ?)",
                    new Object[] {new Integer(tx.nextId("seq_coverage")), new Integer(p.id), Const.COVERAGES[i],
                        new Long(limits[i]), new Long(parts[i])});
        }
        policies.add(p);
        return p;
    }

    private void event(Pol p, String type, long amount, String detail, Date at, String by) {
        ins("INSERT INTO policy_event (event_id, policy_id, event_type, amount_cents, detail, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_policy_event")), new Integer(p.id), type, new Long(amount),
                    detail, past(at), by});
    }

    private Inv invoice(Pol p, String status, Date created) {
        Inv inv = new Inv();
        inv.id = tx.nextId("seq_invoice");
        inv.no = tx.nextRef("seq_invoice_no", "INV", 9);
        inv.amount = p.premium;
        inv.due = Clock.addDays(p.eff, 30);
        ins("INSERT INTO invoice (invoice_id, invoice_no, policy_id, amount_cents, due_on, status_code, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(inv.id), inv.no, new Integer(p.id), new Long(inv.amount), inv.due, status,
                    past(created)});
        return inv;
    }

    private void payment(Inv inv, long amount, Date at) {
        ins("INSERT INTO billing_payment (payment_id, invoice_id, amount_cents, method_code, reference, received_at, received_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_billing_payment")), new Integer(inv.id), new Long(amount),
                    Const.PAY_METHODS[rnd.nextInt(Const.PAY_METHODS.length)], "SEED-" + inv.no, past(at), "bill1"});
    }

    /** Invoice for a policy that is in force: about 15% paid, 10% part paid, the rest open or overdue. */
    private void billCurrent(Pol p, Date bindAt) {
        int roll = rnd.nextInt(20);
        if (roll < 3) {
            Inv inv = invoice(p, "PAID", bindAt);
            payment(inv, inv.amount, Clock.addDays(inv.due, -(1 + rnd.nextInt(20))));
            return;
        }
        Date due = Clock.addDays(p.eff, 30);
        String status = due.before(today) && roll % 2 == 0 ? "OVERDUE" : "OPEN";
        Inv inv = invoice(p, status, bindAt);
        if (roll < 5) {
            payment(inv, inv.amount / 2L, Clock.addDays(inv.due, -(1 + rnd.nextInt(20))));
        }
        if ("OVERDUE".equals(status)) {
            task("Collect overdue invoice " + inv.no, "COLLECTION", Clock.addDays(today, 7), "bill1", "invoice", inv.id);
        }
    }

    private void commission(Pol p, String status, Date at) {
        ins("INSERT INTO commission (commission_id, policy_id, agent_code, amount_cents, status_code, accrued_at) "
                + "VALUES (?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_commission")), new Integer(p.id), "AG001",
                    new Long(Money.mulBp(p.premium, 1000)), status, past(at)});
    }

    private void task(String title, String kind, Date due, String assignee, String relatedType, int relatedId) {
        ins("INSERT INTO task (task_id, title, task_kind, status_code, due_on, assigned_to, related_type, related_id, "
                + "created_at, completed_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_task")), title, kind, "OPEN", due, assignee, relatedType,
                    new Integer(relatedId), now, Db.NULL_TIMESTAMP});
    }

    private void reserve(int claimId, String type, long amount, Date at, String by) {
        ins("INSERT INTO claim_reserve (reserve_id, claim_id, reserve_type, amount_cents, set_at, set_by) VALUES (?, ?, ?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_claim_reserve")), new Integer(claimId), type, new Long(amount),
                    past(at), by});
    }

    private void activity(int claimId, String note, Date at, String by) {
        ins("INSERT INTO claim_activity (activity_id, claim_id, note, created_at, created_by) VALUES (?, ?, ?, ?, ?)",
                new Object[] {new Integer(tx.nextId("seq_claim_activity")), new Integer(claimId), note, past(at), by});
    }

    /** Runs one INSERT and counts it under the table named after INSERT INTO. */
    private void ins(String sql, Object[] params) {
        tx.update(sql, params);
        String rest = sql.substring("INSERT INTO ".length());
        String table = rest.substring(0, rest.indexOf(' '));
        Integer c = (Integer) counts.get(table);
        counts.put(table, new Integer(c == null ? 1 : c.intValue() + 1));
    }

    // ------------------------------------------------------------------ rules

    /** Contract formula: TIV times BASE, then construction, protection, flood, deductible and term factors; minimum 100 cents. */
    private long premium(Cust c, long deductible, int term) {
        long p = Money.mulBp(c.tiv, rate("BASE"));
        p = Money.mulBp(p, rate("CONSTRUCTION_" + c.construction));
        p = Money.mulBp(p, rate(c.protection <= 4 ? "PROTECTION_1_4" : (c.protection <= 7 ? "PROTECTION_5_7" : "PROTECTION_8_10")));
        p = Money.mulBp(p, rate("FLOOD_" + c.flood));
        p = Money.mulBp(p, rate(dedCode(deductible)));
        p = Money.mulBp(p, rate("TERM_" + term));
        return p < 100L ? 100L : p;
    }

    private static String dedCode(long deductible) {
        if (deductible <= 50000L) {
            return "DED_500";
        }
        if (deductible <= 100000L) {
            return "DED_1000";
        }
        if (deductible <= 250000L) {
            return "DED_2500";
        }
        return "DED_5000";
    }

    /** Seed approximation of the risk score (0-60); RatingService owns the real calculation. */
    private static int riskScore(Cust c) {
        int s = 0;
        if ("FRAME".equals(c.construction)) {
            s += 15;
        } else if ("MIXED".equals(c.construction)) {
            s += 10;
        }
        if (c.protection >= 8) {
            s += 15;
        } else if (c.protection >= 5) {
            s += 5;
        }
        if ("A".equals(c.flood)) {
            s += 20;
        } else if ("B".equals(c.flood)) {
            s += 10;
        } else if ("C".equals(c.flood)) {
            s += 5;
        }
        if (c.yearBuilt < 1960) {
            s += 10;
        }
        return s;
    }

    private long rate(String code) {
        Long v = (Long) rateCache.get(code);
        if (v == null) {
            long bp = tx.queryLong("SELECT rate_bp FROM rate_table WHERE rate_code = ?", new Object[] {code});
            if (bp <= 0) {
                throw PiException.state("Refused: rate code " + code + " is missing from rate_table.");
            }
            v = new Long(bp);
            rateCache.put(code, v);
        }
        return v.longValue();
    }

    /** No seeded timestamp is later than now. */
    private Date past(Date d) {
        return d.after(now) ? now : d;
    }

    /** String.replace(CharSequence, CharSequence) is JDK 5, so this is done by hand. */
    private static String replaceAll(String text, String token, String value) {
        StringBuffer sb = new StringBuffer();
        int from = 0;
        int at = text.indexOf(token, from);
        while (at >= 0) {
            sb.append(text.substring(from, at)).append(value);
            from = at + token.length();
            at = text.indexOf(token, from);
        }
        sb.append(text.substring(from));
        return sb.toString();
    }
}
