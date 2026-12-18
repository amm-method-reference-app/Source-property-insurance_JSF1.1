# Build contract (binding for every file in this project)

Target: JavaServer Faces 1.1 (JSF RI 1.1), JSP 2.0 pages, Servlet 2.4, Apache Tomcat 5.5,
Java SE 1.4.2 source and bytecode (`-source 1.4 -target 1.4`), PostgreSQL 8.0 over JDBC 3.
Status: source-complete, not run. Nothing here has been compiled or executed.

## Language rules (JDK 1.4 limits)

- No generics (`List<String>`), no annotations, no enhanced `for`, no autoboxing, no varargs,
  no `StringBuilder` (use `StringBuffer`), no `String.isEmpty()`, no `String.format`,
  no `Long.valueOf(long)`/`Integer.valueOf(int)` (use `new Long(x)`, `new Integer(x)`),
  no `java.util.Objects`, no `java.nio.file`, no `try-with-resources`, no `@Override`.
- Collections are raw: `List`, `Map`, `Iterator`. Cast on read: `(Map) rows.get(i)`.
- Only JDK 1.4 classes plus the packages listed in "Dependencies" below.
- Every file starts with `package demo.pi.<area>;`. Source root is `src/java`.

## Packages and owners

| Package | Contents | Owner |
| --- | --- | --- |
| `demo.pi.core` | PiException, Ctx, Clock, Money, Hex, Csv, Validate, Config, Log, Const (done) | core (done) |
| `demo.pi.db` | Db, Tx, Row (done) | core (done) |
| `demo.pi.security` | Authz, DeniedRecorder, PasswordHasher (done); AuthService | slice A |
| `demo.pi.service` | Audit (done); AdminService, CustomerService, PropertyService, PolicyService, UnderwritingService, ClaimService, FraudService, BillingService, ReinsuranceService, DocumentService, TaskService, ReportService | slices A, B, C, D |
| `demo.pi.rating` | RatingService | slice B |
| `demo.pi.job` | JobRunner, RenewalJob, ExpirationJob, FraudJob, PaymentJob, ReserveJob, JobMain | slice D |
| `demo.pi.seed` | SeedService, SeedMain | slice A |
| `demo.pi.tests` | TestBase, TestRunner, and test classes | each slice owns its tests |
| `demo.pi.web` | JSF managed beans, filters, servlets, Messages | slice E |
| `web/` | JSP pages, `WEB-INF/web.xml`, `WEB-INF/faces-config.xml`, CSS | slice E |
| `sql/`, `config/`, `scripts/`, `tools/`, `docs/` | owned by the lead | lead |

## Service conventions (binding for slices A-D)

1. Every public service method is `public static`. The first argument is `Ctx ctx`
   (except `AuthService.login`).
2. Each public method opens its own transaction:
   ```java
   Tx tx = Db.begin();
   try {
       Authz.require(tx, ctx, Const.P_...);   // permission first
       // validate (Validate / Money / Clock), then read and write with bind parameters
       Audit.ok(tx, ctx.getUser(), "ACTION", "entity", id, "detail");   // same transaction
       tx.commit();
       return result;
   } catch (RuntimeException e) {
       tx.rollback();
       throw e;
   } finally {
       tx.close();
   }
   ```
   Composite operations call package-visible or public `...InTx(Tx tx, Ctx ctx, ...)` helpers
   that do not open a transaction, so the caller's transaction covers all the writes.
3. Input maps use the **database column names in snake_case as keys** (`last_name`, `postal_code`).
   Values are already typed: `String`, `Long` (ids and cents), `Integer`, `Date` (UTC).
   The web layer converts form text into this shape. Services still validate every value.
4. Outputs: a single record is a `Map` with lower-case column keys (as `Tx` returns it);
   a list is a `List` of such Maps. Joined views add keys listed in the table below.
