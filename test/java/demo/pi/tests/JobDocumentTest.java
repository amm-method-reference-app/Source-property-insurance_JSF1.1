package demo.pi.tests;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import demo.pi.core.Clock;
import demo.pi.core.Config;
import demo.pi.core.Ctx;
import demo.pi.core.Money;
import demo.pi.core.PiException;
import demo.pi.db.Db;
import demo.pi.db.Row;
import demo.pi.db.Tx;
import demo.pi.job.JobRunner;
import demo.pi.service.BillingService;
import demo.pi.service.ClaimService;
import demo.pi.service.CustomerService;
import demo.pi.service.DocumentService;
import demo.pi.service.PolicyService;
import demo.pi.service.PropertyService;
import demo.pi.service.ReportService;
import demo.pi.service.TaskService;

/**
 * Documents, letters, tasks, reports and batch jobs.
 *
 * Needs the local demo database. Every record it creates carries a unique tag in its text, and
 * documents are written to a temporary folder that is removed at the end. The job checks run the
 * real jobs over the whole demo database (for example the expiration job expires every bound
 * policy that is past due on the chosen date), which is acceptable only on the demo datastore
 * that requireDemoDb() insists on. Expected values marked "hand-worked" were calculated on paper
 * from the rules in docs/CONTRACT.md; they are not results of a run.
 */
public final class JobDocumentTest {
    private static final String[] CONFIG_KEYS = {
        "db.driver", "db.url", "db.user", "db.password", "search.limit", "session.idleMinutes",
        "lockout.failures", "lockout.minutes", "password.iterations", "refund.approvalThresholdCents",
        "underwriting.referScore", "scheduler.intervalMinutes", "job.user"
    };

    /** Shared state of one test run. */
    private static final class Env {
        TestBase t;
        Ctx admin;
        Ctx readOnly;
        Ctx csr;
        String tag;
        Date today;
        long[] p1;
        long[] p2;
        long[] p3;
        Date p3Eff;
        String p3First;
        String p3Last;
        long claimId;
    }

    private JobDocumentTest() {
    }

