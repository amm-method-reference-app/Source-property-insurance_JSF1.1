# Static-check record and its limits

State: **Statically checked** (by a Node script), **not compiled, not run**.

Tool: `tools/static_check.js` (Node.js, reads files only). Last result is in `docs/static-check.json`; the figures quoted on `project-summary.html` come from that file.

Last run (2026-12-17, after the final source edit): 70 Java files, 26 JSP/JSPF files, 2 XML files, 13 managed beans, 31 schema tables: **0 errors, 11 warnings**.

## What it checks
- Names used in code against names defined: `Const.*` members, permission and error-code literals, class and method references between the project's own classes, service method signatures (a `Ctx` first, `Authz.require` or an `*InTx` helper).
- SQL string literals that start like SQL: table names, qualified columns, INSERT column lists, UPDATE SET columns, enum literals against the schema CHECK lists, placeholder count against the argument array, sequences against `schema.sql`.
- Java 1.4 rules: no generics, annotations, enums, enhanced for, varargs, `StringBuilder`, `String.isEmpty()` (warning only), autoboxing is not detected.
- `new Date()` / `currentTimeMillis` only in `Clock`; no password argument to `Audit`; brace balance.
- `web.xml` and `faces-config.xml`: classes exist, navigation targets exist, managed properties have setters (following `extends`), XML tags balance.
- JSP pages: includes and links resolve, JSF tags balance, `#{bean.member}` resolves to a getter, setter or method (following `extends`), action outcomes exist, each form carries a token field, `escape="false"` and scriptlets are flagged.
- Config templates: no value for a credential-named key.

## What it cannot prove
It is a text scanner. It is **not** a Java compiler, not a JSP or EL engine, not an XML schema validator and not a PostgreSQL parser. It cannot check types, overload resolution, imports of library classes, checked exceptions, JSF 1.1 tag attributes, EL operators, SQL syntax, or runtime behaviour. A clean result means only that the cross-references it knows about line up. Expect real compile errors.

## Changes made to the checker during this build (each narrows or widens what it reports)
1. `methods` map created without a prototype (a crash on names such as `toString`).
2. Constant arrays and field initialisers count as members (removed false errors on `Const.ROLES`, `JOBS`).
3. Calls such as `new TestBase.Action()` on nested types are skipped.
4. SQL checks apply only to strings that start like real SQL (prose strings were treated as table names). **This narrows the check:** SQL that does not start with a keyword in the scanner's list is not checked.
5. Allowed literals: `job.user`; `RatingService.riskScore` may be public without a `Ctx`; `password.iterations` is not a credential key. **Narrows.**
6. Authorization delegated to a same-class helper that calls `Authz.require` is accepted. **Narrows:** the helper is not checked for being on every path.
7. The "Db.begin without a rollback path" warning fires only when the method also writes. **Narrows.**
8. Managed-property setter and EL member lookups follow `extends` (a bean inherits `setSessionBean` from `BaseBean`). This removed 12 false errors.
9. `javax.faces.*` and `com.sun.faces.*` classes named in `web.xml` are allowed, because they come from jars in `lib/`.
10. `escape="false"` is an error unless the `h:outputText` value is on a reviewed list (below). The list is in the script.
11. Scriptlets: only the one-line `<% String pageTitle = "..."; %>` constant is accepted; any other scriptlet in a page is a warning.

## Reviewed exceptions: `escape="false"`
Six outputs write bean-built HTML. They were **read by hand, not tested**:
| Page | Expression | Why it was accepted |
| --- | --- | --- |
| `documents.jsp` | `documentBean.uploadHtml` | Writes only a digits-only customer id (checked by `isDigits`), the session's hex token, and fixed text. |
| `reports.jsp` (4) | `reportBean.policyHtml`, `claimHtml`, `agingHtml`, `opsHtml` | Built by `Html.table`, which passes every header and cell through `Html.esc`. |
| `system.jsp` | `adminBean.systemHtml` | Built by `Html.properties`, which passes every name and value through `Html.esc`. |

`Html.esc` escapes `& < > " '` and replaces control characters. If any of these is changed, the review is void.

## Warnings left in place (11)
All are `.isEmpty(` on a `List` or `Map` receiver (BillingService x4, CustomerService, FraudService, ReinsuranceService, Html, CustomerPolicyTest x2, TestRunner). `List.isEmpty()` and `Map.isEmpty()` exist in JDK 1.4; only `String.isEmpty()` does not. Each was read once by hand. The scanner cannot see receiver types, so it still warns.

## Other findings fixed by hand
- `referrals.jsp` began with a UTF-8 byte order mark before `<%@ page`. Removed (a BOM before the page directive can leak a stray character into the output).

## Open questions the checker cannot settle (listed by the web-layer author)
- JSF 1.1 hidden-token round trip on postback and `h:commandLink` with `f:param` inside `h:dataTable`.
- EL syntax such as `empty`, `not empty`, `and` under the JSP 2.0 / JSF 1.1 EL.
- `header.jspf` writes a DOCTYPE inside `<f:view>`.
- `AuthFilter` redirects to `login.faces` when no `sessionBean` attribute exists; the bean is created on the first request to `login.faces`, which the filter lets through.
- A user holding only `job.run` sees the run form, but the run list needs `audit.read`. The FNOL page needs `policy.read` to find a policy.