5. Ids are `long` in Java signatures (converted from `int` columns by `Row.lng`).
6. Every sequence-based number uses `tx.nextRef` (see `Tx`). Never format numbers in Java by hand.
7. Every SQL value goes through `?` bind parameters. Limits are applied with `tx.query(sql, params, maxRows)`,
   never with string concatenation. Search `LIKE` uses `UPPER(col) LIKE ?` with a bound pattern.
8. Time comes only from `Clock.now()`. Never call `new Date()` or `System.currentTimeMillis()` in services.
9. Errors: throw `PiException` through its static factories (`validation`, `denied`, `notFound`, `conflict`,
   `state`, `limit`, `session`). Never throw a bare `RuntimeException` for a business rule.
10. Audit: every successful write calls `Audit.ok(...)` or `Audit.write(...)` inside the same transaction.
    Passwords never appear in audit details.
11. Money: `long` cents. Percent or factor: basis points with `Money.mulBp`.
12. Max lengths follow the schema column sizes (checked with `Validate.required(value, label, max)`).

## Permissions, roles and statuses

Permission codes (`Const.P_*`): `customer.read customer.write policy.read policy.write
underwriting.decide claim.read claim.write claim.reserve claim.pay billing.read billing.write
refund.approve reinsurance.manage document.write task.write report.read admin.manage audit.read job.run`.

Roles (exact strings): `Admin Underwriter Adjuster Billing CSR Manager ReadOnly`. Their permissions
are in `Const.ROLE_PERMISSIONS` and are seeded into `role_permission`.

Statuses are in `Const`: policy `QUOTED REFERRED DECLINED BOUND CANCELLED EXPIRED RENEWED`,
claim `OPEN INVESTIGATING APPROVED DENIED CLOSED`, invoice `OPEN PAID OVERDUE VOID`,
refund `REQUESTED APPROVED REJECTED`, referral `OPEN APPROVED DECLINED`, commission `ACCRUED PAID VOID`,
fraud_status `NONE FLAGGED CLEARED CONFIRMED`.

Allowed transitions (enforced in services, STATE on violation):
- Policy: QUOTED -> BOUND (bind) | REFERRED (quote, underwriting) ; REFERRED -> QUOTED (approved) | DECLINED ;
  BOUND -> CANCELLED | EXPIRED | RENEWED ; CANCELLED -> BOUND (reinstate within 30 days of cancelled_on).
- Claim: OPEN -> INVESTIGATING | DENIED ; INVESTIGATING -> APPROVED | DENIED ; APPROVED -> CLOSED ; DENIED -> CLOSED.
  APPROVED is refused while fraud_status = FLAGGED.
- Invoice: OPEN -> PAID (balance 0) | OVERDUE (past due_on, by job) | VOID (policy cancelled); OVERDUE -> PAID | VOID.

Number formats (`Tx.nextRef`): customer_no `C` + 7 digits from `seq_customer_no`; policy_no `P` + 9 digits
from `seq_policy_no`; claim_no `CL` + 9 digits from `seq_claim_no`; invoice_no `INV` + 9 digits from `seq_invoice_no`.
Note: schema.sql creates these four sequences. Use `tx.nextRef("seq_customer_no", "C", 7)` etc.

## Public service API (names and signatures are fixed; other members may be added)

### demo.pi.security.AuthService (slice A)
- `static Ctx login(String username, String password)` — SESSION for unknown user, wrong password or inactive user
  (same message for all three); LOCKED with minutes remaining when `locked_until` is in the future.
  On a wrong password increments `failed_count`; at `lockout.failures` sets `locked_until = now + lockout.minutes`
  and resets the count. A success resets `failed_count` and clears `locked_until`. Audits `LOGIN` OK or FAILED
  (no password in the detail).
- `static void changePassword(Ctx ctx, String oldPassword, String newPassword)` — verifies the old password (SESSION if wrong).
- `static void resetPassword(Ctx ctx, String username, String newPassword)` — `admin.manage`; sets a new salt and hash.