    public static void run(TestBase t) throws Exception {
        t.begin("JobDocumentTest");
        t.requireDemoDb();

        final Env e = new Env();
        e.t = t;
        e.admin = findCtx("admin1", "Admin");
        if (e.admin == null) {
            e.admin = findCtx(null, "Admin");
        }
        if (e.admin == null) {
            t.fail("no active Admin user in app_user (seed the demo data first)");
            return;
        }
        e.readOnly = findCtx(null, "ReadOnly");
        e.csr = findCtx(null, "CSR");
        if (e.readOnly == null) {
            t.fail("no active ReadOnly user in app_user: the DENIED checks for documents, tasks and jobs are skipped");
        }
        if (e.csr == null) {
            t.fail("no active CSR user in app_user: the DENIED check for reports is skipped");
        }
        e.tag = Long.toString(Clock.now().getTime());
        e.today = Clock.startOfDay(Clock.now());

        try {
            // Back-dated policies, so the jobs can run "as of today" and only touch policies that are really due:
            // policy 1 (6 months) expires about 10 days from today, policy 2 (12 months) expired about 35 days ago.
            Date eff1 = Clock.addDays(Clock.addMonths(e.today, -6), 10);
            Date eff2 = Clock.addDays(e.today, -400);
            e.p1 = makeBound(e, "Renew", "Pone" + e.tag, 6, "Tina", eff1);
            e.p2 = makeBound(e, "Expire", "Ptwo" + e.tag, 12, "Tom", eff2);
            if (e.p1 == null || e.p2 == null) {
                return;
            }
            agingAndClaim(e);
            if (e.p3 == null) {
                return;
            }
            documents(e);
            letters(e);
            tasks(e);
            reports(e);
            jobs(e);
        } catch (PiException ex) {
            t.fail("unexpected " + ex.getCode() + ": " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ test data

    /** Customer, property, quoted and bound policy. Returns {customerId, propertyId, policyId} or null (after t.fail). */
    private static long[] makeBound(Env e, String label, String lastName, int termMonths, String firstName, Date effective) {
        Map c = new HashMap();
        c.put("last_name", lastName);
        c.put("first_name", firstName);
        c.put("address1", "1 Test Way");
        c.put("city", "Testville");
        c.put("state_code", "TX");
        c.put("postal_code", "30301");
        c.put("force", "Y");
        long cid = CustomerService.create(e.admin, c);

        Map pr = new HashMap();
        pr.put("address1", "1 Test Way");
        pr.put("city", "Testville");
        pr.put("state_code", "TX");
        pr.put("postal_code", "30301");
        pr.put("construction_code", "MASONRY");
        pr.put("year_built", new Integer(1998));
        pr.put("sq_ft", new Integer(2000));
        pr.put("protection_class", new Integer(3));
        pr.put("tiv_cents", new Long(30000000L));
        pr.put("flood_zone", "X");
        long propId = PropertyService.add(e.admin, cid, pr);

        Map q = new HashMap();
        q.put("limit_cents", new Long(25000000L));
        q.put("deductible_cents", new Long(100000L));
        q.put("term_months", new Integer(termMonths));
        q.put("effective_on", effective);
        long pol = PolicyService.quote(e.admin, cid, propId, q);

        Map row = one("SELECT status_code FROM policy WHERE policy_id = ?", new Object[] {new Integer((int) pol)});
        String status = row == null ? "" : Row.str(row, "status_code");
        if (!"QUOTED".equals(status)) {
            e.t.fail("setup " + label + ": the quote came back " + status + " (a low-risk quote was expected)");
            return null;
        }
        PolicyService.bind(e.admin, pol);
        return new long[] {cid, propId, pol};
    }

    // ------------------------------------------------------------------ aging, claim

    private static void agingAndClaim(Env e) throws Exception {
        TestBase t = e.t;
        final Ctx admin = e.admin;
        t.begin("Billing aging (hand-worked)");
        // Policy 3 takes effect 100 days ago, so its one invoice is due 70 days ago (effective_on + 30 days).
        e.p3Eff = Clock.addDays(e.today, -100);
        Date due = Clock.addDays(e.p3Eff, 30);
        final Date[] asOfs = {
            Clock.addDays(due, -5), due, Clock.addDays(due, 1), Clock.addDays(due, 30),
            Clock.addDays(due, 31), Clock.addDays(due, 60), Clock.addDays(due, 61)
        };
        // Bucket expected for each date: 0 current, 1 = 1-30, 2 = 31-60, 3 = 61+ days past due.
        // due-5 and due: not past due (current); due+1 and due+30: 1-30; due+31 and due+60: 31-60; due+61: 61+.
        int[] expected = {0, 0, 1, 1, 2, 2, 3};

        long[][] before = new long[asOfs.length][];
        for (int i = 0; i < asOfs.length; i++) {
            before[i] = agingTotals(e, asOfs[i]);
        }

        e.p3First = "=SUM(1,2)";
        e.p3Last = "Pthree" + e.tag;
        e.p3 = makeBound(e, "Claim", e.p3Last, 12, e.p3First, e.p3Eff);
        if (e.p3 == null) {
            return;
        }
        Map inv = one("SELECT invoice_id, invoice_no, amount_cents, due_on FROM invoice WHERE policy_id = ? ORDER BY invoice_id",
                new Object[] {new Integer((int) e.p3[2])});
        if (inv == null) {
            t.fail("bind did not create an invoice for policy 3");
            return;
        }
        long invoiceId = Row.lng(inv, "invoice_id");
        long amount = Row.lng(inv, "amount_cents");
        t.sameNum(due.getTime(), Row.date(inv, "due_on").getTime(), "invoice due date is the effective date plus 30 days");
        final long paid = 100L;
        if (amount <= paid) {
            t.fail("premium too small for the partial payment of the aging check: " + amount);
            return;
        }
        BillingService.recordPayment(e.admin, invoiceId, paid, "CHECK", "T" + e.tag);
        long expectedBalance = amount - paid;

        for (int i = 0; i < asOfs.length; i++) {
            long[] after = agingTotals(e, asOfs[i]);
            for (int b = 0; b < 4; b++) {
                long wantCount = b == expected[i] ? 1 : 0;
                long wantSum = b == expected[i] ? expectedBalance : 0;
                t.sameNum(wantCount, after[b] - before[i][b], "aging " + Clock.formatDate(asOfs[i]) + " bucket " + b + " count delta");
                t.sameNum(wantSum, after[4 + b] - before[i][4 + b], "aging " + Clock.formatDate(asOfs[i]) + " bucket " + b + " balance delta");
            }
        }
        List rows = ReportService.billingAging(e.admin, asOfs[0]);
        t.sameNum(4, rows.size(), "aging always returns four buckets");
        t.same("current", ((Map) rows.get(0)).get("bucket"), "first bucket name");
        t.same("61+", ((Map) rows.get(3)).get("bucket"), "last bucket name");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ReportService.billingAging(admin, null);
            }
        }, "aging needs an as-of date");

        // Claim on policy 3 (used by the reports, documents and jobs below).
        Map in = new HashMap();
        in.put("policy_id", new Long(e.p3[2]));
        in.put("loss_on", e.today);
        in.put("cause_code", "WATER");
        in.put("description", "Burst pipe test " + e.tag);
        e.claimId = ClaimService.fnol(e.admin, in);
        t.ok(e.claimId > 0, "claim created for policy 3");
    }

    /** {count0..count3, sum0..sum3} for the four aging buckets. */
    private static long[] agingTotals(Env e, Date asOf) {
        List rows = ReportService.billingAging(e.admin, asOf);
        long[] out = new long[8];
        for (int i = 0; i < 4 && i < rows.size(); i++) {
            Map m = (Map) rows.get(i);
            out[i] = Row.lng(m, "count");
            out[4 + i] = Row.lng(m, "balance_cents");
        }
        return out;
    }

    // ------------------------------------------------------------------ documents

