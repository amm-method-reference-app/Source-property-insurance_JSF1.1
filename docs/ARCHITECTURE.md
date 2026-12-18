# Architecture

**Status: source-complete, not run.** Nothing here was compiled or executed (no JDK, Tomcat or PostgreSQL on the build machine).

## Diagram

```
 Browser (127.0.0.1)
     |  HTTP, session cookie (JSESSIONID)
     v
 Tomcat 5.5  (Servlet 2.4 / JSP 2.0)  --  context /pi
     |
     |-- AuthFilter ........ every request except login.jsp, css, images
     |-- FacesServlet ...... *.faces  ->  JSP view (JSF 1.1 tags)  ->  managed beans  (demo.pi.web)
     |-- ExportServlet ..... /export   (CSV download)
     |-- UploadServlet ..... /upload   (hand-parsed multipart, size limited)
     |-- StartupListener ... reads pi.config, opens Db, optional scheduler
     v
 Services (static, take Ctx first)   demo.pi.service / security / rating
     |  each public method: Authz.require -> validate -> SQL (bind params) -> Audit -> commit/rollback
     v
 Db / Tx  (JDBC 3, one connection per transaction, no pool)
     v
 PostgreSQL 8.0   database pi_demo   (marker PI-DEMO-PG in app_meta)

 Batch:  demo.pi.job.JobMain  -> JobRunner -> Renewal / Expiration / Fraud / Payment / Reserve jobs  -> same services, same Db
 Seed:   demo.pi.seed.SeedMain -> SeedService  (guards: loopback URL, demo name, marker, empty customer table, typed phrase)
```

## Layers

| Layer | Package / folder | Responsibility |
| --- | --- | --- |
| View | `web/*.jsp`, `web/includes/*.jspf` | JSF 1.1 tags on JSP 2.0 pages; no business logic |
| Controller | `demo.pi.web` | managed beans, filters, servlets; converts form text into typed maps; maps `PiException` to messages |
| Service | `demo.pi.service`, `rating`, `security` | business rules, authorization, audit, transactions |
| Persistence | `demo.pi.db`, `sql/schema.sql` | JDBC wrapper with bind parameters, sequences, constraints |
| Batch | `demo.pi.job` | five repeatable jobs plus a runner and an optional timer |
| Support | `demo.pi.core` | money, clock, validation, CSV, config, logging, constants |
| Tests | `test/java/demo/pi/tests` | hand-written harness, no JUnit |

## Network matrix

| From | To | Port / protocol | Bound to | Purpose |
| --- | --- | --- | --- | --- |
| Browser | Tomcat | 8080 / HTTP | 127.0.0.1 (set the connector `address`) | the application |
| Tomcat (JDBC) | PostgreSQL | 5432 / PostgreSQL wire | 127.0.0.1 | datastore |
| `JobMain`, `SeedMain`, tests | PostgreSQL | 5432 | 127.0.0.1 | batch, seed, tests |
| `scripts\*.ps1` | PostgreSQL | 5432 via psql / pg_dump | 127.0.0.1 | create, backup, restore |
| Anything | internet | none | n/a | normal operation needs no outbound call; only the one-off downloads in `DEPENDENCIES.md` do |

No cluster, no mail, no external integration. TLS is not configured; traffic is plain HTTP on loopback only.

## Design rules that matter

- Money is whole cents in `BIGINT`; rates and factors are basis points (`Money.mulBp`); splits use `Money.split` so the parts sum to the whole.
- Time comes only from `Clock`, so tests and jobs can fix the date.
- Every SQL value is a bind parameter. Search limits use `setMaxRows`, not string concatenation.
- Authorization is checked in the service, not in the page. A page that hides a button is only a convenience.
- Passwords: PBKDF2-HMAC-SHA1, per-user random salt, per-user iteration count, constant-time compare. Login reads the stored salt and iteration count.
- Audit rows are written in the same transaction as the change; a rolled-back change leaves no audit row. Denied attempts are written by a separate
  `DeniedRecorder` transaction so they survive the rollback.
- Duplicate submit: each form carries a one-time token held in the session.
- Uploads: allow-list of type and extension, size cap, generated stored name, SHA-256 recorded and re-checked on read.

## Component and version map

| Component | Chosen | Evidence status |
| --- | --- | --- |
| Java source level | 1.4 | rules checked by `tools/static_check.js` (heuristic) |
| Web container | Tomcat 5.5 | from the Tomcat "which version" page (covers all lines; see `RESEARCH-NOTE.md`) |
| View | JSF 1.1 on JSP 2.0 | release date from Wikipedia; RI patch level not verified |
| Database | PostgreSQL 8.0 | release notes fetched; schema avoids features after 8.0 (checked by `tools/static_check.js` only for the rules it knows) |
| Build | Ant, `build.xml` | not run |

## Deviations from the skill's default profile

| Default | What was done | Why |
| --- | --- | --- |
| Desktop thick client | server-side web UI (JSF) | the requested technology is a server-side web UI |
| Separate application server | the web container hosts the services in-process | JSF 1.x applications of this era did this; the services are the trusted boundary |
| Stored procedures hold business rules | rules are in Java services; the database holds constraints, sequences and indexes | PostgreSQL 8.0 PL/pgSQL is available, but the project uses Java services; no procedure definitions exist to test |
| Executed evidence | none (no Java, Tomcat or PostgreSQL available) | user chose "source-complete, not run" |
| Web search before implementation | direct page fetches only | the web-search tool was refused by the gateway |
| Connection pool | one connection per transaction | simpler; a limitation for load, not for correctness |
| Concurrency tests | no multi-threaded tests; the schema has no version column, so two users editing one record at the same time overwrite each other (last write wins) | listed as a limitation; none of this was run |

## Known limitations

- No connection pool; each transaction opens and closes a JDBC connection.
- PBKDF2 uses SHA-1 because that is what JDK 1.4's JCE supplies; iteration count is low in the example config so tests are quick. Raise it for real use.
- `users.must_change` is stored, but forcing a change at login is not enforced.
- The multipart upload parser is hand-written for one file field. It is small and not hardened against every malformed request.
- Application checks cannot stop someone with direct write access to the database.
- No TLS, no CSRF framework beyond the one-time form token.
- The Tomcat session is the only session store; restarting Tomcat logs everyone out.