### demo.pi.service.AdminService (slice A)
- `static List listUsers(Ctx ctx)` — `admin.manage`. Keys: user_id, username, full_name, role_code, active_flag, failed_count, locked_until.
- `static long createUser(Ctx ctx, Map in)` — `admin.manage`. Keys: username, full_name, role_code, password. Validates
  with `Validate.username` and `PasswordHasher.checkStrength`. CONFLICT on duplicate username.
- `static void setActive(Ctx ctx, String username, boolean active)` — `admin.manage`. Refuses to deactivate the last active Admin (STATE).
- `static void unlock(Ctx ctx, String username)` — `admin.manage`; clears failed_count and locked_until.
- `static List listRoles(Ctx ctx)` — `admin.manage`. Keys: role_code, permission_code (from role_permission).
- `static List listLookup(Ctx ctx, String lookupType)` — any valid `Ctx` (no permission); keys lookup_type, lookup_code, label, sort_order.
- `static void upsertLookup(Ctx ctx, String lookupType, String code, String label, int sortOrder)` — `admin.manage`.
- `static List listAudit(Ctx ctx, Map filter, int limit)` — `audit.read`. Filter keys (all optional): user_name, action_code,
  entity_type, outcome, from (Date), to (Date). `limit` is capped at `search.limit`.
- `static List listJobRuns(Ctx ctx, int limit)` — `audit.read`.
- `static List listErrors(Ctx ctx, int limit)` — `audit.read`.
- `static Map dashboard(Ctx ctx)` — any valid `Ctx`. Keys: customers, policies_bound, open_claims, open_invoices,
  overdue_invoices, open_tasks, open_referrals (all Integer counts).
- `static Map systemInfo(Ctx ctx)` — `admin.manage`. Keys: db_product, db_version (from JDBC metadata), java_version,
  max_memory_mb, demo_marker (the value read from app_meta).

### demo.pi.service.CustomerService (slice B)
- `static List search(Ctx ctx, Map filter, int limit)` — `customer.read`. Filter keys: last_name (prefix), postal_code (exact),
  customer_no (exact). At least one filter is required (VALIDATION). Capped at `search.limit`.
- `static Map get(Ctx ctx, long customerId)` — `customer.read`. NOT_FOUND if absent.
- `static long create(Ctx ctx, Map in)` — `customer.write`. Keys: last_name, first_name, email, phone, address1, city,
  state_code, postal_code, force (String "Y" to skip the duplicate check). Duplicate = same last_name + first_name + postal_code;
  CONFLICT unless force.
- `static void update(Ctx ctx, long customerId, Map in)` — `customer.write`. Same keys except duplicates are not rechecked; status_code allowed (ACTIVE/INACTIVE).
- `static List findDuplicates(Ctx ctx, Map in)` — `customer.read`.
- `static Map history(Ctx ctx, long customerId)` — `customer.read`. Returns a Map with keys `policies` (List), `claims` (List), `documents` (List).
  (Note: documents are listed by DocumentService.listFor; history calls the SQL directly to keep slices independent.)

### demo.pi.service.PropertyService (slice B)
- `static long add(Ctx ctx, long customerId, Map in)` — `customer.write`. Keys: address1, city, state_code, postal_code,
  construction_code, year_built (Integer), sq_ft (Integer), protection_class (Integer), tiv_cents (Long), flood_zone.
- `static List listFor(Ctx ctx, long customerId)` — `customer.read`.
- `static Map get(Ctx ctx, long propertyId)` — `customer.read`.

### demo.pi.service.UnderwritingService (slice B)
- `static List listMoratoria(Ctx ctx)` — `policy.read`.
- `static long addMoratorium(Ctx ctx, String postalCode, String reason, Date startOn, Date endOn)` — `underwriting.decide`.
- `static List listReferrals(Ctx ctx, String statusCode)` — `underwriting.decide`. Joined keys: referral_id, policy_id, policy_no, reason, status_code, created_at.
- `static void decideReferral(Ctx ctx, long referralId, boolean approve, String note)` — `underwriting.decide`.
  Approve -> policy REFERRED to QUOTED. Decline -> policy DECLINED. Referral must be OPEN. Writes policy_event DECIDE.