    private static void documents(Env e) throws Exception {
        final TestBase t = e.t;
        t.begin("Documents");
        final Ctx admin = e.admin;
        final long cid = e.p3[0];
        final long claimId = e.claimId;

        final File dir = File.createTempFile("pi-docs-", ".d");
        dir.delete();
        if (!dir.mkdir()) {
            t.fail("could not create the temporary document folder");
            return;
        }
        Config original = Db.config();
        Properties base = copyConfig(original);
        Properties withDir = new Properties();
        withDir.putAll(base);
        withDir.setProperty("storage.docDir", dir.getAbsolutePath());
        try {
            Db.init(Config.fromProperties(base));
            t.expectCode("STATE", new TestBase.Action() {
                public void run() throws Exception {
                    DocumentService.upload(admin, cid, 0L, "a.txt", "text/plain", ascii("x"));
                }
            }, "upload refuses when storage.docDir is not configured");

            Db.init(Config.fromProperties(withDir));

            // accept a small text file
            final byte[] hello = ascii("hello");
            long docId = DocumentService.upload(admin, cid, 0L, "note.txt", "text/plain", hello);
            t.ok(docId > 0, "upload accepts a small text file");
            Map meta = DocumentService.meta(admin, docId);
            t.same("note.txt", meta.get("file_name"), "meta file_name");
            t.same("text/plain", meta.get("content_type"), "meta content_type");
            t.sameNum(5, Row.lng(meta, "size_bytes"), "meta size_bytes");
            // hand-worked: the well-known SHA-256 of the five characters "hello"
            t.same("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", meta.get("sha256_hex"), "meta sha256_hex");
            t.ok(Arrays.equals(hello, DocumentService.read(admin, docId)), "read returns the uploaded bytes");
            t.ok(hasId(DocumentService.listFor(admin, cid), "document_id", docId), "listFor shows the document");

            File stored = storedFile(dir, docId);
            t.ok(stored != null, "a stored file with the generated name exists");
            if (stored != null) {
                t.ok(stored.getName().indexOf("note") < 0, "the stored file name does not use the client name");
                t.ok(stored.getName().endsWith(".txt"), "the stored file name has the fixed extension");
            }

            // accepted variants: upper-case extension, linked claim, exact size cap
            long pdfId = DocumentService.upload(admin, cid, claimId, "SCAN.PDF", "application/pdf", ascii("%PDF-test"));
            t.ok(pdfId > 0, "upload accepts an upper-case extension and a claim of the customer");
            t.sameNum(claimId, Row.lng(DocumentService.meta(admin, pdfId), "claim_id"), "document is linked to the claim");
            long maxId = DocumentService.upload(admin, cid, 0L, "max.txt", "text/plain", new byte[DocumentService.MAX_BYTES]);
            t.ok(maxId > 0, "upload accepts a file of exactly the size cap");

            // rejections, and no stray files left behind
            int filesBefore = dir.list().length;
            final byte[] small = ascii("data");
            t.expectCode("VALIDATION", upload(admin, cid, "run.exe", "text/plain", small), "bad extension is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "noext", "text/plain", small), "no extension is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "a.txt", "application/x-msdownload", small), "bad content type is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "a.txt", "image/png", small), "extension that does not match the type is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "../evil.txt", "text/plain", small), "path with .. is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "..\\evil.txt", "text/plain", small), "path with backslash is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "sub/evil.txt", "text/plain", small), "path with slash is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "C:\\evil.txt", "text/plain", small), "drive path is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "evil" + (char) 0 + ".txt", "text/plain", small), "NUL in the name is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "empty.txt", "text/plain", new byte[0]), "empty file is refused");
            t.expectCode("VALIDATION", upload(admin, cid, "null.txt", "text/plain", null), "null data is refused");
            t.expectCode("LIMIT", upload(admin, cid, "big.txt", "text/plain", new byte[DocumentService.MAX_BYTES + 1]), "oversize file is refused");
            t.expectCode("NOT_FOUND", upload(admin, 999999999L, "a.txt", "text/plain", small), "unknown customer is refused");
            t.expectCode("VALIDATION", new TestBase.Action() {
                public void run() throws Exception {
                    DocumentService.upload(admin, cid, 999999999L, "a.txt", "text/plain", small);
                }
            }, "claim that is not the customer's is refused");
            t.sameNum(filesBefore, dir.list().length, "refused uploads leave no file behind");
            if (e.readOnly != null) {
                final Ctx ro = e.readOnly;
                t.expectCode("DENIED", new TestBase.Action() {
                    public void run() throws Exception {
                        DocumentService.upload(ro, cid, 0L, "a.txt", "text/plain", small);
                    }
                }, "upload without document.write is denied");
            }

            // hash is verified on read
            if (stored != null) {
                overwrite(stored, ascii("HELLO")); // same length, different bytes
                final long tamperedId = docId;
                t.expectCode("STATE", new TestBase.Action() {
                    public void run() throws Exception {
                        DocumentService.read(admin, tamperedId);
                    }
                }, "read detects a changed file");
                overwrite(stored, hello);
                t.ok(Arrays.equals(hello, DocumentService.read(admin, docId)), "read works again once the bytes are restored");
            }
            File pdf = storedFile(dir, pdfId);
            if (pdf != null) {
                t.ok(pdf.delete(), "removed a stored file for the missing-file check");
                final long missingId = pdfId;
                t.expectCode("STATE", new TestBase.Action() {
                    public void run() throws Exception {
                        DocumentService.read(admin, missingId);
                    }
                }, "read of a missing file is a STATE error");
            }
            t.expectCode("NOT_FOUND", new TestBase.Action() {
                public void run() throws Exception {
                    DocumentService.read(admin, 999999999L);
                }
            }, "read of an unknown document");
        } finally {
            Db.init(original);
            deleteDir(dir);
        }
    }

    private static TestBase.Action upload(final Ctx ctx, final long cid, final String name, final String type, final byte[] data) {
        return new TestBase.Action() {
            public void run() throws Exception {
                DocumentService.upload(ctx, cid, 0L, name, type, data);
            }
        };
    }

    // ------------------------------------------------------------------ letters

    private static void letters(Env e) throws Exception {
        final TestBase t = e.t;
        t.begin("Letters");
        final Ctx admin = e.admin;
        String code = "T" + e.tag;
        Tx tx = Db.begin();
        try {
            tx.update("INSERT INTO letter_template (template_code, title, body) VALUES (?, ?, ?)",
                    new Object[] {code, "Test letter", "Dear {customer_name} ({customer_no}), policy {policy_no} on {today}. {unknown} {customer_name}"});
            tx.commit();
        } finally {
            tx.close();
        }
        Date now = Clock.now();
        String today = Clock.formatDate(now);

        long corr = DocumentService.renderLetter(admin, e.p3[0], code);
        Map cust = one("SELECT customer_no FROM customer WHERE customer_id = ?", new Object[] {new Integer((int) e.p3[0])});
        Map pol = one("SELECT policy_no FROM policy WHERE policy_id = ?", new Object[] {new Integer((int) e.p3[2])});
        String name = e.p3First + " " + e.p3Last;
        String want = "Dear " + name + " (" + Row.str(cust, "customer_no") + "), policy " + Row.str(pol, "policy_no")
                + " on " + today + ". {unknown} " + name;
        Map row = one("SELECT rendered_text FROM correspondence WHERE corr_id = ?", new Object[] {new Integer((int) corr)});
        t.same(want, row == null ? null : row.get("rendered_text"), "letter placeholders are substituted");
        t.ok(hasId(DocumentService.listCorrespondence(admin, e.p3[0]), "corr_id", corr), "listCorrespondence shows the letter");
        t.ok(has(DocumentService.listTemplates(admin), "template_code", code), "listTemplates shows the template");

        // A customer with no bound policy gets "none"; a name that looks like a placeholder is not expanded again.
        Map c = new HashMap();
        c.put("last_name", "Zed{today}" + e.tag);
        c.put("first_name", "Nopol");
        c.put("address1", "2 Test Way");
        c.put("city", "Testville");
        c.put("state_code", "TX");
        c.put("postal_code", "30301");
        c.put("force", "Y");
        long cid2 = CustomerService.create(admin, c);
        Map cust2 = one("SELECT customer_no FROM customer WHERE customer_id = ?", new Object[] {new Integer((int) cid2)});
        long corr2 = DocumentService.renderLetter(admin, cid2, code);
        String name2 = "Nopol Zed{today}" + e.tag;
        String want2 = "Dear " + name2 + " (" + Row.str(cust2, "customer_no") + "), policy none on " + today + ". {unknown} " + name2;
        Map row2 = one("SELECT rendered_text FROM correspondence WHERE corr_id = ?", new Object[] {new Integer((int) corr2)});
        t.same(want2, row2 == null ? null : row2.get("rendered_text"), "no bound policy gives none, and substituted text is not expanded twice");

        final long cidFinal = e.p3[0];
        t.expectCode("NOT_FOUND", new TestBase.Action() {
            public void run() throws Exception {
                DocumentService.renderLetter(admin, cidFinal, "NO_SUCH_TEMPLATE");
            }
        }, "unknown template");
        t.expectCode("NOT_FOUND", new TestBase.Action() {
            public void run() throws Exception {
                DocumentService.renderLetter(admin, 999999999L, "NO_SUCH_TEMPLATE");
            }
        }, "unknown customer or template");
        final String codeFinal = code;
        if (e.readOnly != null) {
            final Ctx ro = e.readOnly;
            t.expectCode("DENIED", new TestBase.Action() {
                public void run() throws Exception {
                    DocumentService.renderLetter(ro, cidFinal, codeFinal);
                }
            }, "render without document.write is denied");
        }
    }

    // ------------------------------------------------------------------ tasks

    private static void tasks(Env e) throws Exception {
        final TestBase t = e.t;
        t.begin("Tasks");
        final Ctx admin = e.admin;
        final String who = "t" + e.tag;
        Date longAgo = Clock.parseDate("1990-01-01", "date");
        Date farFuture = Clock.parseDate("2099-01-01", "date");

        final Map a = taskMap("Overdue test task " + e.tag, longAgo, who, e.p3[2]);
        final Map b = taskMap("Future test task " + e.tag, farFuture, who, e.p3[2]);
        long idA = TaskService.create(admin, a);
        long idB = TaskService.create(admin, b);
        t.ok(idA > 0 && idB > 0 && idA != idB, "tasks are created");

        List open = TaskService.listOpen(admin, who);
        t.sameNum(2, open.size(), "listOpen for the assignee shows both tasks");
        t.ok(hasId(open, "task_id", idA) && hasId(open, "task_id", idB), "listOpen holds both ids");
        t.sameNum(0, TaskService.listOpen(admin, "nobody-" + e.tag).size(), "listOpen for another assignee is empty");
        t.ok(TaskService.listOpen(admin, null).size() >= 1, "listOpen with no assignee lists open tasks");
        t.ok(TaskService.listOpen(admin, "").size() >= 1, "listOpen with an empty assignee lists open tasks");

        t.ok(hasId(TaskService.overdue(admin, Clock.now()), "task_id", idA), "overdue lists the past task");
        t.ok(!hasId(TaskService.overdue(admin, Clock.now()), "task_id", idB), "overdue does not list the future task");
        t.ok(!hasId(TaskService.overdue(admin, Clock.parseDate("1990-01-01", "date")), "task_id", idA),
                "a task due on the as-of day is not overdue yet");
        t.ok(hasId(TaskService.overdue(admin, Clock.parseDate("1990-01-02", "date")), "task_id", idA),
                "a task due the day before the as-of day is overdue");

        TaskService.complete(admin, idA);
        Map done = one("SELECT status_code, completed_at FROM task WHERE task_id = ?", new Object[] {new Integer((int) idA)});
        t.same("DONE", done == null ? null : done.get("status_code"), "completed task is DONE");
        t.ok(done != null && done.get("completed_at") != null, "completed task has a completion time");
        t.ok(!hasId(TaskService.listOpen(admin, who), "task_id", idA), "completed task is no longer open");
        t.ok(!hasId(TaskService.overdue(admin, Clock.now()), "task_id", idA), "completed task is no longer overdue");
        final long idAFinal = idA;
        t.expectCode("STATE", new TestBase.Action() {
            public void run() throws Exception {
                TaskService.complete(admin, idAFinal);
            }
        }, "completing a done task");
        t.expectCode("NOT_FOUND", new TestBase.Action() {
            public void run() throws Exception {
                TaskService.complete(admin, 999999999L);
            }
        }, "completing an unknown task");

        final Map noTitle = taskMap("", longAgo, who, e.p3[2]);
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                TaskService.create(admin, noTitle);
            }
        }, "title is required");
        final Map noDue = taskMap("No due " + e.tag, longAgo, who, e.p3[2]);
        noDue.remove("due_on");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                TaskService.create(admin, noDue);
            }
        }, "due date is required");
        final Map noType = taskMap("No type " + e.tag, longAgo, who, e.p3[2]);
        noType.remove("related_type");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                TaskService.create(admin, noType);
            }
        }, "a related id needs a related type");
        if (e.readOnly != null) {
            final Ctx ro = e.readOnly;
            t.expectCode("DENIED", new TestBase.Action() {
                public void run() throws Exception {
                    TaskService.create(ro, a);
                }
            }, "create without task.write is denied");
            t.expectCode("DENIED", new TestBase.Action() {
                public void run() throws Exception {
                    TaskService.listOpen(ro, null);
                }
            }, "listOpen without task.write is denied");
        }
        TaskService.complete(admin, idB); // leave no open test tasks behind
    }

    private static Map taskMap(String title, Date due, String assignee, long policyId) {
        Map m = new HashMap();
        m.put("title", title);
        m.put("task_kind", "TEST");
        m.put("due_on", due);
        m.put("assigned_to", assignee);
        m.put("related_type", "policy");
        m.put("related_id", new Long(policyId));
        return m;
    }

    // ------------------------------------------------------------------ reports and CSV

    private static void reports(Env e) throws Exception {
        final TestBase t = e.t;
        t.begin("Reports");
        final Ctx admin = e.admin;
        Map pol = one("SELECT policy_no FROM policy WHERE policy_id = ?", new Object[] {new Integer((int) e.p3[2])});
        String policyNo = Row.str(pol, "policy_no");
        Map cl = one("SELECT claim_no FROM claim WHERE claim_id = ?", new Object[] {new Integer((int) e.claimId)});
        String claimNo = Row.str(cl, "claim_no");

        Map f = new HashMap();
        f.put("status_code", "BOUND");
        f.put("state_code", "TX");
        f.put("effective_from", e.p3Eff);
        f.put("effective_to", e.p3Eff);
        t.ok(has(ReportService.policyReport(admin, f), "policy_no", policyNo), "policy report finds the new policy");

        Map none = new HashMap();
        none.put("status_code", "DECLINED");
        none.put("effective_from", Clock.parseDate("2099-01-01", "date"));
        t.sameNum(0, ReportService.policyReport(admin, none).size(), "policy report with no match is empty");
        Map wrongState = new HashMap();
        wrongState.put("state_code", "ZZ");
        wrongState.put("effective_from", e.p3Eff);
        wrongState.put("effective_to", e.p3Eff);
        t.sameNum(0, ReportService.policyReport(admin, wrongState).size(), "policy report honours the state filter");
        Map wrongStatus = new HashMap();
        wrongStatus.put("status_code", "CANCELLED");
        wrongStatus.put("effective_from", e.p3Eff);
        wrongStatus.put("effective_to", e.p3Eff);
        t.ok(!has(ReportService.policyReport(admin, wrongStatus), "policy_no", policyNo), "policy report honours the status filter");
        t.ok(ReportService.policyReport(admin, null).size() >= 1, "policy report without a filter returns rows");
        final Map badStatus = new HashMap();
        badStatus.put("status_code", "BOGUS");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ReportService.policyReport(admin, badStatus);
            }
        }, "policy report refuses an unknown status");

        Map cf = new HashMap();
        cf.put("status_code", "OPEN");
        cf.put("cause_code", "WATER");
        cf.put("reported_from", e.today);
        cf.put("reported_to", e.today);
        t.ok(has(ReportService.claimsReport(admin, cf), "claim_no", claimNo), "claims report finds the new claim");
        Map cn = new HashMap();
        cn.put("status_code", "CLOSED");
        cn.put("reported_from", Clock.parseDate("2099-01-01", "date"));
        t.sameNum(0, ReportService.claimsReport(admin, cn).size(), "claims report with no match is empty");
        Map wrongCause = new HashMap();
        wrongCause.put("cause_code", "FIRE");
        wrongCause.put("reported_from", e.today);
        wrongCause.put("reported_to", e.today);
        t.ok(!has(ReportService.claimsReport(admin, wrongCause), "claim_no", claimNo), "claims report honours the cause filter");

        // CSV: header, a money value (hand-worked: 25,000,000 cents is 250,000.00) and a formula-looking name
        String csv = ReportService.toCsv(admin, "policies", f);
        t.ok(csv.startsWith("Policy,Customer no,Customer,State,Status,Effective,Expires,Limit,Premium\r\n"), "policy CSV header");
        t.ok(csv.indexOf(policyNo + ",") >= 0, "policy CSV holds the new policy");
        t.ok(csv.indexOf("\"250,000.00\"") >= 0, "policy CSV formats the limit as dollars");
        t.ok(csv.indexOf("\"'=SUM(1,2) " + e.p3Last + "\"") >= 0,
                "policy CSV neutralises a name that starts with = and quotes the comma");
        String ccsv = ReportService.toCsv(admin, "claims", cf);
        t.ok(ccsv.startsWith("Claim,Policy,Cause,Status,Fraud status,Fraud score,Loss date,Reported\r\n"), "claims CSV header");
        t.ok(ccsv.indexOf(claimNo + "," + policyNo + ",WATER,OPEN,") >= 0, "claims CSV holds the new claim");
        Map af = new HashMap();
        af.put("as_of", e.today);
        String acsv = ReportService.toCsv(admin, "aging", af);
        t.ok(acsv.startsWith("Bucket,Invoices,Balance\r\n"), "aging CSV header");
        t.ok(acsv.indexOf("\r\ncurrent,") > 0 && acsv.indexOf("\r\n1-30,") > 0 && acsv.indexOf("\r\n31-60,") > 0
                && acsv.indexOf("\r\n61+,") > 0, "aging CSV has the four buckets");
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                ReportService.toCsv(admin, "payroll", new HashMap());
            }
        }, "unknown CSV report name");
        if (e.csr != null) {
            final Ctx csr = e.csr;
            t.expectCode("DENIED", new TestBase.Action() {
                public void run() throws Exception {
                    ReportService.policyReport(csr, new HashMap());
                }
            }, "policy report without report.read is denied");
            t.expectCode("DENIED", new TestBase.Action() {
                public void run() throws Exception {
                    ReportService.toCsv(csr, "policies", new HashMap());
                }
            }, "CSV export without report.read is denied");
            t.expectCode("DENIED", new TestBase.Action() {
                public void run() throws Exception {
                    ReportService.operationsSummary(csr);
                }
            }, "operations summary without report.read is denied");
        }
    }

    // ------------------------------------------------------------------ jobs

    private static void jobs(Env e) throws Exception {
        final TestBase t = e.t;
        t.begin("Jobs");
        final Ctx admin = e.admin;
        Date now = Clock.now();

        // RESERVE: the claim has no INDEMNITY reserve, so it gets one at 5% of the limit.
        // Hand-worked: 5% of 25,000,000 cents = 1,250,000 cents (12,500.00).
        Object[] claimParam = {new Integer((int) e.claimId)};
        Map r1 = JobRunner.run(admin, "RESERVE", now);
        expectOk(t, r1, "RESERVE first run");
        t.ok(Row.integer(r1, "rows_changed") >= 1, "RESERVE created at least one reserve");
        t.sameNum(1, count("SELECT COUNT(*) FROM claim_reserve WHERE claim_id = ? AND reserve_type = 'INDEMNITY'", claimParam),
                "the claim has one INDEMNITY reserve");
        Map res = one("SELECT amount_cents FROM claim_reserve WHERE claim_id = ? AND reserve_type = 'INDEMNITY'", claimParam);
        t.sameNum(1250000L, res == null ? -1 : Row.lng(res, "amount_cents"), "initial reserve is 5% of the limit");
        t.sameNum(1250000L, Money.mulBp(25000000L, 500L), "Money.mulBp agrees with the hand-worked 5%");
        t.sameNum(1, count("SELECT COUNT(*) FROM claim_activity WHERE claim_id = ? AND note LIKE 'Initial indemnity reserve%'", claimParam),
                "an activity note records the reserve");
        Map r2 = JobRunner.run(admin, "RESERVE", now);
        expectOk(t, r2, "RESERVE second run");
        t.sameNum(0, Row.integer(r2, "rows_changed"), "RESERVE second run changes nothing");
        t.sameNum(1, count("SELECT COUNT(*) FROM claim_reserve WHERE claim_id = ? AND reserve_type = 'INDEMNITY'", claimParam),
                "still one reserve after the second run");

        // FRAUD: runs and records OK. The second-run count depends on how FraudService.reviewAllInTx counts
        // (changed or reviewed claims), which the contract leaves open, so the check is that it does not grow.
        Map f1 = JobRunner.run(admin, "FRAUD", now);
        expectOk(t, f1, "FRAUD first run");
        Map f2 = JobRunner.run(admin, "FRAUD", now);
        expectOk(t, f2, "FRAUD second run");
        t.ok(Row.integer(f2, "rows_changed") <= Row.integer(f1, "rows_changed"), "FRAUD second run does not change more than the first");
        Map claim = one("SELECT fraud_status FROM claim WHERE claim_id = ?", claimParam);
        t.ok(claim != null && claim.get("fraud_status") != null, "the claim still has a fraud status after the job");

        // PAYMENT: the invoice of policy 3 was due 70 days ago and still has a balance (only 1.00 was paid).
        Object[] polParam = {new Integer((int) e.p3[2])};
        Map inv = one("SELECT invoice_id, invoice_no, due_on FROM invoice WHERE policy_id = ? ORDER BY invoice_id", polParam);
        Date payAsOf = e.today;
        Map p1r = JobRunner.run(admin, "PAYMENT", payAsOf);
        expectOk(t, p1r, "PAYMENT first run");
        t.ok(Row.integer(p1r, "rows_changed") >= 1, "PAYMENT marked at least one invoice overdue");
        Map after = one("SELECT status_code FROM invoice WHERE invoice_id = ?", new Object[] {new Integer(Row.integer(inv, "invoice_id"))});
        t.same("OVERDUE", after == null ? null : after.get("status_code"), "the unpaid invoice is OVERDUE");
        t.ok(count("SELECT COUNT(*) FROM task WHERE title LIKE ?", new Object[] {"%" + Row.str(inv, "invoice_no") + "%"}) >= 1,
                "a collection task was created for the invoice");
        Map p2r = JobRunner.run(admin, "PAYMENT", payAsOf);
        expectOk(t, p2r, "PAYMENT second run");
        t.sameNum(0, Row.integer(p2r, "rows_changed"), "PAYMENT second run changes nothing");

        // RENEWAL: policy 1 (6 months) expires about 10 days from today, inside the 60 day window.
        Object[] p1Param = {new Integer((int) e.p1[2])};
        Date renewAsOf = e.today;
        Map n1 = JobRunner.run(admin, "RENEWAL", renewAsOf);
        expectOk(t, n1, "RENEWAL first run");
        t.ok(Row.integer(n1, "rows_changed") >= 1, "RENEWAL renewed at least one policy");
        t.same("RENEWED", one("SELECT status_code FROM policy WHERE policy_id = ?", p1Param).get("status_code"), "policy 1 is RENEWED");
        t.sameNum(1, count("SELECT COUNT(*) FROM policy WHERE renewed_from_id = ?", p1Param), "policy 1 has exactly one renewal");
        Map n2 = JobRunner.run(admin, "RENEWAL", renewAsOf);
        expectOk(t, n2, "RENEWAL second run");
        t.sameNum(0, Row.integer(n2, "rows_changed"), "RENEWAL second run changes nothing");
        t.sameNum(1, count("SELECT COUNT(*) FROM policy WHERE renewed_from_id = ?", p1Param), "still one renewal after the second run");

        // EXPIRATION: policy 2 (12 months, effective 400 days ago) expired about 35 days ago.
        Object[] p2Param = {new Integer((int) e.p2[2])};
        Date expAsOf = e.today;
        Map x1 = JobRunner.run(admin, "EXPIRATION", expAsOf);
        expectOk(t, x1, "EXPIRATION first run");
        t.ok(Row.integer(x1, "rows_changed") >= 1, "EXPIRATION expired at least one policy");
        t.same("EXPIRED", one("SELECT status_code FROM policy WHERE policy_id = ?", p2Param).get("status_code"), "policy 2 is EXPIRED");
        Map x2 = JobRunner.run(admin, "EXPIRATION", expAsOf);
        expectOk(t, x2, "EXPIRATION second run");
        t.sameNum(0, Row.integer(x2, "rows_changed"), "EXPIRATION second run changes nothing");

        // job_run record of a finished run
        Map jr = one("SELECT job_name, status, finished_at, rows_changed, started_by FROM job_run WHERE job_run_id = ?",
                new Object[] {new Integer(((Long) x1.get("job_run_id")).intValue())});
        t.ok(jr != null, "job_run row exists");
        if (jr != null) {
            t.same("EXPIRATION", jr.get("job_name"), "job_run job_name");
            t.same("OK", jr.get("status"), "job_run status");
            t.ok(jr.get("finished_at") != null, "job_run has a finish time");
            t.sameNum(Row.integer(x1, "rows_changed"), Row.integer(jr, "rows_changed"), "job_run rows_changed matches the result");
            t.same(admin.getUser(), jr.get("started_by"), "job_run started_by");
        }

        // operations summary
        List ops = ReportService.operationsSummary(admin);
        boolean seen = false;
        for (Iterator it = ops.iterator(); it.hasNext();) {
            Map m = (Map) it.next();
            if ("RENEWAL".equals(m.get("job_name")) && "OK".equals(m.get("status")) && Row.lng(m, "run_count") >= 2) {
                seen = true;
            }
        }
        t.ok(seen, "operations summary shows the RENEWAL OK runs");

        // a failing job leaves FAILED, rolls back its writes, and writes error_log
        failingJob(e, "PAYMENT", new IllegalStateException("probe"), "Unexpected java.lang.IllegalStateException");
        failingJob(e, "PAYMENT", PiException.state("forced failure for the test"), "STATE: forced failure for the test");

        // permission and name checks
        t.expectCode("VALIDATION", new TestBase.Action() {
            public void run() throws Exception {
                JobRunner.run(admin, "NO_SUCH_JOB", Clock.now());
            }
        }, "unknown job name");
        if (e.readOnly != null) {
            final Ctx ro = e.readOnly;
            long runsBefore = count("SELECT COUNT(*) FROM job_run", new Object[0]);
            t.expectCode("DENIED", new TestBase.Action() {
                public void run() throws Exception {
                    JobRunner.run(ro, "RESERVE", Clock.now());
                }
            }, "a job run without job.run is denied");
            t.expectCode("DENIED", new TestBase.Action() {
                public void run() throws Exception {
                    JobRunner.run(ro, "NO_SUCH_JOB", Clock.now());
                }
            }, "an unknown job name without job.run is denied, not reported");
            t.sameNum(runsBefore, count("SELECT COUNT(*) FROM job_run", new Object[0]), "a denied run leaves no job_run row");
            t.ok(count("SELECT COUNT(*) FROM audit_log WHERE user_name = ? AND outcome = 'DENIED' AND entity_id = 'job.run'",
                    new Object[] {ro.getUser()}) >= 1, "the denied run is audited");
        }
    }

    private static void failingJob(Env e, String jobName, final RuntimeException failure, String expectedStart) {
        TestBase t = e.t;
        final String title = "Rollback probe " + e.tag + " " + expectedStart.length();
        String sourceName = "job." + jobName;
        Object[] errParams = {sourceName};
        long errBefore = count("SELECT COUNT(*) FROM error_log WHERE source = ?", errParams);

        Map r = JobRunner.runWith(e.admin, jobName, Clock.now(), new JobRunner.Work() {
            public int run(Tx tx, Ctx ctx, Date asOf) {
                tx.update("INSERT INTO task (task_id, title, task_kind, status_code, due_on, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                        new Object[] {new Integer(tx.nextId("seq_task")), title, "TEST", "OPEN", Clock.now(), Clock.now()});
                throw failure;
            }
        });
        t.same("FAILED", r.get("status"), jobName + " failing job returns FAILED");
        t.sameNum(0, Row.integer(r, "rows_changed"), "failing job reports no rows");
        t.ok(String.valueOf(r.get("message")).startsWith(expectedStart), "failing job message: " + r.get("message"));
        Map jr = one("SELECT status, finished_at, message FROM job_run WHERE job_run_id = ?",
                new Object[] {new Integer(((Long) r.get("job_run_id")).intValue())});
        t.same("FAILED", jr == null ? null : jr.get("status"), "job_run is FAILED");
        t.ok(jr != null && jr.get("finished_at") != null, "failed job_run has a finish time");
        t.sameNum(errBefore + 1, count("SELECT COUNT(*) FROM error_log WHERE source = ?", errParams), "one error_log row was written");
        t.sameNum(0, count("SELECT COUNT(*) FROM task WHERE title = ?", new Object[] {title}),
                "the failed job's writes were rolled back");
    }

    private static void expectOk(TestBase t, Map result, String label) {
        t.same("OK", result.get("status"), label + " status (message: " + result.get("message") + ")");
    }

    // ------------------------------------------------------------------ small helpers

    private static Ctx findCtx(String username, String role) {
        Tx tx = Db.begin();
        try {
            Map row;
            if (username != null) {
                row = tx.queryOne("SELECT username, role_code FROM app_user WHERE username = ? AND role_code = ? AND active_flag = 'Y'",
                        new Object[] {username, role});
            } else {
                row = tx.queryOne("SELECT username, role_code FROM app_user WHERE role_code = ? AND active_flag = 'Y' ORDER BY username",
                        new Object[] {role});
            }
            return row == null ? null : new Ctx(Row.str(row, "username"), Row.str(row, "role_code"));
        } finally {
            tx.close();
        }
    }

    private static Map one(String sql, Object[] params) {
        Tx tx = Db.begin();
        try {
            return tx.queryOne(sql, params);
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

    private static boolean has(List rows, String key, String value) {
        for (Iterator it = rows.iterator(); it.hasNext();) {
            if (value.equals(Row.str((Map) it.next(), key))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasId(List rows, String key, long id) {
        for (Iterator it = rows.iterator(); it.hasNext();) {
            if (Row.lng((Map) it.next(), key) == id) {
                return true;
            }
        }
        return false;
    }

    private static byte[] ascii(String s) {
        try {
            return s.getBytes("US-ASCII");
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException("US-ASCII is not supported");
        }
    }

    /** The stored file of a document: its generated name starts with "d" + id + "-". */
    private static File storedFile(File dir, long docId) {
        String[] names = dir.list();
        String prefix = "d" + docId + "-";
        for (int i = 0; names != null && i < names.length; i++) {
            if (names[i].startsWith(prefix)) {
                return new File(dir, names[i]);
            }
        }
        return null;
    }

    private static void overwrite(File f, byte[] data) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }

    private static void deleteDir(File dir) {
        File[] files = dir.listFiles();
        for (int i = 0; files != null && i < files.length; i++) {
            files[i].delete();
        }
        dir.delete();
    }

    /** Config has no way to list its keys, so the known keys are copied one by one (storage.docDir is left out). */
    private static Properties copyConfig(Config c) {
        Properties p = new Properties();
        for (int i = 0; i < CONFIG_KEYS.length; i++) {
            String v = c.getString(CONFIG_KEYS[i], null);
            if (v != null) {
                p.setProperty(CONFIG_KEYS[i], v);
            }
        }
        return p;
    }
}
