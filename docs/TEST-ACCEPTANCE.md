# Test and acceptance plan

State: **Not run.** The tests are written; none has been compiled or executed. Hand-worked expected values inside them are not results.

## Automated tests (Java, custom runner, no JUnit)
50 `t.begin(...)` sections are declared across 7 files in `test/java/demo/pi/tests/` (`CoreTest`, `SecurityTest`, `CustomerPolicyTest`, `ClaimBillingTest`, `JobDocumentTest`, `TestBase`, `TestRunner`). The count comes from `tools/count_loc.js`. A declaration is not a pass.

| Command | Needs | Pass condition |
| --- | --- | --- |
| `powershell -File scripts\run-tests.ps1 -CoreOnly` | JDK 1.4-1.8, Ant | exit 0; money, CSV, validation, clock and hex checks |
| `powershell -File scripts\run-tests.ps1` | the above, PostgreSQL 8.0, `config\pi.test.properties`, a `*_test` database with the demo marker and seed | exit 0 |

Exit codes: 0 all checks passed, 1 a check failed, 2 a test aborted.

## Manual acceptance (browser, after deployment)
Record pass or fail and the date for each. None has been done.
1. Sign in as `admin1` with the seed password; sign out; confirm the pages redirect to login.
2. Five wrong passwords lock the account; an administrator unlocks it.
3. Create a customer and a property; search finds them; a duplicate is refused.
4. Quote, bind a policy; an invoice and a commission appear; endorse, cancel, reinstate; a high-value risk goes to the referral queue and an underwriter decides.
5. First notice of loss, assign, reserve, pay (refused above the limit or when fraud is flagged), close; record a recovery.
6. Invoice payment, refund with approval, payment plan; treaty and cessions list.
7. Upload a small text file, view the list, download it; a wrong file type is refused. Generate a letter.
8. Create and complete a task.
9. Run each of the four reports and the CSV export; check an empty result and a value containing a comma and a quote.
10. User, lookup and audit pages; run each batch job from the Jobs page and check the run list.
11. Sign in as `ro1` (read only) and confirm write actions are refused.
12. Stop PostgreSQL and confirm the pages show a safe error, not a stack trace; restart and confirm the data is still there.

## What would count as verified
Only a recorded run with date, versions and output. Send results back as described in `BRING-UP.md`, "What to send back".