- `static boolean isMoratorium(Tx tx, String postalCode, Date on)` — public, used by PolicyService.

### demo.pi.rating.RatingService (slice B)
- `static Map calculate(Tx tx, Map property, long limitCents, long deductibleCents, int termMonths, Date on)` — pure with respect to
  the database: reads only `rate_table`. Keys returned: premium_cents (Long), risk_score (Integer), referral_reasons (String,
  "; " separated, "" when none), base_cents, construction_factor_bp, protection_factor_bp, flood_factor_bp,
  deductible_factor_bp, term_factor_bp (all Long or Integer). VALIDATION when limit > TIV or deductible >= limit.
  Rate-table codes are seeded: `BASE` (35 bp of TIV per year), `CONSTRUCTION_FRAME` 11500, `CONSTRUCTION_MASONRY` 10000,
  `CONSTRUCTION_STEEL` 9500, `CONSTRUCTION_MIXED` 10500, `PROTECTION_1_4` 9000, `PROTECTION_5_7` 10000,
  `PROTECTION_8_10` 12500, `FLOOD_A` 15000, `FLOOD_B` 12500, `FLOOD_C` 11000, `FLOOD_X` 10000,
  `DED_500` 10000, `DED_1000` 9700, `DED_2500` 9300, `DED_5000` 8800, `TERM_6` 5500, `TERM_12` 10000.
  Premium = round(TIV * BASE, then the factors applied in turn with mulBp), minimum 100 cents.
  Referral reasons: risk_score >= `underwriting.referScore` (config, default 40); TIV above 2,000,000,000 cents;
  moratorium on the postal code on `on`.
- `static Map rate(Ctx ctx, long propertyId, long limitCents, long deductibleCents, int termMonths)` — `policy.read`;
  loads the property, calls `calculate` with now.

### demo.pi.service.PolicyService (slice B)
- `static long quote(Ctx ctx, long customerId, long propertyId, Map in)` — `policy.write`. Keys: limit_cents (Long),
  deductible_cents (Long), term_months (Integer, 6 or 12), effective_on (Date). Creates the policy with status QUOTED,
  or REFERRED plus an OPEN underwriting_referral row when referral_reasons is non-empty. Inserts 4 coverage rows
  (DWELLING, CONTENTS, LIABILITY, LOSS_OF_USE) whose premiums split the total with Money.split, and a QUOTE policy_event.
  Returns policy_id. Expiry is effective_on + term_months.
- `static void bind(Ctx ctx, long policyId)` — `policy.write`. QUOTED only (REFERRED gives STATE "Referred policies need an underwriting decision").
  Sets BOUND, writes a BIND event, creates one invoice for the full premium due at effective_on + 30 days,
  and calls `BillingService.accrueForBindInTx(tx, ctx, policyId, premium)`.
- `static void endorse(Ctx ctx, long policyId, Map in)` — `policy.write`. BOUND only. Keys: limit_cents, deductible_cents.
  Re-rates with the same property and term. Premium delta is recorded as an ENDORSE event amount_cents (may be negative).
- `static void cancel(Ctx ctx, long policyId, Date cancelOn, String reason)` — `policy.write`. BOUND only. Sets CANCELLED,
  cancelled_on, voids OPEN invoices, and creates a REQUESTED refund for the unearned premium (premium * days left / term days),
  when positive.
- `static void reinstate(Ctx ctx, long policyId)` — `policy.write`. CANCELLED only and cancelled_on within 30 days of now.
- `static long renew(Ctx ctx, long policyId, Date asOf)` — `policy.write`. BOUND only, expires_on within 60 days of asOf.
  Re-rates with the same limit and deductible and a 12-month term; new policy is BOUND (or REFERRED with an OPEN referral);
  old policy becomes RENEWED; sets renewed_from_id; writes RENEW events; creates an invoice when BOUND. Returns the new policy_id.
