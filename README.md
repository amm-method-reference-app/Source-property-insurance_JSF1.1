# Property insurance demo on JavaServer Faces 1.1 (Tomcat 5.5, PostgreSQL 8.0)

## State: source-complete, not run

**What has happened:** the source was written and cross-checked by Node.js scripts that read the files (line count, a heuristic static check, HTML page build and check). Those scripts ran.

**What has not happened:** nothing was compiled. Nothing was deployed to Tomcat. The schema was never loaded into PostgreSQL. No test has run. No page has been opened in a browser. This machine has no JDK, Ant, Tomcat or PostgreSQL. Every Java, JSP, XML and SQL file is therefore **Not run**, and the first real compile error is still unknown. Expect some.

Everything is synthetic and non-production: demo data only, loopback only, no committed credentials, no real insurer or customer data.

## What it is
A server-side web application in the style of 2004-2005: JSF 1.1 views on JSP 2.0, managed beans in `faces-config.xml`, static service classes, plain JDBC to PostgreSQL 8.0, Ant build, Java source at the 1.4 level (no generics, annotations, enums or `StringBuilder`). It covers customers and properties, rating, quote, bind, endorse, cancel, reinstate and renew, underwriting referrals, claims (reserves, payments, recoveries, fraud review), billing (invoices, payments, refunds, plans, commissions), reinsurance, documents and letters, tasks, reports with CSV, administration, audit and five batch jobs.

## Size (measured by `tools/count_loc.js`, 2026-12-17)
| Kind | Files | Code lines |
| --- | --- | --- |
| Java application | 63 | 9,464 |
| Java tests | 7 | 3,219 |
| **Java total (app + test)** | 70 | **12,683** |
| JSP pages | 26 | 2,029 |
| XML | 3 | 303 |
| CSS | 1 | 88 |
| SQL | 2 | 401 |
| Config templates | 2 | 30 |
| Tooling (Node and PowerShell) | 9 | 1,120 |

Reference range for application plus test code was 8,500 to 11,500 lines. The measured Java total is **12,683, which is 1,183 above the top of the range** (the request was "full, about 10,000"). The web layer and tests came out larger than planned. Nothing was padded, and nothing was trimmed to fit. Pages, XML, CSS, SQL and config are reported separately and are not added to that figure.

## Where to start
1. `docs/BRING-UP.md` - ordered steps to create the database, build, seed, test and deploy, plus **what to send back**: please send the first real compile error or stack trace, so fixes can be based on real output.
2. `docs/STATUS.md` - what is and is not verified.
3. `docs/project-summary.html` and `docs/token-usage-and-time.html` - generated pages.

## Documents
- `docs/ARCHITECTURE.md` - diagram, layers, network matrix, deviations, known limitations
- `docs/OPERATIONS.md` - operation, demo users, configuration, troubleshooting, backup and restore, reset
- `docs/TEST-ACCEPTANCE.md` - automated test commands and the manual acceptance list
- `docs/STATIC-CHECK.md` - what the static check covers, its limits and the changes made to it
- `docs/DEPENDENCIES.md` - dependency inventory (nothing bundled; `lib/README.txt` lists what to download)
- `docs/RESEARCH-NOTE.md` - sources, release dates, and what could not be verified (web search was unavailable; pages were fetched directly)
- `docs/LICENCE-ROUTES-REQUEST-DRAFT.md` - a template with placeholders, **not sent**
- `docs/WEB-PAGES.md`, `docs/CONTRACT.md` - page map and the service contract

## Layout
`src/java` application, `test/java` tests, `web` JSF pages and `WEB-INF`, `sql` schema, `config` templates (copy to untracked files), `scripts` PowerShell helpers, `tools` Node checkers, `lib` (empty; jars are downloaded by you), `build.xml`.

## Local checks (the only commands that have run)
```powershell
powershell -File scripts\check-all.ps1
```
Needs only Node.js. It does not compile or run any Java, JSP or SQL.