- `static int expireDue(Ctx ctx, Date asOf)` — `policy.write`. BOUND policies with expires_on before asOf become EXPIRED. Returns count.
- `static List search(Ctx ctx, Map filter, int limit)` — `policy.read`. Filter keys: policy_no, customer_no, status_code.
  Joined keys: policy_id, policy_no, customer_no, customer_name, status_code, effective_on, expires_on, premium_cents.
- `static Map get(Ctx ctx, long policyId)` — `policy.read`. Joined keys include customer_id, customer_no, customer_name,
  property_id, property_address, limit_cents, deductible_cents, premium_cents, term_months, risk_score, renewed_from_id.
- `static List coverages(Ctx ctx, long policyId)` and `static List events(Ctx ctx, long policyId)` — `policy.read`.

### demo.pi.service.ClaimService (slice C)
- `static long fnol(Ctx ctx, Map in)` — `claim.write`. Keys: policy_id (Long), loss_on (Date), cause_code, description.
  Policy must be BOUND, and loss_on between effective_on and expires_on (STATE otherwise). Status OPEN.
  Calls `FraudService.evaluateInTx`. Writes an activity note "First notice of loss recorded". Returns claim_id.
- `static List search(Ctx ctx, Map filter, int limit)` — `claim.read`. Filter keys: claim_no, policy_no, status_code, cause_code.
- `static Map get(Ctx ctx, long claimId)` — `claim.read`. Joined keys: policy_no, customer_id, customer_name, policy_limit_cents,
  indemnity_reserve_cents (latest INDEMNITY), expense_reserve_cents, paid_cents, recovered_cents.
- `static List reserves(Ctx ctx, long claimId)`, `static List payments(Ctx ctx, long claimId)`,
  `static List activities(Ctx ctx, long claimId)`, `static List recoveries(Ctx ctx, long claimId)`,
  `static List fraudFlags(Ctx ctx, long claimId)` — `claim.read`.
- `static void assign(Ctx ctx, long claimId, String assignee)` — `claim.write`.
- `static void addActivity(Ctx ctx, long claimId, String note)` — `claim.write`.
- `static void setReserve(Ctx ctx, long claimId, String reserveType, long amountCents)` — `claim.reserve`. Appends a
  claim_reserve row (history). Claim must be OPEN or INVESTIGATING. Amount at most policy limit_cents.
- `static void changeStatus(Ctx ctx, long claimId, String newStatus, String note)` — `claim.write`. Transitions per the table above;
  note required for DENIED. Sets closed_at on CLOSED.
- `static void pay(Ctx ctx, long claimId, long amountCents, String payee, String checkRef)` — `claim.pay`. Claim must be APPROVED.
  Total paid plus amount must not exceed the latest INDEMNITY reserve, nor the policy limit (LIMIT when exceeded).
- `static void recover(Ctx ctx, long claimId, String source, long amountCents)` — `claim.write`. Total recovered may not exceed total paid.
- `static void reviewFraud(Ctx ctx, long claimId, boolean cleared, String note)` — `claim.write`. Fraud status FLAGGED to CLEARED or CONFIRMED.
  Writes an activity note.

### demo.pi.service.FraudService (slice C)
- `static int evaluateInTx(Tx tx, long claimId, String user)` — no permission check (called inside another service's transaction).
  Rules and points (seeded as constants in code, listed in the docs): LOSS_SOON_AFTER_BIND 40 (loss within 30 days of policy effective_on);
  MULTIPLE_CLAIMS_12M 30 (two or more other claims on the same policy in the 12 months before loss_on);
  REPEAT_TEXT 25 (identical description on another claim of any policy);
  HIGH_LIMIT_RATIO 30 (the policy limit_cents is at least 90% of the property tiv_cents).
  Score >= 50 sets fraud_status FLAGGED; otherwise NONE. Writes fraud_flag rows and claim.fraud_score. Returns score.
- `static int reviewAllInTx(Tx tx, Ctx ctx)` — used by FraudJob.

### demo.pi.service.BillingService (slice C)
- `static List listInvoices(Ctx ctx, Map filter, int limit)` — `billing.read`. Filter keys: policy_no, status_code, overdue_only ("Y").
- `static Map getInvoice(Ctx ctx, long invoiceId)` — `billing.read`. Adds balance_cents.
- `static List payments(Ctx ctx, long invoiceId)` — `billing.read`.
- `static void recordPayment(Ctx ctx, long invoiceId, long amountCents, String method, String reference)` — `billing.write`.
  Amount at most the balance (VALIDATION); VOID invoice refused (STATE); balance 0 sets PAID.
- `static long requestRefund(Ctx ctx, long policyId, long amountCents, String reason)` — `billing.write`.
- `static void decideRefund(Ctx ctx, long refundId, boolean approve)` — `refund.approve`. REQUESTED only. Approver may not be the
  requester (STATE, separation of duties). Amounts above `refund.approvalThresholdCents` require role Manager or Admin (DENIED otherwise).
- `static List listRefunds(Ctx ctx, String statusCode)` — `billing.read`.
- `static int createPaymentPlan(Ctx ctx, long policyId, int installments)` — `billing.write`. BOUND only, installments 2-12.
  Voids OPEN invoices for the policy; creates monthly invoices from Money.split of the premium. Returns count.
- `static List listCommissions(Ctx ctx, String statusCode)` — `billing.read`. Keys include policy_no, agent_code, amount_cents, status_code.
- `static void payCommission(Ctx ctx, long commissionId)` — `billing.write`. ACCRUED to PAID.
- `static void accrueForBindInTx(Tx tx, Ctx ctx, long policyId, long premiumCents)` — no permission check (called from PolicyService).
  Inserts a commission at 10% (1000 bp) for agent AG001.
- `static int markOverdueInTx(Tx tx, Date asOf)` — used by PaymentJob. OPEN invoices past due_on with balance > 0 become OVERDUE.
  Creates an OPEN task for each (title "Collect overdue invoice INV..."). Returns count.

### demo.pi.service.ReinsuranceService (slice C)
- `static long createTreaty(Ctx ctx, Map in)` — `reinsurance.manage`. Keys: treaty_code, name, retention_cents, limit_cents, share_bp, effective_on.
- `static List listTreaties(Ctx ctx)` — `reinsurance.manage`.
- `static int cedeBoundPolicies(Ctx ctx, long treatyId)` — `reinsurance.manage`. For each BOUND policy not yet ceded under this treaty:
  if policy limit_cents <= retention_cents the cession is 0, else ceded = mulBp(premium_cents, share_bp). Inserts a cession row. Returns count.
- `static List listCessions(Ctx ctx, long treatyId)` — `reinsurance.manage`.

### demo.pi.service.DocumentService (slice D)
- `static long upload(Ctx ctx, long customerId, long claimId, String fileName, String contentType, byte[] data)` — `document.write`.
  claimId 0 means none. Allowed content types: application/pdf, text/plain, image/png, image/jpeg. Allowed extensions: .pdf .txt .png .jpg .jpeg.
  Max 524288 bytes (LIMIT above that). Stored name is generated (never the user's path). SHA-256 hex of the bytes is stored.
  The file is written under `storage.docDir` (config) and the row is written in the same transaction; if the row insert fails the file is deleted.
- `static List listFor(Ctx ctx, long customerId)` — `customer.read`.
- `static byte[] read(Ctx ctx, long documentId)` — `customer.read`. Recomputes SHA-256 and throws STATE on mismatch.
- `static Map meta(Ctx ctx, long documentId)` — `customer.read`; keys file_name, content_type, size_bytes, sha256_hex.
- `static List listTemplates(Ctx ctx)` — `customer.read`.
- `static long renderLetter(Ctx ctx, long customerId, String templateCode)` — `document.write`. Placeholders: `{customer_name}`, `{customer_no}`,
  `{policy_no}` (latest BOUND policy or "none"), `{today}` (yyyy-mm-dd). Stores a correspondence row and returns corr_id.
- `static List listCorrespondence(Ctx ctx, long customerId)` — `customer.read`.

### demo.pi.service.TaskService (slice D)
- `static long create(Ctx ctx, Map in)` — `task.write`. Keys: title, task_kind, due_on (Date), assigned_to, related_type, related_id (Long).
- `static void complete(Ctx ctx, long taskId)` — `task.write`. OPEN only.
- `static List listOpen(Ctx ctx, String assignedTo)` — `task.write`. Null or empty assignedTo lists all open tasks.
- `static List overdue(Ctx ctx, Date asOf)` — `task.write`.

### demo.pi.service.ReportService (slice D)
- `static List policyReport(Ctx ctx, Map filter)` — `report.read`. Filter keys: status_code, state_code, effective_from, effective_to (Dates).
- `static List claimsReport(Ctx ctx, Map filter)` — `report.read`. Filter keys: status_code, cause_code, reported_from, reported_to.
- `static List billingAging(Ctx ctx, Date asOf)` — `report.read`. Buckets: current, 1-30, 31-60, 61+ days; keys bucket, count, balance_cents.
- `static List operationsSummary(Ctx ctx)` — `report.read`. Job runs by job_name and status (counts, last run).
- `static String toCsv(Ctx ctx, String reportName, Map filter)` — `report.read`. reportName is one of
  `policies`, `claims`, `aging`. Uses `Csv.table` with the same rows as the screen. Throws VALIDATION for an unknown name.

### demo.pi.job (slice D)
- `static Map run(Ctx ctx, String jobName, Date asOf)` — in `JobRunner`. Requires `job.run`. Writes job_run RUNNING, runs the job
  in one transaction, then sets OK or FAILED in a second transaction and logs to error_log on failure. Returns Map: job_run_id (Long),
  status, rows_changed (Integer), message.
- Each job: `static int run(Tx tx, Ctx ctx, Date asOf)` in `RenewalJob`, `ExpirationJob`, `FraudJob`, `PaymentJob`, `ReserveJob`.
  - RenewalJob: `PolicyService.renewInTx` for BOUND policies expiring within 60 days.
  - ExpirationJob: BOUND policies past expires_on become EXPIRED.
  - FraudJob: `FraudService.reviewAllInTx`.
  - PaymentJob: `BillingService.markOverdueInTx`.
  - ReserveJob: OPEN or INVESTIGATING claims with no INDEMNITY reserve get one at 5% of the policy limit (a claim_activity note records it).
- `JobMain` — `main(String[] args)`. `job <NAME> [yyyy-mm-dd]` runs once. `schedule` runs every `scheduler.intervalMinutes`
  with `java.util.Timer` until Ctrl+C. The job user is `job.user` from config (default `batch`) with role `Manager`
  (which holds `job.run`). Exit code 0 on OK, 1 on FAILED.

### demo.pi.seed (slice A)
- `SeedService.isNeeded()`, `SeedService.load(String typedPhrase)` — the phrase must equal `LOAD DEMO DATA` exactly.
  Refuses unless `Db.assertDemoDatastore` passes and `customer` is empty. Requires `seed.demoPassword` in config, at least 10 characters,
  and not the example value. Deterministic (`java.util.Random` with seed 20050119). Targets: 10 users (one per role, plus two more);
  100 customers; 150 policies; 500 operational rows (invoices, payments, claims, reserves, activities, documents metadata are excluded
  because they need files); reference data (lookups, rate_table, letter_template, moratorium sample, treaty).
  Writes app_meta `demo_marker` = `PI-DEMO-PG` only if missing (the schema does not insert it).
- `SeedService.reset(String typedPhrase)` — the phrase must equal `DELETE DEMO DATA`. Same guards. Deletes data in dependency order
  (keeps the schema, app_meta and seq values). Does not re-seed.

### demo.pi.tests (each slice owns its tests)
- `TestBase` (written by the lead, read it before writing tests): `ok(boolean, String)`, `same(Object, Object, String)`,
  `sameNum(long, long, String)`, `fail(String)`, `expectCode(String code, TestBase.Action a, String label)` where
  `TestBase.Action` is the interface `void run() throws Exception`, `requireDemoDb()`, and `counts()`. Tests are classes with
  `public static void run(TestBase t) throws Exception`. Java 1.4 has no lambdas: use anonymous inner classes.
- `TestRunner.main(String[] args)`: runs `CoreTest` (no database), `SecurityTest`, `CustomerPolicyTest`, `ClaimBillingTest`, `JobDocumentTest`.
  Prints each test name, PASS or FAIL, then totals. Exit 0 only when all pass. Requires the demo datastore guard before any database test.
- Core tests (`CoreTest`) need no database: Money parse and format, Csv escaping, Validate, Clock, PasswordHasher (RFC 6070 PBKDF2-SHA1 vectors
  for password/salt/1 iteration, 2, 4096 iterations, dkLen 20).

## Web layer (slice E)

- Pages: `web/*.jsp` with JSP 2.0 and JSF 1.1 tags (`f:view`, `h:form`, `h:inputText`, `h:commandButton`, `h:dataTable`, `h:messages`).
  Templates: `web/includes/header.jspf`, `web/includes/nav.jspf`, `web/includes/footer.jspf`.
- Beans: `demo.pi.web.*`, each a JSF managed bean declared in `WEB-INF/faces-config.xml`. Scope: `session` for `SessionBean` and the
  feature beans; `request` for form state holders where simpler.
- `SessionBean` holds the `Ctx`, the `lastSeen` time and the idle check (`session.idleMinutes`). A filter `demo.pi.web.AuthFilter`
  redirects every page except `login.jsp` and static resources to `login.jsp` when there is no Ctx or the session has expired.
- `demo.pi.web.Messages`: maps a `PiException` to a `FacesMessage` (SEVERITY_ERROR) with a safe text; logs non-business errors.
- Form duplicate-submission prevention: each form includes a one-time token from SessionBean; the action consumes it and
  ignores a repeat (the second click shows "That form was already submitted").
- CSV download: `demo.pi.web.ExportServlet` at `/export` with `?report=policies|claims|aging` and the same filters; requires a session and `report.read`.
- Web files must not contain credentials. The database and seed passwords come from `pi.config`.

## Configuration keys (config/pi.properties.example)

`db.driver=org.postgresql.Driver`, `db.url=jdbc:postgresql://localhost:5432/pi_demo`, `db.user=pi_app`, `db.password=` (empty),
`seed.demoPassword=` (empty, the seed refuses until it is set), `session.idleMinutes=20`, `lockout.failures=5`, `lockout.minutes=15`,
`password.iterations=1000`, `search.limit=200`, `refund.approvalThresholdCents=500000`, `underwriting.referScore=40`,
`scheduler.intervalMinutes=60`, `job.user=batch`, `storage.docDir=` (empty; set to a folder for uploads).

## Dependencies (listed in docs/DEPENDENCIES.md with source, version and licence)

- JDK 1.4.2 (`javac -source 1.4 -target 1.4`).
- Apache Tomcat 5.5.x (Servlet 2.4, JSP 2.0).
- JSF RI 1.1 (`jsf-api.jar`, `jsf-impl.jar`) and its commons libraries (listed in DEPENDENCIES.md; versions to confirm when downloaded).
- PostgreSQL JDBC driver (`postgresql.jar`) for PostgreSQL 8.0; the exact file name for the era driver is recorded as not verified.
- No other third-party jar.

## Verification record rules

- Anything not compiled or run is "Not run". Hand-worked expected values are not results.
- Line counts come only from `tools/count_loc.js`.
